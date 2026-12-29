package com.yinfeng.indexer.app.transfer;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.yinfeng.indexer.core.model.CoreModels.StoredTransfer;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TransferPage(List<Item> items, Long nextCursorBlock, Long nextCursorId) {
    public record Item(long id, String taskKey, long blockHeight, String txHash, String eventIndex,
                       String tokenAddress, @JsonInclude(JsonInclude.Include.NON_EMPTY) String tokenSymbol,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Integer tokenDecimals,
                       String fromAddress, String toAddress, String amountRaw, String transferType,
                       String decoderName, String decoderVersion) {
        static Item from(StoredTransfer row) {
            var tr = row.transfer();
            return new Item(row.id(), row.taskKey(), tr.blockHeight(), tr.txHash(), tr.eventIndex(),
                    tr.tokenAddress(), tr.tokenSymbol(), tr.tokenDecimals() > 0 ? tr.tokenDecimals() : null,
                    tr.fromAddress(), tr.toAddress(), tr.amount() == null ? "0" : tr.amount().toString(),
                    tr.transferType().value(), tr.decoderName(), tr.decoderVersion());
        }
    }

    static TransferPage from(List<StoredTransfer> rows) {
        if (rows.isEmpty()) return new TransferPage(List.of(), null, null);
        var last = rows.getLast();
        return new TransferPage(rows.stream().map(Item::from).toList(), last.transfer().blockHeight(), last.id());
    }

    @JsonProperty
    public int count() {
        return items.size();
    }
}
