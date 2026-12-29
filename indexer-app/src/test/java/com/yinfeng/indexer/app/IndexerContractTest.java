package com.yinfeng.indexer.app;

import com.sun.net.httpserver.HttpServer;
import com.yinfeng.indexer.app.security.AuthManager;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.config.name=indexer-contract", "indexer.mode=api",
        "indexer.chains[0].rpc-url=${contract.rpc}", "indexer.chains[1].rpc-url=${contract.rpc}",
        "indexer.chains[0].key=local-evm", "indexer.chains[0].adapter=evm",
        "indexer.chains[0].enabled=true", "indexer.chains[0].expected-chain-id=1",
        "indexer.chains[0].tasks[0].task-key=local-transfer", "indexer.chains[0].tasks[0].enabled=true",
        "indexer.chains[0].tasks[0].decoder=erc20_transfer", "indexer.chains[0].tasks[0].decoder-version=v1",
        "indexer.chains[0].tasks[0].scope=full",
        "indexer.chains[1].key=local-tron", "indexer.chains[1].adapter=tron",
        "indexer.chains[1].enabled=true", "indexer.chains[1].expected-chain-id=0x12345678",
        "indexer.database.url=${CONTRACT_JDBC_URL:}",
        "indexer.database.username=postgres", "indexer.database.password=${CONTRACT_DB_PASSWORD:}"
})
@AutoConfigureMockMvc
class IndexerContractTest {
    private static HttpServer rpc;

    @DynamicPropertySource
    static void localChains(DynamicPropertyRegistry properties) throws IOException {
        rpc = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        rpc.createContext("/", exchange -> {
            String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String response = switch (exchange.getRequestURI().getPath()) {
                case "/wallet/getblockbynum" -> "{\"blockID\":\"0000000012345678\"}";
                default -> request.contains("eth_chainId") ? "{\"result\":\"0x1\"}" : "{\"result\":{\"hash\":\"0xabc\"}}";
            };
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        rpc.start();
        String url = "http://localhost:" + rpc.getAddress().getPort();
        properties.add("contract.rpc", () -> url);
    }

    @AfterAll
    static void stopRpc() {
        if (rpc != null) rpc.stop(0);
    }

    @Autowired MockMvc mvc;
    @Autowired AuthManager auth;
    @Autowired StorePorts.IngestStore ingest;
    @Autowired StorePorts.BackfillStore backfill;
    @Autowired StorePorts.QueryStore query;
    @Autowired StorePorts.WatchedAddressStore addresses;
    @Autowired StorePorts.WebhookStore webhooks;
    @Autowired StorePorts.GapStore gaps;

    private long newNetwork(String network) {
        return ingest.ensureNetwork(new CoreModels.NetworkIdentity(ChainConstants.ChainType.EVM, network, "1", ""));
    }

    @Test
    void gapAndBackfillLifecycleIsScopedToOneNetwork() throws Exception {
        String network = "gap-" + UUID.randomUUID();
        long id = newNetwork(network);
        String bearer = "Bearer " + auth.issue("operator").token();
        var gap = gaps.recordSyncGap(new PlatformModels.SyncGap(0, id, 10, 20, "missing", "open", null, null, null));
        mvc.perform(post("/api/v1/backfill-jobs").header("Authorization", bearer).param("network", network)
                        .contentType("application/json").content("""
                                {"mode":"rpc_range","addresses":["0xABC"],"fromHeight":10,"toHeight":20}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.taskKey").value("backfill_rpc"));
        var job = backfill.claimNextBackfillJob(id).orElseThrow();
        assertTrue(backfill.claimNextBackfillJob(id).isEmpty());
        backfill.updateBackfillProgress(job.id(), 15, "next", 6, 2);
        mvc.perform(get("/api/v1/backfill-jobs").header("Authorization", bearer)
                        .param("network", network).param("status", "running"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].currentHeight").value(15))
                .andExpect(jsonPath("$.items[0].insertedCount").value(2));
        mvc.perform(post("/api/v1/sync-gaps/{id}/status", gap.id()).header("Authorization", bearer)
                        .param("network", network).contentType("application/json")
                        .content("{\"status\":\"backfilling\",\"backfillJobId\":" + job.id() + "}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/sync-gaps").header("Authorization", bearer)
                        .param("network", network).param("status", "backfilling"))
                .andExpect(jsonPath("$.items[0].backfillJobId").value(job.id()));
        mvc.perform(post("/api/v1/backfill-jobs/{id}/cancel", job.id()).header("Authorization", bearer)
                        .param("network", "local-tron"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/backfill-jobs/{id}/cancel", job.id()).header("Authorization", bearer)
                        .param("network", network))
                .andExpect(status().isOk());
        backfill.finishBackfillJob(job.id(), ChainConstants.BackfillStatus.COMPLETED, "");
        assertEquals("cancelled", backfill.getBackfillJob(id, job.id()).orElseThrow().status());
    }

    @Test
    void reorgRewindsCursorAndOnlyReleasesOrphanedTransfers() {
        long id = newNetwork("reorg-" + UUID.randomUUID());
        var first = new CoreModels.RawBlock(id, 1, "a", "genesis", 1, ChainConstants.FinalityStatus.CONFIRMED);
        var second = new CoreModels.RawBlock(id, 2, "b", "a", 2, ChainConstants.FinalityStatus.CONFIRMED);
        var replacement = new CoreModels.RawBlock(id, 2, "c", "a", 3, ChainConstants.FinalityStatus.CONFIRMED);
        var original = new CoreModels.TaskCommit("live", List.of(
                event(first, "0"), event(first, "1"), event(second, "alc:2")), 2, "b");
        ingest.saveIngestBatch(id, List.of(first, second), List.of(original));
        var filter = new CoreModels.DecodedTransferFilter(id, "", "", "", false, 0, 0, 50);
        assertEquals(3, query.listDecodedTransfers(filter).size());
        var history = new CoreModels.TaskCommit("history", List.of(event(first, "alc:1"), event(second, "2")), 2, "b");
        assertEquals(0, backfill.saveBackfillBatch(id, List.of(), List.of(history)));
        var repeatedId = new CoreModels.TaskCommit("history", List.of(event(second, "alc:2", BigInteger.TWO)), 2, "b");
        assertEquals(0, backfill.saveBackfillBatch(id, List.of(), List.of(repeatedId)));

        ingest.rollbackNetworkFrom(id, 2);
        assertEquals(new CoreModels.CursorTip(1, "a", true), query.getNetworkCursor(id));
        assertTrue(ingest.getRawBlock(id, 2).isEmpty());
        assertEquals(2, query.listDecodedTransfers(filter).size());
        var replay = new CoreModels.TaskCommit("live", List.of(event(first, "alc:1"), event(replacement, "2")), 2, "c");
        ingest.saveIngestBatch(id, List.of(replacement), List.of(replay));
        assertEquals(3, query.listDecodedTransfers(filter).size());
        assertEquals(new CoreModels.CursorTip(2, "c", true), ingest.getNetworkCursor(id));
    }

    private CoreModels.DecodedRecord event(CoreModels.RawBlock block, String index) {
        return event(block, index, BigInteger.ONE);
    }

    private CoreModels.DecodedRecord event(CoreModels.RawBlock block, String index, BigInteger amount) {
        var transfer = new CoreModels.DecodedTransfer(block.chainNetworkId(), block.height(), block.hash(),
                "tx-" + block.height(), 0, index, "token", "", 0, "from", "to", amount,
                ChainConstants.TransferType.TOKEN, "erc20", "v1");
        return new CoreModels.DecodedRecord("transfer", "erc20", transfer);
    }

    @Test
    void apiModeRegistersChainsTasksAndHistoryProviders() throws Exception {
        String bearer = "Bearer " + auth.issue("operator").token();
        mvc.perform(get("/api/v1/chains").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].network").value("local-evm"))
                .andExpect(jsonPath("$.items[0].isDefault").value(true))
                .andExpect(jsonPath("$.items[1].network").value("local-tron"))
                .andExpect(jsonPath("$.items[1].isDefault").value(false));
        mvc.perform(get("/api/v1/tasks").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].taskKey").value("local-transfer"));
        mvc.perform(get("/api/v1/backfill-config").header("Authorization", bearer).param("network", "local-tron"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providers[0]").value("trongrid"))
                .andExpect(jsonPath("$.rpcRangeReady").value(true));
    }

    @Test
    void backfillIsQueryableWithoutMovingLiveCursor() throws Exception {
        String network = "contract-" + UUID.randomUUID();
        long id = newNetwork(network);
        addresses.createWatchedAddress(id, "from", "source", true);
        webhooks.createWebhookEndpoint(new PlatformModels.WebhookEndpoint(0, id, "test", "https://example.invalid",
                "", List.of("transfer"), true, null, null));
        var live = new CoreModels.TaskCommit("task", List.of(), 20, "block20");
        ingest.saveIngestBatch(id, List.of(), List.of(live));

        var block = new CoreModels.RawBlock(id, 10, "block10", "block9", 1234, ChainConstants.FinalityStatus.CONFIRMED);
        var amount = BigInteger.TEN.pow(30);
        var transfer = new CoreModels.DecodedTransfer(id, 10, "block10", "tx", 0, "0", "token",
                "", 0, "from", "to", amount, ChainConstants.TransferType.TOKEN, "erc20", "v1");
        var record = new CoreModels.DecodedRecord("transfer", "erc20", transfer);
        var batch = List.of(new CoreModels.TaskCommit("task", List.of(record), 10, "block10"));
        assertEquals(1, backfill.saveBackfillBatch(id, List.of(block), batch));
        assertEquals(0, backfill.saveBackfillBatch(id, List.of(block), batch));
        assertEquals(20, query.getNetworkCursor(id).height());
        String bearer = "Bearer " + auth.issue("operator").token();
        var deliveries = webhooks.listWebhookDeliveries(id, "pending", 10);
        assertEquals(1, deliveries.size());
        long deliveryId = deliveries.getFirst().id();
        webhooks.updateWebhookDeliveryResult(deliveryId, "failed", 5, 503, "unavailable", null);
        mvc.perform(post("/api/v1/webhook-deliveries/{id}/retry", deliveryId)
                        .header("Authorization", bearer).param("network", network))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/webhook-deliveries").header("Authorization", bearer)
                        .param("network", network).param("status", "pending"))
                .andExpect(jsonPath("$.items[0].id").value(deliveryId))
                .andExpect(jsonPath("$.items[0].lastError").value(""));
        mvc.perform(get("/api/v1/transfers").param("network", network))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/transfers").header("Authorization", bearer).param("network", network))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.items[0].amountRaw").value(amount.toString()))
                .andExpect(jsonPath("$.items[0].tokenSymbol").doesNotExist())
                .andExpect(jsonPath("$.items[0].tokenDecimals").doesNotExist())
                .andExpect(jsonPath("$.nextCursorBlock").value(10))
                .andExpect(jsonPath("$.nextCursorId").isNumber());
        mvc.perform(get("/api/v1/transfers").header("Authorization", bearer)
                        .param("network", network).param("cursor_block", "9").param("cursor_id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0))
                .andExpect(jsonPath("$.nextCursorBlock").doesNotExist())
                .andExpect(jsonPath("$.nextCursorId").doesNotExist());
        mvc.perform(get("/api/v1/watched-addresses").header("Authorization", bearer).param("network", network))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.items[0].label").value("source"));
        mvc.perform(get("/api/v1/transfers").header("Authorization", bearer)
                        .param("network", network).param("cursor_block", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid keyset cursor"));
    }
}
