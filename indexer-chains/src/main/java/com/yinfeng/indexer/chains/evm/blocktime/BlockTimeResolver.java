package com.yinfeng.indexer.chains.evm.blocktime;

import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;

import java.time.Instant;
import java.util.List;

/**
 * 基于二分查找的区块时间戳 → 区块高度换算器（O(log N) ≈ 24 次区块头查询）。
 * Binary-search timestamp-to-block-height resolver running in O(log N) header lookups.
 */
public class BlockTimeResolver implements ChainPorts.TimeRangeResolver {
    private final ChainPorts.BlockScanner scanner;
    private final ChainPorts.ChainAdapter adapter;

    public BlockTimeResolver(ChainPorts.BlockScanner scanner, ChainPorts.ChainAdapter adapter) {
        this.scanner = scanner;
        this.adapter = adapter;
    }

    @Override
    public long[] resolveTimeRange(Instant fromTime, Instant toTime) {
        long head = adapter.latestHeight();
        long start = fromTime == null ? 0L : findFirstAtOrAfter(fromTime.getEpochSecond(), 1L, head);
        long end = toTime == null ? head : findLastAtOrBefore(toTime.getEpochSecond(), start, head);
        if (end < start) end = start;
        return new long[]{start, end};
    }

    private long findFirstAtOrAfter(long targetTs, long lo, long hi) {
        long l = lo, r = hi, ans = hi;
        while (l <= r) {
            long mid = l + (r - l) / 2;
            List<CoreModels.RawBlock> blks = scanner.fetchBlocks(mid, mid);
            if (blks.isEmpty()) break;
            if (blks.get(0).timestamp() >= targetTs) {
                ans = mid;
                r = mid - 1;
            } else {
                l = mid + 1;
            }
        }
        return ans;
    }

    private long findLastAtOrBefore(long targetTs, long lo, long hi) {
        long l = lo, r = hi, ans = lo;
        while (l <= r) {
            long mid = l + (r - l) / 2;
            List<CoreModels.RawBlock> blks = scanner.fetchBlocks(mid, mid);
            if (blks.isEmpty()) break;
            if (blks.get(0).timestamp() <= targetTs) {
                ans = mid;
                l = mid + 1;
            } else {
                r = mid - 1;
            }
        }
        return ans;
    }
}
