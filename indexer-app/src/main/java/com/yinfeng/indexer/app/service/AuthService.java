package com.yinfeng.indexer.app.service;

import java.util.Map;

/**
 * 登录认证业务接口。
 * Authentication business service interface.
 */
public interface AuthService {
    Map<String, Object> login(String username, String password);
}
