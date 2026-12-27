package com.yinfeng.indexer.app.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 存活探针控制器（GET /healthz）。
 * Liveness probe controller.
 */
@RestController
public class HealthController {
    @GetMapping("/healthz")
    public Map<String, String> healthz() {
        return Map.of("status", "ok");
    }
}
