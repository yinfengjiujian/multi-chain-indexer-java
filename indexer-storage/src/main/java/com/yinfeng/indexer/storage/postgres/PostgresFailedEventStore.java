package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.storage.postgres.entity.FailedEventEntity;
import com.yinfeng.indexer.storage.postgres.mapper.FailedEventMapper;

import java.time.OffsetDateTime;
import java.util.List;

import static com.yinfeng.indexer.storage.postgres.PostgresTime.toInstant;

public class PostgresFailedEventStore implements StorePorts.FailedEventStore {
    private final FailedEventMapper failedMapper;

    public PostgresFailedEventStore(FailedEventMapper failedMapper) {
        this.failedMapper = failedMapper;
    }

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
}
