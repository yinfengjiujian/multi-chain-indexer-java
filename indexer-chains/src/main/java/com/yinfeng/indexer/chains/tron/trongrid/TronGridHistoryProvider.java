package com.yinfeng.indexer.chains.tron.trongrid;

import com.fasterxml.jackson.databind.JsonNode;
import com.yinfeng.indexer.chains.tron.address.TronAddress;
import com.yinfeng.indexer.chains.tron.client.TronClient;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.math.BigInteger;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * TronGrid 历史回填插件（支持 TRX 与 TRC-20，fingerprint 翻页并补查区块头高度）。
 * TronGrid history provider supporting native TRX and TRC-20 with fingerprint pagination.
 */
public class TronGridHistoryProvider implements ChainPorts.HistoryProvider {
    private final TronClient client;

    public TronGridHistoryProvider(TronClient client) {
        this.client = client;
    }

    @Override
    public String name() {
        return "trongrid";
    }

    @Override
    public ChainConstants.ChainType chainType() {
        return ChainConstants.ChainType.TRON;
    }

    @Override
    public PlatformModels.HistoryPage fetchTransfers(PlatformModels.HistoryQuery query) {
        String addr = query.addresses().get(0);
        boolean wantTrc20 = query.categories() == null || query.categories().isEmpty()
                || query.categories().stream().anyMatch(c -> "trc20".equalsIgnoreCase(c));
        List<PlatformModels.HistoryTransfer> items = new ArrayList<>();
        String nextFp = "";
        if (wantTrc20) {
            StringBuilder path = new StringBuilder("/v1/accounts/")
                    .append(URLEncoder.encode(addr, StandardCharsets.UTF_8))
                    .append("/transactions/trc20?limit=").append(Math.min(Math.max(query.maxCount(), 50), 200));
            if (query.pageKey() != null && !query.pageKey().isBlank()) {
                path.append("&fingerprint=").append(URLEncoder.encode(query.pageKey(), StandardCharsets.UTF_8));
            }
            JsonNode root = client.getJson(path.toString());
            nextFp = root.path("meta").path("fingerprint").asText("");
            for (JsonNode item : root.path("data")) {
                String txId = item.path("transaction_id").asText("").toLowerCase(Locale.ROOT);
                JsonNode info = client.getTransactionInfoById(txId);
                long blockHeight = info.path("blockNumber").asLong(0L);
                long ts = item.path("block_timestamp").asLong(0L) / 1000L;
                JsonNode tokenInfo = item.path("token_info");
                String contract = TronAddress.normalize(tokenInfo.path("address").asText(""));
                BigInteger val = new BigInteger(item.path("value").asText("0"));
                items.add(new PlatformModels.HistoryTransfer(
                        blockHeight, "", ts, txId, "alc:trc20:" + txId,
                        contract, tokenInfo.path("symbol").asText(""), tokenInfo.path("decimals").asInt(0),
                        TronAddress.normalize(item.path("from").asText("")),
                        TronAddress.normalize(item.path("to").asText("")),
                        val, ChainConstants.TransferType.TOKEN, "backfill_trongrid"
                ));
            }
        }
        return new PlatformModels.HistoryPage(items, nextFp);
    }
}
