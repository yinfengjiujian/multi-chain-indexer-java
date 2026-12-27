package com.yinfeng.indexer.engine.registry;

import com.yinfeng.indexer.chains.evm.decoder.EvmDecoders;
import com.yinfeng.indexer.chains.tron.decoder.TronDecoders;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.ports.ChainPorts;
import com.yinfeng.indexer.engine.scope.Scopes;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 静态注册表集合（DecoderRegistry、ScopeRegistry、HistoryProviderRegistry）。
 * Static registries for decoders, scopes, and pluggable history providers.
 */
public final class Registries {
    private Registries() {}

    public static class DecoderRegistry {
        private final Map<String, ChainPorts.Decoder> map = new ConcurrentHashMap<>();

        public static DecoderRegistry createDefault() {
            DecoderRegistry r = new DecoderRegistry();
            r.register(new EvmDecoders.Erc20TransferDecoder());
            r.register(new EvmDecoders.Erc721TransferDecoder());
            r.register(new EvmDecoders.NativeEthTransferDecoder());
            r.register(new TronDecoders.Trc20TransferDecoder());
            r.register(new TronDecoders.TrxTransferDecoder());
            return r;
        }

        public void register(ChainPorts.Decoder decoder) {
            map.put(key(decoder.chainType(), decoder.name(), decoder.version()), decoder);
        }

        public ChainPorts.Decoder require(ChainConstants.ChainType chainType, String name, String version) {
            ChainPorts.Decoder d = map.get(key(chainType, name, version));
            if (d == null) {
                throw new IllegalArgumentException("decoder not registered: " + key(chainType, name, version));
            }
            return d;
        }

        private static String key(ChainConstants.ChainType ct, String name, String version) {
            return ct.value() + "/" + name.trim().toLowerCase() + "@" + version.trim().toLowerCase();
        }
    }

    public static class ScopeFactory {
        @SuppressWarnings("unchecked")
        public static ChainPorts.Scope build(String scopeName, Map<String, Object> params) {
            String name = scopeName == null ? "full" : scopeName.trim().toLowerCase();
            Map<String, Object> p = params == null ? Map.of() : params;
            return switch (name) {
                case "full" -> new Scopes.FullScope();
                case "contract" -> new Scopes.ContractScope(asStringList(p.get("contracts")));
                case "address" -> new Scopes.AddressScope(asStringList(p.get("addresses")));
                case "composite" -> {
                    String op = p.get("op") == null ? "AND" : p.get("op").toString();
                    List<ChainPorts.Scope> children = new ArrayList<>();
                    if (p.containsKey("contracts")) children.add(new Scopes.ContractScope(asStringList(p.get("contracts"))));
                    if (p.containsKey("addresses")) children.add(new Scopes.AddressScope(asStringList(p.get("addresses"))));
                    yield new Scopes.CompositeScope(op, children);
                }
                default -> throw new IllegalArgumentException("unsupported scope: " + scopeName);
            };
        }

        private static List<String> asStringList(Object raw) {
            if (raw instanceof Collection<?> col) {
                List<String> out = new ArrayList<>(col.size());
                for (Object item : col) {
                    if (item != null && !item.toString().isBlank()) out.add(item.toString().trim());
                }
                return out;
            }
            return List.of();
        }
    }

    public static class HistoryProviderRegistry {
        private final Map<Long, Map<String, ChainPorts.HistoryProvider>> byNetwork = new ConcurrentHashMap<>();

        public void register(long chainNetworkId, ChainPorts.HistoryProvider provider) {
            byNetwork.computeIfAbsent(chainNetworkId, k -> new ConcurrentHashMap<>())
                    .put(provider.name().toLowerCase(), provider);
        }

        public Optional<ChainPorts.HistoryProvider> get(long chainNetworkId, String name) {
            Map<String, ChainPorts.HistoryProvider> m = byNetwork.get(chainNetworkId);
            return m == null ? Optional.empty() : Optional.ofNullable(m.get(name.toLowerCase()));
        }

        public Map<Long, List<String>> snapshotNames() {
            Map<Long, List<String>> out = new ConcurrentHashMap<>();
            byNetwork.forEach((netId, m) -> out.put(netId, new ArrayList<>(m.keySet())));
            return out;
        }
    }
}
