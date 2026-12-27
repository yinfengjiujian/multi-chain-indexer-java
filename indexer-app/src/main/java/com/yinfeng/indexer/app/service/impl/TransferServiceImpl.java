package com.yinfeng.indexer.app.service.impl;

import com.yinfeng.indexer.app.bootstrap.IndexerBootstrap;
import com.yinfeng.indexer.app.config.StoreConfiguration;
import com.yinfeng.indexer.app.service.ChainQueryService;
import com.yinfeng.indexer.app.service.TransferService;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.util.AddressUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 转账流水 Keyset 分页查询实现类（金额统一以十进制字符串返回，防 JS 精度丢失）。
 * Default implementation of TransferService returning exact decimal amountRaw strings.
 */
@Service
public class TransferServiceImpl implements TransferService {
    private final ChainQueryService chainQueryService;
    private final StoreConfiguration.StoreBundle stores;

    public TransferServiceImpl(ChainQueryService chainQueryService, StoreConfiguration.StoreBundle stores) {
        this.chainQueryService = chainQueryService;
        this.stores = stores;
    }

    @Override
    public Map<String, Object> listTransfers(String networkKey, String taskKey, String address, String token,
                                             String cursorBlockRaw, String cursorIdRaw, int limit) {
        IndexerBootstrap.NetworkTarget target = chainQueryService.requireNetwork(networkKey);
        boolean hasCursor = false;
        long cb = 0, cid = 0;
        if ((cursorBlockRaw != null && !cursorBlockRaw.isBlank()) || (cursorIdRaw != null && !cursorIdRaw.isBlank())) {
            try {
                cb = Long.parseLong(cursorBlockRaw.trim());
                cid = Long.parseLong(cursorIdRaw.trim());
                hasCursor = true;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("invalid keyset cursor");
            }
        }
        List<CoreModels.StoredTransfer> rows = stores.query().listDecodedTransfers(
                new CoreModels.DecodedTransferFilter(
                        target.chainNetworkId(),
                        taskKey == null ? "" : taskKey.trim(),
                        AddressUtils.normalizeQueryAddr(address),
                        AddressUtils.normalizeQueryAddr(token),
                        hasCursor, cb, cid, limit));
        List<Map<String, Object>> items = new ArrayList<>(rows.size());
        for (CoreModels.StoredTransfer st : rows) {
            CoreModels.DecodedTransfer tr = st.transfer();
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", st.id());
            dto.put("taskKey", st.taskKey());
            dto.put("blockHeight", tr.blockHeight());
            dto.put("txHash", tr.txHash());
            dto.put("eventIndex", tr.eventIndex());
            dto.put("tokenAddress", tr.tokenAddress());
            if (tr.tokenSymbol() != null && !tr.tokenSymbol().isEmpty()) dto.put("tokenSymbol", tr.tokenSymbol());
            if (tr.tokenDecimals() > 0) dto.put("tokenDecimals", tr.tokenDecimals());
            dto.put("fromAddress", tr.fromAddress());
            dto.put("toAddress", tr.toAddress());
            dto.put("amountRaw", tr.amount() == null ? "0" : tr.amount().toString());
            dto.put("transferType", tr.transferType().value());
            dto.put("decoderName", tr.decoderName());
            dto.put("decoderVersion", tr.decoderVersion());
            items.add(dto);
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("items", items);
        resp.put("count", items.size());
        if (!rows.isEmpty()) {
            CoreModels.StoredTransfer last = rows.get(rows.size() - 1);
            resp.put("nextCursorBlock", last.transfer().blockHeight());
            resp.put("nextCursorId", last.id());
        }
        return resp;
    }
}
