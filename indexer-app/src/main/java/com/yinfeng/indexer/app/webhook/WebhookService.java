package com.yinfeng.indexer.app.webhook;

import com.yinfeng.indexer.app.api.ItemList;
import com.yinfeng.indexer.app.api.RequestValues;
import com.yinfeng.indexer.app.chain.NetworkRegistry;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class WebhookService {
    private final NetworkRegistry networks;
    private final StorePorts.WebhookStore store;

    public WebhookService(NetworkRegistry networks, StorePorts.WebhookStore store) {
        this.networks = networks;
        this.store = store;
    }

    public ItemList<PlatformModels.WebhookEndpoint> listEndpoints(String networkKey) {
        var target = networks.requireNetwork(networkKey);
        return new ItemList<>(store.listWebhookEndpoints(target.chainNetworkId()));
    }

    public PlatformModels.WebhookEndpoint createEndpoint(String networkKey, Map<String, Object> req) {
        var target = networks.requireNetwork(networkKey);
        String name = RequestValues.str(req, "name");
        String url = RequestValues.str(req, "url");
        if (name.isEmpty()) throw new IllegalArgumentException("name is required");
        if (!RequestValues.isValidHttpUrl(url)) throw new IllegalArgumentException("url must be a valid http or https URL");
        boolean enabled = req.get("enabled") == null || Boolean.parseBoolean(req.get("enabled").toString());
        List<String> events = req.get("events") instanceof List<?> l ? l.stream().map(Object::toString).toList() : List.of();
        return store.createWebhookEndpoint(new PlatformModels.WebhookEndpoint(
                0, target.chainNetworkId(), name, url, RequestValues.str(req, "secretEnvKey"), events, enabled, null, null));
    }

    public PlatformModels.WebhookEndpoint updateEndpoint(String networkKey, long id, Map<String, Object> req) {
        var target = networks.requireNetwork(networkKey);
        String url = req.containsKey("url") ? RequestValues.str(req, "url") : null;
        if (url != null && !RequestValues.isValidHttpUrl(url)) {
            throw new IllegalArgumentException("url must be a valid http or https URL");
        }
        String secret = req.containsKey("secretEnvKey") ? RequestValues.str(req, "secretEnvKey") : null;
        List<String> events = req.get("events") instanceof List<?> l ? l.stream().map(Object::toString).toList() : null;
        Boolean enabled = req.containsKey("enabled") ? Boolean.parseBoolean(req.get("enabled").toString()) : null;
        return store.updateWebhookEndpoint(target.chainNetworkId(), id, url, secret, events, enabled);
    }

    public void deleteEndpoint(String networkKey, long id) {
        var target = networks.requireNetwork(networkKey);
        store.deleteWebhookEndpoint(target.chainNetworkId(), id);
    }

    public ItemList<PlatformModels.WebhookDelivery> listDeliveries(String networkKey, String status, int limit) {
        var target = networks.requireNetwork(networkKey);
        return new ItemList<>(store.listWebhookDeliveries(target.chainNetworkId(), status, limit));
    }

    public void retryDelivery(String networkKey, long id) {
        var target = networks.requireNetwork(networkKey);
        store.retryWebhookDelivery(target.chainNetworkId(), id);
    }
}
