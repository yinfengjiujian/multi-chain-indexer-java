package com.yinfeng.indexer.storage.postgres.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 规范链区块表实体（对应 chain_block）。
 * Entity mapping for the chain_block table.
 */
@TableName("chain_block")
public class ChainBlockEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chainNetworkId;
    private Long blockNumber;
    private String blockHash;
    private String parentHash;
    private Long blockTime;
    private Boolean isCanonical;
    private String finalityStatus;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getChainNetworkId() { return chainNetworkId; }
    public void setChainNetworkId(Long chainNetworkId) { this.chainNetworkId = chainNetworkId; }
    public Long getBlockNumber() { return blockNumber; }
    public void setBlockNumber(Long blockNumber) { this.blockNumber = blockNumber; }
    public String getBlockHash() { return blockHash; }
    public void setBlockHash(String blockHash) { this.blockHash = blockHash; }
    public String getParentHash() { return parentHash; }
    public void setParentHash(String parentHash) { this.parentHash = parentHash; }
    public Long getBlockTime() { return blockTime; }
    public void setBlockTime(Long blockTime) { this.blockTime = blockTime; }
    public Boolean getIsCanonical() { return isCanonical; }
    public void setIsCanonical(Boolean isCanonical) { this.isCanonical = isCanonical; }
    public String getFinalityStatus() { return finalityStatus; }
    public void setFinalityStatus(String finalityStatus) { this.finalityStatus = finalityStatus; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
