package com.yinfeng.indexer.app.controller;

import com.yinfeng.indexer.app.service.TransferService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 转账流水查询控制器（Keyset 分页）。
 * Transfer query controller with keyset pagination.
 */
@RestController
@RequestMapping("/api/v1/transfers")
public class TransferController {
    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    @GetMapping
    public Map<String, Object> list(
            @RequestParam(value = "network", required = false) String network,
            @RequestParam(value = "task_key", required = false, defaultValue = "") String taskKey,
            @RequestParam(value = "address", required = false, defaultValue = "") String address,
            @RequestParam(value = "token", required = false, defaultValue = "") String token,
            @RequestParam(value = "cursor_block", required = false, defaultValue = "") String cursorBlock,
            @RequestParam(value = "cursor_id", required = false, defaultValue = "") String cursorId,
            @RequestParam(value = "limit", required = false, defaultValue = "50") int limit) {
        return transferService.listTransfers(network, taskKey, address, token, cursorBlock, cursorId, limit);
    }
}
