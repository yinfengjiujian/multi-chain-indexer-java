package com.yinfeng.indexer.chains.evm.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import com.yinfeng.indexer.chains.evm.client.EvmRpcClient;
import com.yinfeng.indexer.chains.evm.client.FailoverEvmClient;
import com.yinfeng.indexer.chains.evm.decoder.EvmDecoders;
import com.yinfeng.indexer.chains.evm.tokenmeta.AbiCodec;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * EVM 区块头批量扫描与事件采集器（支持 eth_getLogs 二分拆批与按需原生 ETH 扫块 + Receipt 状态过滤）。
 * EVM block header and event scanner with automatic eth_getLogs bisection and on-demand native ETH scanning.
 */
public class EvmScanner implements ChainPorts.BlockScanner, ChainPorts.EventScanner, ChainPorts.RpcHistoryScanner {
    private final FailoverEvmClient client;
    private final long chainNetworkId;
    private final int headerBatchSize;

    public EvmScanner(FailoverEvmClient client, long chainNetworkId, int headerBatchSize) {
        this.client = client;
        this.chainNetworkId = chainNetworkId;
        this.headerBatchSize = headerBatchSize <= 0 ? 10 : headerBatchSize;
    }

    @Override
    public List<CoreModels.RawBlock> fetchBlocks(long fromHeight, long toHeight) {
        if (fromHeight > toHeight) return List.of();
        List<CoreModels.RawBlock> out = new ArrayList<>((int) (toHeight - fromHeight + 1));
        for (long start = fromHeight; start <= toHeight; start += headerBatchSize) {
            long end = Math.min(toHeight, start + headerBatchSize - 1);
            List<Object[]> calls = new ArrayList<>((int) (end - start + 1));
            for (long h = start; h <= end; h++) {
                calls.add(new Object[]{"eth_getBlockByNumber", List.of(AbiCodec.toHexQuantity(h), false)});
            }
            JsonNode arr = client.batchCall(calls);
            List<CoreModels.RawBlock> slice = new ArrayList<>(calls.size());
            for (JsonNode item : arr) {
                EvmRpcClient.checkRpcError("eth_getBlockByNumber", item);
                JsonNode blk = item.path("result");
                if (blk.isNull() || blk.isMissingNode()) continue;
                slice.add(new CoreModels.RawBlock(
                        chainNetworkId,
                        AbiCodec.parseHexLong(blk.path("number").asText("0x0")),
                        blk.path("hash").asText("").toLowerCase(Locale.ROOT),
                        blk.path("parentHash").asText("").toLowerCase(Locale.ROOT),
                        AbiCodec.parseHexLong(blk.path("timestamp").asText("0x0")),
                        ChainConstants.FinalityStatus.CONFIRMED
                ));
            }
            slice.sort(Comparator.comparingLong(CoreModels.RawBlock::height));
            out.addAll(slice);
        }
        return out;
    }

    @Override
    public List<CoreModels.RawEvent> fetchEvents(CoreModels.QueryPlan plan) {
        if (plan.fromHeight() > plan.toHeight()) return List.of();
        boolean wantLogs = false;
        boolean wantNative = false;
        List<String> logTopics = new ArrayList<>();
        if (plan.topicsOrTypes() == null || plan.topicsOrTypes().isEmpty()) {
            wantLogs = true;
            logTopics.add(EvmDecoders.TOPIC_TRANSFER);
        } else {
            for (String t : plan.topicsOrTypes()) {
                if (EvmDecoders.TOPIC_NATIVE_ETH.equals(t)) {
                    wantNative = true;
                } else {
                    wantLogs = true;
                    logTopics.add(t);
                }
            }
        }
        List<CoreModels.RawEvent> out = new ArrayList<>();
        if (wantLogs) {
            out.addAll(fetchLogsWithBisection(plan.fromHeight(), plan.toHeight(),
                    plan.fullScan() ? List.of() : plan.contracts(), logTopics));
        }
        if (wantNative) {
            out.addAll(fetchNativeTransfers(plan.fromHeight(), plan.toHeight()));
        }
        return out;
    }

    private List<CoreModels.RawEvent> fetchLogsWithBisection(long from, long to, List<String> contracts, List<String> topics) {
        Map<String, Object> filter = new LinkedHashMap<>();
        filter.put("fromBlock", AbiCodec.toHexQuantity(from));
        filter.put("toBlock", AbiCodec.toHexQuantity(to));
        if (contracts != null && !contracts.isEmpty()) {
            filter.put("address", contracts);
        }
        if (topics != null && !topics.isEmpty()) {
            filter.put("topics", List.of(topics.size() == 1 ? topics.get(0) : topics));
        }
        try {
            JsonNode logs = client.call("eth_getLogs", List.of(filter));
            if (logs == null || !logs.isArray()) return List.of();
            List<CoreModels.RawEvent> out = new ArrayList<>(logs.size());
            for (JsonNode lg : logs) {
                if (lg.path("removed").asBoolean(false)) continue;
                List<String> tList = new ArrayList<>();
                for (JsonNode tn : lg.path("topics")) tList.add(tn.asText("").toLowerCase(Locale.ROOT));
                if (tList.isEmpty()) continue;
                String contractAddr = lg.path("address").asText("").toLowerCase(Locale.ROOT);
                List<String> participants = new ArrayList<>(2);
                if (tList.size() >= 3) {
                    participants.add(EvmDecoders.topicToAddress(tList.get(1)));
                    participants.add(EvmDecoders.topicToAddress(tList.get(2)));
                }
                long logIdx = AbiCodec.parseHexLong(lg.path("logIndex").asText("0x0"));
                out.add(new CoreModels.RawEvent(
                        chainNetworkId,
                        ChainConstants.ChainType.EVM,
                        AbiCodec.parseHexLong(lg.path("blockNumber").asText("0x0")),
                        lg.path("blockHash").asText("").toLowerCase(Locale.ROOT),
                        lg.path("transactionHash").asText("").toLowerCase(Locale.ROOT),
                        (int) AbiCodec.parseHexLong(lg.path("transactionIndex").asText("0x0")),
                        Long.toString(logIdx),
                        contractAddr,
                        participants,
                        tList.get(0),
                        new EvmDecoders.LogPayload(contractAddr, tList, lg.path("data").asText("0x"))
                ));
            }
            return out;
        } catch (IndexerException.RangeTooLargeException ex) {
            if (from == to) throw ex;
            long mid = from + (to - from) / 2;
            List<CoreModels.RawEvent> combined = new ArrayList<>();
            combined.addAll(fetchLogsWithBisection(from, mid, contracts, topics));
            combined.addAll(fetchLogsWithBisection(mid + 1, to, contracts, topics));
            return combined;
        }
    }

    private List<CoreModels.RawEvent> fetchNativeTransfers(long from, long to) {
        List<CoreModels.RawEvent> candidates = new ArrayList<>();
        List<Object[]> blockCalls = new ArrayList<>();
        for (long h = from; h <= to; h++) {
            blockCalls.add(new Object[]{"eth_getBlockByNumber", List.of(AbiCodec.toHexQuantity(h), true)});
        }
        JsonNode blkArr = client.batchCall(blockCalls);
        for (JsonNode item : blkArr) {
            EvmRpcClient.checkRpcError("eth_getBlockByNumber", item);
            JsonNode blk = item.path("result");
            if (blk.isNull() || blk.isMissingNode()) continue;
            long height = AbiCodec.parseHexLong(blk.path("number").asText("0x0"));
            String blkHash = blk.path("hash").asText("").toLowerCase(Locale.ROOT);
            for (JsonNode tx : blk.path("transactions")) {
                String toAddr = tx.path("to").asText("");
                if (toAddr.isBlank() || "null".equals(toAddr)) continue;
                BigInteger val = AbiCodec.parseHexBigInt(tx.path("value").asText("0x0"));
                if (val.signum() <= 0) continue;
                String fromAddr = tx.path("from").asText("").toLowerCase(Locale.ROOT);
                String normTo = toAddr.toLowerCase(Locale.ROOT);
                String txHash = tx.path("hash").asText("").toLowerCase(Locale.ROOT);
                int txIdx = (int) AbiCodec.parseHexLong(tx.path("transactionIndex").asText("0x0"));
                candidates.add(new CoreModels.RawEvent(
                        chainNetworkId, ChainConstants.ChainType.EVM, height, blkHash, txHash, txIdx, "tx",
                        "", List.of(fromAddr, normTo), EvmDecoders.TOPIC_NATIVE_ETH,
                        new EvmDecoders.NativeEthPayload(fromAddr, normTo, val)
                ));
            }
        }
        if (candidates.isEmpty()) return List.of();
        List<CoreModels.RawEvent> verified = new ArrayList<>(candidates.size());
        for (int i = 0; i < candidates.size(); i += 25) {
            List<CoreModels.RawEvent> chunk = candidates.subList(i, Math.min(candidates.size(), i + 25));
            List<Object[]> rcCalls = new ArrayList<>(chunk.size());
            for (CoreModels.RawEvent ev : chunk) {
                rcCalls.add(new Object[]{"eth_getTransactionReceipt", List.of(ev.txHash())});
            }
            JsonNode rcArr = client.batchCall(rcCalls);
            for (JsonNode rcItem : rcArr) {
                int idx = rcItem.path("id").asInt(0) - 1;
                if (idx < 0 || idx >= chunk.size()) continue;
                JsonNode rc = rcItem.path("result");
                if (rc != null && "0x1".equalsIgnoreCase(rc.path("status").asText(""))) {
                    verified.add(chunk.get(idx));
                }
            }
        }
        return verified;
    }
}
