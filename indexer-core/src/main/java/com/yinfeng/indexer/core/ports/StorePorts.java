package com.yinfeng.indexer.core.ports;

import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.model.PlatformModels;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 存储层契约（PostgreSQL 与内存实现严格保持相同语义）。
 * Storage port contracts implemented identically by PostgreSQL and in-memory stores.
 */
public final class StorePorts {
    private StorePorts() {}

    /** 会话级分布式建议锁句柄（绑定专用物理连接）。/ Session-scoped advisory lock handle. */
    public interface AdvisoryLock extends AutoCloseable {
        @Override
        void close();
    }

    /** 实时采集事务写存储。/ Transactional live ingest store. */
    public interface IngestStore {
        AdvisoryLock acquireAdvisoryLock(long lockKey);
        long ensureNetwork(CoreModels.NetworkIdentity identity);
        void syncTasks(long chainNetworkId, List<CoreModels.TaskSpec> tasks);
        CoreModels.CursorTip getNetworkCursor(long chainNetworkId);
        Optional<CoreModels.RawBlock> getRawBlock(long chainNetworkId, long height);
        void saveIngestBatch(long chainNetworkId, List<CoreModels.RawBlock> blocks, List<CoreModels.TaskCommit> commits);
        void rollbackNetworkFrom(long chainNetworkId, long fromHeight);
    }

    /** 只读查询存储（供 API 层使用）。/ Read-only query store for HTTP API. */
    public interface QueryStore {
        List<CoreModels.NetworkInfo> listNetworks();
        CoreModels.CursorTip getNetworkCursor(long chainNetworkId);
        List<CoreModels.TaskOverview> listTaskOverviews(long chainNetworkId);
        List<CoreModels.StoredTransfer> listDecodedTransfers(CoreModels.DecodedTransferFilter filter);
    }

    public interface WatchedAddressStore {
        List<PlatformModels.WatchedAddress> listWatchedAddresses(long chainNetworkId);
        List<PlatformModels.WatchedAddress> listWatchedAddressUpdatesSince(long chainNetworkId, long lastId, int limit);
        PlatformModels.WatchedAddress createWatchedAddress(long chainNetworkId, String address, String label, boolean enabled);
        PlatformModels.WatchedAddress updateWatchedAddress(long chainNetworkId, long id, String label, Boolean enabled);
        void deleteWatchedAddress(long chainNetworkId, long id);
    }

    public interface WebhookStore {
        List<PlatformModels.WebhookEndpoint> listWebhookEndpoints(long chainNetworkId);
        PlatformModels.WebhookEndpoint createWebhookEndpoint(PlatformModels.WebhookEndpoint ep);
        PlatformModels.WebhookEndpoint updateWebhookEndpoint(long chainNetworkId, long id, String url, String secretEnvKey, List<String> events, Boolean enabled);
        void deleteWebhookEndpoint(long chainNetworkId, long id);

        List<PlatformModels.WebhookDelivery> listWebhookDeliveries(long chainNetworkId, String status, int limit);
        List<PlatformModels.WebhookDelivery> listDueWebhookDeliveries(int limit);
        void updateWebhookDeliveryResult(long id, String status, int attemptCount, int httpStatus, String lastError, Instant nextRetryAt);
        void retryWebhookDelivery(long chainNetworkId, long id);
    }

    public interface FailedEventStore {
        List<PlatformModels.FailedEvent> listFailedEvents(long chainNetworkId, String status, int limit);
        void updateFailedEventStatus(long chainNetworkId, long id, String status);
    }

    /** 独立历史回填任务存储（绝不修改主游标 indexer_cursor）。/ Independent historical backfill store. */
    public interface BackfillStore {
        PlatformModels.BackfillJob createBackfillJob(PlatformModels.BackfillJob job);
        List<PlatformModels.BackfillJob> listBackfillJobs(long chainNetworkId, String mode, String status, int limit);
        Optional<PlatformModels.BackfillJob> claimNextBackfillJob(long chainNetworkId);
        Optional<PlatformModels.BackfillJob> getBackfillJob(long chainNetworkId, long id);
        void updateBackfillProgress(long id, long currentHeight, String pageKey, long scannedDelta, long insertedDelta);
        void finishBackfillJob(long id, ChainConstants.BackfillStatus status, String lastError);
        void cancelBackfillJob(long chainNetworkId, long id);
        long saveBackfillBatch(long chainNetworkId, List<CoreModels.RawBlock> blocks, List<CoreModels.TaskCommit> commits);
    }

    /** 同步缺口登记存储。/ Sync gap registry store. */
    public interface GapStore {
        PlatformModels.SyncGap recordSyncGap(PlatformModels.SyncGap gap);
        List<PlatformModels.SyncGap> listSyncGaps(long chainNetworkId, String status, int limit);
        void updateSyncGapStatus(long chainNetworkId, long id, ChainConstants.GapStatus status, Long backfillJobId);
    }

    /** 代币元信息补全存储。/ Token metadata enrichment store. */
    public interface TokenMetaStore {
        void seedNativeToken(long chainNetworkId, String symbol, String name, int decimals);
        List<PlatformModels.TokenMeta> listPendingTokens(long chainNetworkId, int limit);
        void updateTokenMeta(long id, String symbol, String name, int decimals);
    }
}
