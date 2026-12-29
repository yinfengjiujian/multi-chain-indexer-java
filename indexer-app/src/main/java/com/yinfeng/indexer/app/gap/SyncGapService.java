package com.yinfeng.indexer.app.gap;

import com.yinfeng.indexer.app.api.ItemList;
import com.yinfeng.indexer.app.api.RequestValues;
import com.yinfeng.indexer.app.chain.NetworkRegistry;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class SyncGapService {
    private final NetworkRegistry networks;
    private final StorePorts.GapStore store;

    public SyncGapService(NetworkRegistry networks, StorePorts.GapStore store) {
        this.networks = networks;
        this.store = store;
    }

    public ItemList<PlatformModels.SyncGap> list(String networkKey, String status, int limit) {
        var t = networks.requireNetwork(networkKey);
        return new ItemList<>(store.listSyncGaps(t.chainNetworkId(), status, limit));
    }

    public Map<String, Object> updateStatus(String networkKey, long id, Map<String, Object> req) {
        var t = networks.requireNetwork(networkKey);
        String rawStatus = RequestValues.str(req, "status").toLowerCase();
        ChainConstants.GapStatus status = switch (rawStatus) {
            case "open" -> ChainConstants.GapStatus.OPEN;
            case "backfilling" -> ChainConstants.GapStatus.BACKFILLING;
            case "resolved" -> ChainConstants.GapStatus.RESOLVED;
            case "ignored" -> ChainConstants.GapStatus.IGNORED;
            default -> throw new IllegalArgumentException("status must be open, backfilling, resolved, or ignored");
        };
        Long jobId = req.get("backfillJobId") == null ? null : RequestValues.asLong(req.get("backfillJobId"));
        store.updateSyncGapStatus(t.chainNetworkId(), id, status, jobId);
        return Map.of("id", id, "status", status.value());
    }
}
