package com.yinfeng.indexer.storage.postgres.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 监听地址表实体（对应 watched_address）。
 * Entity mapping for the watched_address table.
 */
@TableName("watched_address")
public class WatchedAddressEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chainNetworkId;
    private String address;
    private String label;
    private Boolean isEnabled;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getChainNetworkId() { return chainNetworkId; }
    public void setChainNetworkId(Long chainNetworkId) { this.chainNetworkId = chainNetworkId; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public Boolean getIsEnabled() { return isEnabled; }
    public void setIsEnabled(Boolean isEnabled) { this.isEnabled = isEnabled; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
