package com.yinfeng.indexer.engine;

import com.yinfeng.indexer.chains.evm.decoder.EvmDecoders;
import com.yinfeng.indexer.chains.evm.finality.EvmFinalityPolicy;
import com.yinfeng.indexer.chains.evm.planner.EvmPlanner;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.ChainPorts;
import com.yinfeng.indexer.engine.runner.Ingestor;
import com.yinfeng.indexer.engine.scope.Scopes;
import com.yinfeng.indexer.engine.webhook.WebhookWorker;
import com.yinfeng.indexer.storage.memory.MemoryIndexerStore;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 核心引擎、双向防重、Reorg 安全阀、监听地址热加载与 Webhook 自动入队综合测试。
 * Engine tests covering fan-out, bidirectional dedup, reorg guards, hot reload, and webhook enqueueing.
 */
class IngestorAndEngineTest {
    @Test
    void singleFetchFanOutAndWebhookEnqueueAndBidirectionalDedup() {
        MemoryIndexerStore store = new MemoryIndexerStore();
        long netId = store.ensureNetwork(new CoreModels.NetworkIdentity(
                ChainConstants.ChainType.EVM, "ethereum-sepolia", "11155111", "0xgen"));
        store.createWatchedAddress(netId, "0x1111111111111111111111111111111111111111", "vault", true);
        store.createWebhookEndpoint(new PlatformModels.WebhookEndpoint(
                0, netId, "hook1", "http://127.0.0.1:9999/cb", "", List.of("transfer"), true, null, null));

        CoreModels.RawBlock b10 = new CoreModels.RawBlock(netId, 10, "0xh10", "0xh9", 1000, ChainConstants.FinalityStatus.FINALIZED);
        String fromT = "0x0000000000000000000000001111111111111111111111111111111111111111";
        String toT = "0x0000000000000000000000002222222222222222222222222222222222222222";
        CoreModels.RawEvent ev = new CoreModels.RawEvent(netId, ChainConstants.ChainType.EVM, 10, "0xh10", "0xtx1", 0, "0",
                "0xusdc", List.of("0x1111111111111111111111111111111111111111", "0x2222222222222222222222222222222222222222"),
                EvmDecoders.TOPIC_TRANSFER,
                new EvmDecoders.LogPayload("0xusdc", List.of(EvmDecoders.TOPIC_TRANSFER, fromT, toT),
                        "0x00000000000000000000000000000000000000000000000000000000000003e8"));

        ChainPorts.ChainAdapter adapter = new ChainPorts.ChainAdapter() {
            @Override public ChainConstants.ChainType chainType() { return ChainConstants.ChainType.EVM; }
            @Override public String network() { return "ethereum-sepolia"; }
            @Override public CoreModels.NetworkIdentity identity() { return null; }
            @Override public long latestHeight() { return 16; }
            @Override public void close() {}
        };
        EvmPlanner planner = new EvmPlanner();
        Ingestor ing = new Ingestor(
                adapter,
                (f, t) -> List.of(b10),
                p -> List.of(ev),
                planner, planner,
                new EvmFinalityPolicy(6, false, 64),
                store,
                List.of(new Ingestor.TaskBinding("erc20_all", 10, new Scopes.FullScope(), new EvmDecoders.Erc20TransferDecoder())),
                new Ingestor.Options(netId, 10, 10, "halt", store, null)
        );
        assertEquals(1, ing.syncOnce());
        assertEquals(1, store.listWebhookDeliveries(netId, "pending", 10).size());

        // 回填 alc: 格式写入同一笔转账应被双向防重拦截（返回 0 且不动主游标）
        CoreModels.DecodedTransfer alcDup = new CoreModels.DecodedTransfer(
                netId, 10, "0xh10", "0xtx1", 0, "alc:dup1", "0xusdc",
                "0x1111111111111111111111111111111111111111",
                "0x2222222222222222222222222222222222222222",
                BigInteger.valueOf(1000), ChainConstants.TransferType.TOKEN, "backfill_alchemy", "v1");
        long inserted = store.saveBackfillBatch(netId, List.of(b10),
                List.of(new CoreModels.TaskCommit("backfill_alchemy",
                        List.of(new CoreModels.DecodedRecord("backfill_alchemy", "alchemy", alcDup)), 0, "")));
        assertEquals(0L, inserted);
        assertEquals(10L, store.getNetworkCursor(netId).height());
    }

    @Test
    void reorgTooDeepSafetyGuardRefusesDeletion() {
        EvmFinalityPolicy policy = new EvmFinalityPolicy(6, false, 2);
        assertDoesNotThrow(() -> policy.checkReorgDepth(10, 9));
        assertThrows(IndexerException.ReorgTooDeepException.class, () -> policy.checkReorgDepth(10, 7));
    }

    @Test
    void addressReloaderAndWebhookHmacWork() {
        MemoryIndexerStore store = new MemoryIndexerStore();
        long netId = store.ensureNetwork(new CoreModels.NetworkIdentity(
                ChainConstants.ChainType.EVM, "ethereum-sepolia", "11155111", ""));
        Scopes.AddressScope scope = new Scopes.AddressScope(List.of());
        Scopes.AddressReloader reloader = new Scopes.AddressReloader(store, netId, List.of(scope));

        var wa = store.createWatchedAddress(netId, "0xABCD", "hot", true);
        assertEquals(1, reloader.reloadOnce());
        assertEquals(1, scope.size());

        store.createWatchedAddress(netId, "0x1234", "off", false);
        assertEquals(1, reloader.reloadOnce());
        assertEquals(1, scope.size());
        assertNotNull(wa);

        assertEquals(64, WebhookWorker.hmacSha256Hex("secret", "{}").length());
    }
}
