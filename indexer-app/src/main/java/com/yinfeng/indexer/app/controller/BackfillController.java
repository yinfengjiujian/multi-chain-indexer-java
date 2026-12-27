package com.yinfeng.indexer.app.controller;

import com.yinfeng.indexer.app.service.BackfillService;
import com.yinfeng.indexer.core.model.PlatformModels;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 历史回填任务管理控制器（/api/v1/backfill-config, /api/v1/backfill-jobs/**）。
 * Historical backfill controller.
 */
@RestController
@RequestMapping("/api/v1")
public class BackfillController {
    private final BackfillService backfillService;

    public BackfillController(BackfillService backfillService) {
        this.backfillService = backfillService;
    }

    @GetMapping("/backfill-config")
    public Map<String, Object> config(@RequestParam(value = "network", required = false) String network) {
        return backfillService.getConfig(network);
    }

    @GetMapping("/backfill-jobs")
    public Map<String, Object> listJobs(
            @RequestParam(value = "network", required = false) String network,
            @RequestParam(value = "mode", required = false, defaultValue = "") String mode,
            @RequestParam(value = "status", required = false, defaultValue = "") String status,
            @RequestParam(value = "limit", required = false, defaultValue = "50") int limit) {
        return backfillService.listJobs(network, mode, status, limit);
    }

    @PostMapping("/backfill-jobs")
    public ResponseEntity<PlatformModels.BackfillJob> createJob(
            @RequestParam(value = "network", required = false) String network,
            @RequestBody Map<String, Object> req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(backfillService.createJob(network, req));
    }

    @PostMapping("/backfill-jobs/{id}/cancel")
    public Map<String, String> cancelJob(
            @RequestParam(value = "network", required = false) String network,
            @PathVariable long id) {
        backfillService.cancelJob(network, id);
        return Map.of("status", "cancelled");
    }
}
