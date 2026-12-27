package com.yinfeng.indexer.storage.postgres.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 同步缺口登记表实体（对应 sync_gap）。
 * Entity mapping for the sync_gap table.
 */
@TableName("sync_gap")
public class SyncGapEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chainNetworkId;
    private Long fromHeight;
    private Long toHeight;
    private String reason;
    private String status;
    private Long backfillJobId;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getChainNetworkId() { return chainNetworkId; }
    public void setChainNetworkId(Long chainNetworkId) { this.chainNetworkId = chainNetworkId; }
    public Long getFromHeight() { return fromHeight; }
    public void setFromHeight(Long fromHeight) { this.fromHeight = fromHeight; }
    public Long getToHeight() { return toHeight; }
    public void setToHeight(Long toHeight) { this.toHeight = toHeight; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getBackfillJobId() { return backfillJobId; }
    public void setBackfillJobId(Long backfillJobId) { this.backfillJobId = backfillJobId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
