package com.yinfeng.indexer.app.address;

import com.yinfeng.indexer.app.api.ItemList;
import com.yinfeng.indexer.app.api.RequestValues;
import com.yinfeng.indexer.app.chain.NetworkRegistry;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class WatchedAddressService {
    private final NetworkRegistry networks;
    private final StorePorts.WatchedAddressStore store;

    public WatchedAddressService(NetworkRegistry networks, StorePorts.WatchedAddressStore store) {
        this.networks = networks;
        this.store = store;
    }

    public ItemList<PlatformModels.WatchedAddress> list(String networkKey) {
        var target = networks.requireNetwork(networkKey);
        return new ItemList<>(store.listWatchedAddresses(target.chainNetworkId()));
    }

    public PlatformModels.WatchedAddress create(String networkKey, Map<String, Object> req) {
        var target = networks.requireNetwork(networkKey);
        String addr = RequestValues.str(req, "address");
        if (addr.isEmpty()) throw new IllegalArgumentException("address is required");
        boolean enabled = req.get("enabled") == null || Boolean.parseBoolean(req.get("enabled").toString());
        return store.createWatchedAddress(target.chainNetworkId(), addr, RequestValues.str(req, "label"), enabled);
    }

    public PlatformModels.WatchedAddress update(String networkKey, long id, Map<String, Object> req) {
        var target = networks.requireNetwork(networkKey);
        String label = req.containsKey("label") ? RequestValues.str(req, "label") : null;
        Boolean enabled = req.containsKey("enabled") ? Boolean.parseBoolean(req.get("enabled").toString()) : null;
        return store.updateWatchedAddress(target.chainNetworkId(), id, label, enabled);
    }

    public void delete(String networkKey, long id) {
        var target = networks.requireNetwork(networkKey);
        store.deleteWatchedAddress(target.chainNetworkId(), id);
    }
}
