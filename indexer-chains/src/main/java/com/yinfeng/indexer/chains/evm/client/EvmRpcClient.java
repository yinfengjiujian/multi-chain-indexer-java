package com.yinfeng.indexer.chains.evm.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 基于 JDK 21 HttpClient 的轻量 EVM JSON-RPC 客户端（支持 Batch、退避重试与 EIP-4444/区间超限分类）。
 * Lightweight EVM JSON-RPC client built on JDK 21 HttpClient with batch calls, retries, and error classification.
 */
public class EvmRpcClient implements ChainPorts.ChainAdapter, ChainPorts.FinalizedHeightProvider {
    private final String network;
    private final String rpcUrl;
    private final Duration timeout;
    private final int maxRetries;
    private final Duration baseDelay;
    private final Duration maxDelay;
    private final HttpClient http;
    private final ObjectMapper json;
    private final AtomicLong idSeq = new AtomicLong(1);
    private volatile String cachedChainId;
    private volatile String cachedGenesisHash;

    public EvmRpcClient(String network, String rpcUrl, Duration timeout, int maxRetries) {
        this(network, rpcUrl, timeout, maxRetries, Duration.ofMillis(300), Duration.ofSeconds(8), new ObjectMapper());
    }

    public EvmRpcClient(String network, String rpcUrl, Duration timeout, int maxRetries,
                        Duration baseDelay, Duration maxDelay, ObjectMapper json) {
        if (rpcUrl == null || rpcUrl.isBlank()) {
            throw new IndexerException.FatalConfigException("evm rpc url must not be empty");
        }
        this.network = network;
        this.rpcUrl = rpcUrl.trim();
        this.timeout = timeout == null || timeout.isZero() ? Duration.ofSeconds(15) : timeout;
        this.maxRetries = Math.max(0, maxRetries);
        this.baseDelay = baseDelay == null ? Duration.ofMillis(300) : baseDelay;
        this.maxDelay = maxDelay == null ? Duration.ofSeconds(8) : maxDelay;
        this.json = json == null ? new ObjectMapper() : json;
        this.http = HttpClient.newBuilder().connectTimeout(this.timeout).build();
    }

    @Override
    public ChainConstants.ChainType chainType() {
        return ChainConstants.ChainType.EVM;
    }

    @Override
    public String network() {
        return network;
    }

    @Override
    public CoreModels.NetworkIdentity identity() {
        if (cachedChainId == null) {
            JsonNode cidNode = call("eth_chainId", List.of());
            long cid = Long.parseUnsignedLong(strip0x(cidNode.asText("0x0")), 16);
            cachedChainId = Long.toString(cid);
            try {
                JsonNode gen = call("eth_getBlockByNumber", List.of("0x0", false));
                cachedGenesisHash = gen == null || gen.isNull() ? "" : gen.path("hash").asText("").toLowerCase(Locale.ROOT);
            } catch (Exception ignored) {
                cachedGenesisHash = "";
            }
        }
        return new CoreModels.NetworkIdentity(ChainConstants.ChainType.EVM, network, cachedChainId,
                cachedGenesisHash == null ? "" : cachedGenesisHash);
    }

    @Override
    public long latestHeight() {
        JsonNode res = call("eth_blockNumber", List.of());
        return Long.parseUnsignedLong(strip0x(res.asText("0x0")), 16);
    }

    @Override
    public long finalizedHeight() {
        JsonNode res = call("eth_getBlockByNumber", List.of("finalized", false));
        if (res == null || res.isNull()) {
            throw new IndexerException.RetryableException("finalized block unavailable");
        }
        return Long.parseUnsignedLong(strip0x(res.path("number").asText("0x0")), 16);
    }

    public JsonNode call(String method, List<?> params) {
        ObjectNode req = json.createObjectNode();
        req.put("jsonrpc", "2.0");
        req.put("id", idSeq.getAndIncrement());
        req.put("method", method);
        req.set("params", json.valueToTree(params));
        JsonNode resp = sendWithRetry(req.toString());
        checkRpcError(method, resp);
        return resp.path("result");
    }

    public JsonNode batchCall(List<Object[]> methodAndParams) {
        ArrayNode batch = json.createArrayNode();
        for (int i = 0; i < methodAndParams.size(); i++) {
            Object[] mp = methodAndParams.get(i);
            ObjectNode req = json.createObjectNode();
            req.put("jsonrpc", "2.0");
            req.put("id", i + 1);
            req.put("method", mp[0].toString());
            req.set("params", json.valueToTree(mp[1]));
            batch.add(req);
        }
        JsonNode arr = sendWithRetry(batch.toString());
        if (!arr.isArray()) {
            checkRpcError("batch", arr);
            throw new IndexerException.RetryableException("unexpected non-array JSON-RPC batch response");
        }
        return arr;
    }

    private JsonNode sendWithRetry(String body) {
        RuntimeException lastErr = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(rpcUrl))
                        .timeout(timeout)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
                int code = resp.statusCode();
                if (code == 429 || code >= 500) {
                    lastErr = new IndexerException.RetryableException("EVM RPC HTTP " + code);
                    if (attempt < maxRetries) {
                        sleepBackoff(attempt);
                        continue;
                    }
                    throw lastErr;
                }
                if (code < 200 || code >= 300) {
                    throw classifyRpcMessage("HTTP " + code, resp.body());
                }
                return json.readTree(resp.body());
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IndexerException.RetryableException("RPC interrupted", ie);
            } catch (IOException ioe) {
                lastErr = new IndexerException.RetryableException("RPC IO error: " + ioe.getMessage(), ioe);
                if (attempt < maxRetries) {
                    sleepBackoff(attempt);
                    continue;
                }
                throw lastErr;
            }
        }
        throw lastErr != null ? lastErr : new IndexerException.RetryableException("RPC failed");
    }

    public static void checkRpcError(String method, JsonNode resp) {
        JsonNode err = resp.path("error");
        if (err.isMissingNode() || err.isNull()) {
            return;
        }
        int code = err.path("code").asInt(0);
        String msg = err.path("message").asText("");
        throw classifyRpcError(method, code, msg);
    }

    public static IndexerException classifyRpcError(String method, int code, String msg) {
        String lower = msg == null ? "" : msg.toLowerCase(Locale.ROOT);
        // EIP-4444 历史裁剪错误识别
        // EIP-4444 pruned-history error detection
        if (code == 4444 || lower.contains("pruned") || lower.contains("history has been pruned")
                || lower.contains("ancient block") || lower.contains("missing trie node")) {
            return new IndexerException.HistoryPrunedException("EVM " + method + " pruned history (" + code + "): " + msg);
        }
        // 日志查询区间/条数超限识别（触发自动二分拆批）
        // Range / log count limit errors triggering bisection
        if (code == -32005 || code == -32602 && (lower.contains("range") || lower.contains("block range"))
                || lower.contains("query returned more than") || lower.contains("block range")
                || lower.contains("response size exceeded") || lower.contains("too many results")
                || lower.contains("free tier") && lower.contains("eth_getlogs")) {
            return new IndexerException.RangeTooLargeException("EVM " + method + " range too large (" + code + "): " + msg);
        }
        if (code == -32701 || code == 429 || lower.contains("rate limit") || lower.contains("timeout")
                || lower.contains("compute units")) {
            return new IndexerException.RetryableException("EVM " + method + " retryable (" + code + "): " + msg);
        }
        return new IndexerException("EVM " + method + " RPC error (" + code + "): " + msg);
    }

    private static IndexerException classifyRpcMessage(String prefix, String body) {
        return classifyRpcError(prefix, 0, body);
    }

    private void sleepBackoff(int attempt) {
        long delayMs = Math.min(maxDelay.toMillis(), baseDelay.toMillis() * (1L << Math.min(attempt, 6)));
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String strip0x(String s) {
        String c = s == null ? "" : s.trim();
        return (c.startsWith("0x") || c.startsWith("0X")) ? c.substring(2) : c;
    }

    @Override
    public void close() {
        // JDK HttpClient requires no explicit shutdown in Java 21 for standard shared lifecycle.
    }
}
