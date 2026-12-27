package com.yinfeng.indexer.app.service;

import java.util.Map;

/**
 * 转账流水 Keyset 分页查询业务接口。
 * Keyset-paginated transfer query service.
 */
public interface TransferService {
    Map<String, Object> listTransfers(String networkKey, String taskKey, String address, String token,
                                      String cursorBlockRaw, String cursorIdRaw, int limit);
}
