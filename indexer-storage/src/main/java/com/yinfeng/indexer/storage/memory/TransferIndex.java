package com.yinfeng.indexer.storage.memory;

import com.yinfeng.indexer.core.model.ChainConstants.TransferType;
import com.yinfeng.indexer.core.model.CoreModels.DecodedTransfer;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** 单网络转账索引，实时写入和链重组后的索引重建共用同一去重规则。 */
final class TransferIndex {
    private record Event(String txHash, String eventIndex) {}
    private record Tuple(String txHash, String token, String from, String to, BigInteger amount, TransferType type) {}

    private final Set<Event> events = new HashSet<>();
    private final Map<Tuple, Boolean> alchemyByTuple = new HashMap<>();

    boolean add(DecodedTransfer transfer) {
        var tuple = new Tuple(transfer.txHash(), transfer.tokenAddress(), transfer.fromAddress(), transfer.toAddress(),
                transfer.amount() == null ? BigInteger.ZERO : transfer.amount(), transfer.transferType());
        boolean alchemy = transfer.eventIndex().startsWith("alc:");
        // 同一交易可以有多条内容相同的链上日志；仅涉及 Alchemy 时按内容去重。
        Boolean existing = alchemyByTuple.get(tuple);
        if (existing != null && (alchemy || existing)) return false;
        if (!events.add(new Event(transfer.txHash(), transfer.eventIndex()))) return false;
        alchemyByTuple.put(tuple, alchemy);
        return true;
    }
}
