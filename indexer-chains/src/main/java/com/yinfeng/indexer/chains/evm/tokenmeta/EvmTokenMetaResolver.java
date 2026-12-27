package com.yinfeng.indexer.chains.evm.tokenmeta;

import com.fasterxml.jackson.databind.JsonNode;
import com.yinfeng.indexer.chains.evm.client.FailoverEvmClient;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * EVM 代币元信息只读解析器（通过 eth_call 调用 symbol / name / decimals）。
 * EVM ERC-20 metadata resolver querying symbol(), name(), and decimals() via eth_call.
 */
public class EvmTokenMetaResolver implements ChainPorts.TokenMetaResolver {
    private final FailoverEvmClient client;

    public EvmTokenMetaResolver(FailoverEvmClient client) {
        this.client = client;
    }

    @Override
    public Optional<PlatformModels.TokenMeta> resolve(String contractAddress) {
        try {
            String symbol = AbiCodec.decodeAbiString(ethCall(contractAddress, AbiCodec.SELECTOR_SYMBOL));
            String name = AbiCodec.decodeAbiString(ethCall(contractAddress, AbiCodec.SELECTOR_NAME));
            int decimals = AbiCodec.decodeAbiUint8(ethCall(contractAddress, AbiCodec.SELECTOR_DECIMALS));
            if (symbol.isEmpty() && decimals == 0) {
                return Optional.empty();
            }
            return Optional.of(new PlatformModels.TokenMeta(0, 0, contractAddress, symbol, name, decimals, "ERC20"));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    private String ethCall(String to, String selector) {
        JsonNode res = client.call("eth_call", List.of(Map.of("to", to, "data", "0x" + selector), "latest"));
        return res == null || res.isNull() ? "" : res.asText("");
    }
}
