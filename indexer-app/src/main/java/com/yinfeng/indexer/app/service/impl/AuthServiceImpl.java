package com.yinfeng.indexer.app.service.impl;

import com.yinfeng.indexer.app.security.AuthManager;
import com.yinfeng.indexer.app.service.AuthService;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 登录认证业务实现类。
 * Default implementation of AuthService.
 */
@Service
public class AuthServiceImpl implements AuthService {
    private final AuthManager authManager;

    public AuthServiceImpl(AuthManager authManager) {
        this.authManager = authManager;
    }

    @Override
    public Map<String, Object> login(String username, String password) {
        String user = username == null ? "" : username.trim();
        String pass = password == null ? "" : password;
        if (!authManager.authenticate(user, pass)) {
            throw new IllegalArgumentException("UNAUTHORIZED");
        }
        AuthManager.IssuedToken issued = authManager.issue(user);
        return Map.of("token", issued.token(), "username", user, "expiresAt", issued.expiresAt());
    }
}
