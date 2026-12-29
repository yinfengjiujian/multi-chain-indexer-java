package com.yinfeng.indexer.app.failedevent;

import com.yinfeng.indexer.app.api.ItemList;
import com.yinfeng.indexer.app.chain.NetworkRegistry;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class FailedEventService {
    private final NetworkRegistry networks;
    private final StorePorts.FailedEventStore store;

    public FailedEventService(NetworkRegistry networks, StorePorts.FailedEventStore store) {
        this.networks = networks;
        this.store = store;
    }

    public ItemList<PlatformModels.FailedEvent> list(String networkKey, String status, int limit) {
        var target = networks.requireNetwork(networkKey);
        return new ItemList<>(store.listFailedEvents(target.chainNetworkId(), status, limit));
    }

    public String updateStatus(String networkKey, long id, String status) {
        var target = networks.requireNetwork(networkKey);
        String st = status == null ? "" : status.trim();
        if (!List.of("open", "ignored", "replayed").contains(st)) {
            throw new IllegalArgumentException("status must be open, ignored, or replayed");
        }
        store.updateFailedEventStatus(target.chainNetworkId(), id, st);
        return st;
    }
}
