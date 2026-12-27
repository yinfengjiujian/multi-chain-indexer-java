package com.yinfeng.indexer.app.service;

import com.yinfeng.indexer.core.model.PlatformModels;

import java.util.Map;

/**
 * 监听地址管理业务接口。
 * Watched address management service.
 */
public interface WatchedAddressService {
    Map<String, Object> list(String networkKey);
    PlatformModels.WatchedAddress create(String networkKey, Map<String, Object> req);
    PlatformModels.WatchedAddress update(String networkKey, long id, Map<String, Object> req);
    void delete(String networkKey, long id);
}
