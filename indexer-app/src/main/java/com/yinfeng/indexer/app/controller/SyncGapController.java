package com.yinfeng.indexer.app.controller;

import com.yinfeng.indexer.app.service.SyncGapService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 同步缺口（sync_gap）管理控制器（/api/v1/sync-gaps/**）。
 * Sync gap controller.
 */
@RestController
@RequestMapping("/api/v1/sync-gaps")
public class SyncGapController {
    private final SyncGapService syncGapService;

    public SyncGapController(SyncGapService syncGapService) {
        this.syncGapService = syncGapService;
    }

    @GetMapping
    public Map<String, Object> list(
            @RequestParam(value = "network", required = false) String network,
            @RequestParam(value = "status", required = false, defaultValue = "") String status,
            @RequestParam(value = "limit", required = false, defaultValue = "50") int limit) {
        return syncGapService.list(network, status, limit);
    }

    @PostMapping("/{id}/status")
    public Map<String, Object> updateStatus(
            @RequestParam(value = "network", required = false) String network,
            @PathVariable long id,
            @RequestBody Map<String, Object> req) {
        return syncGapService.updateStatus(network, id, req);
    }
}
