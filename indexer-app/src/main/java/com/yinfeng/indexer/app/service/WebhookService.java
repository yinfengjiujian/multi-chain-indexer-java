package com.yinfeng.indexer.app.service;

import com.yinfeng.indexer.core.model.PlatformModels;

import java.util.Map;

/**
 * Webhook 端点与投递审计业务接口。
 * Webhook endpoint and delivery audit service.
 */
public interface WebhookService {
    Map<String, Object> listEndpoints(String networkKey);
    PlatformModels.WebhookEndpoint createEndpoint(String networkKey, Map<String, Object> req);
    PlatformModels.WebhookEndpoint updateEndpoint(String networkKey, long id, Map<String, Object> req);
    void deleteEndpoint(String networkKey, long id);
    Map<String, Object> listDeliveries(String networkKey, String status, int limit);
    void retryDelivery(String networkKey, long id);
}
