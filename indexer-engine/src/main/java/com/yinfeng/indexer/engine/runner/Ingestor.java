package com.yinfeng.indexer.engine.runner;

import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.ChainPorts;
import com.yinfeng.indexer.core.ports.StorePorts;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 单链一次采集、内存扇出多任务、parentHash 分叉回滚安全阀与原子提交引擎。
 * Single-chain single-fetch multi-task fan-out Ingestor with reorg safety guard and atomic commits.
 */
public class Ingestor {
    private static final Logger log = LoggerFactory.getLogger(Ingestor.class);

    public record TaskBinding(String taskKey, long startBlock, ChainPorts.Scope scope, ChainPorts.Decoder decoder) {}

    public record Options(
            long chainNetworkId,
            long batchSize,
            long startBlock,
            String gapPolicy,
            StorePorts.GapStore gapStore,
            MeterRegistry meters
    ) {}

    private final ChainPorts.ChainAdapter adapter;
    private final ChainPorts.BlockScanner blocks;
    private final ChainPorts.EventScanner events;
    private final ChainPorts.QueryPlanner planner;
    private final ChainPorts.PlanMerger merger;
    private final ChainPorts.FinalityPolicy finality;
    private final StorePorts.IngestStore store;
    private final List<TaskBinding> tasks;
    private final Options opts;
    private final Counter blocksCounter;
    private final Counter errorsCounter;
    private final Counter gapsCounter;

    public Ingestor(
            ChainPorts.ChainAdapter adapter,
            ChainPorts.BlockScanner blocks,
            ChainPorts.EventScanner events,
            ChainPorts.QueryPlanner planner,
            ChainPorts.PlanMerger merger,
            ChainPorts.FinalityPolicy finality,
            StorePorts.IngestStore store,
            List<TaskBinding> tasks,
            Options opts) {
        if (tasks == null || tasks.isEmpty()) {
            throw new IllegalArgumentException("ingestor requires at least one task binding");
        }
        this.adapter = adapter;
        this.blocks = blocks;
        this.events = events;
        this.planner = planner;
        this.merger = merger;
        this.finality = finality;
        this.store = store;
        this.tasks = List.copyOf(tasks);
        this.opts = new Options(
                opts.chainNetworkId(),
                opts.batchSize() <= 0 ? 50 : opts.batchSize(),
                opts.startBlock(),
                opts.gapPolicy() == null ? ChainConstants.GAP_POLICY_HALT : opts.gapPolicy(),
                opts.gapStore(),
                opts.meters()
        );
        String net = adapter.network();
        this.blocksCounter = opts.meters() == null ? null
                : Counter.builder("indexer_blocks_ingested_total").tag("network", net).register(opts.meters());
        this.errorsCounter = opts.meters() == null ? null
                : Counter.builder("indexer_sync_errors_total").tag("network", net).register(opts.meters());
        this.gapsCounter = opts.meters() == null ? null
                : Counter.builder("indexer_sync_gaps_total").tag("network", net).register(opts.meters());
    }

    /**
     * 执行单轮采集、连续性/Reorg 校验、内存扇出解码以及单事务原子落库，返回新提交区块数。
     * Executes one ingest cycle and returns the count of newly committed blocks.
     */
    public long syncOnce() {
        try {
            long safeHead = finality.safeHead(adapter);
            CoreModels.CursorTip cursor = store.getNetworkCursor(opts.chainNetworkId());
            long fromHeight;
            if (cursor.found()) {
                boolean rolledBack = checkAndRollbackReorg(cursor.height());
                if (rolledBack) {
                    cursor = store.getNetworkCursor(opts.chainNetworkId());
                }
                fromHeight = cursor.found() ? cursor.height() + 1 : opts.startBlock();
            } else {
                fromHeight = opts.startBlock() > 0 ? opts.startBlock() : safeHead;
            }

            if (fromHeight > safeHead) {
                return 0L;
            }
            long toHeight = Math.min(safeHead, fromHeight + opts.batchSize() - 1);

            List<CoreModels.RawBlock> fetchedBlocks = blocks.fetchBlocks(fromHeight, toHeight);
            if (fetchedBlocks.isEmpty()) {
                return 0L;
            }

            if (cursor.found()) {
                CoreModels.RawBlock prev = new CoreModels.RawBlock(
                        opts.chainNetworkId(), cursor.height(), cursor.hash(), "", 0L, ChainConstants.FinalityStatus.CONFIRMED);
                if (!finality.verifyContinuity(prev, fetchedBlocks.get(0))) {
                    finality.checkReorgDepth(cursor.height(), cursor.height());
                    store.rollbackNetworkFrom(opts.chainNetworkId(), cursor.height());
                    return 0L;
                }
            }
            for (int i = 1; i < fetchedBlocks.size(); i++) {
                if (!finality.verifyContinuity(fetchedBlocks.get(i - 1), fetchedBlocks.get(i))) {
                    throw new IndexerException.RetryableException("chain moved mid-batch between "
                            + fetchedBlocks.get(i - 1).height() + " and " + fetchedBlocks.get(i).height());
                }
            }

            List<CoreModels.QueryPlan> plans = new ArrayList<>(tasks.size());
            for (TaskBinding task : tasks) {
                CoreModels.QueryPlan pl = planner.buildPlan(task.scope(), fromHeight, toHeight);
                if ((pl.topicsOrTypes() == null || pl.topicsOrTypes().isEmpty()) && task.decoder() != null) {
                    pl = new CoreModels.QueryPlan(pl.fromHeight(), pl.toHeight(), pl.fullScan(),
                            pl.contracts(), pl.addresses(), task.decoder().supportedTypes());
                }
                plans.add(pl);
            }
            CoreModels.QueryPlan mergedPlan = merger.merge(plans);

            List<CoreModels.RawEvent> rawEvents;
            try {
                rawEvents = events.fetchEvents(mergedPlan);
            } catch (IndexerException.HistoryPrunedException pruned) {
                return handlePrunedHistory(fromHeight, toHeight, fetchedBlocks, pruned);
            }

            CoreModels.RawBlock lastBlock = fetchedBlocks.get(fetchedBlocks.size() - 1);
            List<CoreModels.TaskCommit> commits = new ArrayList<>(tasks.size());
            for (TaskBinding task : tasks) {
                List<CoreModels.DecodedRecord> records = new ArrayList<>();
                for (CoreModels.RawEvent ev : rawEvents) {
                    if (!task.scope().match(ev)) continue;
                    records.addAll(task.decoder().decode(ev));
                }
                commits.add(new CoreModels.TaskCommit(task.taskKey(), records, lastBlock.height(), lastBlock.hash()));
            }

            store.saveIngestBatch(opts.chainNetworkId(), fetchedBlocks, commits);
            if (blocksCounter != null) blocksCounter.increment(fetchedBlocks.size());
            log.info("ingested batch network={} from={} to={} blocks={} rawEvents={} tasks={}",
                    adapter.network(), fromHeight, toHeight, fetchedBlocks.size(), rawEvents.size(), commits.size());
            return fetchedBlocks.size();
        } catch (RuntimeException ex) {
            if (errorsCounter != null) errorsCounter.increment();
            throw ex;
        }
    }

    private long handlePrunedHistory(long from, long to, List<CoreModels.RawBlock> fetchedBlocks,
                                     IndexerException.HistoryPrunedException cause) {
        if (opts.gapStore() != null) {
            opts.gapStore().recordSyncGap(new PlatformModels.SyncGap(
                    0, opts.chainNetworkId(), from, to, cause.getMessage(),
                    ChainConstants.GapStatus.OPEN.value(), null, null, null));
        }
        if (gapsCounter != null) gapsCounter.increment();
        if (!ChainConstants.GAP_POLICY_SKIP_AND_RECORD.equals(opts.gapPolicy())) {
            throw cause;
        }
        CoreModels.RawBlock lastBlock = fetchedBlocks.get(fetchedBlocks.size() - 1);
        List<CoreModels.TaskCommit> empty = new ArrayList<>(tasks.size());
        for (TaskBinding task : tasks) {
            empty.add(new CoreModels.TaskCommit(task.taskKey(), List.of(), lastBlock.height(), lastBlock.hash()));
        }
        store.saveIngestBatch(opts.chainNetworkId(), fetchedBlocks, empty);
        log.error("skipped pruned block range [{},{}] and recorded sync_gap on {}", from, to, adapter.network());
        return fetchedBlocks.size();
    }

    private boolean checkAndRollbackReorg(long tipHeight) {
        Optional<CoreModels.RawBlock> localOpt = store.getRawBlock(opts.chainNetworkId(), tipHeight);
        if (localOpt.isEmpty()) return false;
        List<CoreModels.RawBlock> remote = blocks.fetchBlocks(tipHeight, tipHeight);
        if (remote.isEmpty() || remote.get(0).hash().equalsIgnoreCase(localOpt.get().hash())) {
            return false;
        }
        long forkBlock = tipHeight;
        while (forkBlock > 0) {
            long prevH = forkBlock - 1;
            Optional<CoreModels.RawBlock> prevLocal = store.getRawBlock(opts.chainNetworkId(), prevH);
            if (prevLocal.isEmpty()) break;
            List<CoreModels.RawBlock> prevRemote = blocks.fetchBlocks(prevH, prevH);
            if (prevRemote.isEmpty() || prevRemote.get(0).hash().equalsIgnoreCase(prevLocal.get().hash())) {
                break;
            }
            forkBlock = prevH;
        }
        finality.checkReorgDepth(tipHeight, forkBlock);
        log.warn("reorg detected on {} rolling back from={} oldTip={}", adapter.network(), forkBlock, tipHeight);
        store.rollbackNetworkFrom(opts.chainNetworkId(), forkBlock);
        return true;
    }

    public static long resolveInitialStartBlock(List<TaskBinding> bindings) {
        long min = Long.MAX_VALUE;
        for (TaskBinding b : bindings) {
            if (b.startBlock() > 0 && b.startBlock() < min) {
                min = b.startBlock();
            }
        }
        return min == Long.MAX_VALUE ? 0L : min;
    }
}
