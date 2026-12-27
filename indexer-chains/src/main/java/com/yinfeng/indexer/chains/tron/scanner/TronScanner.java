package com.yinfeng.indexer.chains.tron.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import com.yinfeng.indexer.chains.tron.address.TronAddress;
import com.yinfeng.indexer.chains.tron.client.TronClient;
import com.yinfeng.indexer.chains.tron.decoder.TronDecoders;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 波场区块与事件扫描器（含 recentBlocks 16 块缓存、1~5 任意 TRC-20 合约下推与 404 自动回退整块回执）。
 * TRON scanner with bounded recentBlocks cache, 1-5 contract TronGrid push-down, and automatic receipt fallback.
 */
public class TronScanner implements ChainPorts.BlockScanner, ChainPorts.EventScanner, ChainPorts.RpcHistoryScanner {
    /** 触发按合约下推 TronGrid 事件接口的最大合约数。/ Max contracts eligible for TronGrid event push-down. */
    public static final int MAX_PUSH_DOWN_CONTRACTS = 5;

    private final TronClient client;
    private final long chainNetworkId;
    private final Map<Long, JsonNode> recentBlocks = new LinkedHashMap<>();

    public TronScanner(TronClient client, long chainNetworkId) {
        this.client = client;
        this.chainNetworkId = chainNetworkId;
    }

    private synchronized JsonNode getBlockCached(long height) {
        JsonNode cached = recentBlocks.get(height);
        if (cached != null) return cached;
        JsonNode blk = client.getBlockByNum(height);
        if (recentBlocks.size() >= 16) {
            recentBlocks.clear();
        }
        recentBlocks.put(height, blk);
        return blk;
    }

    @Override
    public List<CoreModels.RawBlock> fetchBlocks(long fromHeight, long toHeight) {
        if (fromHeight > toHeight) return List.of();
        List<CoreModels.RawBlock> out = new ArrayList<>((int) (toHeight - fromHeight + 1));
        for (long h = fromHeight; h <= toHeight; h++) {
            JsonNode blk = getBlockCached(h);
            JsonNode raw = blk.path("block_header").path("raw_data");
            out.add(new CoreModels.RawBlock(
                    chainNetworkId,
                    raw.path("number").asLong(h),
                    blk.path("blockID").asText("").toLowerCase(Locale.ROOT),
                    raw.path("parentHash").asText("").toLowerCase(Locale.ROOT),
                    raw.path("timestamp").asLong(0L) / 1000L,
                    ChainConstants.FinalityStatus.CONFIRMED
            ));
        }
        return out;
    }

    @Override
    public List<CoreModels.RawEvent> fetchEvents(CoreModels.QueryPlan plan) {
        if (plan.fromHeight() > plan.toHeight()) return List.of();
        boolean wantTrc20 = false;
        boolean wantNative = false;
        if (plan.topicsOrTypes() == null || plan.topicsOrTypes().isEmpty()) {
            wantTrc20 = true;
            wantNative = true;
        } else {
            for (String t : plan.topicsOrTypes()) {
                if (TronDecoders.TOPIC_TRC20_TRANSFER.equalsIgnoreCase(t)) wantTrc20 = true;
                if (TronDecoders.TOPIC_NATIVE_TRX.equalsIgnoreCase(t)) wantNative = true;
            }
        }
        if (!wantTrc20 && !wantNative) return List.of();

        Set<String> contractSet = new LinkedHashSet<>();
        if (!plan.fullScan() && plan.contracts() != null) {
            for (String c : plan.contracts()) {
                String n = TronAddress.normalize(c);
                if (!n.isEmpty()) contractSet.add(n);
            }
        }

        List<CoreModels.RawEvent> out = new ArrayList<>();
        for (long h = plan.fromHeight(); h <= plan.toHeight(); h++) {
            String blockHash = "";
            if (wantNative) {
                JsonNode blk = getBlockCached(h);
                blockHash = blk.path("blockID").asText("").toLowerCase(Locale.ROOT);
                out.addAll(extractNativeEvents(h, blockHash, blk.path("transactions")));
            }
            if (wantTrc20) {
                boolean pushedDown = false;
                if (!contractSet.isEmpty() && contractSet.size() <= MAX_PUSH_DOWN_CONTRACTS) {
                    try {
                        out.addAll(fetchTrc20ByContracts(h, blockHash, contractSet));
                        pushedDown = true;
                    } catch (IndexerException.EventsApiNotSupportedException ignored) {
                        // 裸 java-tron 节点无 REST 事件接口，平滑回退整块回执扫描。
                        // Fallback transparently to full-block receipts when events API is unavailable.
                    }
                }
                if (!pushedDown) {
                    JsonNode infos = client.getTransactionInfoByBlockNum(h);
                    out.addAll(extractTrc20Events(h, blockHash, infos, contractSet));
                }
            }
        }
        return out;
    }

    private List<CoreModels.RawEvent> fetchTrc20ByContracts(long height, String blockHash, Set<String> contractSet) {
        List<CoreModels.RawEvent> out = new ArrayList<>();
        for (String contractB58 : contractSet) {
            List<TronClient.ContractEvent> events = client.getContractTransferEvents(contractB58, height);
            for (TronClient.ContractEvent ev : events) {
                if (!ev.eventName().isEmpty() && !"Transfer".equalsIgnoreCase(ev.eventName())) continue;
                String fromRaw = field(ev.result(), "from", "0");
                String toRaw = field(ev.result(), "to", "1");
                String valRaw = field(ev.result(), "value", "2");
                if (fromRaw.isEmpty() || toRaw.isEmpty() || valRaw.isEmpty()) continue;
                BigInteger amount;
                try {
                    amount = new BigInteger(valRaw);
                } catch (NumberFormatException ignored) {
                    continue;
                }
                String fromB58 = TronAddress.normalize(fromRaw);
                String toB58 = TronAddress.normalize(toRaw);
                String tokenB58 = TronAddress.normalize(ev.contractAddress());
                if (tokenB58.isEmpty()) tokenB58 = contractB58;
                out.add(new CoreModels.RawEvent(
                        chainNetworkId, ChainConstants.ChainType.TRON, height, blockHash,
                        ev.transactionId().toLowerCase(Locale.ROOT), ev.eventIndex(),
                        Integer.toString(ev.eventIndex()), tokenB58,
                        List.of(fromB58, toB58), TronDecoders.TOPIC_TRC20_TRANSFER,
                        new TronDecoders.Trc20ParsedPayload(tokenB58, fromB58, toB58, amount)
                ));
            }
        }
        return out;
    }

    private List<CoreModels.RawEvent> extractNativeEvents(long height, String blockHash, JsonNode txs) {
        if (!txs.isArray()) return List.of();
        List<CoreModels.RawEvent> out = new ArrayList<>();
        for (int i = 0; i < txs.size(); i++) {
            JsonNode tx = txs.get(i);
            JsonNode ret = tx.path("ret");
            if (ret.isArray() && !ret.isEmpty()) {
                String status = ret.get(0).path("contractRet").asText("SUCCESS");
                if (!"SUCCESS".equalsIgnoreCase(status)) continue;
            }
            String txHash = tx.path("txID").asText("").toLowerCase(Locale.ROOT);
            JsonNode contracts = tx.path("raw_data").path("contract");
            for (int cIdx = 0; cIdx < contracts.size(); cIdx++) {
                JsonNode c = contracts.get(cIdx);
                if (!"TransferContract".equals(c.path("type").asText(""))) continue;
                JsonNode val = c.path("parameter").path("value");
                long amt = val.path("amount").asLong(0L);
                if (amt <= 0) continue;
                String fromB58 = TronAddress.normalize(val.path("owner_address").asText(""));
                String toB58 = TronAddress.normalize(val.path("to_address").asText(""));
                String evIdx = cIdx == 0 ? "tx" : "tx:" + cIdx;
                out.add(new CoreModels.RawEvent(
                        chainNetworkId, ChainConstants.ChainType.TRON, height, blockHash, txHash, i, evIdx,
                        "", List.of(fromB58, toB58), TronDecoders.TOPIC_NATIVE_TRX,
                        new TronDecoders.NativeTrxPayload(fromB58, toB58, BigInteger.valueOf(amt))
                ));
            }
        }
        return out;
    }

    private List<CoreModels.RawEvent> extractTrc20Events(long height, String blockHash, JsonNode infos, Set<String> contractSet) {
        if (!infos.isArray()) return List.of();
        List<CoreModels.RawEvent> out = new ArrayList<>();
        for (int txIdx = 0; txIdx < infos.size(); txIdx++) {
            JsonNode info = infos.get(txIdx);
            String res = info.path("receipt").path("result").asText("");
            if (!res.isEmpty() && !"SUCCESS".equalsIgnoreCase(res)) continue;
            String txHash = info.path("id").asText("").toLowerCase(Locale.ROOT);
            JsonNode logs = info.path("log");
            if (!logs.isArray()) continue;
            for (int logIdx = 0; logIdx < logs.size(); logIdx++) {
                JsonNode lg = logs.get(logIdx);
                JsonNode topicsNode = lg.path("topics");
                if (!topicsNode.isArray() || topicsNode.size() != 3) continue;
                String t0 = topicsNode.get(0).asText("").replaceFirst("^0[xX]", "");
                if (!TronDecoders.TOPIC_TRC20_TRANSFER.equalsIgnoreCase(t0)) continue;
                String contractB58 = TronAddress.normalize(lg.path("address").asText(""));
                if (!contractSet.isEmpty() && !contractSet.contains(contractB58)) continue;
                List<String> topics = List.of(t0, topicsNode.get(1).asText(""), topicsNode.get(2).asText(""));
                try {
                    String fromB58 = TronAddress.topicToBase58(topics.get(1));
                    String toB58 = TronAddress.topicToBase58(topics.get(2));
                    out.add(new CoreModels.RawEvent(
                            chainNetworkId, ChainConstants.ChainType.TRON, height, blockHash, txHash, txIdx,
                            Integer.toString(logIdx), contractB58, List.of(fromB58, toB58),
                            TronDecoders.TOPIC_TRC20_TRANSFER,
                            new TronDecoders.Trc20LogPayload(contractB58, topics, lg.path("data").asText(""))
                    ));
                } catch (Exception ignored) {}
            }
        }
        return out;
    }

    private static String field(Map<String, Object> m, String primary, String positional) {
        if (m == null) return "";
        Object v = m.get(primary);
        if (v == null) v = m.get(positional);
        return v == null ? "" : v.toString().trim();
    }
}
