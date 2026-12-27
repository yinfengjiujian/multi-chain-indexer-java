package com.yinfeng.indexer.app.controller;

import com.yinfeng.indexer.app.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 登录认证控制器（/api/v1/auth/**）。
 * Authentication REST controller.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> req) {
        try {
            return ResponseEntity.ok(authService.login(req.get("username"), req.get("password")));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "账号或密码错误"));
        }
    }

    @GetMapping("/me")
    public Map<String, String> me(HttpServletRequest req) {
        Object user = req.getAttribute("authUser");
        return Map.of("username", user == null ? "" : user.toString());
    }
}
