package com.yinfeng.indexer.engine.webhook;

import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Webhook 持久化队列投递 Worker（HMAC-SHA256 签名头 X-Indexer-Signature + 指数退避重试最多 5 次）。
 * Persistent-queue webhook delivery worker with HMAC-SHA256 signing and exponential backoff retries.
 */
public class WebhookWorker {
    private static final Logger log = LoggerFactory.getLogger(WebhookWorker.class);
    private static final int MAX_ATTEMPTS = 5;

    private final StorePorts.WebhookStore store;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public WebhookWorker(StorePorts.WebhookStore store) {
        this.store = store;
    }

    public int deliverDueOnce() {
        var due = store.listDueWebhookDeliveries(20);
        int sent = 0;
        for (PlatformModels.WebhookDelivery d : due) {
            int attempt = d.attemptCount() + 1;
            try {
                String secret = d.secretEnvKey() == null || d.secretEnvKey().isBlank()
                        ? "" : System.getenv().getOrDefault(d.secretEnvKey(), "");
                String body = d.payloadJson() == null ? "{}" : d.payloadJson();
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(d.endpointUrl()))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body));
                if (!secret.isEmpty()) {
                    builder.header("X-Indexer-Signature", "sha256=" + hmacSha256Hex(secret, body));
                }
                HttpResponse<String> resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                int code = resp.statusCode();
                if (code >= 200 && code < 300) {
                    store.updateWebhookDeliveryResult(d.id(), "delivered", attempt, code, "", null);
                    sent++;
                } else if ((code == 429 || code >= 500) && attempt < MAX_ATTEMPTS) {
                    Instant next = Instant.now().plusSeconds((long) Math.pow(2, attempt) * 5L);
                    store.updateWebhookDeliveryResult(d.id(), "retrying", attempt, code, "HTTP " + code, next);
                } else {
                    store.updateWebhookDeliveryResult(d.id(), "failed", attempt, code, "HTTP " + code, null);
                }
            } catch (Exception ex) {
                if (attempt < MAX_ATTEMPTS) {
                    Instant next = Instant.now().plusSeconds((long) Math.pow(2, attempt) * 5L);
                    store.updateWebhookDeliveryResult(d.id(), "retrying", attempt, 0, ex.getMessage(), next);
                } else {
                    store.updateWebhookDeliveryResult(d.id(), "failed", attempt, 0, ex.getMessage(), null);
                }
                log.warn("webhook delivery #{} failed: {}", d.id(), ex.getMessage());
            }
        }
        return sent;
    }

    public static String hmacSha256Hex(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 failed", e);
        }
    }
}
