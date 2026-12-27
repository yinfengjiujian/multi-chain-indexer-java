package com.yinfeng.indexer.chains.tron;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yinfeng.indexer.chains.tron.address.TronAddress;
import com.yinfeng.indexer.chains.tron.client.TronClient;
import com.yinfeng.indexer.chains.tron.decoder.TronDecoders;
import com.yinfeng.indexer.chains.tron.scanner.TronScanner;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 波场 Base58 地址、解码器、429 冷却解析、合约事件下推与 404 回退单元测试。
 * Unit tests for TRON Base58Check codec, decoders, contract push-down, and automatic receipt fallback.
 */
class TronAdapterTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String MAINNET_USDT = "TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t";

    @Test
    void base58CheckRoundTripPreservesCase() {
        String hex = TronAddress.base58ToHex(MAINNET_USDT);
        assertTrue(hex.startsWith("41"));
        assertEquals(42, hex.length());
        assertEquals(MAINNET_USDT, TronAddress.hexToBase58(hex));
        assertEquals(MAINNET_USDT, TronAddress.hexToBase58("0x" + hex.substring(2)));
        assertTrue(TronAddress.isValid(MAINNET_USDT));
        assertFalse(TronAddress.isValid("TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6X"));
    }

    @Test
    void trc20DecoderHandlesParsedAndLogPayloads() {
        TronDecoders.Trc20TransferDecoder decoder = new TronDecoders.Trc20TransferDecoder();
        String fromHex = "0x" + TronAddress.base58ToHex(MAINNET_USDT).substring(2);
        CoreModels.RawEvent parsedEv = new CoreModels.RawEvent(
                2, ChainConstants.ChainType.TRON, 100, "h100", "tx1", 0, "0", MAINNET_USDT,
                List.of(MAINNET_USDT, MAINNET_USDT), TronDecoders.TOPIC_TRC20_TRANSFER,
                new TronDecoders.Trc20ParsedPayload(MAINNET_USDT, fromHex, MAINNET_USDT, new BigInteger("2000000000"))
        );
        var out = decoder.decode(parsedEv);
        assertEquals(1, out.size());
        assertEquals(MAINNET_USDT, out.get(0).transfer().fromAddress());
        assertEquals(new BigInteger("2000000000"), out.get(0).transfer().amount());

        // 无关事件类型静默返回空列表
        CoreModels.RawEvent nativeEv = new CoreModels.RawEvent(
                2, ChainConstants.ChainType.TRON, 100, "h100", "tx2", 0, "tx", "",
                List.of(), TronDecoders.TOPIC_NATIVE_TRX,
                new TronDecoders.NativeTrxPayload(MAINNET_USDT, MAINNET_USDT, BigInteger.TEN)
        );
        assertTrue(decoder.decode(nativeEv).isEmpty());
    }

    @Test
    void scannerPushesDownContractsAndFallsBackOn404() throws Exception {
        AtomicInteger receiptCalls = new AtomicInteger(0);
        AtomicInteger eventCalls = new AtomicInteger(0);

        TronClient pushDownClient = new TronClient("tron-mainnet", "http://mock", "", Duration.ofSeconds(1), 0) {
            @Override
            public List<ContractEvent> getContractTransferEvents(String contractB58, long blockNumber) {
                eventCalls.incrementAndGet();
                return List.of(new ContractEvent("txabc", contractB58, "Transfer", 0, blockNumber, 1700000000000L,
                        Map.of("from", MAINNET_USDT, "to", MAINNET_USDT, "value", "123456")));
            }
            @Override
            public JsonNode getTransactionInfoByBlockNum(long num) {
                receiptCalls.incrementAndGet();
                return JSON.createArrayNode();
            }
        };

        TronScanner scanner = new TronScanner(pushDownClient, 2);
        CoreModels.QueryPlan plan = new CoreModels.QueryPlan(10, 10, false,
                List.of(MAINNET_USDT), List.of(), List.of(TronDecoders.TOPIC_TRC20_TRANSFER));
        var events = scanner.fetchEvents(plan);
        assertEquals(1, events.size());
        assertEquals(1, eventCalls.get());
        assertEquals(0, receiptCalls.get());

        // 模拟裸 java-tron 节点返回 404 → 自动回退整块回执扫描
        TronClient fallbackClient = new TronClient("tron-mainnet", "http://mock", "", Duration.ofSeconds(1), 0) {
            @Override
            public List<ContractEvent> getContractTransferEvents(String contractB58, long blockNumber) {
                throw new IndexerException.EventsApiNotSupportedException("HTTP 404");
            }
            @Override
            public JsonNode getTransactionInfoByBlockNum(long num) {
                receiptCalls.incrementAndGet();
                try {
                    return JSON.readTree("[]");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };
        TronScanner fbScanner = new TronScanner(fallbackClient, 2);
        assertTrue(fbScanner.fetchEvents(plan).isEmpty());
        assertEquals(1, receiptCalls.get());
    }
}
