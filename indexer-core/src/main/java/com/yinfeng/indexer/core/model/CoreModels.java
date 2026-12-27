package com.yinfeng.indexer.core.model;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * 链采集与解码核心值对象集合（全部使用 Java 21 immutable record）。
 * Immutable core value objects for chain ingestion and decoding.
 */
public final class CoreModels {
    private CoreModels() {}

    /** 链网络身份（启动防混库强校验）。/ Chain network identity for anti-mixup validation. */
    public record NetworkIdentity(
            ChainConstants.ChainType chainType,
            String network,
            String nativeChainId,
            String genesisHash
    ) {}

    /** 数据库已注册链网络记录。/ Persisted chain_network row. */
    public record NetworkInfo(
            long id,
            ChainConstants.ChainType chainType,
            String network,
            String nativeChainId,
            String genesisHash,
            boolean enabled
    ) {}

    /** 规范化原始区块摘要（默认不落盘原始 JSON）。/ Normalized canonical block summary. */
    public record RawBlock(
            long chainNetworkId,
            long height,
            String hash,
            String parentHash,
            long timestamp,
            ChainConstants.FinalityStatus finality
    ) {}

    /** 单条原始链上事件（供 Scope.Match 与 Decoder.Decode 内存扇出使用）。/ Raw chain event for in-memory fan-out. */
    public record RawEvent(
            long chainNetworkId,
            ChainConstants.ChainType chainType,
            long blockHeight,
            String blockHash,
            String txHash,
            int txIndex,
            String eventIndex,
            String contractAddr,
            List<String> participants,
            String topicOrType,
            Object payload
    ) {}

    /** 统一转账领域记录（金额使用 BigInteger 保持 uint256 无损精度）。/ Normalized transfer domain record. */
    public record DecodedTransfer(
            long chainNetworkId,
            long blockHeight,
            String blockHash,
            String txHash,
            int txIndex,
            String eventIndex,
            String tokenAddress,
            String tokenSymbol,
            int tokenDecimals,
            String fromAddress,
            String toAddress,
            BigInteger amount,
            ChainConstants.TransferType transferType,
            String decoderName,
            String decoderVersion
    ) {
        public DecodedTransfer(
                long chainNetworkId, long blockHeight, String blockHash, String txHash, int txIndex,
                String eventIndex, String tokenAddress, String fromAddress, String toAddress,
                BigInteger amount, ChainConstants.TransferType transferType,
                String decoderName, String decoderVersion) {
            this(chainNetworkId, blockHeight, blockHash, txHash, txIndex, eventIndex, tokenAddress,
                    "", 0, fromAddress, toAddress, amount, transferType, decoderName, decoderVersion);
        }
    }

    /** 解码器输出的统一记录包装。/ Wrapper record emitted by decoders. */
    public record DecodedRecord(
            String kind,
            String decoderKey,
            DecodedTransfer transfer
    ) {}

    /** 单任务或合并后的区块区间查询计划。/ Single-task or merged range query plan. */
    public record QueryPlan(
            long fromHeight,
            long toHeight,
            boolean fullScan,
            List<String> contracts,
            List<String> addresses,
            List<String> topicsOrTypes
    ) {}

    /** 单个任务的原子提交包。/ Per-task commit bundle within an atomic ingest batch. */
    public record TaskCommit(
            String taskKey,
            List<DecodedRecord> records,
            long lastBlock,
            String lastHash
    ) {}

    /** 任务注册元数据（启动时同步写入 indexer_task）。/ Task declaration synced into indexer_task at startup. */
    public record TaskSpec(
            String taskKey,
            String decoderName,
            String decoderVersion,
            String scopeName,
            Map<String, Object> scopeParams,
            long startHeight,
            boolean enabled
    ) {}

    /** 游标状态视图。/ Cursor state snapshot. */
    public record CursorTip(
            long height,
            String hash,
            boolean found
    ) {}

    /** /api/v1/tasks 返回的任务总览 DTO。/ Task overview returned by /api/v1/tasks. */
    public record TaskOverview(
            String taskKey,
            String decoderName,
            String decoderVersion,
            String scopeName,
            boolean enabled,
            long startHeight,
            long lastScannedHeight,
            String lastBlockHash,
            long reorgEvents
    ) {}

    /** 查询返回的转账持久化记录（含主键 ID 与 taskKey）。/ Persisted transfer row returned by queries. */
    public record StoredTransfer(
            long id,
            String taskKey,
            DecodedTransfer transfer
    ) {}

    /** /api/v1/transfers Keyset 分页查询筛选条件。/ Keyset-paginated transfer query filter. */
    public record DecodedTransferFilter(
            long chainNetworkId,
            String taskKey,
            String address,
            String tokenAddress,
            boolean hasCursor,
            long cursorBlock,
            long cursorId,
            int limit
    ) {}
}
