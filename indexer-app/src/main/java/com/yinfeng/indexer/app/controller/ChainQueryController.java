package com.yinfeng.indexer.app.controller;

import com.yinfeng.indexer.app.service.ChainQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 链网络列表、同步状态与任务总览控制器。
 * Chain list, sync status, and task overview controller.
 */
@RestController
@RequestMapping("/api/v1")
public class ChainQueryController {
    private final ChainQueryService chainQueryService;

    public ChainQueryController(ChainQueryService chainQueryService) {
        this.chainQueryService = chainQueryService;
    }

    @GetMapping("/chains")
    public Map<String, Object> chains() {
        return chainQueryService.listChains();
    }

    @GetMapping("/status")
    public Map<String, Object> status(@RequestParam(value = "network", required = false) String network) {
        return chainQueryService.getStatus(network);
    }

    @GetMapping("/tasks")
    public Map<String, Object> tasks(@RequestParam(value = "network", required = false) String network) {
        return chainQueryService.listTasks(network);
    }
}
