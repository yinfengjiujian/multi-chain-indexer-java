package com.yinfeng.indexer.app.chain;

import com.yinfeng.indexer.app.api.ItemList;
import com.yinfeng.indexer.core.model.CoreModels;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class ChainQueryController {
    private final ChainQueryService chainQueryService;

    public ChainQueryController(ChainQueryService chainQueryService) {
        this.chainQueryService = chainQueryService;
    }

    @GetMapping("/chains")
    public ItemList<ChainSummary> chains() {
        return chainQueryService.listChains();
    }

    @GetMapping("/status")
    public Map<String, Object> status(@RequestParam(value = "network", required = false) String network) {
        return chainQueryService.getStatus(network);
    }

    @GetMapping("/tasks")
    public ItemList<CoreModels.TaskOverview> tasks(@RequestParam(value = "network", required = false) String network) {
        return chainQueryService.listTasks(network);
    }
}
