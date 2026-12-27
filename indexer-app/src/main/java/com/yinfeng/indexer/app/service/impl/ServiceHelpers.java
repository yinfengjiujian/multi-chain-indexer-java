package com.yinfeng.indexer.app.service.impl;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

/**
 * Service 层共用的轻量参数解析与 URL 校验辅助工具。
 * Lightweight shared parameter parsing and URL validation helpers for ServiceImpl classes.
 */
final class ServiceHelpers {
    private ServiceHelpers() {}

    static String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? "" : v.toString().trim();
    }

    static long asLong(Object v) {
        if (v == null) return 0L;
        if (v instanceof Number n) return n.longValue();
        try { return Long.parseLong(v.toString().trim()); } catch (NumberFormatException e) { return 0L; }
    }

    static boolean isValidHttpUrl(String raw) {
        try {
            URI u = URI.create(raw);
            return u.getHost() != null && ("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme()));
        } catch (Exception e) {
            return false;
        }
    }

    static Instant parseTime(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { return Instant.parse(raw); } catch (Exception ignored) {}
        try { return LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC); } catch (Exception ignored) {}
        return LocalDate.parse(raw).atStartOfDay(ZoneOffset.UTC).toInstant();
    }
}
