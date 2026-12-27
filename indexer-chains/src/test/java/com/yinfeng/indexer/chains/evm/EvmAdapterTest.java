package com.yinfeng.indexer.chains.evm;

import com.yinfeng.indexer.chains.evm.client.EvmRpcClient;
import com.yinfeng.indexer.chains.evm.decoder.EvmDecoders;
import com.yinfeng.indexer.chains.evm.planner.EvmPlanner;
import com.yinfeng.indexer.chains.evm.tokenmeta.AbiCodec;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * EVM ABI 解码、RPC 错误分类、多任务计划合并与 ERC-20/ERC-721 解码单测。
 * Unit tests for EVM ABI decoding, RPC error classification, plan merging, and decoders.
 */
class EvmAdapterTest {
    @Test
    void errorClassifierDetectsPrunedAndRangeErrors() {
        assertInstanceOf(IndexerException.HistoryPrunedException.class,
                EvmRpcClient.classifyRpcError("eth_getLogs", 4444, "history has been pruned"));
        assertInstanceOf(IndexerException.RangeTooLargeException.class,
                EvmRpcClient.classifyRpcError("eth_getLogs", -32005, "query returned more than 10000 results"));
        assertInstanceOf(IndexerException.RetryableException.class,
                EvmRpcClient.classifyRpcError("eth_getLogs", -32701, "rate limit exceeded"));
    }

    @Test
    void plannerMergePreservesContractAllowlistWithNativeTask() {
        EvmPlanner planner = new EvmPlanner();
        CoreModels.QueryPlan erc20 = new CoreModels.QueryPlan(10, 20, false,
                List.of("0xusdc"), List.of(), List.of(EvmDecoders.TOPIC_TRANSFER));
        CoreModels.QueryPlan nativePlan = new CoreModels.QueryPlan(10, 20, true,
                List.of(), List.of(), List.of(EvmDecoders.TOPIC_NATIVE_ETH));
        CoreModels.QueryPlan merged = planner.merge(List.of(erc20, nativePlan));
        assertFalse(merged.fullScan());
        assertEquals(List.of("0xusdc"), merged.contracts());
        assertTrue(merged.topicsOrTypes().contains(EvmDecoders.TOPIC_TRANSFER));
        assertTrue(merged.topicsOrTypes().contains(EvmDecoders.TOPIC_NATIVE_ETH));
    }

    @Test
    void erc20AndErc721DecodersDistinguishByTopicCount() {
        EvmDecoders.Erc20TransferDecoder erc20 = new EvmDecoders.Erc20TransferDecoder();
        EvmDecoders.Erc721TransferDecoder erc721 = new EvmDecoders.Erc721TransferDecoder();
        String addrTopic = "0x0000000000000000000000001111111111111111111111111111111111111111";
        String valData = "0x00000000000000000000000000000000000000000000000000000000000f4240"; // 1_000_000
        CoreModels.RawEvent log20 = new CoreModels.RawEvent(1, ChainConstants.ChainType.EVM, 1, "h1", "t1", 0, "0",
                "0xtoken", List.of(), EvmDecoders.TOPIC_TRANSFER,
                new EvmDecoders.LogPayload("0xtoken", List.of(EvmDecoders.TOPIC_TRANSFER, addrTopic, addrTopic), valData));
        assertEquals(new BigInteger("1000000"), erc20.decode(log20).get(0).transfer().amount());
        assertTrue(erc721.decode(log20).isEmpty());

        CoreModels.RawEvent log721 = new CoreModels.RawEvent(1, ChainConstants.ChainType.EVM, 1, "h1", "t2", 0, "1",
                "0xnft", List.of(), EvmDecoders.TOPIC_TRANSFER,
                new EvmDecoders.LogPayload("0xnft", List.of(EvmDecoders.TOPIC_TRANSFER, addrTopic, addrTopic,
                        "0x000000000000000000000000000000000000000000000000000000000000002a"), "0x"));
        assertTrue(erc20.decode(log721).isEmpty());
        assertEquals(BigInteger.valueOf(42), erc721.decode(log721).get(0).transfer().amount());
    }

    @Test
    void abiCodecDecodesBytes32AndUint8() {
        // "MKR" left-aligned in 32-byte legacy bytes32
        String mkrHex = "0x4d4b52" + "0".repeat(58);
        assertEquals("MKR", AbiCodec.decodeAbiString(mkrHex));
        String dec6 = "0x" + "0".repeat(62) + "06";
        assertEquals(6, AbiCodec.decodeAbiUint8(dec6));
    }
}
