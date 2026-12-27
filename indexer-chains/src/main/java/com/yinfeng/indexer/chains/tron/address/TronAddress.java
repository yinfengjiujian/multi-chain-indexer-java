package com.yinfeng.indexer.chains.tron.address;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * 纯 Java 波场 Base58Check 地址编解码工具（严格保留大小写，零外部依赖）。
 * Pure-Java TRON Base58Check address codec preserving casing without third-party dependencies.
 */
public final class TronAddress {
    public static final byte TRON_PREFIX = 0x41;
    private static final String ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    private static final int[] DECODE_MAP = new int[128];
    private static final BigInteger FIFTY_EIGHT = BigInteger.valueOf(58);

    static {
        Arrays.fill(DECODE_MAP, -1);
        for (int i = 0; i < ALPHABET.length(); i++) {
            DECODE_MAP[ALPHABET.charAt(i)] = i;
        }
    }

    private TronAddress() {}

    public static String hexToBase58(String hexAddr) {
        String clean = strip0x(hexAddr);
        if (clean.isEmpty()) throw new IllegalArgumentException("empty tron hex address");
        byte[] raw = HexFormat.of().parseHex(clean);
        byte[] payload = new byte[21];
        if (raw.length == 20) {
            payload[0] = TRON_PREFIX;
            System.arraycopy(raw, 0, payload, 1, 20);
        } else if (raw.length == 21 && raw[0] == TRON_PREFIX) {
            System.arraycopy(raw, 0, payload, 0, 21);
        } else {
            throw new IllegalArgumentException("invalid tron address byte length: " + raw.length);
        }
        return base58CheckEncode(payload);
    }

    public static String topicToBase58(String topicHex) {
        String clean = strip0x(topicHex);
        if (clean.length() < 40) throw new IllegalArgumentException("topic too short");
        return hexToBase58(clean.substring(clean.length() - 40));
    }

    public static String base58ToHex(String b58) {
        byte[] payload = base58CheckDecode(b58.trim());
        if (payload.length != 21 || payload[0] != TRON_PREFIX) {
            throw new IllegalArgumentException("invalid tron base58 address");
        }
        return HexFormat.of().formatHex(payload);
    }

    /**
     * 归一化波场地址为保留大小写的 Base58Check（T...）。
     * Normalizes hex or Base58 TRON addresses into canonical case-sensitive Base58Check (T...).
     */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("T")) {
            return s;
        }
        try {
            return hexToBase58(s);
        } catch (Exception ignored) {
            return s;
        }
    }

    public static boolean isValid(String b58) {
        try {
            base58ToHex(b58);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String base58CheckEncode(byte[] payload) {
        byte[] chk = doubleSha256(payload);
        byte[] buf = new byte[payload.length + 4];
        System.arraycopy(payload, 0, buf, 0, payload.length);
        System.arraycopy(chk, 0, buf, payload.length, 4);

        BigInteger x = new BigInteger(1, buf);
        StringBuilder sb = new StringBuilder();
        while (x.signum() > 0) {
            BigInteger[] dr = x.divideAndRemainder(FIFTY_EIGHT);
            sb.append(ALPHABET.charAt(dr[1].intValue()));
            x = dr[0];
        }
        for (byte b : buf) {
            if (b != 0) break;
            sb.append(ALPHABET.charAt(0));
        }
        return sb.reverse().toString();
    }

    private static byte[] base58CheckDecode(String s) {
        if (s.isEmpty()) throw new IllegalArgumentException("empty base58");
        BigInteger x = BigInteger.ZERO;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 128 || DECODE_MAP[c] < 0) {
                throw new IllegalArgumentException("invalid base58 char: " + c);
            }
            x = x.multiply(FIFTY_EIGHT).add(BigInteger.valueOf(DECODE_MAP[c]));
        }
        byte[] decoded = x.toByteArray();
        int strip = (decoded.length > 0 && decoded[0] == 0) ? 1 : 0;
        int leadingZeros = 0;
        while (leadingZeros < s.length() && s.charAt(leadingZeros) == ALPHABET.charAt(0)) {
            leadingZeros++;
        }
        byte[] buf = new byte[leadingZeros + (decoded.length - strip)];
        System.arraycopy(decoded, strip, buf, leadingZeros, decoded.length - strip);
        if (buf.length < 5) throw new IllegalArgumentException("base58 payload too short");
        byte[] payload = Arrays.copyOfRange(buf, 0, buf.length - 4);
        byte[] want = doubleSha256(payload);
        for (int i = 0; i < 4; i++) {
            if (buf[payload.length + i] != want[i]) {
                throw new IllegalArgumentException("base58 checksum mismatch");
            }
        }
        return payload;
    }

    private static byte[] doubleSha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(md.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String strip0x(String s) {
        if (s == null) return "";
        String c = s.trim();
        return (c.startsWith("0x") || c.startsWith("0X")) ? c.substring(2) : c;
    }
}
