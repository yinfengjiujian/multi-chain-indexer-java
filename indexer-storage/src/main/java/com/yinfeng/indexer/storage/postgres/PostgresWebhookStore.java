package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.storage.postgres.entity.WebhookDeliveryEntity;
import com.yinfeng.indexer.storage.postgres.entity.WebhookEndpointEntity;
import com.yinfeng.indexer.storage.postgres.mapper.WebhookDeliveryMapper;
import com.yinfeng.indexer.storage.postgres.mapper.WebhookEndpointMapper;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static com.yinfeng.indexer.storage.postgres.PostgresTime.toInstant;
import static com.yinfeng.indexer.storage.postgres.PostgresTime.toOffsetDateTime;

public class PostgresWebhookStore implements StorePorts.WebhookStore {
    private final WebhookEndpointMapper webhookEndpointMapper;
    private final WebhookDeliveryMapper webhookDeliveryMapper;
    private final JdbcTemplate jdbc;

    public PostgresWebhookStore(
            WebhookEndpointMapper webhookEndpointMapper,
            WebhookDeliveryMapper webhookDeliveryMapper,
            JdbcTemplate jdbc) {
        this.webhookEndpointMapper = webhookEndpointMapper;
        this.webhookDeliveryMapper = webhookDeliveryMapper;
        this.jdbc = jdbc;
    }

    @Override
    public List<PlatformModels.WebhookEndpoint> listWebhookEndpoints(long chainNetworkId) {
        return webhookEndpointMapper.selectList(new LambdaQueryWrapper<WebhookEndpointEntity>()
                        .eq(WebhookEndpointEntity::getChainNetworkId, chainNetworkId)
                        .orderByAsc(WebhookEndpointEntity::getId))
                .stream().map(PostgresWebhookStore::toEndpointModel).toList();
    }

    @Override
    public PlatformModels.WebhookEndpoint createWebhookEndpoint(PlatformModels.WebhookEndpoint ep) {
        List<String> evs = ep.events() == null ? List.of() : ep.events();
        String name = ep.name().trim();
        WebhookEndpointEntity existing = webhookEndpointMapper.selectOne(new LambdaQueryWrapper<WebhookEndpointEntity>()
                .eq(WebhookEndpointEntity::getChainNetworkId, ep.chainNetworkId())
                .eq(WebhookEndpointEntity::getName, name));
        if (existing != null) {
            existing.setUrl(ep.url().trim());
            existing.setSecretEnvKey(ep.secretEnvKey() == null ? "" : ep.secretEnvKey().trim());
            existing.setEvents(evs);
            existing.setIsEnabled(ep.enabled());
            existing.setUpdatedAt(OffsetDateTime.now());
            webhookEndpointMapper.updateById(existing);
            return toEndpointModel(existing);
        }
        WebhookEndpointEntity entity = new WebhookEndpointEntity();
        entity.setChainNetworkId(ep.chainNetworkId());
        entity.setName(name);
        entity.setUrl(ep.url().trim());
        entity.setSecretEnvKey(ep.secretEnvKey() == null ? "" : ep.secretEnvKey().trim());
        entity.setEvents(evs);
        entity.setIsEnabled(ep.enabled());
        entity.setCreatedAt(OffsetDateTime.now());
        entity.setUpdatedAt(OffsetDateTime.now());
        webhookEndpointMapper.insert(entity);
        return toEndpointModel(entity);
    }

    @Override
    public PlatformModels.WebhookEndpoint updateWebhookEndpoint(long chainNetworkId, long id, String url,
                                                                String secretEnvKey, List<String> events, Boolean enabled) {
        WebhookEndpointEntity e = webhookEndpointMapper.selectOne(new LambdaQueryWrapper<WebhookEndpointEntity>()
                .eq(WebhookEndpointEntity::getChainNetworkId, chainNetworkId)
                .eq(WebhookEndpointEntity::getId, id));
        if (e == null) throw new IndexerException.NotFoundException("webhook endpoint not found: " + id);
        if (url != null) e.setUrl(url.trim());
        if (secretEnvKey != null) e.setSecretEnvKey(secretEnvKey.trim());
        if (events != null) e.setEvents(events);
        if (enabled != null) e.setIsEnabled(enabled);
        e.setUpdatedAt(OffsetDateTime.now());
        webhookEndpointMapper.updateById(e);
        return toEndpointModel(e);
    }

    @Override
    public void deleteWebhookEndpoint(long chainNetworkId, long id) {
        int rows = webhookEndpointMapper.delete(new LambdaQueryWrapper<WebhookEndpointEntity>()
                .eq(WebhookEndpointEntity::getChainNetworkId, chainNetworkId)
                .eq(WebhookEndpointEntity::getId, id));
        if (rows == 0) throw new IndexerException.NotFoundException("webhook endpoint not found: " + id);
    }

    @Override
    public List<PlatformModels.WebhookDelivery> listWebhookDeliveries(long chainNetworkId, String status, int limit) {
        int lim = limit <= 0 || limit > 200 ? 50 : limit;
        // 复杂点：webhook_delivery JOIN webhook_endpoint 读取端点 name/url/secret_env_key。
        if (status != null && !status.isBlank()) {
            return jdbc.query("""
                    SELECT d.id, d.endpoint_id, d.chain_network_id, e.name, e.url, e.secret_env_key,
                           d.task_key, d.event_id, d.payload::text, d.status, d.attempt_count,
                           d.last_http_status, d.last_error, d.next_retry_at, d.created_at, d.updated_at
                    FROM webhook_delivery d JOIN webhook_endpoint e ON e.id = d.endpoint_id
                    WHERE d.chain_network_id = ? AND d.status = ?
                    ORDER BY d.id DESC LIMIT ?
                    """, PostgresWebhookStore::mapDeliveryRow, chainNetworkId, status.trim(), lim);
        }
        return jdbc.query("""
                SELECT d.id, d.endpoint_id, d.chain_network_id, e.name, e.url, e.secret_env_key,
                       d.task_key, d.event_id, d.payload::text, d.status, d.attempt_count,
                       d.last_http_status, d.last_error, d.next_retry_at, d.created_at, d.updated_at
                FROM webhook_delivery d JOIN webhook_endpoint e ON e.id = d.endpoint_id
                WHERE d.chain_network_id = ?
                ORDER BY d.id DESC LIMIT ?
                """, PostgresWebhookStore::mapDeliveryRow, chainNetworkId, lim);
    }

    @Override
    public List<PlatformModels.WebhookDelivery> listDueWebhookDeliveries(int limit) {
        int lim = limit <= 0 || limit > 200 ? 50 : limit;
        // 复杂点：联表查询启用中的端点及到期投递任务。
        return jdbc.query("""
                SELECT d.id, d.endpoint_id, d.chain_network_id, e.name, e.url, e.secret_env_key,
                       d.task_key, d.event_id, d.payload::text, d.status, d.attempt_count,
                       d.last_http_status, d.last_error, d.next_retry_at, d.created_at, d.updated_at
                FROM webhook_delivery d JOIN webhook_endpoint e ON e.id = d.endpoint_id
                WHERE e.is_enabled = TRUE
                  AND d.status IN ('pending', 'retrying')
                  AND (d.next_retry_at IS NULL OR d.next_retry_at <= NOW())
                ORDER BY d.id ASC LIMIT ?
                """, PostgresWebhookStore::mapDeliveryRow, lim);
    }

    @Override
    public void updateWebhookDeliveryResult(long id, String status, int attemptCount, int httpStatus,
                                            String lastError, Instant nextRetryAt) {
        webhookDeliveryMapper.update(null, new LambdaUpdateWrapper<WebhookDeliveryEntity>()
                .eq(WebhookDeliveryEntity::getId, id)
                .set(WebhookDeliveryEntity::getStatus, status)
                .set(WebhookDeliveryEntity::getAttemptCount, attemptCount)
                .set(WebhookDeliveryEntity::getLastHttpStatus, httpStatus)
                .set(WebhookDeliveryEntity::getLastError, lastError == null ? "" : lastError)
                .set(WebhookDeliveryEntity::getNextRetryAt, toOffsetDateTime(nextRetryAt))
                .set(WebhookDeliveryEntity::getUpdatedAt, OffsetDateTime.now()));
    }

    @Override
    public void retryWebhookDelivery(long chainNetworkId, long id) {
        int rows = webhookDeliveryMapper.update(null, new LambdaUpdateWrapper<WebhookDeliveryEntity>()
                .eq(WebhookDeliveryEntity::getChainNetworkId, chainNetworkId)
                .eq(WebhookDeliveryEntity::getId, id)
                .set(WebhookDeliveryEntity::getStatus, "pending")
                .set(WebhookDeliveryEntity::getNextRetryAt, null)
                .set(WebhookDeliveryEntity::getLastError, "")
                .set(WebhookDeliveryEntity::getUpdatedAt, OffsetDateTime.now()));
        if (rows == 0) throw new IndexerException.NotFoundException("webhook delivery not found: " + id);
    }

    private static PlatformModels.WebhookEndpoint toEndpointModel(WebhookEndpointEntity e) {
        return new PlatformModels.WebhookEndpoint(e.getId(), e.getChainNetworkId(), e.getName(), e.getUrl(),
                e.getSecretEnvKey() == null ? "" : e.getSecretEnvKey(),
                e.getEvents() == null ? List.of() : e.getEvents(),
                Boolean.TRUE.equals(e.getIsEnabled()), toInstant(e.getCreatedAt()), toInstant(e.getUpdatedAt()));
    }

    private static PlatformModels.WebhookDelivery mapDeliveryRow(ResultSet rs, int rowNum) throws SQLException {
        return new PlatformModels.WebhookDelivery(
                rs.getLong("id"), rs.getLong("endpoint_id"), rs.getLong("chain_network_id"),
                rs.getString("name"), rs.getString("url"), rs.getString("secret_env_key"),
                rs.getString("task_key"), rs.getString("event_id"), rs.getString("payload"),
                rs.getString("status"), rs.getInt("attempt_count"), rs.getInt("last_http_status"),
                rs.getString("last_error"), toInstant(rs.getTimestamp("next_retry_at")),
                toInstant(rs.getTimestamp("created_at")), toInstant(rs.getTimestamp("updated_at")));
    }
}
