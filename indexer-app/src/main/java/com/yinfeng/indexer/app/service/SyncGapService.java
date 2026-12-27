package com.yinfeng.indexer.app.service;

import java.util.Map;

/**
 * 同步缺口（sync_gap）管理业务接口。
 * Sync gap lifecycle management service.
 */
public interface SyncGapService {
    Map<String, Object> list(String networkKey, String status, int limit);
    Map<String, Object> updateStatus(String networkKey, long id, Map<String, Object> req);
}
