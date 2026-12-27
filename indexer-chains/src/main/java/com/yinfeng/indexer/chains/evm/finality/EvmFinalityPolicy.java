package com.yinfeng.indexer.chains.evm.finality;

import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

/**
 * EVM 最终性、parentHash 连续性与 Reorg 最大回滚深度安全阀。
 * EVM finality, parentHash continuity, and max-reorg-depth safety valve.
 */
public class EvmFinalityPolicy implements ChainPorts.FinalityPolicy {
    private final long confirmations;
    private final boolean useFinalizedHead;
    private final long maxReorgDepth;

    public EvmFinalityPolicy(long confirmations, boolean useFinalizedHead, long maxReorgDepth) {
        this.confirmations = Math.max(0, confirmations);
        this.useFinalizedHead = useFinalizedHead;
        this.maxReorgDepth = maxReorgDepth <= 0 ? 64 : maxReorgDepth;
    }

    @Override
    public long safeHead(ChainPorts.ChainAdapter adapter) {
        if (useFinalizedHead && adapter instanceof ChainPorts.FinalizedHeightProvider fp) {
            return fp.finalizedHeight();
        }
        long latest = adapter.latestHeight();
        return Math.max(0L, latest - confirmations);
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
                    "reorg depth " + depth + " exceeds max_reorg_depth=" + maxReorgDepth
                            + " (tip=" + localTip + ", fork=" + forkBlock + ")");
        }
    }
}
