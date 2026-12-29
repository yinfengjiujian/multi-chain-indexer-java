package com.yinfeng.indexer.engine.scope;

import com.yinfeng.indexer.chains.evm.planner.EvmPlanner;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.core.util.AddressUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 内置 Scope 实现（full / contract / address / composite）与基于 id 游标的增量热加载器。
 * Built-in scopes and incremental id-cursor hot reloader for AddressScope.
 */
public final class Scopes {
    private Scopes() {}

    public static class FullScope implements ChainPorts.Scope, EvmPlanner.PlanHints {
        @Override public String name() { return "full"; }
        @Override public boolean match(CoreModels.RawEvent event) { return true; }
        @Override public List<String> contractHints() { return List.of(); }
        @Override public List<String> addressHints() { return List.of(); }
    }

    public static class ContractScope implements ChainPorts.Scope, EvmPlanner.PlanHints {
        private final Set<String> contracts;

        public ContractScope(Collection<String> rawContracts) {
            Set<String> s = ConcurrentHashMap.newKeySet();
            if (rawContracts != null) {
                for (String c : rawContracts) {
                    String norm = AddressUtils.normalizeQueryAddr(c);
                    if (!norm.isEmpty()) s.add(norm);
                }
            }
            this.contracts = s;
        }

        @Override public String name() { return "contract"; }

        @Override
        public boolean match(CoreModels.RawEvent ev) {
            if (contracts.isEmpty()) return false;
            return ev.contractAddr() != null && contracts.contains(AddressUtils.normalizeQueryAddr(ev.contractAddr()));
        }

        @Override public List<String> contractHints() { return new ArrayList<>(contracts); }
        @Override public List<String> addressHints() { return List.of(); }
    }

    public static class AddressScope implements ChainPorts.DynamicAddressScope, EvmPlanner.PlanHints {
        private final Set<String> addresses = ConcurrentHashMap.newKeySet();

        public AddressScope(Collection<String> initial) {
            if (initial != null) {
                for (String a : initial) add(a);
            }
        }

        @Override public String name() { return "address"; }

        @Override
        public void add(String address) {
            String norm = AddressUtils.normalizeQueryAddr(address);
            if (!norm.isEmpty()) addresses.add(norm);
        }

        @Override
        public void remove(String address) {
            String norm = AddressUtils.normalizeQueryAddr(address);
            if (!norm.isEmpty()) addresses.remove(norm);
        }

        public int size() {
            return addresses.size();
        }

        @Override
        public boolean match(CoreModels.RawEvent ev) {
            if (addresses.isEmpty() || ev.participants() == null) return false;
            for (String p : ev.participants()) {
                if (addresses.contains(AddressUtils.normalizeQueryAddr(p))) {
                    return true;
                }
            }
            return false;
        }

        @Override public List<String> contractHints() { return List.of(); }
        @Override public List<String> addressHints() { return new ArrayList<>(addresses); }
    }

    public static class CompositeScope implements ChainPorts.Scope, EvmPlanner.PlanHints {
        private final String op; // "AND" or "OR"
        private final List<ChainPorts.Scope> children;

        public CompositeScope(String op, List<ChainPorts.Scope> children) {
            this.op = "OR".equalsIgnoreCase(op) ? "OR" : "AND";
            this.children = children == null ? List.of() : List.copyOf(children);
        }

        public List<ChainPorts.Scope> children() {
            return Collections.unmodifiableList(children);
        }

        @Override public String name() { return "composite"; }

        @Override
        public boolean match(CoreModels.RawEvent ev) {
            if (children.isEmpty()) return true;
            if ("OR".equals(op)) {
                for (ChainPorts.Scope s : children) if (s.match(ev)) return true;
                return false;
            }
            for (ChainPorts.Scope s : children) if (!s.match(ev)) return false;
            return true;
        }

        @Override
        public List<String> contractHints() {
            List<String> out = new ArrayList<>();
            for (ChainPorts.Scope s : children) {
                if (s instanceof EvmPlanner.PlanHints h) out.addAll(h.contractHints());
            }
            return out;
        }

        @Override
        public List<String> addressHints() {
            List<String> out = new ArrayList<>();
            for (ChainPorts.Scope s : children) {
                if (s instanceof EvmPlanner.PlanHints h) out.addAll(h.addressHints());
            }
            return out;
        }
    }

    /** 递归提取所有内嵌的 DynamicAddressScope（用于 AddressReloader 自动绑定）。/ Extracts DynamicAddressScopes recursively. */
    public static List<ChainPorts.DynamicAddressScope> extractAddressScopes(Collection<ChainPorts.Scope> scopes) {
        List<ChainPorts.DynamicAddressScope> out = new ArrayList<>();
        for (ChainPorts.Scope s : scopes) {
            collectAddressScopes(s, out);
        }
        return out;
    }

    private static void collectAddressScopes(ChainPorts.Scope s, List<ChainPorts.DynamicAddressScope> out) {
        if (s instanceof ChainPorts.DynamicAddressScope das) {
            out.add(das);
        } else if (s instanceof CompositeScope cs) {
            for (ChainPorts.Scope child : cs.children()) collectAddressScopes(child, out);
        }
    }

    /**
     * 监听地址增量热加载器（每 10s 按 watched_address.id 游标拉取变更，不中断主采集）。
     * Incremental watched-address hot reloader advancing monotonically by id cursor.
     */
    public static class AddressReloader {
        private final StorePorts.WatchedAddressStore addressStore;
        private final long chainNetworkId;
        private final List<ChainPorts.DynamicAddressScope> targets;
        private final AtomicLong lastId = new AtomicLong(0L);

        public AddressReloader(StorePorts.WatchedAddressStore addressStore, long chainNetworkId,
                               List<ChainPorts.DynamicAddressScope> targets) {
            this.addressStore = addressStore;
            this.chainNetworkId = chainNetworkId;
            this.targets = List.copyOf(targets);
        }

        public int reloadOnce() {
            if (targets.isEmpty()) return 0;
            var updates = addressStore.listWatchedAddressUpdatesSince(chainNetworkId, lastId.get(), 500);
            long maxId = lastId.get();
            for (var wa : updates) {
                for (var scope : targets) {
                    if (wa.enabled()) scope.add(wa.address());
                    else scope.remove(wa.address());
                }
                if (wa.id() > maxId) maxId = wa.id();
            }
            lastId.set(maxId);
            return updates.size();
        }
    }
}
