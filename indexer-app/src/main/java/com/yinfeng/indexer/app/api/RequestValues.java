package com.yinfeng.indexer.app.api;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

public final class RequestValues {
    private RequestValues() {}

    public static String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? "" : v.toString().trim();
    }

    public static long asLong(Object v) {
        if (v == null) return 0L;
        if (v instanceof Number n) return n.longValue();
        try { return Long.parseLong(v.toString().trim()); } catch (NumberFormatException e) { return 0L; }
    }

    public static boolean isValidHttpUrl(String raw) {
        try {
            URI u = URI.create(raw);
            return u.getHost() != null && ("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme()));
        } catch (Exception e) {
            return false;
        }
    }

    public static Instant parseTime(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { return Instant.parse(raw); } catch (Exception ignored) {}
        try { return LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC); } catch (Exception ignored) {}
        return LocalDate.parse(raw).atStartOfDay(ZoneOffset.UTC).toInstant();
    }
}
