package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.core.util.AddressUtils;
import com.yinfeng.indexer.storage.postgres.entity.BackfillJobEntity;
import com.yinfeng.indexer.storage.postgres.entity.ChainBlockEntity;
import com.yinfeng.indexer.storage.postgres.entity.ChainNetworkEntity;
import com.yinfeng.indexer.storage.postgres.entity.ChainTokenEntity;
import com.yinfeng.indexer.storage.postgres.entity.FailedEventEntity;
import com.yinfeng.indexer.storage.postgres.entity.IndexerCursorEntity;
import com.yinfeng.indexer.storage.postgres.entity.SyncGapEntity;
import com.yinfeng.indexer.storage.postgres.entity.WatchedAddressEntity;
import com.yinfeng.indexer.storage.postgres.entity.WebhookDeliveryEntity;
import com.yinfeng.indexer.storage.postgres.entity.WebhookEndpointEntity;
import com.yinfeng.indexer.storage.postgres.mapper.BackfillJobMapper;
import com.yinfeng.indexer.storage.postgres.mapper.ChainBlockMapper;
import com.yinfeng.indexer.storage.postgres.mapper.ChainNetworkMapper;
import com.yinfeng.indexer.storage.postgres.mapper.ChainTokenMapper;
import com.yinfeng.indexer.storage.postgres.mapper.FailedEventMapper;
import com.yinfeng.indexer.storage.postgres.mapper.IndexerCursorMapper;
import com.yinfeng.indexer.storage.postgres.mapper.IngestXmlMapper;
import com.yinfeng.indexer.storage.postgres.mapper.SyncGapMapper;
import com.yinfeng.indexer.storage.postgres.mapper.WatchedAddressMapper;
import com.yinfeng.indexer.storage.postgres.mapper.WebhookDeliveryMapper;
import com.yinfeng.indexer.storage.postgres.mapper.WebhookEndpointMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigInteger;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * PostgreSQL 存储实现：
 * - 单表操作统一使用 MyBatis-Plus Entity + BaseMapper / LambdaQueryWrapper / LambdaUpdateWrapper（不手写 SQL）
 * - 仅高并发 UPSERT RETURNING、双向 alc: 防重、跨表 JOIN 分页、FOR UPDATE SKIP LOCKED、JSONB 入队保留原生 SQL
 *
 * PostgreSQL store using MyBatis-Plus Entity CRUD/Wrappers for all single-table operations,
 * reserving native SQL/XML strictly for complex joins, upserts, dedup, and SKIP LOCKED claiming.
 */
public class PostgresIndexerStore implements
        StorePorts.IngestStore,
        StorePorts.QueryStore,
        StorePorts.AdminStore,
        StorePorts.BackfillStore,
        StorePorts.GapStore,
        StorePorts.TokenMetaStore {

    private final IngestXmlMapper xml;
    private final ChainNetworkMapper networkMapper;
    private final ChainBlockMapper blockMapper;
    private final ChainTokenMapper tokenMapper;
    private final IndexerCursorMapper cursorMapper;
    private final WatchedAddressMapper watchedMapper;
    private final WebhookEndpointMapper webhookEndpointMapper;
    private final WebhookDeliveryMapper webhookDeliveryMapper;
    private final FailedEventMapper failedMapper;
    private final BackfillJobMapper backfillJobMapper;
    private final SyncGapMapper gapMapper;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate txTemplate;
    private final PostgresAdvisoryLockManager lockManager;
    private final ObjectMapper json;

    public PostgresIndexerStore(
            IngestXmlMapper xml,
            ChainNetworkMapper networkMapper,
            ChainBlockMapper blockMapper,
            ChainTokenMapper tokenMapper,
            IndexerCursorMapper cursorMapper,
            WatchedAddressMapper watchedMapper,
            WebhookEndpointMapper webhookEndpointMapper,
            WebhookDeliveryMapper webhookDeliveryMapper,
            FailedEventMapper failedMapper,
            BackfillJobMapper backfillJobMapper,
            SyncGapMapper gapMapper,
            JdbcTemplate jdbc,
            TransactionTemplate txTemplate,
            PostgresAdvisoryLockManager lockManager,
            ObjectMapper json) {
        this.xml = xml;
        this.networkMapper = networkMapper;
        this.blockMapper = blockMapper;
        this.tokenMapper = tokenMapper;
        this.cursorMapper = cursorMapper;
        this.watchedMapper = watchedMapper;
        this.webhookEndpointMapper = webhookEndpointMapper;
        this.webhookDeliveryMapper = webhookDeliveryMapper;
        this.failedMapper = failedMapper;
        this.backfillJobMapper = backfillJobMapper;
        this.gapMapper = gapMapper;
        this.jdbc = jdbc;
        this.txTemplate = txTemplate;
        this.lockManager = lockManager;
        this.json = json;
    }

    @Override
    public StorePorts.AdvisoryLock acquireAdvisoryLock(long lockKey) {
        return lockManager.acquire(lockKey);
    }

    // ==================== Network & Task ====================

    @Override
    public long ensureNetwork(CoreModels.NetworkIdentity id) {
        ChainNetworkEntity existing = networkMapper.selectOne(
                new LambdaQueryWrapper<ChainNetworkEntity>()
                        .eq(ChainNetworkEntity::getNetwork, id.network()));
        if (existing != null) {
            if (!existing.getChainType().equalsIgnoreCase(id.chainType().value())
                    || !existing.getNativeChainId().equalsIgnoreCase(id.nativeChainId())) {
                throw new IndexerException.NetworkMismatchException(
                        "DB network mismatch for " + id.network() + ": db=(" + existing.getChainType()
                                + "," + existing.getNativeChainId() + "), rpc=(" + id.chainType().value()
                                + "," + id.nativeChainId() + ")");
            }
            return existing.getId();
        }
        ChainNetworkEntity entity = new ChainNetworkEntity();
        entity.setChainType(id.chainType().value());
        entity.setNetwork(id.network());
        entity.setNativeChainId(id.nativeChainId());
        entity.setGenesisHash(id.genesisHash() == null ? "" : id.genesisHash());
        entity.setIsEnabled(true);
        entity.setCreatedAt(OffsetDateTime.now());
        networkMapper.insert(entity);
        return entity.getId();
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
    public void syncTasks(long chainNetworkId, List<CoreModels.TaskSpec> tasks) {
        txTemplate.executeWithoutResult(status -> {
            for (CoreModels.TaskSpec spec : tasks) {
                // 复杂点：PostgreSQL JSONB 强转 + ON CONFLICT 幂等更新，保留 XML SQL。
                String paramsJson = toJson(spec.scopeParams() == null ? Map.of() : spec.scopeParams());
                xml.upsertTask(chainNetworkId, spec.taskKey(), spec.decoderName(), spec.decoderVersion(),
                        spec.scopeName(), paramsJson, spec.startHeight(), spec.enabled());
            }
        });
    }

    // ==================== Cursor & Block (Pure MyBatis-Plus Entity) ====================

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
    public Optional<CoreModels.RawBlock> getRawBlock(long chainNetworkId, long height) {
        ChainBlockEntity b = blockMapper.selectOne(
                new LambdaQueryWrapper<ChainBlockEntity>()
                        .eq(ChainBlockEntity::getChainNetworkId, chainNetworkId)
                        .eq(ChainBlockEntity::getBlockNumber, height)
                        .eq(ChainBlockEntity::getIsCanonical, true)
                        .last("LIMIT 1"));
        if (b == null) {
            return Optional.empty();
        }
        return Optional.of(new CoreModels.RawBlock(
                chainNetworkId, b.getBlockNumber(), b.getBlockHash(), b.getParentHash(),
                b.getBlockTime(), parseFinality(b.getFinalityStatus())));
    }

    // ==================== Atomic Ingest & Rollback (Complex SQL via Mapper XML) ====================

    @Override
    public void saveIngestBatch(long chainNetworkId, List<CoreModels.RawBlock> blocks, List<CoreModels.TaskCommit> commits) {
        txTemplate.executeWithoutResult(status -> saveBatchInternal(chainNetworkId, blocks, commits, true));
    }

    @Override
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
        boolean watchLoaded = false;
        Set<String> watchedSet = Set.of();
        List<Long> endpointIds = List.of();
        String source = updateCursor ? "live" : "backfill";

        for (CoreModels.TaskCommit commit : commits) {
            if (commit.records() != null) {
                for (CoreModels.DecodedRecord rec : commit.records()) {
                    CoreModels.DecodedTransfer tr = rec.transfer();
                    if (tr == null) continue;
                    Long blockId = blockIdByHeight.get(tr.blockHeight());
                    if (blockId == null) {
                        ChainBlockEntity blk = blockMapper.selectOne(new LambdaQueryWrapper<ChainBlockEntity>()
                                .eq(ChainBlockEntity::getChainNetworkId, chainNetworkId)
                                .eq(ChainBlockEntity::getBlockNumber, tr.blockHeight())
                                .eq(ChainBlockEntity::getIsCanonical, true)
                                .last("LIMIT 1"));
                        blockId = blk == null ? null : blk.getId();
                    }
                    if (blockId == null) {
                        throw new IllegalStateException("canonical block not found at height " + tr.blockHeight());
                    }
                    // 复杂点：高并发幂等 UPSERT RETURNING id + 全局双向 alc: 防重 + NUMERIC(78,0)。
                    long txId = xml.upsertTransaction(chainNetworkId, blockId, tr.blockHeight(), tr.txHash(), tr.txIndex());
                    String tokenType = AddressUtils.tokenTypeFromTransfer(chainType, tr.transferType());
                    long tokenId = xml.upsertToken(chainNetworkId, tr.tokenAddress(), tokenType);
                    String amountStr = tr.amount() == null ? "0" : tr.amount().toString();

                    boolean dup = tr.eventIndex().startsWith("alc:")
                            ? xml.existsAlcTupleDup(chainNetworkId, txId, tokenId, tr.fromAddress(), tr.toAddress(), amountStr, tr.transferType().value())
                            : xml.existsCanonicalOrAlcDup(chainNetworkId, txId, tr.eventIndex(), tokenId, tr.fromAddress(), tr.toAddress(), amountStr, tr.transferType().value());
                    if (dup) continue;

                    int rows = xml.insertTransferIgnoreConflict(
                            chainNetworkId, blockId, tr.blockHeight(), txId, tr.txHash(), tokenId, commit.taskKey(),
                            tr.fromAddress(), tr.toAddress(), amountStr, tr.transferType().value(), tr.eventIndex(),
                            tr.decoderName(), tr.decoderVersion());
                    if (rows == 0) continue;
                    insertedCount++;

                    if (!watchLoaded) {
                        watchLoaded = true;
                        List<WatchedAddressEntity> activeWatched = watchedMapper.selectList(
                                new LambdaQueryWrapper<WatchedAddressEntity>()
                                        .eq(WatchedAddressEntity::getChainNetworkId, chainNetworkId)
                                        .eq(WatchedAddressEntity::getIsEnabled, true));
                        if (!activeWatched.isEmpty()) {
                            Set<String> s = new HashSet<>();
                            for (WatchedAddressEntity wa : activeWatched) {
                                String norm = AddressUtils.normalizeQueryAddr(wa.getAddress());
                                if (!norm.isEmpty()) s.add(norm);
                            }
                            watchedSet = s;
                            // 复杂点：PG TEXT[] 数组谓词 cardinality(events)=0 OR 'transfer'=ANY(events)。
                            List<Long> eps = xml.selectTransferWebhookEndpointIds(chainNetworkId);
                            endpointIds = eps == null ? List.of() : eps;
                        }
                    }
                    if (!watchedSet.isEmpty() && !endpointIds.isEmpty()) {
                        String matched = matchWatched(watchedSet, tr.fromAddress(), tr.toAddress());
                        if (matched != null) {
                            enqueueTransferWebhooks(chainNetworkId, commit.taskKey(), source, matched, amountStr, tr, endpointIds);
                        }
                    }
                }
            }
            if (updateCursor) {
                xml.upsertCursor(chainNetworkId, commit.taskKey(), commit.lastBlock(), commit.lastHash());
            }
        }
        return insertedCount;
    }

    private String matchWatched(Set<String> watched, String from, String to) {
        String nf = AddressUtils.normalizeQueryAddr(from);
        if (!nf.isEmpty() && watched.contains(nf)) return nf;
        String nt = AddressUtils.normalizeQueryAddr(to);
        if (!nt.isEmpty() && watched.contains(nt)) return nt;
        return null;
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

    @Override
    public void rollbackNetworkFrom(long chainNetworkId, long fromHeight) {
        txTemplate.executeWithoutResult(status -> {
            blockMapper.delete(new LambdaQueryWrapper<ChainBlockEntity>()
                    .eq(ChainBlockEntity::getChainNetworkId, chainNetworkId)
                    .ge(ChainBlockEntity::getBlockNumber, fromHeight));
            if (fromHeight <= 0) {
                cursorMapper.delete(new LambdaQueryWrapper<IndexerCursorEntity>()
                        .eq(IndexerCursorEntity::getChainNetworkId, chainNetworkId));
                return;
            }
            ChainBlockEntity prev = blockMapper.selectOne(new LambdaQueryWrapper<ChainBlockEntity>()
                    .eq(ChainBlockEntity::getChainNetworkId, chainNetworkId)
                    .eq(ChainBlockEntity::getBlockNumber, fromHeight - 1)
                    .eq(ChainBlockEntity::getIsCanonical, true)
                    .last("LIMIT 1"));
            if (prev == null) {
                cursorMapper.delete(new LambdaQueryWrapper<IndexerCursorEntity>()
                        .eq(IndexerCursorEntity::getChainNetworkId, chainNetworkId));
                return;
            }
            // 原子递增 reorg_events。
            xml.rewindCursors(chainNetworkId, fromHeight - 1, prev.getBlockHash());
        });
    }

    // ==================== Multi-table JOIN Queries (XML SQL required) ====================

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

    // ==================== WatchedAddress (Pure MyBatis-Plus Entity) ====================

    @Override
    public List<PlatformModels.WatchedAddress> listWatchedAddresses(long chainNetworkId) {
        return watchedMapper.selectList(new LambdaQueryWrapper<WatchedAddressEntity>()
                        .eq(WatchedAddressEntity::getChainNetworkId, chainNetworkId)
                        .orderByAsc(WatchedAddressEntity::getId))
                .stream().map(PostgresIndexerStore::toWatchedModel).toList();
    }

    @Override
    public List<PlatformModels.WatchedAddress> listWatchedAddressUpdatesSince(long chainNetworkId, long lastId, int limit) {
        int lim = limit <= 0 || limit > 1000 ? 500 : limit;
        return watchedMapper.selectList(new LambdaQueryWrapper<WatchedAddressEntity>()
                        .eq(WatchedAddressEntity::getChainNetworkId, chainNetworkId)
                        .gt(WatchedAddressEntity::getId, lastId)
                        .orderByAsc(WatchedAddressEntity::getId)
                        .last("LIMIT " + lim))
                .stream().map(PostgresIndexerStore::toWatchedModel).toList();
    }

    @Override
    public PlatformModels.WatchedAddress createWatchedAddress(long chainNetworkId, String address, String label, boolean enabled) {
        String norm = AddressUtils.normalizeQueryAddr(address);
        String lbl = label == null ? "" : label.trim();
        WatchedAddressEntity existing = watchedMapper.selectOne(new LambdaQueryWrapper<WatchedAddressEntity>()
                .eq(WatchedAddressEntity::getChainNetworkId, chainNetworkId)
                .eq(WatchedAddressEntity::getAddress, norm));
        if (existing != null) {
            existing.setLabel(lbl);
            existing.setIsEnabled(enabled);
            existing.setUpdatedAt(OffsetDateTime.now());
            watchedMapper.updateById(existing);
            return toWatchedModel(existing);
        }
        WatchedAddressEntity entity = new WatchedAddressEntity();
        entity.setChainNetworkId(chainNetworkId);
        entity.setAddress(norm);
        entity.setLabel(lbl);
        entity.setIsEnabled(enabled);
        entity.setCreatedAt(OffsetDateTime.now());
        entity.setUpdatedAt(OffsetDateTime.now());
        watchedMapper.insert(entity);
        return toWatchedModel(entity);
    }

    @Override
    public PlatformModels.WatchedAddress updateWatchedAddress(long chainNetworkId, long id, String label, Boolean enabled) {
        WatchedAddressEntity e = watchedMapper.selectOne(new LambdaQueryWrapper<WatchedAddressEntity>()
                .eq(WatchedAddressEntity::getChainNetworkId, chainNetworkId)
                .eq(WatchedAddressEntity::getId, id));
        if (e == null) throw new IndexerException.NotFoundException("watched address not found: " + id);
        if (label != null) e.setLabel(label.trim());
        if (enabled != null) e.setIsEnabled(enabled);
        e.setUpdatedAt(OffsetDateTime.now());
        watchedMapper.updateById(e);
        return toWatchedModel(e);
    }

    @Override
    public void deleteWatchedAddress(long chainNetworkId, long id) {
        int rows = watchedMapper.delete(new LambdaQueryWrapper<WatchedAddressEntity>()
                .eq(WatchedAddressEntity::getChainNetworkId, chainNetworkId)
                .eq(WatchedAddressEntity::getId, id));
        if (rows == 0) throw new IndexerException.NotFoundException("watched address not found: " + id);
    }

    // ==================== WebhookEndpoint (Pure MyBatis-Plus Entity + PgStringArrayTypeHandler) ====================

    @Override
    public List<PlatformModels.WebhookEndpoint> listWebhookEndpoints(long chainNetworkId) {
        return webhookEndpointMapper.selectList(new LambdaQueryWrapper<WebhookEndpointEntity>()
                        .eq(WebhookEndpointEntity::getChainNetworkId, chainNetworkId)
                        .orderByAsc(WebhookEndpointEntity::getId))
                .stream().map(PostgresIndexerStore::toEndpointModel).toList();
    }

    @Override
    public PlatformModels.WebhookEndpoint createWebhookEndpoint(PlatformModels.WebhookEndpoint ep) {
        List<String> evs = ep.events() == null ? List.of() : ep.events();
        String name = ep.name().trim();
        WebhookEndpointEntity existing = webhookEndpointMapper.selectOne(new LambdaQueryWrapper<WebhookEndpointEntity>()
                .eq(WebhookEndpointEntity::getChainNetworkId, ep.chainNetworkId())
                .eq(WebhookEndpointEntity::getName, name));
        if (existing != null) {
            existing.setUrl(ep.url().trim());
            existing.setSecretEnvKey(ep.secretEnvKey() == null ? "" : ep.secretEnvKey().trim());
            existing.setEvents(evs);
            existing.setIsEnabled(ep.enabled());
            existing.setUpdatedAt(OffsetDateTime.now());
            webhookEndpointMapper.updateById(existing);
            return toEndpointModel(existing);
        }
        WebhookEndpointEntity entity = new WebhookEndpointEntity();
        entity.setChainNetworkId(ep.chainNetworkId());
        entity.setName(name);
        entity.setUrl(ep.url().trim());
        entity.setSecretEnvKey(ep.secretEnvKey() == null ? "" : ep.secretEnvKey().trim());
        entity.setEvents(evs);
        entity.setIsEnabled(ep.enabled());
        entity.setCreatedAt(OffsetDateTime.now());
        entity.setUpdatedAt(OffsetDateTime.now());
        webhookEndpointMapper.insert(entity);
        return toEndpointModel(entity);
    }

    @Override
    public PlatformModels.WebhookEndpoint updateWebhookEndpoint(long chainNetworkId, long id, String url,
                                                                String secretEnvKey, List<String> events, Boolean enabled) {
        WebhookEndpointEntity e = webhookEndpointMapper.selectOne(new LambdaQueryWrapper<WebhookEndpointEntity>()
                .eq(WebhookEndpointEntity::getChainNetworkId, chainNetworkId)
                .eq(WebhookEndpointEntity::getId, id));
        if (e == null) throw new IndexerException.NotFoundException("webhook endpoint not found: " + id);
        if (url != null) e.setUrl(url.trim());
        if (secretEnvKey != null) e.setSecretEnvKey(secretEnvKey.trim());
        if (events != null) e.setEvents(events);
        if (enabled != null) e.setIsEnabled(enabled);
        e.setUpdatedAt(OffsetDateTime.now());
        webhookEndpointMapper.updateById(e);
        return toEndpointModel(e);
    }

    @Override
    public void deleteWebhookEndpoint(long chainNetworkId, long id) {
        int rows = webhookEndpointMapper.delete(new LambdaQueryWrapper<WebhookEndpointEntity>()
                .eq(WebhookEndpointEntity::getChainNetworkId, chainNetworkId)
                .eq(WebhookEndpointEntity::getId, id));
        if (rows == 0) throw new IndexerException.NotFoundException("webhook endpoint not found: " + id);
    }

    // ==================== WebhookDelivery (JOIN query uses SQL; single-table updates use MyBatis-Plus) ====================

    @Override
    public List<PlatformModels.WebhookDelivery> listWebhookDeliveries(long chainNetworkId, String status, int limit) {
        int lim = limit <= 0 || limit > 200 ? 50 : limit;
        // 复杂点：webhook_delivery JOIN webhook_endpoint 读取端点 name/url/secret_env_key。
        if (status != null && !status.isBlank()) {
            return jdbc.query("""
                    SELECT d.id, d.endpoint_id, d.chain_network_id, e.name, e.url, e.secret_env_key,
                           d.task_key, d.event_id, d.payload::text, d.status, d.attempt_count,
                           d.last_http_status, d.last_error, d.next_retry_at, d.created_at, d.updated_at
                    FROM webhook_delivery d JOIN webhook_endpoint e ON e.id = d.endpoint_id
                    WHERE d.chain_network_id = ? AND d.status = ?
                    ORDER BY d.id DESC LIMIT ?
                    """, PostgresIndexerStore::mapDeliveryRow, chainNetworkId, status.trim(), lim);
        }
        return jdbc.query("""
                SELECT d.id, d.endpoint_id, d.chain_network_id, e.name, e.url, e.secret_env_key,
                       d.task_key, d.event_id, d.payload::text, d.status, d.attempt_count,
                       d.last_http_status, d.last_error, d.next_retry_at, d.created_at, d.updated_at
                FROM webhook_delivery d JOIN webhook_endpoint e ON e.id = d.endpoint_id
                WHERE d.chain_network_id = ?
                ORDER BY d.id DESC LIMIT ?
                """, PostgresIndexerStore::mapDeliveryRow, chainNetworkId, lim);
    }

    @Override
    public List<PlatformModels.WebhookDelivery> listDueWebhookDeliveries(int limit) {
        int lim = limit <= 0 || limit > 200 ? 50 : limit;
        // 复杂点：联表查询启用中的端点及到期投递任务。
        return jdbc.query("""
                SELECT d.id, d.endpoint_id, d.chain_network_id, e.name, e.url, e.secret_env_key,
                       d.task_key, d.event_id, d.payload::text, d.status, d.attempt_count,
                       d.last_http_status, d.last_error, d.next_retry_at, d.created_at, d.updated_at
                FROM webhook_delivery d JOIN webhook_endpoint e ON e.id = d.endpoint_id
                WHERE e.is_enabled = TRUE
                  AND d.status IN ('pending', 'retrying')
                  AND (d.next_retry_at IS NULL OR d.next_retry_at <= NOW())
                ORDER BY d.id ASC LIMIT ?
                """, PostgresIndexerStore::mapDeliveryRow, lim);
    }

    @Override
    public void updateWebhookDeliveryResult(long id, String status, int attemptCount, int httpStatus,
                                            String lastError, Instant nextRetryAt) {
        webhookDeliveryMapper.update(null, new LambdaUpdateWrapper<WebhookDeliveryEntity>()
                .eq(WebhookDeliveryEntity::getId, id)
                .set(WebhookDeliveryEntity::getStatus, status)
                .set(WebhookDeliveryEntity::getAttemptCount, attemptCount)
                .set(WebhookDeliveryEntity::getLastHttpStatus, httpStatus)
                .set(WebhookDeliveryEntity::getLastError, lastError == null ? "" : lastError)
                .set(WebhookDeliveryEntity::getNextRetryAt, toOffsetDateTime(nextRetryAt))
                .set(WebhookDeliveryEntity::getUpdatedAt, OffsetDateTime.now()));
    }

    @Override
    public void retryWebhookDelivery(long chainNetworkId, long id) {
        int rows = webhookDeliveryMapper.update(null, new LambdaUpdateWrapper<WebhookDeliveryEntity>()
                .eq(WebhookDeliveryEntity::getChainNetworkId, chainNetworkId)
                .eq(WebhookDeliveryEntity::getId, id)
                .set(WebhookDeliveryEntity::getStatus, "pending")
                .set(WebhookDeliveryEntity::getNextRetryAt, null)
                .set(WebhookDeliveryEntity::getLastError, "")
                .set(WebhookDeliveryEntity::getUpdatedAt, OffsetDateTime.now()));
        if (rows == 0) throw new IndexerException.NotFoundException("webhook delivery not found: " + id);
    }

    // ==================== FailedEvent (Pure MyBatis-Plus Entity) ====================

    @Override
    public List<PlatformModels.FailedEvent> listFailedEvents(long chainNetworkId, String status, int limit) {
        int lim = limit <= 0 || limit > 200 ? 50 : limit;
        LambdaQueryWrapper<FailedEventEntity> qw = new LambdaQueryWrapper<FailedEventEntity>()
                .eq(FailedEventEntity::getChainNetworkId, chainNetworkId);
        if (status != null && !status.isBlank()) {
            qw.eq(FailedEventEntity::getStatus, status.trim());
        }
        qw.orderByDesc(FailedEventEntity::getId).last("LIMIT " + lim);
        return failedMapper.selectList(qw).stream().map(e -> new PlatformModels.FailedEvent(
                e.getId(), e.getChainNetworkId(), e.getTaskKey(), e.getBlockNumber(), e.getTxHash(), e.getEventIndex(),
                e.getDecoderName(), e.getDecoderVersion(), e.getErrorMessage(), "{}", e.getStatus(),
                e.getRetryCount() == null ? 0 : e.getRetryCount(),
                toInstant(e.getCreatedAt()), toInstant(e.getUpdatedAt())
        )).toList();
    }

    @Override
    public void updateFailedEventStatus(long chainNetworkId, long id, String status) {
        int rows = failedMapper.update(null, new LambdaUpdateWrapper<FailedEventEntity>()
                .eq(FailedEventEntity::getChainNetworkId, chainNetworkId)
                .eq(FailedEventEntity::getId, id)
                .set(FailedEventEntity::getStatus, status)
                .set(FailedEventEntity::getUpdatedAt, OffsetDateTime.now()));
        if (rows == 0) throw new IndexerException.NotFoundException("failed event not found: " + id);
    }

    // ==================== BackfillJob (Pure MyBatis-Plus Entity; claimNext uses SKIP LOCKED SQL) ====================

    @Override
    public PlatformModels.BackfillJob createBackfillJob(PlatformModels.BackfillJob job) {
        BackfillJobEntity e = new BackfillJobEntity();
        e.setChainNetworkId(job.chainNetworkId());
        e.setMode(job.mode());
        e.setTaskKey(job.taskKey());
        e.setAddresses(job.addresses() == null ? List.of() : job.addresses());
        e.setCategories(job.categories() == null ? List.of() : job.categories());
        e.setFromHeight(job.fromHeight());
        e.setToHeight(job.toHeight());
        e.setFromTime(toOffsetDateTime(job.fromTime()));
        e.setToTime(toOffsetDateTime(job.toTime()));
        e.setCurrentHeight(job.fromHeight());
        e.setPageKey("");
        e.setStatus("pending");
        e.setScannedCount(0L);
        e.setInsertedCount(0L);
        e.setLastError("");
        e.setCreatedAt(OffsetDateTime.now());
        e.setUpdatedAt(OffsetDateTime.now());
        backfillJobMapper.insert(e);
        return toBackfillModel(e);
    }

    @Override
    public List<PlatformModels.BackfillJob> listBackfillJobs(long chainNetworkId, String mode, String status, int limit) {
        int lim = limit <= 0 || limit > 200 ? 50 : limit;
        LambdaQueryWrapper<BackfillJobEntity> qw = new LambdaQueryWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getChainNetworkId, chainNetworkId);
        if (mode != null && !mode.isBlank()) qw.eq(BackfillJobEntity::getMode, mode.trim());
        if (status != null && !status.isBlank()) qw.eq(BackfillJobEntity::getStatus, status.trim());
        qw.orderByDesc(BackfillJobEntity::getId).last("LIMIT " + lim);
        return backfillJobMapper.selectList(qw).stream().map(PostgresIndexerStore::toBackfillModel).toList();
    }

    @Override
    public Optional<PlatformModels.BackfillJob> claimNextBackfillJob(long chainNetworkId) {
        // 复杂点：并发抢占任务依赖 PostgreSQL FOR UPDATE SKIP LOCKED 防止双实例抢同一任务。
        List<PlatformModels.BackfillJob> rows = jdbc.query("""
                UPDATE backfill_job
                SET status = 'running', updated_at = NOW()
                WHERE id = (
                    SELECT id FROM backfill_job
                    WHERE chain_network_id = ? AND status = 'pending'
                    ORDER BY id ASC LIMIT 1
                    FOR UPDATE SKIP LOCKED
                )
                RETURNING id, chain_network_id, mode, task_key, addresses, categories, from_height, to_height,
                          from_time, to_time, current_height, page_key, status, scanned_count, inserted_count,
                          last_error, created_at, updated_at
                """, PostgresIndexerStore::mapBackfillRow, chainNetworkId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<PlatformModels.BackfillJob> getBackfillJob(long chainNetworkId, long id) {
        BackfillJobEntity e = backfillJobMapper.selectOne(new LambdaQueryWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getChainNetworkId, chainNetworkId)
                .eq(BackfillJobEntity::getId, id));
        return Optional.ofNullable(e).map(PostgresIndexerStore::toBackfillModel);
    }

    @Override
    public void updateBackfillProgress(long id, long currentHeight, String pageKey, long scannedDelta, long insertedDelta) {
        backfillJobMapper.update(null, new LambdaUpdateWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getId, id)
                .set(BackfillJobEntity::getCurrentHeight, currentHeight)
                .set(BackfillJobEntity::getPageKey, pageKey == null ? "" : pageKey)
                .setSql("scanned_count = scanned_count + " + scannedDelta)
                .setSql("inserted_count = inserted_count + " + insertedDelta)
                .set(BackfillJobEntity::getUpdatedAt, OffsetDateTime.now()));
    }

    @Override
    public void finishBackfillJob(long id, ChainConstants.BackfillStatus status, String lastError) {
        backfillJobMapper.update(null, new LambdaUpdateWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getId, id)
                .ne(BackfillJobEntity::getStatus, "cancelled")
                .set(BackfillJobEntity::getStatus, status.value())
                .set(BackfillJobEntity::getLastError, lastError == null ? "" : lastError)
                .set(BackfillJobEntity::getUpdatedAt, OffsetDateTime.now()));
    }

    @Override
    public void cancelBackfillJob(long chainNetworkId, long id) {
        int rows = backfillJobMapper.update(null, new LambdaUpdateWrapper<BackfillJobEntity>()
                .eq(BackfillJobEntity::getChainNetworkId, chainNetworkId)
                .eq(BackfillJobEntity::getId, id)
                .in(BackfillJobEntity::getStatus, "pending", "running")
                .set(BackfillJobEntity::getStatus, "cancelled")
                .set(BackfillJobEntity::getUpdatedAt, OffsetDateTime.now()));
        if (rows == 0) throw new IndexerException.NotFoundException("backfill job not cancellable or not found: " + id);
    }

    // ==================== SyncGap (Pure MyBatis-Plus Entity) ====================

    @Override
    public PlatformModels.SyncGap recordSyncGap(PlatformModels.SyncGap gap) {
        SyncGapEntity existing = gapMapper.selectOne(new LambdaQueryWrapper<SyncGapEntity>()
                .eq(SyncGapEntity::getChainNetworkId, gap.chainNetworkId())
                .eq(SyncGapEntity::getFromHeight, gap.fromHeight())
                .eq(SyncGapEntity::getToHeight, gap.toHeight()));
        if (existing != null) {
            existing.setReason(gap.reason() == null ? "" : gap.reason());
            existing.setUpdatedAt(OffsetDateTime.now());
            gapMapper.updateById(existing);
            return toGapModel(existing);
        }
        SyncGapEntity e = new SyncGapEntity();
        e.setChainNetworkId(gap.chainNetworkId());
        e.setFromHeight(gap.fromHeight());
        e.setToHeight(gap.toHeight());
        e.setReason(gap.reason() == null ? "" : gap.reason());
        e.setStatus(gap.status() == null ? "open" : gap.status());
        e.setBackfillJobId(gap.backfillJobId());
        e.setCreatedAt(OffsetDateTime.now());
        e.setUpdatedAt(OffsetDateTime.now());
        gapMapper.insert(e);
        return toGapModel(e);
    }

    @Override
    public List<PlatformModels.SyncGap> listSyncGaps(long chainNetworkId, String status, int limit) {
        int lim = limit <= 0 || limit > 200 ? 50 : limit;
        LambdaQueryWrapper<SyncGapEntity> qw = new LambdaQueryWrapper<SyncGapEntity>()
                .eq(SyncGapEntity::getChainNetworkId, chainNetworkId);
        if (status != null && !status.isBlank()) qw.eq(SyncGapEntity::getStatus, status.trim());
        qw.orderByDesc(SyncGapEntity::getFromHeight).last("LIMIT " + lim);
        return gapMapper.selectList(qw).stream().map(PostgresIndexerStore::toGapModel).toList();
    }

    @Override
    public void updateSyncGapStatus(long chainNetworkId, long id, ChainConstants.GapStatus status, Long backfillJobId) {
        LambdaUpdateWrapper<SyncGapEntity> uw = new LambdaUpdateWrapper<SyncGapEntity>()
                .eq(SyncGapEntity::getChainNetworkId, chainNetworkId)
                .eq(SyncGapEntity::getId, id)
                .set(SyncGapEntity::getStatus, status.value())
                .set(SyncGapEntity::getUpdatedAt, OffsetDateTime.now());
        if (backfillJobId != null) {
            uw.set(SyncGapEntity::getBackfillJobId, backfillJobId);
        }
        int rows = gapMapper.update(null, uw);
        if (rows == 0) throw new IndexerException.NotFoundException("sync gap not found: " + id);
    }

    // ==================== TokenMeta (Pure MyBatis-Plus Entity) ====================

    @Override
    public void seedNativeToken(long chainNetworkId, String symbol, String name, int decimals) {
        ChainTokenEntity existing = tokenMapper.selectOne(new LambdaQueryWrapper<ChainTokenEntity>()
                .eq(ChainTokenEntity::getChainNetworkId, chainNetworkId)
                .eq(ChainTokenEntity::getContractAddress, ChainConstants.NATIVE_TOKEN_ADDRESS));
        if (existing != null) {
            existing.setSymbol(symbol);
            existing.setName(name);
            existing.setDecimals(decimals);
            existing.setTokenType("NATIVE");
            existing.setUpdatedAt(OffsetDateTime.now());
            tokenMapper.updateById(existing);
            return;
        }
        ChainTokenEntity e = new ChainTokenEntity();
        e.setChainNetworkId(chainNetworkId);
        e.setContractAddress(ChainConstants.NATIVE_TOKEN_ADDRESS);
        e.setSymbol(symbol);
        e.setName(name);
        e.setDecimals(decimals);
        e.setTokenType("NATIVE");
        e.setCreatedAt(OffsetDateTime.now());
        e.setUpdatedAt(OffsetDateTime.now());
        tokenMapper.insert(e);
    }

    @Override
    public List<PlatformModels.TokenMeta> listPendingTokens(long chainNetworkId, int limit) {
        int lim = limit <= 0 ? 50 : limit;
        return tokenMapper.selectList(new LambdaQueryWrapper<ChainTokenEntity>()
                        .eq(ChainTokenEntity::getChainNetworkId, chainNetworkId)
                        .ne(ChainTokenEntity::getContractAddress, ChainConstants.NATIVE_TOKEN_ADDRESS)
                        .in(ChainTokenEntity::getTokenType, "ERC20", "TRC20")
                        .and(w -> w.eq(ChainTokenEntity::getSymbol, "").or().eq(ChainTokenEntity::getDecimals, 0))
                        .orderByAsc(ChainTokenEntity::getId)
                        .last("LIMIT " + lim))
                .stream()
                .map(e -> new PlatformModels.TokenMeta(
                        e.getId(), e.getChainNetworkId(), e.getContractAddress(),
                        e.getSymbol() == null ? "" : e.getSymbol(),
                        e.getName() == null ? "" : e.getName(),
                        e.getDecimals() == null ? 0 : e.getDecimals(),
                        e.getTokenType()))
                .toList();
    }

    @Override
    public void updateTokenMeta(long id, String symbol, String name, int decimals) {
        tokenMapper.update(null, new LambdaUpdateWrapper<ChainTokenEntity>()
                .eq(ChainTokenEntity::getId, id)
                .set(ChainTokenEntity::getSymbol, symbol == null ? "" : symbol)
                .set(ChainTokenEntity::getName, name == null ? "" : name)
                .set(ChainTokenEntity::getDecimals, decimals)
                .set(ChainTokenEntity::getUpdatedAt, OffsetDateTime.now()));
    }

    // ==================== Converters & Helpers ====================

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    private static PlatformModels.WatchedAddress toWatchedModel(WatchedAddressEntity e) {
        return new PlatformModels.WatchedAddress(e.getId(), e.getChainNetworkId(), e.getAddress(), e.getLabel(),
                Boolean.TRUE.equals(e.getIsEnabled()), toInstant(e.getCreatedAt()), toInstant(e.getUpdatedAt()));
    }

    private static PlatformModels.WebhookEndpoint toEndpointModel(WebhookEndpointEntity e) {
        return new PlatformModels.WebhookEndpoint(e.getId(), e.getChainNetworkId(), e.getName(), e.getUrl(),
                e.getSecretEnvKey() == null ? "" : e.getSecretEnvKey(),
                e.getEvents() == null ? List.of() : e.getEvents(),
                Boolean.TRUE.equals(e.getIsEnabled()), toInstant(e.getCreatedAt()), toInstant(e.getUpdatedAt()));
    }

    private static PlatformModels.BackfillJob toBackfillModel(BackfillJobEntity e) {
        return new PlatformModels.BackfillJob(e.getId(), e.getChainNetworkId(), e.getMode(), e.getTaskKey(),
                e.getAddresses() == null ? List.of() : e.getAddresses(),
                e.getCategories() == null ? List.of() : e.getCategories(),
                e.getFromHeight(), e.getToHeight(), toInstant(e.getFromTime()), toInstant(e.getToTime()),
                e.getCurrentHeight(), e.getPageKey() == null ? "" : e.getPageKey(), e.getStatus(),
                e.getScannedCount() == null ? 0L : e.getScannedCount(),
                e.getInsertedCount() == null ? 0L : e.getInsertedCount(),
                e.getLastError() == null ? "" : e.getLastError(),
                toInstant(e.getCreatedAt()), toInstant(e.getUpdatedAt()));
    }

    private static PlatformModels.SyncGap toGapModel(SyncGapEntity e) {
        return new PlatformModels.SyncGap(e.getId(), e.getChainNetworkId(), e.getFromHeight(), e.getToHeight(),
                e.getReason(), e.getStatus(), e.getBackfillJobId(),
                toInstant(e.getCreatedAt()), toInstant(e.getUpdatedAt()));
    }

    private static PlatformModels.WebhookDelivery mapDeliveryRow(ResultSet rs, int rowNum) throws SQLException {
        return new PlatformModels.WebhookDelivery(
                rs.getLong("id"), rs.getLong("endpoint_id"), rs.getLong("chain_network_id"),
                rs.getString("name"), rs.getString("url"), rs.getString("secret_env_key"),
                rs.getString("task_key"), rs.getString("event_id"), rs.getString("payload"),
                rs.getString("status"), rs.getInt("attempt_count"), rs.getInt("last_http_status"),
                rs.getString("last_error"), toInstant(rs.getTimestamp("next_retry_at")),
                toInstant(rs.getTimestamp("created_at")), toInstant(rs.getTimestamp("updated_at")));
    }

    private static PlatformModels.BackfillJob mapBackfillRow(ResultSet rs, int rowNum) throws SQLException {
        return new PlatformModels.BackfillJob(
                rs.getLong("id"), rs.getLong("chain_network_id"), rs.getString("mode"),
                rs.getString("task_key"), toStringList(rs.getArray("addresses")),
                toStringList(rs.getArray("categories")), rs.getLong("from_height"),
                rs.getLong("to_height"), toInstant(rs.getTimestamp("from_time")),
                toInstant(rs.getTimestamp("to_time")), rs.getLong("current_height"),
                rs.getString("page_key"), rs.getString("status"),
                rs.getLong("scanned_count"), rs.getLong("inserted_count"),
                rs.getString("last_error"), toInstant(rs.getTimestamp("created_at")),
                toInstant(rs.getTimestamp("updated_at")));
    }

    private static List<String> toStringList(Array arr) throws SQLException {
        if (arr == null) return List.of();
        Object raw = arr.getArray();
        return raw instanceof String[] ss ? Arrays.asList(ss) : List.of();
    }

    private static Instant toInstant(Timestamp ts) { return ts == null ? null : ts.toInstant(); }
    private static Instant toInstant(OffsetDateTime odt) { return odt == null ? null : odt.toInstant(); }
    private static OffsetDateTime toOffsetDateTime(Instant i) { return i == null ? null : OffsetDateTime.ofInstant(i, ZoneOffset.UTC); }

    private static long asLong(Object o) {
        if (o == null) return 0L;
        if (o instanceof Number n) return n.longValue();
        return Long.parseLong(o.toString());
    }

    private static String asStr(Object o) { return o == null ? "" : o.toString(); }

    private static ChainConstants.FinalityStatus parseFinality(String raw) {
        for (ChainConstants.FinalityStatus fs : ChainConstants.FinalityStatus.values()) {
            if (fs.value().equalsIgnoreCase(raw)) return fs;
        }
        return ChainConstants.FinalityStatus.CONFIRMED;
    }
}
