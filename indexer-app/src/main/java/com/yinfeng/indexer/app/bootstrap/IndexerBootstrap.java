package com.yinfeng.indexer.app.bootstrap;

import com.yinfeng.indexer.app.chain.NetworkRegistry;
import com.yinfeng.indexer.app.config.IndexerProperties;
import com.yinfeng.indexer.app.config.IndexerProperties.ChainConfig;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants.ChainType;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.core.util.AddressUtils;
import com.yinfeng.indexer.engine.registry.Registries;
import com.yinfeng.indexer.engine.runner.Ingestor;
import com.yinfeng.indexer.engine.scheduler.ChainScheduler;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class IndexerBootstrap {
    private static final Logger log = LoggerFactory.getLogger(IndexerBootstrap.class);
    private final IndexerProperties props;
    private final StorePorts.IngestStore ingest;
    private final StorePorts.GapStore gaps;
    private final MeterRegistry meters;
    private final ChainFactory factory;
    private final NetworkRegistry networks;
    private final BackgroundJobs jobs;
    private final Registries.DecoderRegistry decoders = Registries.DecoderRegistry.createDefault();
    private final List<StorePorts.AdvisoryLock> locks = new ArrayList<>();
    private ChainScheduler scheduler;

    IndexerBootstrap(IndexerProperties props, StorePorts.IngestStore ingest, StorePorts.GapStore gaps,
                     MeterRegistry meters, ChainFactory factory, NetworkRegistry networks, BackgroundJobs jobs) {
        this.props = props;
        this.ingest = ingest;
        this.gaps = gaps;
        this.meters = meters;
        this.factory = factory;
        this.networks = networks;
        this.jobs = jobs;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        String env = props.getEnvironment() == null ? "test" : props.getEnvironment().trim().toLowerCase();
        String appEnv = System.getenv().getOrDefault("APP_ENV", "").trim().toLowerCase();
        if (!appEnv.isEmpty() && !appEnv.equals(env)) {
            throw new IndexerException.FatalConfigException("APP_ENV=" + appEnv + " does not match indexer.environment=" + env);
        }
        String mode = props.getMode() == null ? "all" : props.getMode().trim().toLowerCase();
        boolean runIndexer = "all".equals(mode) || "indexer".equals(mode);
        var workers = new ArrayList<ChainScheduler.ChainWorkerSpec>();
        for (ChainConfig config : props.getChains()) {
            if (!config.isEnabled()) continue;
            ChainType type = ChainType.fromValue(config.getAdapter());
            if (type == ChainType.SOLANA) {
                log.warn("Solana adapter is reserved for Phase 3; skipping {}", config.getKey());
                continue;
            }
            var chain = factory.create(type, config);
            var tasks = syncTasks(config, type, chain.id());
            networks.register(new NetworkRegistry.NetworkTarget(config.getKey(), chain.id(), type.value(), chain.adapter()));
            // API 模式也需要独立消费历史回填任务。
            jobs.registerBackfill(chain, decoders);
            if (runIndexer && !tasks.isEmpty()) {
                workers.add(liveWorker(config, chain, tasks));
                jobs.registerLive(chain, tasks);
            }
            log.info("mounted chain key={} type={} netId={} rpc={} tasks={}",
                    config.getKey(), type.value(), chain.id(), AddressUtils.redactUrl(config.getRpcUrl()), tasks.size());
        }
        scheduler = new ChainScheduler(workers);
        scheduler.start();
        jobs.start(runIndexer);
        log.info("multi-chain-indexer-java started mode={} chains={} postgres={}",
                mode, networks.targets().size(), !props.getDatabase().getUrl().isBlank());
    }

    private List<Ingestor.TaskBinding> syncTasks(ChainConfig config, ChainType type, long id) {
        var specs = new ArrayList<CoreModels.TaskSpec>();
        var bindings = new ArrayList<Ingestor.TaskBinding>();
        for (var task : config.getTasks()) {
            specs.add(new CoreModels.TaskSpec(task.getTaskKey(), task.getDecoder(), task.getDecoderVersion(),
                    task.getScope(), task.getScopeParams(), task.getStartBlock(), task.isEnabled()));
            if (!task.isEnabled()) continue;
            var scope = Registries.ScopeFactory.build(task.getScope(), task.getScopeParams());
            var decoder = decoders.require(type, task.getDecoder(), task.getDecoderVersion());
            bindings.add(new Ingestor.TaskBinding(task.getTaskKey(), task.getStartBlock(), scope, decoder));
        }
        ingest.syncTasks(id, specs);
        return bindings;
    }

    private ChainScheduler.ChainWorkerSpec liveWorker(ChainConfig config, ChainFactory.Chain chain,
                                                     List<Ingestor.TaskBinding> tasks) {
        locks.add(ingest.acquireAdvisoryLock(AddressUtils.networkLockKey(config.getKey())));
        var options = new Ingestor.Options(chain.id(), config.getBatchSize(), Ingestor.resolveInitialStartBlock(tasks),
                config.getGapPolicy(), gaps, meters);
        var ingestor = new Ingestor(chain.adapter(), chain.scanner(), chain.scanner(),
                chain.planner(), chain.merger(), chain.finality(), ingest, tasks, options);
        return new ChainScheduler.ChainWorkerSpec(config.getKey(), ingestor, config.getPollInterval());
    }

    @PreDestroy
    public void shutdown() {
        jobs.stop();
        if (scheduler != null) scheduler.close();
        locks.reversed().forEach(StorePorts.AdvisoryLock::close);
        locks.clear();
        log.info("multi-chain-indexer-java shutdown complete");
    }
}
