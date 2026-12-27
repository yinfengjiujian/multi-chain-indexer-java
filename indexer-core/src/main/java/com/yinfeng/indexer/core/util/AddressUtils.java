package com.yinfeng.indexer.core.util;

import com.yinfeng.indexer.core.model.ChainConstants;

import java.nio.charset.StandardCharsets;

/**
 * 跨链地址归一化、代币类型分类与建议锁键计算工具。
 * Cross-chain address normalization, token_type classification, and advisory lock key helpers.
 */
public final class AddressUtils {
    private AddressUtils() {}

    /**
     * 仅对 0x 前缀 EVM 地址转小写，严格保留 Base58（TRON / Solana）大小写。
     * Lowercases 0x-prefixed EVM addresses while preserving Base58 case sensitivity.
     */
    public static String normalizeQueryAddr(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.startsWith("0x") || s.startsWith("0X")) {
            return s.toLowerCase();
        }
        return s;
    }

    /**
     * 根据链家族与转账类别准确映射 chain_token.token_type（区分 ERC20 / TRC20 / SPL）。
     * Maps chain family and transfer category to chain_token.token_type (ERC20 / TRC20 / SPL / NATIVE).
     */
    public static String tokenTypeFromTransfer(ChainConstants.ChainType chainType, ChainConstants.TransferType transferType) {
        if (transferType == ChainConstants.TransferType.NATIVE) {
            return "NATIVE";
        }
        if (chainType == ChainConstants.ChainType.TRON) {
            return transferType == ChainConstants.TransferType.NFT ? "TRC721" : "TRC20";
        }
        if (chainType == ChainConstants.ChainType.SOLANA) {
            return "SPL";
        }
        return transferType == ChainConstants.TransferType.NFT ? "ERC721" : "ERC20";
    }

    /**
     * 计算与 Go 版一致的 FNV-1a 64 位整数建议锁键（主扫块锁与回填锁隔离）。
     * Computes a deterministic FNV-1a 64-bit PostgreSQL advisory lock key matching Go.
     */
    public static long fnv64a(String input) {
        long hash = 0xcbf29ce484222325L;
        for (byte b : input.getBytes(StandardCharsets.UTF_8)) {
            hash ^= (b & 0xffL);
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    public static long networkLockKey(String network) {
        return fnv64a("mci:" + network);
    }

    public static long backfillLockKey(String network) {
        return fnv64a("mci:backfill:" + network);
    }

    /**
     * 对可能含 API Key 的 URL 进行日志脱敏。
     * Redacts sensitive paths/query parameters in RPC URLs for safe logging.
     */
    public static String redactUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        int q = raw.indexOf('?');
        String base = q >= 0 ? raw.substring(0, q) + "?***" : raw;
        int scheme = base.indexOf("://");
        if (scheme < 0) {
            return base;
        }
        int slash = base.indexOf('/', scheme + 3);
        if (slash < 0) {
            return base;
        }
        return base.substring(0, slash) + "/***";
    }
}
