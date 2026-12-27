package com.yinfeng.indexer.app.controller;

import com.yinfeng.indexer.app.service.FailedEventService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 死信队列（DLQ）管理控制器（/api/v1/failed-events/**）。
 * Failed events (DLQ) controller.
 */
@RestController
@RequestMapping("/api/v1/failed-events")
public class FailedEventController {
    private final FailedEventService failedEventService;

    public FailedEventController(FailedEventService failedEventService) {
        this.failedEventService = failedEventService;
    }

    @GetMapping
    public Map<String, Object> list(
            @RequestParam(value = "network", required = false) String network,
            @RequestParam(value = "status", required = false, defaultValue = "") String status,
            @RequestParam(value = "limit", required = false, defaultValue = "50") int limit) {
        return failedEventService.list(network, status, limit);
    }

    @PostMapping("/{id}/status")
    public Map<String, String> updateStatus(
            @RequestParam(value = "network", required = false) String network,
            @PathVariable long id,
            @RequestBody Map<String, String> req) {
        return Map.of("status", failedEventService.updateStatus(network, id, req.get("status")));
    }
}
