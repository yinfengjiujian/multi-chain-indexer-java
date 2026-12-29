package com.yinfeng.indexer.app.chain;

import com.yinfeng.indexer.core.ports.ChainPorts;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.engine.registry.Registries;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class NetworkRegistry {
    public record NetworkTarget(String network, long chainNetworkId, String chainType,
                                ChainPorts.ChainAdapter adapter) {}

    private final Registries.HistoryProviderRegistry providers = new Registries.HistoryProviderRegistry();
    private final StorePorts.QueryStore query;
    private final List<NetworkTarget> active = new CopyOnWriteArrayList<>();

    public NetworkRegistry(StorePorts.QueryStore query) {
        this.query = query;
    }

    public void register(NetworkTarget target) {
        active.add(target);
    }

    public Registries.HistoryProviderRegistry providers() {
        return providers;
    }

    public List<NetworkTarget> targets() {
        return List.copyOf(active);
    }

    public NetworkTarget requireNetwork(String key) {
        if (key == null || key.isBlank()) {
            if (!active.isEmpty()) return active.getFirst();
        } else {
            String network = key.trim();
            for (var target : active.reversed()) {
                if (target.network().equals(network)) return target;
            }
            for (var stored : query.listNetworks()) {
                if (stored.network().equals(network)) {
                    return new NetworkTarget(network, stored.id(), stored.chainType().value(), null);
                }
            }
        }
        throw new IllegalArgumentException("unknown network");
    }
}
