package com.yinfeng.indexer.app.chain;

import com.yinfeng.indexer.app.api.ItemList;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ChainQueryService {
    private final NetworkRegistry networks;
    private final StorePorts.QueryStore store;

    public ChainQueryService(NetworkRegistry networks, StorePorts.QueryStore store) {
        this.networks = networks;
        this.store = store;
    }

    public ItemList<ChainSummary> listChains() {
        List<ChainSummary> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<NetworkRegistry.NetworkTarget> live = networks.targets();
        for (int i = 0; i < live.size(); i++) {
            NetworkRegistry.NetworkTarget nt = live.get(i);
            items.add(new ChainSummary(nt.chainNetworkId(), nt.network(), nt.chainType(), i == 0, nt.adapter() != null));
            seen.add(nt.network());
        }
        for (CoreModels.NetworkInfo n : store.listNetworks()) {
            if (seen.add(n.network())) {
                items.add(new ChainSummary(n.id(), n.network(), n.chainType().value(), items.isEmpty(), false));
            }
        }
        return new ItemList<>(items);
    }

    public Map<String, Object> getStatus(String networkKey) {
        NetworkRegistry.NetworkTarget target = networks.requireNetwork(networkKey);
        CoreModels.CursorTip tip = store.getNetworkCursor(target.chainNetworkId());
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

    public ItemList<CoreModels.TaskOverview> listTasks(String networkKey) {
        NetworkRegistry.NetworkTarget target = networks.requireNetwork(networkKey);
        List<CoreModels.TaskOverview> items = store.listTaskOverviews(target.chainNetworkId());
        return new ItemList<>(items);
    }
}
