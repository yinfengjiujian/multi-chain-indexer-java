package com.yinfeng.indexer.chains.tron.planner;

import com.yinfeng.indexer.chains.evm.planner.EvmPlanner;
import com.yinfeng.indexer.chains.tron.decoder.TronDecoders;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 波场查询计划生成器、合并器与固化块最终性策略。
 * TRON query planner, merger, and solidified-head finality policy.
 */
public final class TronSupport {
    private TronSupport() {}

    public static class TronPlanner implements ChainPorts.QueryPlanner, ChainPorts.PlanMerger {
        @Override
        public CoreModels.QueryPlan buildPlan(ChainPorts.Scope scope, long fromHeight, long toHeight) {
            if (scope instanceof EvmPlanner.PlanHints hints) {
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
            boolean trc20FullScan = false;
            Set<String> contracts = new LinkedHashSet<>();
            Set<String> addresses = new LinkedHashSet<>();
            Set<String> topics = new LinkedHashSet<>();
            for (CoreModels.QueryPlan p : plans) {
                from = Math.min(from, p.fromHeight());
                to = Math.max(to, p.toHeight());
                boolean nativeOnly = p.topicsOrTypes() != null
                        && p.topicsOrTypes().size() == 1
                        && TronDecoders.TOPIC_NATIVE_TRX.equals(p.topicsOrTypes().get(0));
                if (p.topicsOrTypes() != null) topics.addAll(p.topicsOrTypes());
                if (!nativeOnly) {
                    if (p.fullScan() || p.contracts() == null || p.contracts().isEmpty()) {
                        trc20FullScan = true;
                    } else {
                        contracts.addAll(p.contracts());
                    }
                }
                if (p.addresses() != null) addresses.addAll(p.addresses());
            }
            return new CoreModels.QueryPlan(from, to, trc20FullScan,
                    trc20FullScan ? List.of() : new ArrayList<>(contracts),
                    new ArrayList<>(addresses), new ArrayList<>(topics));
        }
    }

    public static class TronFinalityPolicy implements ChainPorts.FinalityPolicy {
        private final long confirmations;
        private final boolean useFinalizedHead;
        private final long maxReorgDepth;

        public TronFinalityPolicy(long confirmations, boolean useFinalizedHead, long maxReorgDepth) {
            this.confirmations = Math.max(0, confirmations);
            this.useFinalizedHead = useFinalizedHead;
            this.maxReorgDepth = maxReorgDepth <= 0 ? 64 : maxReorgDepth;
        }

        @Override
        public long safeHead(ChainPorts.ChainAdapter adapter) {
            if (useFinalizedHead && adapter instanceof ChainPorts.FinalizedHeightProvider fp) {
                return fp.finalizedHeight();
            }
            return Math.max(0L, adapter.latestHeight() - confirmations);
        }

        @Override
        public boolean verifyContinuity(CoreModels.RawBlock prev, CoreModels.RawBlock next) {
            if (prev == null || next == null) return true;
            return next.height() == prev.height() + 1 && prev.hash().equalsIgnoreCase(next.parentHash());
        }

        @Override
        public void checkReorgDepth(long localTip, long forkBlock) {
            if (localTip < forkBlock) return;
            long depth = localTip - forkBlock + 1;
            if (depth > maxReorgDepth) {
                throw new IndexerException.ReorgTooDeepException(
                        "TRON reorg depth " + depth + " exceeds max_reorg_depth=" + maxReorgDepth);
            }
        }
    }
}
