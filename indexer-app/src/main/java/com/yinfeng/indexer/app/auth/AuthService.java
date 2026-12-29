package com.yinfeng.indexer.app.auth;

import com.yinfeng.indexer.app.security.AuthManager;

import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class AuthService {
    private final AuthManager authManager;

    public AuthService(AuthManager authManager) {
        this.authManager = authManager;
    }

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
