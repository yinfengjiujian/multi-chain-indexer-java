package com.yinfeng.indexer.app.service;

import java.util.Map;

/**
 * 解码失败死信队列（DLQ）管理业务接口。
 * Dead-letter queue (DLQ) triage service.
 */
public interface FailedEventService {
    Map<String, Object> list(String networkKey, String status, int limit);
    String updateStatus(String networkKey, long id, String status);
}
