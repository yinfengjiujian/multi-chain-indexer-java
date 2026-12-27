package com.yinfeng.indexer.chains.evm.alchemy;

import com.fasterxml.jackson.databind.JsonNode;
import com.yinfeng.indexer.chains.evm.client.EvmRpcClient;
import com.yinfeng.indexer.chains.evm.tokenmeta.AbiCodec;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Alchemy alchemy_getAssetTransfers 历史回填插件（严格区分 Sepolia / Mainnet 环境变量，pageKey 翻页）。
 * Alchemy history provider using alchemy_getAssetTransfers with pageKey pagination and alc: dedup keys.
 */
public class AlchemyHistoryProvider implements ChainPorts.HistoryProvider {
    private final EvmRpcClient client;

    public AlchemyHistoryProvider(EvmRpcClient client) {
        this.client = client;
    }

    @Override
    public String name() {
        return "alchemy";
    }

    @Override
    public ChainConstants.ChainType chainType() {
        return ChainConstants.ChainType.EVM;
    }

    @Override
    public PlatformModels.HistoryPage fetchTransfers(PlatformModels.HistoryQuery query) {
        String addr = query.addresses().get(0).toLowerCase(Locale.ROOT);
        List<PlatformModels.HistoryTransfer> items = new ArrayList<>();
        String nextKey = "";
        for (String direction : List.of("fromAddress", "toAddress")) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("fromBlock", query.fromHeight() > 0 ? AbiCodec.toHexQuantity(query.fromHeight()) : "0x0");
            params.put("toBlock", query.toHeight() > 0 ? AbiCodec.toHexQuantity(query.toHeight()) : "latest");
            params.put(direction, addr);
            params.put("category", query.categories() == null || query.categories().isEmpty()
                    ? List.of("external", "internal", "erc20", "erc721") : query.categories());
            params.put("withMetadata", true);
            params.put("maxCount", AbiCodec.toHexQuantity(Math.min(Math.max(query.maxCount(), 50), 1000)));
            if (query.pageKey() != null && !query.pageKey().isBlank()) {
                params.put("pageKey", query.pageKey());
            }
            JsonNode res = client.call("alchemy_getAssetTransfers", List.of(params));
            if (res == null || res.isNull()) continue;
            if (nextKey.isEmpty() && res.hasNonNull("pageKey")) {
                nextKey = res.path("pageKey").asText("");
            }
            for (JsonNode tx : res.path("transfers")) {
                String cat = tx.path("category").asText("").toLowerCase(Locale.ROOT);
                ChainConstants.TransferType type = switch (cat) {
                    case "erc721", "erc1155" -> ChainConstants.TransferType.NFT;
                    case "erc20" -> ChainConstants.TransferType.TOKEN;
                    default -> ChainConstants.TransferType.NATIVE;
                };
                String contract = type == ChainConstants.TransferType.NATIVE
                        ? ChainConstants.NATIVE_TOKEN_ADDRESS
                        : tx.path("rawContract").path("address").asText("").toLowerCase(Locale.ROOT);
                int decimals = 18;
                String decHex = tx.path("rawContract").path("decimal").asText("");
                if (!decHex.isBlank()) {
                    try { decimals = (int) AbiCodec.parseHexLong(decHex); } catch (Exception ignored) {}
                }
                BigInteger rawAmount = parseAmount(tx, decimals);
                long blockHeight = AbiCodec.parseHexLong(tx.path("blockNum").asText("0x0"));
                String txHash = tx.path("hash").asText("").toLowerCase(Locale.ROOT);
                String uniqueId = tx.path("uniqueId").asText(txHash + ":" + direction);
                items.add(new PlatformModels.HistoryTransfer(
                        blockHeight, "", 0L, txHash, "alc:" + uniqueId, contract,
                        tx.path("asset").asText(""), decimals,
                        tx.path("from").asText("").toLowerCase(Locale.ROOT),
                        tx.path("to").asText("").toLowerCase(Locale.ROOT),
                        rawAmount, type, "backfill_alchemy"
                ));
            }
        }
        return new PlatformModels.HistoryPage(items, nextKey);
    }

    private static BigInteger parseAmount(JsonNode tx, int decimals) {
        String rawVal = tx.path("rawContract").path("value").asText("");
        if (!rawVal.isBlank() && !"null".equals(rawVal)) {
            try { return AbiCodec.parseHexBigInt(rawVal); } catch (Exception ignored) {}
        }
        if (tx.hasNonNull("value") && tx.path("value").isNumber()) {
            BigDecimal dec = tx.path("value").decimalValue();
            return dec.movePointRight(Math.max(0, decimals)).toBigInteger();
        }
        return BigInteger.ZERO;
    }
}
