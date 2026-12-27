package com.yinfeng.indexer.app.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yinfeng.indexer.app.config.IndexerProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

/**
 * 无状态 HMAC-SHA256 Bearer Token 签发与验签器（与 Go internal/api/auth.go 协议 100% 兼容）。
 * Stateless HMAC-SHA256 bearer token manager fully compatible with the Go admin console.
 */
@Component
public class AuthManager {
    private final String username;
    private final String password;
    private final byte[] secret;
    private final long ttlSeconds;
    private final ObjectMapper json = new ObjectMapper();

    public AuthManager(IndexerProperties props) {
        IndexerProperties.AuthConfig cfg = props.getAuth();
        this.username = cfg.getUsername() == null ? "admin" : cfg.getUsername();
        this.password = cfg.getPassword() == null ? "admin123" : cfg.getPassword();
        this.ttlSeconds = cfg.getTtl() == null || cfg.getTtl().isZero() ? 86400L : cfg.getTtl().toSeconds();
        if (cfg.getSecret() != null && !cfg.getSecret().isBlank()) {
            this.secret = cfg.getSecret().getBytes(StandardCharsets.UTF_8);
        } else {
            byte[] rnd = new byte[32];
            new SecureRandom().nextBytes(rnd);
            this.secret = rnd;
        }
    }

    public record IssuedToken(String token, long expiresAt) {}

    public boolean authenticate(String user, String pass) {
        boolean uOk = MessageDigest.isEqual(
                (user == null ? "" : user).getBytes(StandardCharsets.UTF_8),
                username.getBytes(StandardCharsets.UTF_8));
        boolean pOk = MessageDigest.isEqual(
                (pass == null ? "" : pass).getBytes(StandardCharsets.UTF_8),
                password.getBytes(StandardCharsets.UTF_8));
        return uOk && pOk;
    }

    public IssuedToken issue(String user) {
        long exp = Instant.now().getEpochSecond() + ttlSeconds;
        try {
            byte[] payload = json.writeValueAsBytes(Map.of("sub", user, "exp", exp));
            String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
            String sig = sign(encoded);
            return new IssuedToken(encoded + "." + sig, exp);
        } catch (Exception e) {
            throw new IllegalStateException("issue token failed", e);
        }
    }

    public Optional<String> verify(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        String[] parts = token.split("\\.");
        if (parts.length != 2) return Optional.empty();
        String expected = sign(parts[0]);
        if (!MessageDigest.isEqual(parts[1].getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }
        try {
            byte[] raw = Base64.getUrlDecoder().decode(parts[0]);
            var node = json.readTree(raw);
            String sub = node.path("sub").asText("");
            long exp = node.path("exp").asLong(0L);
            if (sub.isEmpty() || Instant.now().getEpochSecond() > exp) {
                return Optional.empty();
            }
            return Optional.of(sub);
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC sign failed", e);
        }
    }
}
