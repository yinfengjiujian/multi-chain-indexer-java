package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.storage.postgres.entity.ChainBlockEntity;
import com.yinfeng.indexer.storage.postgres.entity.ChainNetworkEntity;
import com.yinfeng.indexer.storage.postgres.entity.IndexerCursorEntity;
import com.yinfeng.indexer.storage.postgres.mapper.ChainBlockMapper;
import com.yinfeng.indexer.storage.postgres.mapper.ChainNetworkMapper;
import com.yinfeng.indexer.storage.postgres.mapper.IndexerCursorMapper;
import com.yinfeng.indexer.storage.postgres.mapper.IngestXmlMapper;

import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class PostgresIngestStore implements StorePorts.IngestStore {
    private final IngestXmlMapper xml;
    private final ChainNetworkMapper networkMapper;
    private final ChainBlockMapper blockMapper;
    private final IndexerCursorMapper cursorMapper;
    private final TransactionTemplate txTemplate;
    private final PostgresAdvisoryLockManager lockManager;
    private final ObjectMapper json;
    private final StorePorts.QueryStore query;
    private final PostgresBatchWriter batchWriter;

    public PostgresIngestStore(
            IngestXmlMapper xml,
            ChainNetworkMapper networkMapper,
            ChainBlockMapper blockMapper,
            IndexerCursorMapper cursorMapper,
            TransactionTemplate txTemplate,
            PostgresAdvisoryLockManager lockManager,
            ObjectMapper json,
            StorePorts.QueryStore query,
            PostgresBatchWriter batchWriter) {
        this.xml = xml;
        this.networkMapper = networkMapper;
        this.blockMapper = blockMapper;
        this.cursorMapper = cursorMapper;
        this.txTemplate = txTemplate;
        this.lockManager = lockManager;
        this.json = json;
        this.query = query;
        this.batchWriter = batchWriter;
    }

    @Override
    public StorePorts.AdvisoryLock acquireAdvisoryLock(long lockKey) {
        return lockManager.acquire(lockKey);
    }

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

    @Override
    public CoreModels.CursorTip getNetworkCursor(long chainNetworkId) {
        return query.getNetworkCursor(chainNetworkId);
    }

    @Override
    public Optional<CoreModels.RawBlock> getRawBlock(long chainNetworkId, long height) {
        ChainBlockEntity b = blockMapper.findCanonical(chainNetworkId, height);
        if (b == null) {
            return Optional.empty();
        }
        return Optional.of(new CoreModels.RawBlock(
                chainNetworkId, b.getBlockNumber(), b.getBlockHash(), b.getParentHash(),
                b.getBlockTime(), parseFinality(b.getFinalityStatus())));
    }

    @Override
    public void saveIngestBatch(long chainNetworkId, List<CoreModels.RawBlock> blocks, List<CoreModels.TaskCommit> commits) {
        batchWriter.saveIngestBatch(chainNetworkId, blocks, commits);
    }

    @Override
    public void rollbackNetworkFrom(long chainNetworkId, long fromHeight) {
        txTemplate.executeWithoutResult(status -> {
            blockMapper.delete(new LambdaQueryWrapper<ChainBlockEntity>()
                    .eq(ChainBlockEntity::getChainNetworkId, chainNetworkId)
                    .ge(ChainBlockEntity::getBlockNumber, fromHeight));
            ChainBlockEntity prev = fromHeight <= 0 ? null : blockMapper.findCanonical(chainNetworkId, fromHeight - 1);
            if (prev == null) {
                cursorMapper.delete(new LambdaQueryWrapper<IndexerCursorEntity>()
                        .eq(IndexerCursorEntity::getChainNetworkId, chainNetworkId));
                return;
            }
            // 原子递增 reorg_events。
            xml.rewindCursors(chainNetworkId, fromHeight - 1, prev.getBlockHash());
        });
    }

    private static ChainConstants.FinalityStatus parseFinality(String raw) {
        for (ChainConstants.FinalityStatus fs : ChainConstants.FinalityStatus.values()) {
            if (fs.value().equalsIgnoreCase(raw)) return fs;
        }
        return ChainConstants.FinalityStatus.CONFIRMED;
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }
}
