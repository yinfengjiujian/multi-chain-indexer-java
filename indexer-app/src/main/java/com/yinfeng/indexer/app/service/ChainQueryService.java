package com.yinfeng.indexer.app.service;

import com.yinfeng.indexer.app.bootstrap.IndexerBootstrap;

import java.util.Map;

/**
 * 链网络、同步状态与任务总览查询业务接口。
 * Chain network, sync status, and task overview query service.
 */
public interface ChainQueryService {
    IndexerBootstrap.NetworkTarget requireNetwork(String networkKey);
    Map<String, Object> listChains();
    Map<String, Object> getStatus(String networkKey);
    Map<String, Object> listTasks(String networkKey);
}
