package com.yinfeng.indexer.storage.postgres.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.yinfeng.indexer.storage.postgres.typehandler.PgStringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Webhook 回调端点表实体（对应 webhook_endpoint，events 通过 TypeHandler 自动映射 PG TEXT[]）。
 * Entity mapping for webhook_endpoint with PgStringArrayTypeHandler for events.
 */
@TableName(value = "webhook_endpoint", autoResultMap = true)
public class WebhookEndpointEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chainNetworkId;
    private String name;
    private String url;
    private String secretEnvKey;
    @TableField(typeHandler = PgStringArrayTypeHandler.class)
    private List<String> events;
    private Boolean isEnabled;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getChainNetworkId() { return chainNetworkId; }
    public void setChainNetworkId(Long chainNetworkId) { this.chainNetworkId = chainNetworkId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getSecretEnvKey() { return secretEnvKey; }
    public void setSecretEnvKey(String secretEnvKey) { this.secretEnvKey = secretEnvKey; }
    public List<String> getEvents() { return events; }
    public void setEvents(List<String> events) { this.events = events; }
    public Boolean getIsEnabled() { return isEnabled; }
    public void setIsEnabled(Boolean isEnabled) { this.isEnabled = isEnabled; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
