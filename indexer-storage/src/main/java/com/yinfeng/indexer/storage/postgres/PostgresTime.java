package com.yinfeng.indexer.storage.postgres;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

final class PostgresTime {
    private PostgresTime() {}

    static Instant toInstant(Timestamp ts) { return ts == null ? null : ts.toInstant(); }
    static Instant toInstant(OffsetDateTime odt) { return odt == null ? null : odt.toInstant(); }
    static OffsetDateTime toOffsetDateTime(Instant i) { return i == null ? null : OffsetDateTime.ofInstant(i, ZoneOffset.UTC); }
}
