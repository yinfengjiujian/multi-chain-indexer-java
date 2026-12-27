package com.yinfeng.indexer.storage.postgres.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 索引游标表实体（对应 indexer_cursor）。
 * Entity mapping for the indexer_cursor table.
 */
@TableName("indexer_cursor")
public class IndexerCursorEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chainNetworkId;
    private String taskKey;
    private Long lastScannedHeight;
    private Long lastFinalizedHeight;
    private String lastBlockHash;
    private Long reorgEvents;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getChainNetworkId() { return chainNetworkId; }
    public void setChainNetworkId(Long chainNetworkId) { this.chainNetworkId = chainNetworkId; }
    public String getTaskKey() { return taskKey; }
    public void setTaskKey(String taskKey) { this.taskKey = taskKey; }
    public Long getLastScannedHeight() { return lastScannedHeight; }
    public void setLastScannedHeight(Long lastScannedHeight) { this.lastScannedHeight = lastScannedHeight; }
    public Long getLastFinalizedHeight() { return lastFinalizedHeight; }
    public void setLastFinalizedHeight(Long lastFinalizedHeight) { this.lastFinalizedHeight = lastFinalizedHeight; }
    public String getLastBlockHash() { return lastBlockHash; }
    public void setLastBlockHash(String lastBlockHash) { this.lastBlockHash = lastBlockHash; }
    public Long getReorgEvents() { return reorgEvents; }
    public void setReorgEvents(Long reorgEvents) { this.reorgEvents = reorgEvents; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
