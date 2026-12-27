package com.yinfeng.indexer.chains.tron.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 波场 TRON HTTP JSON-API 客户端（含 MinInterval 节流、suspended for N s 退避、创世防混库校验与合约事件接口）。
 * TRON HTTP client with MinInterval pacing, "suspended for N s" cooldown backoff, genesis check, and TronGrid events API.
 */
public class TronClient implements ChainPorts.ChainAdapter, ChainPorts.FinalizedHeightProvider {
    private static final Pattern SUSPENDED_RE = Pattern.compile("suspended for (\\d+)\\s*s");

    /** 合约事件结构（对应 TronGrid /v1/contracts/{addr}/events）。/ TronGrid contract event model. */
    public record ContractEvent(
            String transactionId,
            String contractAddress,
            String eventName,
            int eventIndex,
            long blockNumber,
            long blockTimestamp,
            Map<String, Object> result
    ) {}

    private final String network;
    private final String baseUrl;
    private final String apiKey;
    private final Duration timeout;
    private final int maxRetries;
    private final Duration baseDelay;
    private final Duration maxDelay;
    private final Duration minInterval;
    private final HttpClient http;
    private final ObjectMapper json;
    private final Object rateLock = new Object();
    private long lastReqNanos = 0L;

    public TronClient(String network, String baseUrl, String apiKey, Duration timeout, int maxRetries) {
        this(network, baseUrl, apiKey, timeout, maxRetries,
                Duration.ofMillis(500), Duration.ofSeconds(10), Duration.ofMillis(250), new ObjectMapper());
    }

    public TronClient(String network, String baseUrl, String apiKey, Duration timeout, int maxRetries,
                      Duration baseDelay, Duration maxDelay, Duration minInterval, ObjectMapper json) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IndexerException.FatalConfigException("tron rpc url must not be empty");
        }
        this.network = network;
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.timeout = timeout == null || timeout.isZero() ? Duration.ofSeconds(15) : timeout;
        this.maxRetries = Math.max(0, maxRetries);
        this.baseDelay = baseDelay == null ? Duration.ofMillis(500) : baseDelay;
        this.maxDelay = maxDelay == null ? Duration.ofSeconds(10) : maxDelay;
        this.minInterval = minInterval == null ? Duration.ofMillis(250) : minInterval;
        this.json = json == null ? new ObjectMapper() : json;
        this.http = HttpClient.newBuilder().connectTimeout(this.timeout).build();
    }

    @Override
    public ChainConstants.ChainType chainType() {
        return ChainConstants.ChainType.TRON;
    }

    @Override
    public String network() {
        return network;
    }

    @Override
    public CoreModels.NetworkIdentity identity() {
        JsonNode genesis = postJson("/wallet/getblockbynum", Map.of("num", 0));
        String blockId = genesis.path("blockID").asText("").toLowerCase(Locale.ROOT);
        if (blockId.length() < 8) {
            throw new IndexerException.RetryableException("invalid tron genesis blockID");
        }
        String nativeChainId = "0x" + blockId.substring(blockId.length() - 8);
        return new CoreModels.NetworkIdentity(ChainConstants.ChainType.TRON, network, nativeChainId, blockId);
    }

    @Override
    public long latestHeight() {
        JsonNode res = postJson("/wallet/getnowblock", Map.of());
        return res.path("block_header").path("raw_data").path("number").asLong(0L);
    }

    @Override
    public long finalizedHeight() {
        JsonNode res = postJson("/walletsolidity/getnowblock", Map.of());
        return res.path("block_header").path("raw_data").path("number").asLong(0L);
    }

    public JsonNode getBlockByNum(long num) {
        return postJson("/wallet/getblockbynum", Map.of("num", num));
    }

    public JsonNode getTransactionInfoByBlockNum(long num) {
        return postJson("/wallet/gettransactioninfobyblocknum", Map.of("num", num));
    }

    public JsonNode getTransactionInfoById(String txId) {
        return postJson("/wallet/gettransactioninfobyid", Map.of("value", txId));
    }

    public JsonNode triggerConstantContract(Map<String, Object> body) {
        return postJson("/wallet/triggerconstantcontract", body);
    }

    /**
     * 通过 TronGrid 轻量 REST 接口按合约拉取指定区块的 Transfer 事件（自动处理 fingerprint 分页）。
     * Fetches Transfer events for a contract at blockNumber via TronGrid's REST API with fingerprint pagination.
     */
    @SuppressWarnings("unchecked")
    public List<ContractEvent> getContractTransferEvents(String contractB58, long blockNumber) {
        List<ContractEvent> out = new ArrayList<>();
        String fingerprint = "";
        while (true) {
            StringBuilder path = new StringBuilder("/v1/contracts/")
                    .append(URLEncoder.encode(contractB58, StandardCharsets.UTF_8))
                    .append("/events?event_name=Transfer&block_number=").append(blockNumber)
                    .append("&limit=200");
            if (!fingerprint.isEmpty()) {
                path.append("&fingerprint=").append(URLEncoder.encode(fingerprint, StandardCharsets.UTF_8));
            }
            JsonNode root = getJson(path.toString());
            JsonNode data = root.path("data");
            if (data.isArray()) {
                for (JsonNode item : data) {
                    Map<String, Object> resMap = item.has("result") && item.path("result").isObject()
                            ? json.convertValue(item.path("result"), LinkedHashMap.class) : Map.of();
                    out.add(new ContractEvent(
                            item.path("transaction_id").asText(""),
                            item.path("contract_address").asText(""),
                            item.path("event_name").asText(""),
                            item.path("event_index").asInt(0),
                            item.path("block_number").asLong(blockNumber),
                            item.path("block_timestamp").asLong(0L),
                            resMap
                    ));
                }
            }
            String nextFp = root.path("meta").path("fingerprint").asText("");
            if (nextFp.isEmpty() || nextFp.equals(fingerprint)) {
                break;
            }
            fingerprint = nextFp;
        }
        return out;
    }

    public JsonNode getJson(String path) {
        return sendWithRetry("GET", path, null, true);
    }

    public JsonNode postJson(String path, Object reqBody) {
        try {
            return sendWithRetry("POST", path, json.writeValueAsString(reqBody), false);
        } catch (IOException e) {
            throw new IndexerException("serialize tron request failed", e);
        }
    }

    private JsonNode sendWithRetry(String method, String path, String body, boolean map404Unsupported) {
        RuntimeException lastErr = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            waitRateLimit();
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                        .timeout(timeout)
                        .header("Accept", "application/json");
                if (!apiKey.isEmpty()) {
                    builder.header("TRON-PRO-API-KEY", apiKey);
                }
                if ("POST".equals(method)) {
                    builder.header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body));
                } else {
                    builder.GET();
                }
                HttpResponse<String> resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                int code = resp.statusCode();
                if (map404Unsupported && (code == 404 || code == 405 || code == 501)) {
                    throw new IndexerException.EventsApiNotSupportedException("tron " + path + " returned HTTP " + code);
                }
                if (code == 429 || code >= 500) {
                    lastErr = new IndexerException.RetryableException("tron " + path + " returned HTTP " + code);
                    if (attempt < maxRetries) {
                        String retryAfter = resp.headers().firstValue("Retry-After").orElse("");
                        sleepQuiet(computeRetryDelay(retryAfter, resp.body(), attempt));
                        continue;
                    }
                    throw lastErr;
                }
                if (code < 200 || code >= 300) {
                    throw new IndexerException("tron " + path + " returned HTTP " + code + ": " + resp.body());
                }
                return json.readTree(resp.body());
            } catch (IndexerException.EventsApiNotSupportedException ex) {
                throw ex;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IndexerException.RetryableException("tron request interrupted", ie);
            } catch (IOException ioe) {
                lastErr = new IndexerException.RetryableException("tron IO error on " + path + ": " + ioe.getMessage(), ioe);
                if (attempt < maxRetries) {
                    sleepQuiet(backoffFor(attempt));
                    continue;
                }
                throw lastErr;
            }
        }
        throw lastErr != null ? lastErr : new IndexerException.RetryableException("tron request failed");
    }

    /**
     * 优先解析 Retry-After 头，其次识别 TronGrid 非标准 JSON 错误体 "suspended for N s"（+1s 缓冲，封顶 35s）。
     * Prefers Retry-After header, then TronGrid's "suspended for N s" JSON hint (+1s margin, capped at 35s).
     */
    Duration computeRetryDelay(String retryAfter, String body, int attempt) {
        if (retryAfter != null && !retryAfter.isBlank()) {
            try {
                int secs = Integer.parseInt(retryAfter.trim());
                if (secs > 0) {
                    Duration d = Duration.ofSeconds(secs);
                    return d.compareTo(maxDelay) > 0 ? maxDelay : d;
                }
            } catch (NumberFormatException ignored) {}
        }
        if (body != null) {
            Matcher m = SUSPENDED_RE.matcher(body);
            if (m.find()) {
                int secs = Integer.parseInt(m.group(1));
                if (secs > 0) {
                    Duration d = Duration.ofSeconds(secs + 1L);
                    Duration cap = Duration.ofSeconds(35);
                    return d.compareTo(cap) > 0 ? cap : d;
                }
            }
        }
        return backoffFor(attempt);
    }

    private Duration backoffFor(int attempt) {
        long ms = baseDelay.toMillis();
        for (int i = 0; i < attempt; i++) {
            if (ms >= maxDelay.toMillis() / 2) return maxDelay;
            ms *= 2;
        }
        return Duration.ofMillis(Math.min(ms, maxDelay.toMillis()));
    }

    private void waitRateLimit() {
        if (minInterval.isNegative() || minInterval.isZero()) return;
        synchronized (rateLock) {
            if (lastReqNanos > 0L) {
                long elapsedNanos = System.nanoTime() - lastReqNanos;
                long waitNanos = minInterval.toNanos() - elapsedNanos;
                if (waitNanos > 0L) {
                    sleepQuiet(Duration.ofNanos(waitNanos));
                }
            }
            lastReqNanos = System.nanoTime();
        }
    }

    private static void sleepQuiet(Duration d) {
        try {
            Thread.sleep(d);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {}
}
