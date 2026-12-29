package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.storage.postgres.entity.SyncGapEntity;
import com.yinfeng.indexer.storage.postgres.mapper.SyncGapMapper;

import java.time.OffsetDateTime;
import java.util.List;

import static com.yinfeng.indexer.storage.postgres.PostgresTime.toInstant;

public class PostgresGapStore implements StorePorts.GapStore {
    private final SyncGapMapper gapMapper;

    public PostgresGapStore(SyncGapMapper gapMapper) {
        this.gapMapper = gapMapper;
    }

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
        return gapMapper.selectList(qw).stream().map(PostgresGapStore::toGapModel).toList();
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

    private static PlatformModels.SyncGap toGapModel(SyncGapEntity e) {
        return new PlatformModels.SyncGap(e.getId(), e.getChainNetworkId(), e.getFromHeight(), e.getToHeight(),
                e.getReason(), e.getStatus(), e.getBackfillJobId(),
                toInstant(e.getCreatedAt()), toInstant(e.getUpdatedAt()));
    }
}
