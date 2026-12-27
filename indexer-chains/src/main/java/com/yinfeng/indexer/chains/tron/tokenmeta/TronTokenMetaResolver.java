package com.yinfeng.indexer.chains.tron.tokenmeta;

import com.fasterxml.jackson.databind.JsonNode;
import com.yinfeng.indexer.chains.evm.tokenmeta.AbiCodec;
import com.yinfeng.indexer.chains.tron.client.TronClient;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.util.Map;
import java.util.Optional;

/**
 * 波场 TRC-20 代币元信息只读解析器（triggerconstantcontract，复用 AbiCodec）。
 * TRON TRC-20 metadata resolver reusing AbiCodec for symbol/name/decimals decoding.
 */
public class TronTokenMetaResolver implements ChainPorts.TokenMetaResolver {
    private static final String DUMMY_OWNER = "T9yD14Nj9j7xAB4dbGeiX9h8unkKHxuWwb";
    private final TronClient client;

    public TronTokenMetaResolver(TronClient client) {
        this.client = client;
    }

    @Override
    public Optional<PlatformModels.TokenMeta> resolve(String contractAddress) {
        try {
            String symbol = AbiCodec.decodeAbiString(trigger(contractAddress, "symbol()"));
            String name = AbiCodec.decodeAbiString(trigger(contractAddress, "name()"));
            int decimals = AbiCodec.decodeAbiUint8(trigger(contractAddress, "decimals()"));
            if (symbol.isEmpty() && decimals == 0) {
                return Optional.empty();
            }
            return Optional.of(new PlatformModels.TokenMeta(0, 0, contractAddress, symbol, name, decimals, "TRC20"));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    private String trigger(String contractB58, String signature) {
        JsonNode res = client.triggerConstantContract(Map.of(
                "owner_address", DUMMY_OWNER,
                "contract_address", contractB58,
                "function_selector", signature,
                "visible", true
        ));
        JsonNode arr = res.path("constant_result");
        if (arr.isArray() && !arr.isEmpty()) {
            return arr.get(0).asText("");
        }
        return "";
    }
}
