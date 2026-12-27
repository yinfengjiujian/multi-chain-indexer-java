package com.yinfeng.indexer.app.service.impl;

import com.yinfeng.indexer.app.bootstrap.IndexerBootstrap;
import com.yinfeng.indexer.app.config.StoreConfiguration;
import com.yinfeng.indexer.app.service.ChainQueryService;
import com.yinfeng.indexer.core.model.CoreModels;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 链网络、同步状态与任务总览查询实现类。
 * Default implementation of ChainQueryService.
 */
@Service
public class ChainQueryServiceImpl implements ChainQueryService {
    private final IndexerBootstrap bootstrap;
    private final StoreConfiguration.StoreBundle stores;

    public ChainQueryServiceImpl(IndexerBootstrap bootstrap, StoreConfiguration.StoreBundle stores) {
        this.bootstrap = bootstrap;
        this.stores = stores;
    }

    @Override
    public IndexerBootstrap.NetworkTarget requireNetwork(String networkKey) {
        IndexerBootstrap.NetworkTarget target = bootstrap.resolveNetwork(networkKey);
        if (target == null) {
            throw new IllegalArgumentException("unknown network");
        }
        return target;
    }

    @Override
    public Map<String, Object> listChains() {
        List<Map<String, Object>> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<IndexerBootstrap.NetworkTarget> live = bootstrap.getTargets();
        for (int i = 0; i < live.size(); i++) {
            IndexerBootstrap.NetworkTarget nt = live.get(i);
            items.add(Map.of(
                    "chainNetworkId", nt.chainNetworkId(),
                    "network", nt.network(),
                    "chainType", nt.chainType(),
                    "isDefault", i == 0,
                    "active", nt.adapter() != null
            ));
            seen.add(nt.network());
        }
        for (CoreModels.NetworkInfo n : stores.query().listNetworks()) {
            if (seen.add(n.network())) {
                items.add(Map.of(
                        "chainNetworkId", n.id(),
                        "network", n.network(),
                        "chainType", n.chainType().value(),
                        "isDefault", items.isEmpty(),
                        "active", false
                ));
            }
        }
        return Map.of("items", items, "count", items.size());
    }

    @Override
    public Map<String, Object> getStatus(String networkKey) {
        IndexerBootstrap.NetworkTarget target = requireNetwork(networkKey);
        CoreModels.CursorTip tip = stores.query().getNetworkCursor(target.chainNetworkId());
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("chainNetworkId", target.chainNetworkId());
        resp.put("network", target.network());
        resp.put("synced", tip.found());
        resp.put("lastBlock", tip.height());
        resp.put("lastHash", tip.hash());
        if (target.adapter() != null) {
            try {
                long head = target.adapter().latestHeight();
                resp.put("chainHead", head);
                if (tip.found() && head >= tip.height()) {
                    resp.put("lag", head - tip.height());
                }
            } catch (Exception ignored) {}
        }
        return resp;
    }

    @Override
    public Map<String, Object> listTasks(String networkKey) {
        IndexerBootstrap.NetworkTarget target = requireNetwork(networkKey);
        List<CoreModels.TaskOverview> items = stores.query().listTaskOverviews(target.chainNetworkId());
        return Map.of("items", items, "count", items.size());
    }
}
