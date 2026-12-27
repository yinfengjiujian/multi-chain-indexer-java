package com.yinfeng.indexer.app.controller;

import com.yinfeng.indexer.app.service.WebhookService;
import com.yinfeng.indexer.core.model.PlatformModels;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Webhook 端点与投递审计控制器。
 * Webhook endpoint and delivery audit controller.
 */
@RestController
@RequestMapping("/api/v1")
public class WebhookController {
    private final WebhookService webhookService;

    public WebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @GetMapping("/webhooks")
    public Map<String, Object> listEndpoints(@RequestParam(value = "network", required = false) String network) {
        return webhookService.listEndpoints(network);
    }

    @PostMapping("/webhooks")
    public ResponseEntity<PlatformModels.WebhookEndpoint> createEndpoint(
            @RequestParam(value = "network", required = false) String network,
            @RequestBody Map<String, Object> req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(webhookService.createEndpoint(network, req));
    }

    @PatchMapping("/webhooks/{id}")
    public PlatformModels.WebhookEndpoint updateEndpoint(
            @RequestParam(value = "network", required = false) String network,
            @PathVariable long id,
            @RequestBody Map<String, Object> req) {
        return webhookService.updateEndpoint(network, id, req);
    }

    @DeleteMapping("/webhooks/{id}")
    public Map<String, String> deleteEndpoint(
            @RequestParam(value = "network", required = false) String network,
            @PathVariable long id) {
        webhookService.deleteEndpoint(network, id);
        return Map.of("status", "deleted");
    }

    @GetMapping("/webhook-deliveries")
    public Map<String, Object> listDeliveries(
            @RequestParam(value = "network", required = false) String network,
            @RequestParam(value = "status", required = false, defaultValue = "") String status,
            @RequestParam(value = "limit", required = false, defaultValue = "50") int limit) {
        return webhookService.listDeliveries(network, status, limit);
    }

    @PostMapping("/webhook-deliveries/{id}/retry")
    public Map<String, String> retryDelivery(
            @RequestParam(value = "network", required = false) String network,
            @PathVariable long id) {
        webhookService.retryDelivery(network, id);
        return Map.of("status", "pending");
    }
}
