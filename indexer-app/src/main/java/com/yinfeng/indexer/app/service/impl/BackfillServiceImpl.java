package com.yinfeng.indexer.app.service.impl;

import com.yinfeng.indexer.app.bootstrap.IndexerBootstrap;
import com.yinfeng.indexer.app.config.StoreConfiguration;
import com.yinfeng.indexer.app.service.BackfillService;
import com.yinfeng.indexer.app.service.ChainQueryService;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.util.AddressUtils;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 历史回填任务管理实现类。
 * Default implementation of BackfillService.
 */
@Service
public class BackfillServiceImpl implements BackfillService {
    private final IndexerBootstrap bootstrap;
    private final ChainQueryService chainQueryService;
    private final StoreConfiguration.StoreBundle stores;

    public BackfillServiceImpl(IndexerBootstrap bootstrap, ChainQueryService chainQueryService, StoreConfiguration.StoreBundle stores) {
        this.bootstrap = bootstrap;
        this.chainQueryService = chainQueryService;
        this.stores = stores;
    }

    @Override
    public Map<String, Object> getConfig(String networkKey) {
        var t = chainQueryService.requireNetwork(networkKey);
        List<String> providers = bootstrap.getHistoryProviders().getOrDefault(t.chainNetworkId(), List.of());
        return Map.of(
                "network", t.network(),
                "chainNetworkId", t.chainNetworkId(),
                "chainType", t.chainType(),
                "alchemyReady", providers.stream().anyMatch(p -> p.equalsIgnoreCase("alchemy")),
                "providers", providers,
                "rpcRangeReady", t.adapter() != null,
                "expectedEnvHint", "ALCHEMY_SEPOLIA_RPC_URL / ALCHEMY_MAINNET_RPC_URL"
        );
    }

    @Override
    public Map<String, Object> listJobs(String networkKey, String mode, String status, int limit) {
        var t = chainQueryService.requireNetwork(networkKey);
        var items = stores.backfill().listBackfillJobs(t.chainNetworkId(), mode, status, limit);
        return Map.of("items", items, "count", items.size());
    }

    @Override
    public PlatformModels.BackfillJob createJob(String networkKey, Map<String, Object> req) {
        var t = chainQueryService.requireNetwork(networkKey);
        String mode = ServiceHelpers.str(req, "mode").toLowerCase();
        if (mode.isEmpty()) throw new IllegalArgumentException("mode is required");
        List<String> providers = bootstrap.getHistoryProviders().getOrDefault(t.chainNetworkId(), List.of());
        if (!"rpc_range".equals(mode) && providers.stream().noneMatch(p -> p.equalsIgnoreCase(mode))) {
            throw new IllegalArgumentException("history provider not configured for this network: " + mode);
        }
        List<String> addrs = req.get("addresses") instanceof List<?> l
                ? l.stream().map(Object::toString).map(AddressUtils::normalizeQueryAddr).filter(s -> !s.isEmpty()).toList()
                : List.of();
        if (addrs.isEmpty()) throw new IllegalArgumentException("addresses must not be empty");
        List<String> cats = req.get("categories") instanceof List<?> l
                ? l.stream().map(Object::toString).toList()
                : ("alchemy".equals(mode) ? List.of("external", "internal", "erc20", "erc721") : List.of("erc20", "erc721"));
        long fromH = ServiceHelpers.asLong(req.get("fromHeight"));
        long toH = ServiceHelpers.asLong(req.get("toHeight"));
        if (toH > 0 && fromH > toH) throw new IllegalArgumentException("fromHeight must not exceed toHeight");
        Instant fromT = ServiceHelpers.parseTime(ServiceHelpers.str(req, "fromTime"));
        Instant toT = ServiceHelpers.parseTime(ServiceHelpers.str(req, "toTime"));
        if (fromT != null && toT != null && fromT.isAfter(toT)) {
            throw new IllegalArgumentException("fromTime must not be after toTime");
        }
        String taskKey = ServiceHelpers.str(req, "taskKey");
        if (taskKey.isEmpty()) taskKey = "rpc_range".equals(mode) ? "backfill_rpc" : "backfill_" + mode;
        return stores.backfill().createBackfillJob(new PlatformModels.BackfillJob(
                0, t.chainNetworkId(), mode, taskKey, addrs, cats, fromH, toH, fromT, toT,
                fromH, "", "pending", 0, 0, "", null, null));
    }

    @Override
    public void cancelJob(String networkKey, long id) {
        var t = chainQueryService.requireNetwork(networkKey);
        stores.backfill().cancelBackfillJob(t.chainNetworkId(), id);
    }
}
