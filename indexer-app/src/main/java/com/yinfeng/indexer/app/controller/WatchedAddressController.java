package com.yinfeng.indexer.app.controller;

import com.yinfeng.indexer.app.service.WatchedAddressService;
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
 * 监听地址管理控制器（/api/v1/watched-addresses/**）。
 * Watched address CRUD controller.
 */
@RestController
@RequestMapping("/api/v1/watched-addresses")
public class WatchedAddressController {
    private final WatchedAddressService watchedAddressService;

    public WatchedAddressController(WatchedAddressService watchedAddressService) {
        this.watchedAddressService = watchedAddressService;
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(value = "network", required = false) String network) {
        return watchedAddressService.list(network);
    }

    @PostMapping
    public ResponseEntity<PlatformModels.WatchedAddress> create(
            @RequestParam(value = "network", required = false) String network,
            @RequestBody Map<String, Object> req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(watchedAddressService.create(network, req));
    }

    @PatchMapping("/{id}")
    public PlatformModels.WatchedAddress update(
            @RequestParam(value = "network", required = false) String network,
            @PathVariable long id,
            @RequestBody Map<String, Object> req) {
        return watchedAddressService.update(network, id, req);
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(
            @RequestParam(value = "network", required = false) String network,
            @PathVariable long id) {
        watchedAddressService.delete(network, id);
        return Map.of("status", "deleted");
    }
}
