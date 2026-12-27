package com.yinfeng.indexer.core.ports;

import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.model.PlatformModels;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 链适配器、扫描器、规划器、最终性策略、Scope、Decoder 与历史回填插件接口契约。
 * Chain adapter, scanner, planner, finality, scope, decoder, and history provider contracts.
 */
public final class ChainPorts {
    private ChainPorts() {}

    /** 链节点基础适配器。/ Base chain RPC adapter contract. */
    public interface ChainAdapter {
        ChainConstants.ChainType chainType();
        String network();
        CoreModels.NetworkIdentity identity();
        long latestHeight();
        void close();
    }

    /** 支持链原生 finalized / solidified 安全头查询的可选接口。/ Optional native finalized head provider. */
    public interface FinalizedHeightProvider {
        long finalizedHeight();
    }

    /** 区块头/摘要批量扫描器。/ Batch block header/summary scanner. */
    public interface BlockScanner {
        List<CoreModels.RawBlock> fetchBlocks(long fromHeight, long toHeight);
    }

    /** 原始事件扫描器。/ Raw event scanner supporting merged query plans. */
    public interface EventScanner {
        List<CoreModels.RawEvent> fetchEvents(CoreModels.QueryPlan plan);
    }

    /** 任务过滤范围判定器（full / contract / address / composite）。/ Task scope filter interface. */
    public interface Scope {
        String name();
        boolean match(CoreModels.RawEvent event);
    }

    /** 可动态热更新的地址监听集合 Scope。/ Dynamically reloadable address scope. */
    public interface DynamicAddressScope extends Scope {
        void add(String address);
        void remove(String address);
    }

    /** 固定版本事件解码器。/ Pinned-version event decoder. */
    public interface Decoder {
        String name();
        String version();
        ChainConstants.ChainType chainType();
        List<String> supportedTypes();
        List<CoreModels.DecodedRecord> decode(CoreModels.RawEvent event);
    }

    /** 单任务查询计划生成器。/ Per-task query planner. */
    public interface QueryPlanner {
        CoreModels.QueryPlan buildPlan(Scope scope, long fromHeight, long toHeight);
    }

    /** 多任务查询计划合并器。/ Multi-task query plan merger. */
    public interface PlanMerger {
        CoreModels.QueryPlan merge(List<CoreModels.QueryPlan> plans);
    }

    /** 最终性、连续性与 Reorg 深度安全策略。/ Finality, continuity, and reorg safety guard policy. */
    public interface FinalityPolicy {
        long safeHead(ChainAdapter adapter);
        boolean verifyContinuity(CoreModels.RawBlock prev, CoreModels.RawBlock next);
        void checkReorgDepth(long localTip, long forkBlock);
    }

    /** 链上代币元信息只读解析器（EVM eth_call / TRON triggerconstantcontract）。/ On-chain token metadata resolver. */
    public interface TokenMetaResolver {
        Optional<PlatformModels.TokenMeta> resolve(String contractAddress);
    }

    /** 区块时间戳二分换算高度解析器。/ Block-timestamp to height resolver. */
    public interface TimeRangeResolver {
        long[] resolveTimeRange(Instant fromTime, Instant toTime);
    }

    /** 可插拔历史回填 API 插件（Alchemy / TronGrid / Helius）。/ Pluggable historical API provider. */
    public interface HistoryProvider {
        String name();
        ChainConstants.ChainType chainType();
        PlatformModels.HistoryPage fetchTransfers(PlatformModels.HistoryQuery query);
    }

    /** RPC 区间回填扫描器。/ RPC range backfill scanner. */
    public interface RpcHistoryScanner {
        List<CoreModels.RawBlock> fetchBlocks(long fromHeight, long toHeight);
        List<CoreModels.RawEvent> fetchEvents(CoreModels.QueryPlan plan);
    }
}
