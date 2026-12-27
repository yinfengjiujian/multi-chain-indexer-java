package com.yinfeng.indexer.app.service.impl;

import com.yinfeng.indexer.app.config.StoreConfiguration;
import com.yinfeng.indexer.app.service.ChainQueryService;
import com.yinfeng.indexer.app.service.FailedEventService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 死信队列（DLQ）管理实现类。
 * Default implementation of FailedEventService.
 */
@Service
public class FailedEventServiceImpl implements FailedEventService {
    private final ChainQueryService chainQueryService;
    private final StoreConfiguration.StoreBundle stores;

    public FailedEventServiceImpl(ChainQueryService chainQueryService, StoreConfiguration.StoreBundle stores) {
        this.chainQueryService = chainQueryService;
        this.stores = stores;
    }

    @Override
    public Map<String, Object> list(String networkKey, String status, int limit) {
        var target = chainQueryService.requireNetwork(networkKey);
        var items = stores.admin().listFailedEvents(target.chainNetworkId(), status, limit);
        return Map.of("items", items, "count", items.size());
    }

    @Override
    public String updateStatus(String networkKey, long id, String status) {
        var target = chainQueryService.requireNetwork(networkKey);
        String st = status == null ? "" : status.trim();
        if (!List.of("open", "ignored", "replayed").contains(st)) {
            throw new IllegalArgumentException("status must be open, ignored, or replayed");
        }
        stores.admin().updateFailedEventStatus(target.chainNetworkId(), id, st);
        return st;
    }
}
