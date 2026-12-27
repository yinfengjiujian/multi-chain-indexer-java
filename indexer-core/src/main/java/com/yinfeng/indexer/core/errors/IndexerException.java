package com.yinfeng.indexer.core.errors;

/**
 * 索引平台统一运行时异常基类（保留分类语义便于上层熔断、退避重试与故障切换）。
 * Base runtime exception for the indexer platform carrying classification semantics.
 */
public class IndexerException extends RuntimeException {
    public IndexerException(String message) {
        super(message);
    }

    public IndexerException(String message, Throwable cause) {
        super(message, cause);
    }

    /** 配置错误或启动校验失败（Fail-Fast 立即退出）。/ Fatal config validation failure (fail-fast). */
    public static class FatalConfigException extends IndexerException {
        public FatalConfigException(String message) { super(message); }
        public FatalConfigException(String message, Throwable cause) { super(message, cause); }
    }

    /** 节点返回的网络身份与期望值/数据库记录不一致（严防混库）。/ Network identity mismatch preventing cross-network corruption. */
    public static class NetworkMismatchException extends IndexerException {
        public NetworkMismatchException(String message) { super(message); }
    }

    /** 数据库建议锁已被其他实例持有（防双写）。/ PostgreSQL advisory lock already held by another writer. */
    public static class LockHeldException extends IndexerException {
        public LockHeldException(String message) { super(message); }
    }

    /** 可重试临时错误（超时 / 429 / 5xx / 网络抖动）。/ Retryable transient RPC or network error. */
    public static class RetryableException extends IndexerException {
        public RetryableException(String message) { super(message); }
        public RetryableException(String message, Throwable cause) { super(message, cause); }
    }

    /** RPC 单次日志查询区间或返回数量超限（触发自动二分拆批）。/ Log range/response limit exceeded; triggers bisection. */
    public static class RangeTooLargeException extends IndexerException {
        public RangeTooLargeException(String message) { super(message); }
    }

    /** 节点历史数据已被裁剪（如 EIP-4444，触发切换归档节点或记录 sync_gap）。/ Historical data pruned by RPC node (e.g., EIP-4444). */
    public static class HistoryPrunedException extends IndexerException {
        public HistoryPrunedException(String message) { super(message); }
    }

    /** 分叉深度超过 max_reorg_depth 安全阀（拒绝自动删库）。/ Reorg depth exceeded max_reorg_depth safety guard. */
    public static class ReorgTooDeepException extends IndexerException {
        public ReorgTooDeepException(String message) { super(message); }
    }

    /** 资源不存在。/ Requested resource not found. */
    public static class NotFoundException extends IndexerException {
        public NotFoundException(String message) { super(message); }
    }

    /** 当前波场节点不支持 TronGrid REST 事件接口（触发自动回退整块回执扫描）。/ Node lacks TronGrid REST events endpoint. */
    public static class EventsApiNotSupportedException extends IndexerException {
        public EventsApiNotSupportedException(String message) { super(message); }
    }
}
