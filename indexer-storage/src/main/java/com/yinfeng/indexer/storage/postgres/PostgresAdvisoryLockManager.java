package com.yinfeng.indexer.storage.postgres;

import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.ports.StorePorts;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 基于独立物理连接的 PostgreSQL 会话级建议锁管理器（避免归还连接池后锁失效）。
 * Dedicated-connection PostgreSQL session advisory lock manager preventing dual writers.
 */
public class PostgresAdvisoryLockManager {
    private final String jdbcUrl;
    private final String username;
    private final String password;

    public PostgresAdvisoryLockManager(String jdbcUrl, String username, String password) {
        this.jdbcUrl = jdbcUrl;
        this.username = username;
        this.password = password;
    }

    /**
     * 抢占会话级建议锁；若已被其他实例持有则立即抛出 LockHeldException。
     * Acquires a session advisory lock on a dedicated JDBC connection, throwing LockHeldException if held.
     */
    public StorePorts.AdvisoryLock acquire(long lockKey) {
        Connection conn = null;
        try {
            conn = DriverManager.getConnection(jdbcUrl, username, password);
            conn.setAutoCommit(true);
            try (PreparedStatement ps = conn.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
                ps.setLong(1, lockKey);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next() || !rs.getBoolean(1)) {
                        closeQuietly(conn);
                        throw new IndexerException.LockHeldException("advisory lock already held: " + lockKey);
                    }
                }
            }
            final Connection lockedConn = conn;
            return new StorePorts.AdvisoryLock() {
                private volatile boolean closed = false;

                @Override
                public synchronized void close() {
                    if (closed) {
                        return;
                    }
                    closed = true;
                    try (PreparedStatement ps = lockedConn.prepareStatement("SELECT pg_advisory_unlock(?)")) {
                        ps.setLong(1, lockKey);
                        ps.execute();
                    } catch (SQLException ignored) {
                    } finally {
                        closeQuietly(lockedConn);
                    }
                }
            };
        } catch (IndexerException.LockHeldException e) {
            throw e;
        } catch (SQLException e) {
            closeQuietly(conn);
            throw new IndexerException("acquire advisory lock failed: " + e.getMessage(), e);
        }
    }

    private static void closeQuietly(Connection conn) {
        if (conn != null) {
            try {
                conn.close();
            } catch (SQLException ignored) {
            }
        }
    }
}
