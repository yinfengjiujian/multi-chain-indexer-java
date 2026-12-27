package com.yinfeng.indexer.app.service.impl;

import com.yinfeng.indexer.app.config.StoreConfiguration;
import com.yinfeng.indexer.app.service.ChainQueryService;
import com.yinfeng.indexer.app.service.WebhookService;
import com.yinfeng.indexer.core.model.PlatformModels;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Webhook 端点与投递审计实现类。
 * Default implementation of WebhookService.
 */
@Service
public class WebhookServiceImpl implements WebhookService {
    private final ChainQueryService chainQueryService;
    private final StoreConfiguration.StoreBundle stores;

    public WebhookServiceImpl(ChainQueryService chainQueryService, StoreConfiguration.StoreBundle stores) {
        this.chainQueryService = chainQueryService;
        this.stores = stores;
    }

    @Override
    public Map<String, Object> listEndpoints(String networkKey) {
        var target = chainQueryService.requireNetwork(networkKey);
        var items = stores.admin().listWebhookEndpoints(target.chainNetworkId());
        return Map.of("items", items, "count", items.size());
    }

    @Override
    public PlatformModels.WebhookEndpoint createEndpoint(String networkKey, Map<String, Object> req) {
        var target = chainQueryService.requireNetwork(networkKey);
        String name = ServiceHelpers.str(req, "name");
        String url = ServiceHelpers.str(req, "url");
        if (name.isEmpty()) throw new IllegalArgumentException("name is required");
        if (!ServiceHelpers.isValidHttpUrl(url)) throw new IllegalArgumentException("url must be a valid http or https URL");
        boolean enabled = req.get("enabled") == null || Boolean.parseBoolean(req.get("enabled").toString());
        List<String> events = req.get("events") instanceof List<?> l ? l.stream().map(Object::toString).toList() : List.of();
        return stores.admin().createWebhookEndpoint(new PlatformModels.WebhookEndpoint(
                0, target.chainNetworkId(), name, url, ServiceHelpers.str(req, "secretEnvKey"), events, enabled, null, null));
    }

    @Override
    public PlatformModels.WebhookEndpoint updateEndpoint(String networkKey, long id, Map<String, Object> req) {
        var target = chainQueryService.requireNetwork(networkKey);
        String url = req.containsKey("url") ? ServiceHelpers.str(req, "url") : null;
        if (url != null && !ServiceHelpers.isValidHttpUrl(url)) {
            throw new IllegalArgumentException("url must be a valid http or https URL");
        }
        String secret = req.containsKey("secretEnvKey") ? ServiceHelpers.str(req, "secretEnvKey") : null;
        List<String> events = req.get("events") instanceof List<?> l ? l.stream().map(Object::toString).toList() : null;
        Boolean enabled = req.containsKey("enabled") ? Boolean.parseBoolean(req.get("enabled").toString()) : null;
        return stores.admin().updateWebhookEndpoint(target.chainNetworkId(), id, url, secret, events, enabled);
    }

    @Override
    public void deleteEndpoint(String networkKey, long id) {
        var target = chainQueryService.requireNetwork(networkKey);
        stores.admin().deleteWebhookEndpoint(target.chainNetworkId(), id);
    }

    @Override
    public Map<String, Object> listDeliveries(String networkKey, String status, int limit) {
        var target = chainQueryService.requireNetwork(networkKey);
        var items = stores.admin().listWebhookDeliveries(target.chainNetworkId(), status, limit);
        return Map.of("items", items, "count", items.size());
    }

    @Override
    public void retryDelivery(String networkKey, long id) {
        var target = chainQueryService.requireNetwork(networkKey);
        stores.admin().retryWebhookDelivery(target.chainNetworkId(), id);
    }
}
