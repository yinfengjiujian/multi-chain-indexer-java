package com.yinfeng.indexer.engine.backfill;

import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.ChainPorts;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.core.util.AddressUtils;
import com.yinfeng.indexer.engine.registry.Registries;
import com.yinfeng.indexer.engine.scope.Scopes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 链无关的双模式独立历史回填 Worker（rpc_range + HistoryProvider 插件，绝不修改 indexer_cursor）。
 * Chain-agnostic dual-mode backfill worker leaving live indexer_cursor untouched.
 */
public class BackfillWorker {
    private static final Logger log = LoggerFactory.getLogger(BackfillWorker.class);
    private static final long CHUNK_SIZE = 25L;

    private final StorePorts.BackfillStore store;
    private final StorePorts.IngestStore lockStore;
    private final Registries.HistoryProviderRegistry providerRegistry;
    private final Registries.DecoderRegistry decoderRegistry;
    private final ChainPorts.ChainAdapter adapter;
    private final ChainPorts.RpcHistoryScanner rpcScanner;
    private final ChainPorts.TimeRangeResolver timeResolver;
    private final long chainNetworkId;

    public BackfillWorker(
            StorePorts.BackfillStore store,
            StorePorts.IngestStore lockStore,
            Registries.HistoryProviderRegistry providerRegistry,
            Registries.DecoderRegistry decoderRegistry,
            ChainPorts.ChainAdapter adapter,
            ChainPorts.RpcHistoryScanner rpcScanner,
            ChainPorts.TimeRangeResolver timeResolver,
            long chainNetworkId) {
        this.store = store;
        this.lockStore = lockStore;
        this.providerRegistry = providerRegistry;
        this.decoderRegistry = decoderRegistry;
        this.adapter = adapter;
        this.rpcScanner = rpcScanner;
        this.timeResolver = timeResolver;
        this.chainNetworkId = chainNetworkId;
    }

    public boolean runOnce() {
        try (StorePorts.AdvisoryLock ignored = lockStore.acquireAdvisoryLock(AddressUtils.backfillLockKey(adapter.network()))) {
            Optional<PlatformModels.BackfillJob> jobOpt = store.claimNextBackfillJob(chainNetworkId);
            if (jobOpt.isEmpty()) return false;
            PlatformModels.BackfillJob job = jobOpt.get();
            try {
                if (ChainConstants.BackfillMode.RPC_RANGE.value().equalsIgnoreCase(job.mode())) {
                    runRpcRange(job);
                } else {
                    runProvider(job);
                }
                store.finishBackfillJob(job.id(), ChainConstants.BackfillStatus.COMPLETED, "");
            } catch (Exception ex) {
                log.error("backfill job #{} failed on {}: {}", job.id(), adapter.network(), ex.getMessage());
                store.finishBackfillJob(job.id(), ChainConstants.BackfillStatus.FAILED, ex.getMessage());
            }
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private void runRpcRange(PlatformModels.BackfillJob job) {
        long from = job.currentHeight() > 0 ? job.currentHeight() : job.fromHeight();
        long to = job.toHeight();
        if (from == 0 && job.fromTime() != null && timeResolver != null) {
            long[] bounds = timeResolver.resolveTimeRange(job.fromTime(), job.toTime());
            from = bounds[0];
            if (to == 0) to = bounds[1];
        }
        if (to == 0) to = adapter.latestHeight();
        Scopes.AddressScope scope = new Scopes.AddressScope(job.addresses());
        ChainPorts.Decoder decoder = decoderRegistry.require(
                adapter.chainType(),
                adapter.chainType() == ChainConstants.ChainType.TRON ? "trc20_transfer" : "erc20_transfer",
                "v1");

        for (long start = from; start <= to; start += CHUNK_SIZE) {
            if (isCancelled(job.id())) return;
            long end = Math.min(to, start + CHUNK_SIZE - 1);
            List<CoreModels.RawBlock> blocks = rpcScanner.fetchBlocks(start, end);
            CoreModels.QueryPlan plan = new CoreModels.QueryPlan(start, end, true, List.of(), List.of(), decoder.supportedTypes());
            List<CoreModels.RawEvent> events = rpcScanner.fetchEvents(plan);
            List<CoreModels.DecodedRecord> records = new ArrayList<>();
            for (CoreModels.RawEvent ev : events) {
                if (scope.match(ev)) records.addAll(decoder.decode(ev));
            }
            if (isCancelled(job.id())) return;
            long inserted = store.saveBackfillBatch(chainNetworkId, blocks,
                    List.of(new CoreModels.TaskCommit(job.taskKey(), records, end, "")));
            store.updateBackfillProgress(job.id(), end, "", end - start + 1, inserted);
        }
    }

    private void runProvider(PlatformModels.BackfillJob job) {
        ChainPorts.HistoryProvider provider = providerRegistry.get(chainNetworkId, job.mode())
                .orElseThrow(() -> new IllegalStateException("history provider not ready: " + job.mode()));
        for (String addr : job.addresses()) {
            String pageKey = job.pageKey();
            do {
                if (isCancelled(job.id())) return;
                PlatformModels.HistoryPage page = provider.fetchTransfers(new PlatformModels.HistoryQuery(
                        chainNetworkId, List.of(addr), job.categories(), job.fromHeight(), job.toHeight(), pageKey, 200));
                List<CoreModels.RawBlock> blocks = new ArrayList<>();
                List<CoreModels.DecodedRecord> records = new ArrayList<>();
                for (PlatformModels.HistoryTransfer ht : page.items()) {
                    if (ht.blockHeight() <= 0) continue;
                    blocks.add(new CoreModels.RawBlock(chainNetworkId, ht.blockHeight(),
                            ht.blockHash().isEmpty() ? "bf:" + ht.blockHeight() : ht.blockHash(),
                            "", ht.blockTimestamp(), ChainConstants.FinalityStatus.FINALIZED));
                    records.add(new CoreModels.DecodedRecord(ht.decoderName(), job.mode(),
                            new CoreModels.DecodedTransfer(
                                    chainNetworkId, ht.blockHeight(), ht.blockHash(), ht.txHash(), 0,
                                    ht.eventIndex(), ht.tokenAddress(), ht.tokenSymbol(), ht.tokenDecimals(),
                                    ht.fromAddress(), ht.toAddress(), ht.amount(), ht.transferType(),
                                    ht.decoderName(), "v1")));
                }
                if (isCancelled(job.id())) return;
                long inserted = blocks.isEmpty() ? 0L : store.saveBackfillBatch(chainNetworkId, blocks,
                        List.of(new CoreModels.TaskCommit(job.taskKey(), records, 0, "")));
                pageKey = page.nextPageKey() == null ? "" : page.nextPageKey();
                store.updateBackfillProgress(job.id(), 0, pageKey, 1, inserted);
            } while (!pageKey.isEmpty());
        }
    }

    private boolean isCancelled(long jobId) {
        return store.getBackfillJob(chainNetworkId, jobId)
                .map(j -> "cancelled".equals(j.status()))
                .orElse(true);
    }
}
