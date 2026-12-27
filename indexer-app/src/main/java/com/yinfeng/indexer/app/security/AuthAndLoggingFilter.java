package com.yinfeng.indexer.app.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * 鉴权与脱敏请求日志过滤器（保护 /api/v1/**，开放 /healthz、/metrics 与 /api/v1/auth/login）。
 * Auth and sanitized request logging filter guarding /api/v1/** routes.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuthAndLoggingFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(AuthAndLoggingFilter.class);
    private final AuthManager auth;

    public AuthAndLoggingFilter(AuthManager auth) {
        this.auth = auth;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
            throws ServletException, IOException {
        long start = System.currentTimeMillis();
        String path = req.getRequestURI();

        boolean needAuth = path.startsWith("/api/v1/") && !"/api/v1/auth/login".equals(path);
        if (needAuth) {
            String header = req.getHeader("Authorization");
            String token = (header != null && header.startsWith("Bearer ")) ? header.substring(7).trim() : "";
            Optional<String> user = auth.verify(token);
            if (user.isEmpty()) {
                resp.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                resp.setContentType("application/json; charset=utf-8");
                resp.getWriter().write("{\"error\":\"invalid or expired token\"}");
                return;
            }
            req.setAttribute("authUser", user.get());
        }

        try {
            chain.doFilter(req, resp);
        } finally {
            // 安全约束：绝不打印 query 参数与 Authorization 请求头。
            // Security rule: never log query strings or Authorization headers.
            log.info("http {} {} -> {} ({}ms)", req.getMethod(), path, resp.getStatus(), System.currentTimeMillis() - start);
        }
    }
}
