package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.util.AddressUtils;
import com.yinfeng.indexer.storage.postgres.entity.ChainNetworkEntity;
import com.yinfeng.indexer.storage.postgres.entity.WatchedAddressEntity;
import com.yinfeng.indexer.storage.postgres.mapper.ChainBlockMapper;
import com.yinfeng.indexer.storage.postgres.mapper.ChainNetworkMapper;
import com.yinfeng.indexer.storage.postgres.mapper.IngestXmlMapper;
import com.yinfeng.indexer.storage.postgres.mapper.WatchedAddressMapper;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PostgresBatchWriter {
    private final IngestXmlMapper xml;
    private final ChainNetworkMapper networkMapper;
    private final ChainBlockMapper blockMapper;
    private final WatchedAddressMapper watchedMapper;
    private final TransactionTemplate txTemplate;
    private final ObjectMapper json;

    public PostgresBatchWriter(
            IngestXmlMapper xml,
            ChainNetworkMapper networkMapper,
            ChainBlockMapper blockMapper,
            WatchedAddressMapper watchedMapper,
            TransactionTemplate txTemplate,
            ObjectMapper json) {
        this.xml = xml;
        this.networkMapper = networkMapper;
        this.blockMapper = blockMapper;
        this.watchedMapper = watchedMapper;
        this.txTemplate = txTemplate;
        this.json = json;
    }

    public void saveIngestBatch(long chainNetworkId, List<CoreModels.RawBlock> blocks, List<CoreModels.TaskCommit> commits) {
        txTemplate.executeWithoutResult(status -> saveBatchInternal(chainNetworkId, blocks, commits, true));
    }

    public long saveBackfillBatch(long chainNetworkId, List<CoreModels.RawBlock> blocks, List<CoreModels.TaskCommit> commits) {
        Long inserted = txTemplate.execute(status -> saveBatchInternal(chainNetworkId, blocks, commits, false));
        return inserted == null ? 0L : inserted;
    }

    private long saveBatchInternal(long chainNetworkId, List<CoreModels.RawBlock> blocks,
                                   List<CoreModels.TaskCommit> commits, boolean updateCursor) {
        ChainNetworkEntity net = networkMapper.selectById(chainNetworkId);
        if (net == null) {
            throw new IllegalStateException("chain_network not found: " + chainNetworkId);
        }
        ChainConstants.ChainType chainType = ChainConstants.ChainType.fromValue(net.getChainType());

        Map<Long, Long> blockIdByHeight = new HashMap<>(blocks.size());
        for (CoreModels.RawBlock b : blocks) {
            // 复杂点：ON CONFLICT (chain_network_id, block_hash) DO UPDATE RETURNING id。
            long blockId = xml.upsertBlock(chainNetworkId, b.height(), b.hash(), b.parentHash(), b.timestamp(), b.finality().value());
            blockIdByHeight.put(b.height(), blockId);
        }

        long insertedCount = 0;
        Subscribers subscribers = null;
        String source = updateCursor ? "live" : "backfill";
        for (var commit : commits) {
            var records = commit.records() == null ? List.<CoreModels.DecodedRecord>of() : commit.records();
            for (var record : records) {
                var transfer = record.transfer();
                if (transfer == null) continue;
                long blockId = resolveBlockId(chainNetworkId, blockIdByHeight, transfer.blockHeight());
                String amount = transfer.amount() == null ? "0" : transfer.amount().toString();
                if (!insertTransfer(chainNetworkId, chainType, blockId, commit.taskKey(), transfer, amount)) continue;
                insertedCount++;

                // 每批首次实际写入时才加载监听配置，避免空批次和重复回放触发查询。
                if (subscribers == null) subscribers = loadSubscribers(chainNetworkId);
                String matched = subscribers.match(transfer);
                if (matched != null) {
                    enqueueTransferWebhooks(chainNetworkId, commit.taskKey(), source, matched, amount,
                            transfer, subscribers.endpointIds());
                }
            }
            if (updateCursor) {
                xml.upsertCursor(chainNetworkId, commit.taskKey(), commit.lastBlock(), commit.lastHash());
            }
        }
        return insertedCount;
    }

    private long resolveBlockId(long networkId, Map<Long, Long> blockIds, long height) {
        Long id = blockIds.get(height);
        if (id != null) return id;
        var block = blockMapper.findCanonical(networkId, height);
        if (block == null) throw new IllegalStateException("canonical block not found at height " + height);
        return block.getId();
    }

    private boolean insertTransfer(long chainNetworkId, ChainConstants.ChainType chainType, long blockId,
                                   String taskKey, CoreModels.DecodedTransfer tr, String amountStr) {
        long txId = xml.upsertTransaction(chainNetworkId, blockId, tr.blockHeight(), tr.txHash(), tr.txIndex());
        String tokenType = AddressUtils.tokenTypeFromTransfer(chainType, tr.transferType());
        long tokenId = xml.upsertToken(chainNetworkId, tr.tokenAddress(), tokenType);

        boolean dup = tr.eventIndex().startsWith("alc:")
                ? xml.existsAlcTupleDup(chainNetworkId, txId, tokenId, tr.fromAddress(), tr.toAddress(), amountStr, tr.transferType().value())
                : xml.existsCanonicalOrAlcDup(chainNetworkId, txId, tr.eventIndex(), tokenId, tr.fromAddress(), tr.toAddress(), amountStr, tr.transferType().value());
        if (dup) return false;

        return xml.insertTransferIgnoreConflict(
                chainNetworkId, blockId, tr.blockHeight(), txId, tr.txHash(), tokenId, taskKey,
                tr.fromAddress(), tr.toAddress(), amountStr, tr.transferType().value(), tr.eventIndex(),
                tr.decoderName(), tr.decoderVersion()) > 0;
    }

    private record Subscribers(Set<String> addresses, List<Long> endpointIds) {
        String match(CoreModels.DecodedTransfer transfer) {
            if (addresses.isEmpty() || endpointIds.isEmpty()) return null;
            String from = AddressUtils.normalizeQueryAddr(transfer.fromAddress());
            if (addresses.contains(from)) return from;
            String to = AddressUtils.normalizeQueryAddr(transfer.toAddress());
            return addresses.contains(to) ? to : null;
        }
    }

    private Subscribers loadSubscribers(long networkId) {
        var watched = watchedMapper.selectList(new LambdaQueryWrapper<WatchedAddressEntity>()
                .eq(WatchedAddressEntity::getChainNetworkId, networkId)
                .eq(WatchedAddressEntity::getIsEnabled, true));
        Set<String> addresses = new HashSet<>();
        for (var entry : watched) {
            String address = AddressUtils.normalizeQueryAddr(entry.getAddress());
            if (!address.isEmpty()) addresses.add(address);
        }
        if (addresses.isEmpty()) return new Subscribers(addresses, List.of());
        var endpoints = xml.selectTransferWebhookEndpointIds(networkId);
        return new Subscribers(addresses, endpoints == null ? List.of() : endpoints);
    }

    private void enqueueTransferWebhooks(long networkId, String taskKey, String source, String matchedAddr,
                                         String amountStr, CoreModels.DecodedTransfer tr, List<Long> endpointIds) {
        String eventId = networkId + ":" + tr.txHash() + ":" + tr.eventIndex();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", "transfer");
        payload.put("eventId", eventId);
        payload.put("source", source);
        payload.put("chainNetworkId", networkId);
        payload.put("taskKey", taskKey);
        payload.put("blockHeight", tr.blockHeight());
        payload.put("txHash", tr.txHash());
        payload.put("eventIndex", tr.eventIndex());
        payload.put("transferType", tr.transferType().value());
        payload.put("tokenAddress", tr.tokenAddress());
        payload.put("fromAddress", tr.fromAddress());
        payload.put("toAddress", tr.toAddress());
        payload.put("amount", amountStr);
        payload.put("matchedAddress", matchedAddr);
        payload.put("decoderName", tr.decoderName());
        payload.put("decoderVersion", tr.decoderVersion());
        String payloadJson = toJson(payload);
        for (Long epId : endpointIds) {
            // 复杂点：INSERT ... SELECT ... WHERE NOT EXISTS + JSONB 强转。
            xml.enqueueWebhookDelivery(epId, networkId, taskKey, eventId, payloadJson);
        }
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }
}
