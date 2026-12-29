package com.yinfeng.indexer.app.backfill;

import com.yinfeng.indexer.app.api.ItemList;
import com.yinfeng.indexer.app.api.RequestValues;
import com.yinfeng.indexer.app.chain.NetworkRegistry;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.core.util.AddressUtils;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class BackfillService {
    private final NetworkRegistry networks;
    private final StorePorts.BackfillStore store;

    public BackfillService(NetworkRegistry networks, StorePorts.BackfillStore store) {
        this.networks = networks;
        this.store = store;
    }

    public Map<String, Object> getConfig(String networkKey) {
        var t = networks.requireNetwork(networkKey);
        List<String> providers = networks.providers().names(t.chainNetworkId());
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

    public ItemList<PlatformModels.BackfillJob> listJobs(String networkKey, String mode, String status, int limit) {
        var t = networks.requireNetwork(networkKey);
        return new ItemList<>(store.listBackfillJobs(t.chainNetworkId(), mode, status, limit));
    }

    public PlatformModels.BackfillJob createJob(String networkKey, Map<String, Object> req) {
        var t = networks.requireNetwork(networkKey);
        String mode = RequestValues.str(req, "mode").toLowerCase();
        if (mode.isEmpty()) throw new IllegalArgumentException("mode is required");
        List<String> providers = networks.providers().names(t.chainNetworkId());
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
        long fromH = RequestValues.asLong(req.get("fromHeight"));
        long toH = RequestValues.asLong(req.get("toHeight"));
        if (toH > 0 && fromH > toH) throw new IllegalArgumentException("fromHeight must not exceed toHeight");
        Instant fromT = RequestValues.parseTime(RequestValues.str(req, "fromTime"));
        Instant toT = RequestValues.parseTime(RequestValues.str(req, "toTime"));
        if (fromT != null && toT != null && fromT.isAfter(toT)) {
            throw new IllegalArgumentException("fromTime must not be after toTime");
        }
        String taskKey = RequestValues.str(req, "taskKey");
        if (taskKey.isEmpty()) taskKey = "rpc_range".equals(mode) ? "backfill_rpc" : "backfill_" + mode;
        return store.createBackfillJob(new PlatformModels.BackfillJob(
                0, t.chainNetworkId(), mode, taskKey, addrs, cats, fromH, toH, fromT, toT,
                fromH, "", "pending", 0, 0, "", null, null));
    }

    public void cancelJob(String networkKey, long id) {
        var t = networks.requireNetwork(networkKey);
        store.cancelBackfillJob(t.chainNetworkId(), id);
    }
}
