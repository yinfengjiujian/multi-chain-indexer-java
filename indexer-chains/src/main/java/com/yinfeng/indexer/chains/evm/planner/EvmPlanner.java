package com.yinfeng.indexer.chains.evm.planner;

import com.yinfeng.indexer.chains.evm.decoder.EvmDecoders;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * EVM 查询计划生成与多任务最小并集合并器（原生转账全扫不擦除日志任务的合约白名单）。
 * EVM query planner and merger preserving contract allowlists alongside native transfer tasks.
 */
public class EvmPlanner implements ChainPorts.QueryPlanner, ChainPorts.PlanMerger {
    /** 由引擎层 Scope 实现可选暴露合约/地址白名单。/ Optional hint interface implemented by contract/address scopes. */
    public interface PlanHints {
        List<String> contractHints();
        List<String> addressHints();
    }

    @Override
    public CoreModels.QueryPlan buildPlan(ChainPorts.Scope scope, long fromHeight, long toHeight) {
        if (scope instanceof PlanHints hints) {
            List<String> c = hints.contractHints();
            List<String> a = hints.addressHints();
            boolean full = c.isEmpty() && a.isEmpty();
            return new CoreModels.QueryPlan(fromHeight, toHeight, full, c, a, List.of());
        }
        return new CoreModels.QueryPlan(fromHeight, toHeight, true, List.of(), List.of(), List.of());
    }

    @Override
    public CoreModels.QueryPlan merge(List<CoreModels.QueryPlan> plans) {
        if (plans == null || plans.isEmpty()) {
            return new CoreModels.QueryPlan(0, 0, true, List.of(), List.of(), List.of());
        }
        long from = Long.MAX_VALUE;
        long to = Long.MIN_VALUE;
        boolean logFullScan = false;
        Set<String> contracts = new LinkedHashSet<>();
        Set<String> addresses = new LinkedHashSet<>();
        Set<String> topics = new LinkedHashSet<>();
        for (CoreModels.QueryPlan p : plans) {
            from = Math.min(from, p.fromHeight());
            to = Math.max(to, p.toHeight());
            boolean nativeOnly = p.topicsOrTypes() != null
                    && p.topicsOrTypes().size() == 1
                    && EvmDecoders.TOPIC_NATIVE_ETH.equals(p.topicsOrTypes().get(0));
            if (p.topicsOrTypes() != null) topics.addAll(p.topicsOrTypes());
            if (!nativeOnly) {
                if (p.fullScan() || (p.contracts() == null || p.contracts().isEmpty())) {
                    logFullScan = true;
                } else {
                    contracts.addAll(p.contracts());
                }
            }
            if (p.addresses() != null) addresses.addAll(p.addresses());
        }
        return new CoreModels.QueryPlan(
                from, to, logFullScan,
                logFullScan ? List.of() : new ArrayList<>(contracts),
                new ArrayList<>(addresses),
                new ArrayList<>(topics)
        );
    }
}
