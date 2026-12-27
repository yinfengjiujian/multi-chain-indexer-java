package com.yinfeng.indexer.core.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

/**
 * 平台运维、历史回填、同步缺口与代币元信息领域模型。
 * Platform management, backfill, sync gap, and token metadata domain models.
 */
public final class PlatformModels {
    private PlatformModels() {}

    /** 监听地址记录（支持 id 游标增量热加载）。/ Watched address row supporting id-cursor hot reload. */
    public record WatchedAddress(
            long id,
            long chainNetworkId,
            String address,
            String label,
            boolean enabled,
            Instant createdAt,
            Instant updatedAt
    ) {}

    /** Webhook 端点配置（密钥仅保存环境变量名）。/ Webhook endpoint config storing secretEnvKey only. */
    public record WebhookEndpoint(
            long id,
            long chainNetworkId,
            String name,
            String url,
            String secretEnvKey,
            List<String> events,
            boolean enabled,
            Instant createdAt,
            Instant updatedAt
    ) {}

    /** Webhook 投递审计与重试记录。/ Webhook delivery audit and retry queue row. */
    public record WebhookDelivery(
            long id,
            long endpointId,
            long chainNetworkId,
            String endpointName,
            String endpointUrl,
            String secretEnvKey,
            String taskKey,
            String eventId,
            String payloadJson,
            String status,
            int attemptCount,
            int lastHttpStatus,
            String lastError,
            Instant nextRetryAt,
            Instant createdAt,
            Instant updatedAt
    ) {}

    /** 解码失败死信记录（DLQ）。/ Failed event dead-letter queue record. */
    public record FailedEvent(
            long id,
            long chainNetworkId,
            String taskKey,
            long blockNumber,
            String txHash,
            String eventIndex,
            String decoderName,
            String decoderVersion,
            String errorMessage,
            String rawPayloadJson,
            String status,
            int retryCount,
            Instant createdAt,
            Instant updatedAt
    ) {}

    /** 历史回填任务记录（独立于主游标 indexer_cursor）。/ Historical backfill job record. */
    public record BackfillJob(
            long id,
            long chainNetworkId,
            String mode,
            String taskKey,
            List<String> addresses,
            List<String> categories,
            long fromHeight,
            long toHeight,
            Instant fromTime,
            Instant toTime,
            long currentHeight,
            String pageKey,
            String status,
            long scannedCount,
            long insertedCount,
            String lastError,
            Instant createdAt,
            Instant updatedAt
    ) {}

    /** 同步缺口登记记录（如 EIP-4444 历史裁剪区间）。/ Sync gap record for pruned block ranges. */
    public record SyncGap(
            long id,
            long chainNetworkId,
            long fromHeight,
            long toHeight,
            String reason,
            String status,
            Long backfillJobId,
            Instant createdAt,
            Instant updatedAt
    ) {}

    /** 待补全或已解析的代币元数据。/ Token metadata record. */
    public record TokenMeta(
            long id,
            long chainNetworkId,
            String contractAddress,
            String symbol,
            String name,
            int decimals,
            String tokenType
    ) {}

    /** 历史 API 提供方统一查询参数（Alchemy / TronGrid / Helius 共用）。/ Unified history provider query. */
    public record HistoryQuery(
            long chainNetworkId,
            List<String> addresses,
            List<String> categories,
            long fromHeight,
            long toHeight,
            String pageKey,
            int maxCount
    ) {}

    /** 历史 API 返回的标准化单笔转账记录。/ Normalized transfer returned by a history API provider. */
    public record HistoryTransfer(
            long blockHeight,
            String blockHash,
            long blockTimestamp,
            String txHash,
            String eventIndex,
            String tokenAddress,
            String tokenSymbol,
            int tokenDecimals,
            String fromAddress,
            String toAddress,
            BigInteger amount,
            ChainConstants.TransferType transferType,
            String decoderName
    ) {}

    /** 历史 API 分页返回结果。/ Single page returned by a history API provider. */
    public record HistoryPage(
            List<HistoryTransfer> items,
            String nextPageKey
    ) {}
}
