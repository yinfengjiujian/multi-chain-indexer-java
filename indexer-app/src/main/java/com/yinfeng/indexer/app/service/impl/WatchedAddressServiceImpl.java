package com.yinfeng.indexer.app.service.impl;

import com.yinfeng.indexer.app.config.StoreConfiguration;
import com.yinfeng.indexer.app.service.ChainQueryService;
import com.yinfeng.indexer.app.service.WatchedAddressService;
import com.yinfeng.indexer.core.model.PlatformModels;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 监听地址管理实现类。
 * Default implementation of WatchedAddressService.
 */
@Service
public class WatchedAddressServiceImpl implements WatchedAddressService {
    private final ChainQueryService chainQueryService;
    private final StoreConfiguration.StoreBundle stores;

    public WatchedAddressServiceImpl(ChainQueryService chainQueryService, StoreConfiguration.StoreBundle stores) {
        this.chainQueryService = chainQueryService;
        this.stores = stores;
    }

    @Override
    public Map<String, Object> list(String networkKey) {
        var target = chainQueryService.requireNetwork(networkKey);
        var items = stores.admin().listWatchedAddresses(target.chainNetworkId());
        return Map.of("items", items, "count", items.size());
    }

    @Override
    public PlatformModels.WatchedAddress create(String networkKey, Map<String, Object> req) {
        var target = chainQueryService.requireNetwork(networkKey);
        String addr = ServiceHelpers.str(req, "address");
        if (addr.isEmpty()) throw new IllegalArgumentException("address is required");
        boolean enabled = req.get("enabled") == null || Boolean.parseBoolean(req.get("enabled").toString());
        return stores.admin().createWatchedAddress(target.chainNetworkId(), addr, ServiceHelpers.str(req, "label"), enabled);
    }

    @Override
    public PlatformModels.WatchedAddress update(String networkKey, long id, Map<String, Object> req) {
        var target = chainQueryService.requireNetwork(networkKey);
        String label = req.containsKey("label") ? ServiceHelpers.str(req, "label") : null;
        Boolean enabled = req.containsKey("enabled") ? Boolean.parseBoolean(req.get("enabled").toString()) : null;
        return stores.admin().updateWatchedAddress(target.chainNetworkId(), id, label, enabled);
    }

    @Override
    public void delete(String networkKey, long id) {
        var target = chainQueryService.requireNetwork(networkKey);
        stores.admin().deleteWatchedAddress(target.chainNetworkId(), id);
    }
}
