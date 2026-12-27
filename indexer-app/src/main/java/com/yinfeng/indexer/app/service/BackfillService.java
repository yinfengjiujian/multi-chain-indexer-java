package com.yinfeng.indexer.app.service;

import com.yinfeng.indexer.core.model.PlatformModels;

import java.util.Map;

/**
 * 历史回填任务管理业务接口（RPC 区间 / Alchemy / TronGrid 双模式）。
 * Historical backfill job management service.
 */
public interface BackfillService {
    Map<String, Object> getConfig(String networkKey);
    Map<String, Object> listJobs(String networkKey, String mode, String status, int limit);
    PlatformModels.BackfillJob createJob(String networkKey, Map<String, Object> req);
    void cancelJob(String networkKey, long id);
}
