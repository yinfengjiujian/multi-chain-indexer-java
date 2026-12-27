package com.yinfeng.indexer.core.model;

/**
 * 跨链核心枚举与常量定义（与 Go 版 internal/core/model/types.go 一一对应）。
 * Cross-chain core enums and constants matching Go internal/core/model/types.go.
 */
public final class ChainConstants {
    private ChainConstants() {}

    /** 原生币在 chain_token.contract_address 中的固定哨兵值。/ Sentinel contract_address for native coins. */
    public static final String NATIVE_TOKEN_ADDRESS = "NATIVE";

    /** 全部节点裁剪历史时的默认策略：停机告警。/ Default gap policy when all RPCs prune history: halt. */
    public static final String GAP_POLICY_HALT = "halt";

    /** 全部节点裁剪历史时的可选策略：保留区块头并登记 sync_gap 后跳过。/ Optional gap policy: record sync_gap and advance. */
    public static final String GAP_POLICY_SKIP_AND_RECORD = "skip_and_record";

    /**
     * 链家族类型枚举。
     * Blockchain family identifier.
     */
    public enum ChainType {
        EVM("evm"),
        TRON("tron"),
        SOLANA("solana");

        private final String value;

        ChainType(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static ChainType fromValue(String raw) {
            if (raw == null) {
                throw new IllegalArgumentException("chain_type is null");
            }
            return switch (raw.trim().toLowerCase()) {
                case "evm" -> EVM;
                case "tron" -> TRON;
                case "solana" -> SOLANA;
                default -> throw new IllegalArgumentException("unsupported chain_type: " + raw);
            };
        }
    }

    /**
     * 区块最终性状态。
     * Block finality status.
     */
    public enum FinalityStatus {
        PENDING("pending"),
        CONFIRMED("confirmed"),
        FINALIZED("finalized"),
        ORPHANED("orphaned");

        private final String value;

        FinalityStatus(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    /**
     * 跨链统一转账资产类别。
     * Normalized transfer asset category.
     */
    public enum TransferType {
        NATIVE("NATIVE"),
        TOKEN("TOKEN"),
        NFT("NFT");

        private final String value;

        TransferType(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    /**
     * 历史回填模式。
     * Historical backfill mode.
     */
    public enum BackfillMode {
        RPC_RANGE("rpc_range"),
        ALCHEMY("alchemy"),
        TRONGRID("trongrid"),
        HELIUS("helius");

        private final String value;

        BackfillMode(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    /**
     * 回填任务生命周期状态。
     * Backfill job lifecycle status.
     */
    public enum BackfillStatus {
        PENDING("pending"),
        RUNNING("running"),
        COMPLETED("completed"),
        FAILED("failed"),
        CANCELLED("cancelled");

        private final String value;

        BackfillStatus(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    /**
     * 同步缺口生命周期状态。
     * Sync gap lifecycle status.
     */
    public enum GapStatus {
        OPEN("open"),
        BACKFILLING("backfilling"),
        RESOLVED("resolved"),
        IGNORED("ignored");

        private final String value;

        GapStatus(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
