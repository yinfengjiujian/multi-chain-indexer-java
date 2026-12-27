package com.yinfeng.indexer.storage.postgres.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.yinfeng.indexer.storage.postgres.typehandler.PgStringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 历史回填任务表实体（对应 backfill_job，addresses / categories 通过 TypeHandler 自动映射 PG TEXT[]）。
 * Entity mapping for backfill_job with PgStringArrayTypeHandler for array columns.
 */
@TableName(value = "backfill_job", autoResultMap = true)
public class BackfillJobEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chainNetworkId;
    private String mode;
    private String taskKey;
    @TableField(typeHandler = PgStringArrayTypeHandler.class)
    private List<String> addresses;
    @TableField(typeHandler = PgStringArrayTypeHandler.class)
    private List<String> categories;
    private Long fromHeight;
    private Long toHeight;
    private OffsetDateTime fromTime;
    private OffsetDateTime toTime;
    private Long currentHeight;
    private String pageKey;
    private String status;
    private Long scannedCount;
    private Long insertedCount;
    private String lastError;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getChainNetworkId() { return chainNetworkId; }
    public void setChainNetworkId(Long chainNetworkId) { this.chainNetworkId = chainNetworkId; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getTaskKey() { return taskKey; }
    public void setTaskKey(String taskKey) { this.taskKey = taskKey; }
    public List<String> getAddresses() { return addresses; }
    public void setAddresses(List<String> addresses) { this.addresses = addresses; }
    public List<String> getCategories() { return categories; }
    public void setCategories(List<String> categories) { this.categories = categories; }
    public Long getFromHeight() { return fromHeight; }
    public void setFromHeight(Long fromHeight) { this.fromHeight = fromHeight; }
    public Long getToHeight() { return toHeight; }
    public void setToHeight(Long toHeight) { this.toHeight = toHeight; }
    public OffsetDateTime getFromTime() { return fromTime; }
    public void setFromTime(OffsetDateTime fromTime) { this.fromTime = fromTime; }
    public OffsetDateTime getToTime() { return toTime; }
    public void setToTime(OffsetDateTime toTime) { this.toTime = toTime; }
    public Long getCurrentHeight() { return currentHeight; }
    public void setCurrentHeight(Long currentHeight) { this.currentHeight = currentHeight; }
    public String getPageKey() { return pageKey; }
    public void setPageKey(String pageKey) { this.pageKey = pageKey; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getScannedCount() { return scannedCount; }
    public void setScannedCount(Long scannedCount) { this.scannedCount = scannedCount; }
    public Long getInsertedCount() { return insertedCount; }
    public void setInsertedCount(Long insertedCount) { this.insertedCount = insertedCount; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
