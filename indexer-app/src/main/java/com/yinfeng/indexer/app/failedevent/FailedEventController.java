package com.yinfeng.indexer.app.failedevent;

import com.yinfeng.indexer.app.api.ItemList;
import com.yinfeng.indexer.core.model.PlatformModels;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/failed-events")
public class FailedEventController {
    private final FailedEventService failedEventService;

    public FailedEventController(FailedEventService failedEventService) {
        this.failedEventService = failedEventService;
    }

    @GetMapping
    public ItemList<PlatformModels.FailedEvent> list(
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
