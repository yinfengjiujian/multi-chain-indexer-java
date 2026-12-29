package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.storage.postgres.entity.ChainNetworkEntity;
import com.yinfeng.indexer.storage.postgres.entity.IndexerCursorEntity;
import com.yinfeng.indexer.storage.postgres.mapper.ChainNetworkMapper;
import com.yinfeng.indexer.storage.postgres.mapper.IndexerCursorMapper;
import com.yinfeng.indexer.storage.postgres.mapper.IngestXmlMapper;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class PostgresQueryStore implements StorePorts.QueryStore {
    private final IngestXmlMapper xml;
    private final ChainNetworkMapper networkMapper;
    private final IndexerCursorMapper cursorMapper;

    public PostgresQueryStore(
            IngestXmlMapper xml,
            ChainNetworkMapper networkMapper,
            IndexerCursorMapper cursorMapper) {
        this.xml = xml;
        this.networkMapper = networkMapper;
        this.cursorMapper = cursorMapper;
    }

    @Override
    public List<CoreModels.NetworkInfo> listNetworks() {
        return networkMapper.selectList(
                        new LambdaQueryWrapper<ChainNetworkEntity>()
                                .orderByAsc(ChainNetworkEntity::getId))
                .stream()
                .map(e -> new CoreModels.NetworkInfo(
                        e.getId(),
                        ChainConstants.ChainType.fromValue(e.getChainType()),
                        e.getNetwork(),
                        e.getNativeChainId(),
                        e.getGenesisHash() == null ? "" : e.getGenesisHash(),
                        Boolean.TRUE.equals(e.getIsEnabled())))
                .toList();
    }

    @Override
    public CoreModels.CursorTip getNetworkCursor(long chainNetworkId) {
        IndexerCursorEntity c = cursorMapper.selectOne(
                new LambdaQueryWrapper<IndexerCursorEntity>()
                        .eq(IndexerCursorEntity::getChainNetworkId, chainNetworkId)
                        .orderByAsc(IndexerCursorEntity::getLastScannedHeight)
                        .last("LIMIT 1"));
        if (c == null) {
            return new CoreModels.CursorTip(0L, "", false);
        }
        return new CoreModels.CursorTip(c.getLastScannedHeight(), c.getLastBlockHash(), true);
    }

    @Override
    public List<CoreModels.TaskOverview> listTaskOverviews(long chainNetworkId) {
        // 复杂点：indexer_task LEFT JOIN indexer_cursor。
        List<Map<String, Object>> rows = xml.selectTaskOverviews(chainNetworkId);
        List<CoreModels.TaskOverview> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            out.add(new CoreModels.TaskOverview(
                    asStr(r.get("task_key")),
                    asStr(r.get("decoder_name")),
                    asStr(r.get("decoder_version")),
                    asStr(r.get("scope_name")),
                    Boolean.TRUE.equals(r.get("is_enabled")),
                    asLong(r.get("start_height")),
                    asLong(r.get("last_scanned_height")),
                    asStr(r.get("last_block_hash")),
                    asLong(r.get("reorg_events"))
            ));
        }
        return out;
    }

    @Override
    public List<CoreModels.StoredTransfer> listDecodedTransfers(CoreModels.DecodedTransferFilter f) {
        // 复杂点：chain_transfer JOIN chain_token + Keyset 元组 (block_number, id) < (?, ?)。
        int limit = (f.limit() <= 0 || f.limit() > 200) ? 50 : f.limit();
        List<Map<String, Object>> rows = xml.selectTransfersKeyset(
                f.chainNetworkId(), f.taskKey(), f.tokenAddress(), f.address(),
                f.hasCursor(), f.cursorBlock(), f.cursorId(), limit);
        List<CoreModels.StoredTransfer> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            String amountStr = asStr(r.get("amount_raw"));
            BigInteger amount = amountStr.isEmpty() ? BigInteger.ZERO : new BigInteger(amountStr);
            CoreModels.DecodedTransfer tr = new CoreModels.DecodedTransfer(
                    f.chainNetworkId(),
                    asLong(r.get("block_number")),
                    "",
                    asStr(r.get("tx_hash")),
                    0,
                    asStr(r.get("event_index")),
                    asStr(r.get("contract_address")),
                    asStr(r.get("symbol")),
                    (int) asLong(r.get("decimals")),
                    asStr(r.get("from_address")),
                    asStr(r.get("to_address")),
                    amount,
                    ChainConstants.TransferType.valueOf(asStr(r.get("transfer_type"))),
                    asStr(r.get("decoder_name")),
                    asStr(r.get("decoder_version"))
            );
            out.add(new CoreModels.StoredTransfer(asLong(r.get("id")), asStr(r.get("task_key")), tr));
        }
        return out;
    }

    private static long asLong(Object o) {
        if (o == null) return 0L;
        if (o instanceof Number n) return n.longValue();
        return Long.parseLong(o.toString());
    }

    private static String asStr(Object o) { return o == null ? "" : o.toString(); }
}
