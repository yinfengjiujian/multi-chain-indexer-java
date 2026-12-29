package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.storage.postgres.entity.BackfillJobEntity;
import com.yinfeng.indexer.storage.postgres.mapper.BackfillJobMapper;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.yinfeng.indexer.storage.postgres.PostgresTime.toInstant;
import static com.yinfeng.indexer.storage.postgres.PostgresTime.toOffsetDateTime;

public class PostgresBackfillStore implements StorePorts.BackfillStore {
    private final BackfillJobMapper backfillJobMapper;
    private final JdbcTemplate jdbc;
    private final PostgresBatchWriter batchWriter;

    public PostgresBackfillStore(
            BackfillJobMapper backfillJobMapper,
            JdbcTemplate jdbc,
            PostgresBatchWriter batchWriter) {
        this.backfillJobMapper = backfillJobMapper;
        this.jdbc = jdbc;
        this.batchWriter = batchWriter;
    }

    @Override
    public long saveBackfillBatch(long chainNetworkId, List<CoreModels.RawBlock> blocks, List<CoreModels.TaskCommit> commits) {
        return batchWriter.saveBackfillBatch(chainNetworkId, blocks, commits);
    }

    @Override
    public PlatformModels.BackfillJob createBackfillJob(PlatformModels.BackfillJob job) {
        BackfillJobEntity e = new BackfillJobEntity();
        e.setChainNetworkId(job.chainNetworkId());
        e.setMode(job.mode());
        e.setTaskKey(job.taskKey());
        e.setAddresses(job.addresses() == null ? List.of() : job.addresses());
        e.setCategories(job.categories() == null ? List.of() : job.categories());
        e.setFromHeight(job.fromHeight());
        e.setToHeight(job.toHeight());
        e.setFromTime(toOffsetDateTime(job.fromTime()));
        e.setToTime(toOffsetDateTime(job.toTime()));
        e.setCurrentHeight(job.fromHeight());
        e.setPageKey("");
        e.setStatus("pending");
        e.setScannedCount(0L);
        e.setInsertedCount(0L);
        e.setLastError("");
        e.setCreatedAt(OffsetDateTime.now());
        e.setUpdatedAt(OffsetDateTime.now());
        backfillJobMapper.insert(e);
        return toBackfillModel(e);
    }

    @Override
    public List<PlatformModels.BackfillJob> listBackfillJobs(long chainNetworkId, String mode, String status, int limit) {
        int lim = limit <= 0 || limit > 200 ? 50 : limit;
        LambdaQueryWrapper<BackfillJobEntity> qw = new LambdaQueryWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getChainNetworkId, chainNetworkId);
        if (mode != null && !mode.isBlank()) qw.eq(BackfillJobEntity::getMode, mode.trim());
        if (status != null && !status.isBlank()) qw.eq(BackfillJobEntity::getStatus, status.trim());
        qw.orderByDesc(BackfillJobEntity::getId).last("LIMIT " + lim);
        return backfillJobMapper.selectList(qw).stream().map(PostgresBackfillStore::toBackfillModel).toList();
    }

    @Override
    public Optional<PlatformModels.BackfillJob> claimNextBackfillJob(long chainNetworkId) {
        // 复杂点：并发抢占任务依赖 PostgreSQL FOR UPDATE SKIP LOCKED 防止双实例抢同一任务。
        List<PlatformModels.BackfillJob> rows = jdbc.query("""
                UPDATE backfill_job
                SET status = 'running', updated_at = NOW()
                WHERE id = (
                    SELECT id FROM backfill_job
                    WHERE chain_network_id = ? AND status = 'pending'
                    ORDER BY id ASC LIMIT 1
                    FOR UPDATE SKIP LOCKED
                )
                RETURNING id, chain_network_id, mode, task_key, addresses, categories, from_height, to_height,
                          from_time, to_time, current_height, page_key, status, scanned_count, inserted_count,
                          last_error, created_at, updated_at
                """, PostgresBackfillStore::mapBackfillRow, chainNetworkId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<PlatformModels.BackfillJob> getBackfillJob(long chainNetworkId, long id) {
        BackfillJobEntity e = backfillJobMapper.selectOne(new LambdaQueryWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getChainNetworkId, chainNetworkId)
                .eq(BackfillJobEntity::getId, id));
        return Optional.ofNullable(e).map(PostgresBackfillStore::toBackfillModel);
    }

    @Override
    public void updateBackfillProgress(long id, long currentHeight, String pageKey, long scannedDelta, long insertedDelta) {
        backfillJobMapper.update(null, new LambdaUpdateWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getId, id)
                .set(BackfillJobEntity::getCurrentHeight, currentHeight)
                .set(BackfillJobEntity::getPageKey, pageKey == null ? "" : pageKey)
                .setSql("scanned_count = scanned_count + " + scannedDelta)
                .setSql("inserted_count = inserted_count + " + insertedDelta)
                .set(BackfillJobEntity::getUpdatedAt, OffsetDateTime.now()));
    }

    @Override
    public void finishBackfillJob(long id, ChainConstants.BackfillStatus status, String lastError) {
        backfillJobMapper.update(null, new LambdaUpdateWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getId, id)
                .ne(BackfillJobEntity::getStatus, "cancelled")
                .set(BackfillJobEntity::getStatus, status.value())
                .set(BackfillJobEntity::getLastError, lastError == null ? "" : lastError)
                .set(BackfillJobEntity::getUpdatedAt, OffsetDateTime.now()));
    }

    @Override
    public void cancelBackfillJob(long chainNetworkId, long id) {
        int rows = backfillJobMapper.update(null, new LambdaUpdateWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getChainNetworkId, chainNetworkId)
                .eq(BackfillJobEntity::getId, id)
                .in(BackfillJobEntity::getStatus, "pending", "running")
                .set(BackfillJobEntity::getStatus, "cancelled")
                .set(BackfillJobEntity::getUpdatedAt, OffsetDateTime.now()));
        if (rows == 0) throw new IndexerException.NotFoundException("backfill job not cancellable or not found: " + id);
    }

    private static PlatformModels.BackfillJob toBackfillModel(BackfillJobEntity e) {
        return new PlatformModels.BackfillJob(e.getId(), e.getChainNetworkId(), e.getMode(), e.getTaskKey(),
                e.getAddresses() == null ? List.of() : e.getAddresses(),
                e.getCategories() == null ? List.of() : e.getCategories(),
                e.getFromHeight(), e.getToHeight(), toInstant(e.getFromTime()), toInstant(e.getToTime()),
                e.getCurrentHeight(), e.getPageKey() == null ? "" : e.getPageKey(), e.getStatus(),
                e.getScannedCount() == null ? 0L : e.getScannedCount(),
                e.getInsertedCount() == null ? 0L : e.getInsertedCount(),
                e.getLastError() == null ? "" : e.getLastError(),
                toInstant(e.getCreatedAt()), toInstant(e.getUpdatedAt()));
    }

    private static PlatformModels.BackfillJob mapBackfillRow(ResultSet rs, int rowNum) throws SQLException {
        return new PlatformModels.BackfillJob(
                rs.getLong("id"), rs.getLong("chain_network_id"), rs.getString("mode"),
                rs.getString("task_key"), toStringList(rs.getArray("addresses")),
                toStringList(rs.getArray("categories")), rs.getLong("from_height"),
                rs.getLong("to_height"), toInstant(rs.getTimestamp("from_time")),
                toInstant(rs.getTimestamp("to_time")), rs.getLong("current_height"),
                rs.getString("page_key"), rs.getString("status"),
                rs.getLong("scanned_count"), rs.getLong("inserted_count"),
                rs.getString("last_error"), toInstant(rs.getTimestamp("created_at")),
                toInstant(rs.getTimestamp("updated_at")));
    }

    private static List<String> toStringList(Array arr) throws SQLException {
        if (arr == null) return List.of();
        Object raw = arr.getArray();
        return raw instanceof String[] ss ? Arrays.asList(ss) : List.of();
    }
}
