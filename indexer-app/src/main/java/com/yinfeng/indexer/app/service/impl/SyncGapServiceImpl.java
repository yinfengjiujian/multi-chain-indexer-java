package com.yinfeng.indexer.app.service.impl;

import com.yinfeng.indexer.app.config.StoreConfiguration;
import com.yinfeng.indexer.app.service.ChainQueryService;
import com.yinfeng.indexer.app.service.SyncGapService;
import com.yinfeng.indexer.core.model.ChainConstants;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 同步缺口（sync_gap）管理实现类。
 * Default implementation of SyncGapService.
 */
@Service
public class SyncGapServiceImpl implements SyncGapService {
    private final ChainQueryService chainQueryService;
    private final StoreConfiguration.StoreBundle stores;

    public SyncGapServiceImpl(ChainQueryService chainQueryService, StoreConfiguration.StoreBundle stores) {
        this.chainQueryService = chainQueryService;
        this.stores = stores;
    }

    @Override
    public Map<String, Object> list(String networkKey, String status, int limit) {
        var t = chainQueryService.requireNetwork(networkKey);
        var items = stores.gap().listSyncGaps(t.chainNetworkId(), status, limit);
        return Map.of("items", items, "count", items.size());
    }

    @Override
    public Map<String, Object> updateStatus(String networkKey, long id, Map<String, Object> req) {
        var t = chainQueryService.requireNetwork(networkKey);
        String rawStatus = ServiceHelpers.str(req, "status").toLowerCase();
        ChainConstants.GapStatus status = switch (rawStatus) {
            case "open" -> ChainConstants.GapStatus.OPEN;
            case "backfilling" -> ChainConstants.GapStatus.BACKFILLING;
            case "resolved" -> ChainConstants.GapStatus.RESOLVED;
            case "ignored" -> ChainConstants.GapStatus.IGNORED;
            default -> throw new IllegalArgumentException("status must be open, backfilling, resolved, or ignored");
        };
        Long jobId = req.get("backfillJobId") == null ? null : ServiceHelpers.asLong(req.get("backfillJobId"));
        stores.gap().updateSyncGapStatus(t.chainNetworkId(), id, status, jobId);
        return Map.of("id", id, "status", status.value());
    }
}
