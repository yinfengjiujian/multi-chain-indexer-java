package com.yinfeng.indexer.storage.postgres.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 链网络注册表实体（对应 chain_network）。
 * Entity mapping for the chain_network table.
 */
@TableName("chain_network")
public class ChainNetworkEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String chainType;
    private String network;
    private String nativeChainId;
    private String genesisHash;
    private Boolean isEnabled;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getChainType() { return chainType; }
    public void setChainType(String chainType) { this.chainType = chainType; }
    public String getNetwork() { return network; }
    public void setNetwork(String network) { this.network = network; }
    public String getNativeChainId() { return nativeChainId; }
    public void setNativeChainId(String nativeChainId) { this.nativeChainId = nativeChainId; }
    public String getGenesisHash() { return genesisHash; }
    public void setGenesisHash(String genesisHash) { this.genesisHash = genesisHash; }
    public Boolean getIsEnabled() { return isEnabled; }
    public void setIsEnabled(Boolean isEnabled) { this.isEnabled = isEnabled; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
