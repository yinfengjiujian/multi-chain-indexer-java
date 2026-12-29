package com.yinfeng.indexer.app.transfer;

import com.yinfeng.indexer.app.chain.NetworkRegistry;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.core.util.AddressUtils;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TransferService {
    private final NetworkRegistry networks;
    private final StorePorts.QueryStore store;

    public TransferService(NetworkRegistry networks, StorePorts.QueryStore store) {
        this.networks = networks;
        this.store = store;
    }

    public TransferPage listTransfers(String networkKey, String taskKey, String address, String token,
                                      String cursorBlockRaw, String cursorIdRaw, int limit) {
        NetworkRegistry.NetworkTarget target = networks.requireNetwork(networkKey);
        boolean hasCursor = (cursorBlockRaw != null && !cursorBlockRaw.isBlank())
                || (cursorIdRaw != null && !cursorIdRaw.isBlank());
        long cursorBlock = 0;
        long cursorId = 0;
        if (hasCursor) {
            if (cursorBlockRaw == null || cursorIdRaw == null) throw new IllegalArgumentException("invalid keyset cursor");
            try {
                cursorBlock = Long.parseLong(cursorBlockRaw.trim());
                cursorId = Long.parseLong(cursorIdRaw.trim());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("invalid keyset cursor");
            }
        }
        List<CoreModels.StoredTransfer> rows = store.listDecodedTransfers(
                new CoreModels.DecodedTransferFilter(
                        target.chainNetworkId(),
                        taskKey == null ? "" : taskKey.trim(),
                        AddressUtils.normalizeQueryAddr(address),
                        AddressUtils.normalizeQueryAddr(token),
                        hasCursor, cursorBlock, cursorId, limit));
        return TransferPage.from(rows);
    }
}
