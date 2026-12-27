package com.yinfeng.indexer.chains.evm.tokenmeta;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * 轻量级 ABI 只读返回值解码工具（EVM 与 TRON 代币元信息补全共用，零第三方依赖）。
 * Lightweight ABI decoder for symbol()/name()/decimals() shared by EVM and TRON resolvers.
 */
public final class AbiCodec {
    private AbiCodec() {}

    public static final String SELECTOR_SYMBOL = "95d89b41";
    public static final String SELECTOR_NAME = "06fdde03";
    public static final String SELECTOR_DECIMALS = "313ce567";

    public static byte[] hexToBytes(String hex) {
        if (hex == null) return new byte[0];
        String clean = hex.trim();
        if (clean.startsWith("0x") || clean.startsWith("0X")) clean = clean.substring(2);
        if (clean.isEmpty()) return new byte[0];
        if ((clean.length() & 1) == 1) clean = "0" + clean;
        return HexFormat.of().parseHex(clean);
    }

    /**
     * 解码标准 ABI 动态 string 或旧式 bytes32 字符串（如 MKR）。
     * Decodes ABI dynamic string or legacy fixed bytes32 string (e.g., MKR).
     */
    public static String decodeAbiString(String hex) {
        byte[] data = hexToBytes(hex);
        if (data.length == 0) return "";
        if (data.length == 32) {
            int end = data.length;
            while (end > 0 && data[end - 1] == 0) end--;
            return new String(Arrays.copyOf(data, end), StandardCharsets.UTF_8).trim();
        }
        if (data.length >= 64) {
            int offset = new BigInteger(1, Arrays.copyOfRange(data, 0, 32)).intValueExact();
            if (offset >= 0 && offset + 32 <= data.length) {
                int len = new BigInteger(1, Arrays.copyOfRange(data, offset, offset + 32)).intValueExact();
                if (len >= 0 && offset + 32 + len <= data.length) {
                    return new String(Arrays.copyOfRange(data, offset + 32, offset + 32 + len), StandardCharsets.UTF_8).trim();
                }
            }
        }
        return "";
    }

    /**
     * 解码 ERC-20 / TRC-20 decimals() 返回的 uint8。
     * Decodes uint8 decimals() return payload.
     */
    public static int decodeAbiUint8(String hex) {
        byte[] data = hexToBytes(hex);
        if (data.length < 32) return 0;
        BigInteger v = new BigInteger(1, Arrays.copyOfRange(data, 0, 32));
        int d = v.intValue();
        return (d >= 0 && d <= 255) ? d : 0;
    }

    public static long parseHexLong(String hex) {
        if (hex == null || hex.isBlank()) return 0L;
        String clean = hex.trim();
        if (clean.startsWith("0x") || clean.startsWith("0X")) clean = clean.substring(2);
        return clean.isEmpty() ? 0L : Long.parseUnsignedLong(clean, 16);
    }

    public static BigInteger parseHexBigInt(String hex) {
        if (hex == null || hex.isBlank()) return BigInteger.ZERO;
        String clean = hex.trim();
        if (clean.startsWith("0x") || clean.startsWith("0X")) clean = clean.substring(2);
        return clean.isEmpty() ? BigInteger.ZERO : new BigInteger(clean, 16);
    }

    public static String toHexQuantity(long value) {
        return "0x" + Long.toHexString(value);
    }
}
