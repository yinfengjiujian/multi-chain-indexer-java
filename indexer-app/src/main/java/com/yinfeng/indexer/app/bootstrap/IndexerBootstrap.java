package com.yinfeng.indexer.app.bootstrap;

import com.yinfeng.indexer.app.config.IndexerProperties;
import com.yinfeng.indexer.app.config.StoreConfiguration;
import com.yinfeng.indexer.chains.evm.alchemy.AlchemyHistoryProvider;
import com.yinfeng.indexer.chains.evm.blocktime.BlockTimeResolver;
import com.yinfeng.indexer.chains.evm.client.EvmRpcClient;
import com.yinfeng.indexer.chains.evm.client.FailoverEvmClient;
import com.yinfeng.indexer.chains.evm.finality.EvmFinalityPolicy;
import com.yinfeng.indexer.chains.evm.planner.EvmPlanner;
import com.yinfeng.indexer.chains.evm.scanner.EvmScanner;
import com.yinfeng.indexer.chains.evm.tokenmeta.EvmTokenMetaResolver;
import com.yinfeng.indexer.chains.tron.client.TronClient;
import com.yinfeng.indexer.chains.tron.planner.TronSupport;
import com.yinfeng.indexer.chains.tron.scanner.TronScanner;
import com.yinfeng.indexer.chains.tron.tokenmeta.TronTokenMetaResolver;
import com.yinfeng.indexer.chains.tron.trongrid.TronGridHistoryProvider;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.core.util.AddressUtils;
import com.yinfeng.indexer.engine.backfill.BackfillWorker;
import com.yinfeng.indexer.engine.registry.Registries;
import com.yinfeng.indexer.engine.runner.Ingestor;
import com.yinfeng.indexer.engine.scheduler.ChainScheduler;
import com.yinfeng.indexer.engine.scope.Scopes;
import com.yinfeng.indexer.engine.tokenmeta.TokenMetaWorker;
import com.yinfeng.indexer.engine.webhook.WebhookWorker;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 7 步启动流水线与后台 Worker 编排器（1:1 对照 Go cmd/indexer/bootstrap.go + workers.go）。
 * 7-step bootstrap pipeline and background worker orchestrator matching Go bootstrap.go.
 */
@Component
public class IndexerBootstrap {
    private static final Logger log = LoggerFactory.getLogger(IndexerBootstrap.class);

    public record NetworkTarget(String network, long chainNetworkId, String chainType, ChainPorts.ChainAdapter adapter) {}

    private final IndexerProperties props;
    private final StoreConfiguration.StoreBundle stores;
    private final MeterRegistry meters;
    private final Registries.DecoderRegistry decoderRegistry = Registries.DecoderRegistry.createDefault();
    private final Registries.HistoryProviderRegistry providerRegistry = new Registries.HistoryProviderRegistry();

    private final List<NetworkTarget> targets = new ArrayList<>();
    private final Map<String, NetworkTarget> targetByKey = new LinkedHashMap<>();
    private final List<StorePorts.AdvisoryLock> locks = new ArrayList<>();
    private final List<TokenMetaWorker> tokenWorkers = new ArrayList<>();
    private final List<Scopes.AddressReloader> reloaders = new ArrayList<>();
    private final List<BackfillWorker> backfillWorkers = new ArrayList<>();
    private WebhookWorker webhookWorker;
    private ChainScheduler scheduler;
    private volatile boolean started = false;

    public IndexerBootstrap(IndexerProperties props, StoreConfiguration.StoreBundle stores, MeterRegistry meters) {
        this.props = props;
        this.stores = stores;
        this.meters = meters;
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

        List<ChainScheduler.ChainWorkerSpec> workerSpecs = new ArrayList<>();
        for (IndexerProperties.ChainConfig cc : props.getChains()) {
            if (!cc.isEnabled()) continue;
            ChainConstants.ChainType ct = ChainConstants.ChainType.fromValue(cc.getAdapter());
            if (ct == ChainConstants.ChainType.SOLANA) {
                log.warn("Solana adapter is reserved for Phase 3; skipping {}", cc.getKey());
                continue;
            }
            if (cc.getRpcUrl() == null || cc.getRpcUrl().isBlank()) {
                throw new IndexerException.FatalConfigException("rpc-url required for enabled chain: " + cc.getKey());
            }

            ChainPorts.ChainAdapter adapter;
            ChainPorts.BlockScanner blockScanner;
            ChainPorts.EventScanner eventScanner;
            ChainPorts.QueryPlanner planner;
            ChainPorts.PlanMerger merger;
            ChainPorts.FinalityPolicy finality;
            ChainPorts.TokenMetaResolver metaResolver;
            ChainPorts.RpcHistoryScanner rpcHistoryScanner;
            ChainPorts.TimeRangeResolver timeResolver;

            if (ct == ChainConstants.ChainType.EVM) {
                List<EvmRpcClient> endpoints = new ArrayList<>();
                endpoints.add(new EvmRpcClient(cc.getKey(), cc.getRpcUrl(), cc.getRpcTimeout(), cc.getRpcMaxRetries()));
                if (cc.getRpcUrls() != null) {
                    for (String extra : cc.getRpcUrls()) {
                        if (extra != null && !extra.isBlank()) {
                            endpoints.add(new EvmRpcClient(cc.getKey(), extra, cc.getRpcTimeout(), cc.getRpcMaxRetries()));
                        }
                    }
                }
                FailoverEvmClient fc = new FailoverEvmClient(endpoints);
                adapter = fc;
                EvmScanner sc = new EvmScanner(fc, 0, cc.getHeaderBatchSize());
                blockScanner = sc;
                eventScanner = sc;
                EvmPlanner pl = new EvmPlanner();
                planner = pl;
                merger = pl;
                finality = new EvmFinalityPolicy(cc.getConfirmations(), cc.isUseFinalizedHead(), cc.getMaxReorgDepth());
                metaResolver = new EvmTokenMetaResolver(fc);
                rpcHistoryScanner = sc;
                timeResolver = new BlockTimeResolver(sc, fc);
            } else {
                TronClient tc = new TronClient(cc.getKey(), cc.getRpcUrl(), cc.getApiKey(), cc.getRpcTimeout(), cc.getRpcMaxRetries());
                adapter = tc;
                TronScanner sc = new TronScanner(tc, 0);
                blockScanner = sc;
                eventScanner = sc;
                TronSupport.TronPlanner pl = new TronSupport.TronPlanner();
                planner = pl;
                merger = pl;
                finality = new TronSupport.TronFinalityPolicy(cc.getConfirmations(), cc.isUseFinalizedHead(), cc.getMaxReorgDepth());
                metaResolver = new TronTokenMetaResolver(tc);
                rpcHistoryScanner = sc;
                timeResolver = new BlockTimeResolver(sc, tc);
            }

            // 防混库强校验：节点返回 chain_id / 创世末8位 必须匹配 expected_chain_id
            // Anti-mixup check: node identity must match expected_chain_id.
            CoreModels.NetworkIdentity identity = adapter.identity();
            if (cc.getExpectedChainId() != null && !cc.getExpectedChainId().isBlank()
                    && !identity.nativeChainId().equalsIgnoreCase(cc.getExpectedChainId().trim())) {
                throw new IndexerException.NetworkMismatchException(
                        "Chain " + cc.getKey() + " mismatch: expected=" + cc.getExpectedChainId()
                                + ", actual=" + identity.nativeChainId());
            }

            long netId = stores.ingest().ensureNetwork(identity);
            // Re-bind networkId on concrete scanners
            if (ct == ChainConstants.ChainType.EVM) {
                EvmScanner bound = new EvmScanner((FailoverEvmClient) adapter, netId, cc.getHeaderBatchSize());
                blockScanner = bound;
                eventScanner = bound;
                rpcHistoryScanner = bound;
                if (cc.getAlchemyRpcUrl() != null && !cc.getAlchemyRpcUrl().isBlank()) {
                    EvmRpcClient alc = new EvmRpcClient(cc.getKey(), cc.getAlchemyRpcUrl(), cc.getRpcTimeout(), cc.getRpcMaxRetries());
                    providerRegistry.register(netId, new AlchemyHistoryProvider(alc));
                }
                stores.tokenMeta().seedNativeToken(netId, "ETH", "Ether", 18);
            } else {
                TronScanner bound = new TronScanner((TronClient) adapter, netId);
                blockScanner = bound;
                eventScanner = bound;
                rpcHistoryScanner = bound;
                providerRegistry.register(netId, new TronGridHistoryProvider((TronClient) adapter));
                stores.tokenMeta().seedNativeToken(netId, "TRX", "TRON", 6);
            }

            // 同步任务定义与构建 Scope + Decoder 绑定
            List<CoreModels.TaskSpec> taskSpecs = new ArrayList<>();
            List<Ingestor.TaskBinding> bindings = new ArrayList<>();
            List<ChainPorts.Scope> allScopes = new ArrayList<>();
            for (IndexerProperties.TaskConfig tc : cc.getTasks()) {
                taskSpecs.add(new CoreModels.TaskSpec(tc.getTaskKey(), tc.getDecoder(), tc.getDecoderVersion(),
                        tc.getScope(), tc.getScopeParams(), tc.getStartBlock(), tc.isEnabled()));
                if (!tc.isEnabled()) continue;
                ChainPorts.Scope scope = Registries.ScopeFactory.build(tc.getScope(), tc.getScopeParams());
                ChainPorts.Decoder decoder = decoderRegistry.require(ct, tc.getDecoder(), tc.getDecoderVersion());
                bindings.add(new Ingestor.TaskBinding(tc.getTaskKey(), tc.getStartBlock(), scope, decoder));
                allScopes.add(scope);
            }
            stores.ingest().syncTasks(netId, taskSpecs);

            NetworkTarget nt = new NetworkTarget(cc.getKey(), netId, ct.value(), adapter);
            targets.add(nt);
            targetByKey.put(cc.getKey(), nt);

            // 独立回填 Worker（all / indexer / api 模式均挂载，抢独立锁 backfill:<net>）
            backfillWorkers.add(new BackfillWorker(stores.backfill(), stores.ingest(), providerRegistry,
                    decoderRegistry, adapter, rpcHistoryScanner, timeResolver, netId));

            if (runIndexer && !bindings.isEmpty()) {
                StorePorts.AdvisoryLock lock = stores.ingest().acquireAdvisoryLock(AddressUtils.networkLockKey(cc.getKey()));
                locks.add(lock);

                long initialStart = Ingestor.resolveInitialStartBlock(bindings);
                Ingestor ingestor = new Ingestor(adapter, blockScanner, eventScanner, planner, merger, finality,
                        stores.ingest(), bindings,
                        new Ingestor.Options(netId, cc.getBatchSize(), initialStart, cc.getGapPolicy(), stores.gap(), meters));
                workerSpecs.add(new ChainScheduler.ChainWorkerSpec(cc.getKey(), ingestor, cc.getPollInterval()));

                tokenWorkers.add(new TokenMetaWorker(stores.tokenMeta(), metaResolver, netId));
                var addrScopes = Scopes.extractAddressScopes(allScopes);
                if (!addrScopes.isEmpty()) {
                    reloaders.add(new Scopes.AddressReloader(stores.admin(), netId, addrScopes));
                }
            }
            log.info("mounted chain key={} type={} netId={} rpc={} tasks={}",
                    cc.getKey(), ct.value(), netId, AddressUtils.redactUrl(cc.getRpcUrl()), bindings.size());
        }

        if (runIndexer) {
            this.webhookWorker = new WebhookWorker(stores.admin());
        }
        this.scheduler = new ChainScheduler(workerSpecs);
        this.scheduler.start();
        this.started = true;
        log.info("multi-chain-indexer-java started mode={} chains={} postgres={}",
                mode, targets.size(), stores.postgresBacked());
    }

    @Scheduled(fixedDelay = 30_000L, initialDelay = 10_000L)
    public void runTokenMeta() {
        if (!started) return;
        for (TokenMetaWorker w : tokenWorkers) {
            try { w.enrichOnce(); } catch (Exception ex) { log.warn("tokenmeta error: {}", ex.getMessage()); }
        }
    }

    @Scheduled(fixedDelay = 10_000L, initialDelay = 5_000L)
    public void runAddressReload() {
        if (!started) return;
        for (Scopes.AddressReloader r : reloaders) {
            try { r.reloadOnce(); } catch (Exception ex) { log.warn("address reload error: {}", ex.getMessage()); }
        }
    }

    @Scheduled(fixedDelay = 5_000L, initialDelay = 5_000L)
    public void runWebhookDeliveries() {
        if (!started || webhookWorker == null) return;
        try { webhookWorker.deliverDueOnce(); } catch (Exception ex) { log.warn("webhook worker error: {}", ex.getMessage()); }
    }

    @Scheduled(fixedDelay = 5_000L, initialDelay = 6_000L)
    public void runBackfills() {
        if (!started) return;
        for (BackfillWorker bw : backfillWorkers) {
            try { bw.runOnce(); } catch (Exception ex) { log.warn("backfill worker error: {}", ex.getMessage()); }
        }
    }

    public List<NetworkTarget> getTargets() { return targets; }
    public Map<String, NetworkTarget> getTargetByKey() { return targetByKey; }
    public Map<Long, List<String>> getHistoryProviders() { return providerRegistry.snapshotNames(); }

    public NetworkTarget resolveNetwork(String key) {
        if (key == null || key.isBlank()) {
            return targets.isEmpty() ? null : targets.get(0);
        }
        NetworkTarget active = targetByKey.get(key.trim());
        if (active != null) return active;
        for (CoreModels.NetworkInfo n : stores.query().listNetworks()) {
            if (n.network().equals(key.trim())) {
                return new NetworkTarget(n.network(), n.id(), n.chainType().value(), null);
            }
        }
        return null;
    }

    @PreDestroy
    public void shutdown() {
        started = false;
        if (scheduler != null) scheduler.close();
        for (int i = locks.size() - 1; i >= 0; i--) {
            locks.get(i).close();
        }
        locks.clear();
        log.info("multi-chain-indexer-java shutdown complete");
    }
}
