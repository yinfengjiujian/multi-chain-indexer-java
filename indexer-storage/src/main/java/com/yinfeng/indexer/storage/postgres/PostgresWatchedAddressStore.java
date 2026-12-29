package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.core.util.AddressUtils;
import com.yinfeng.indexer.storage.postgres.entity.WatchedAddressEntity;
import com.yinfeng.indexer.storage.postgres.mapper.WatchedAddressMapper;

import java.time.OffsetDateTime;
import java.util.List;

import static com.yinfeng.indexer.storage.postgres.PostgresTime.toInstant;

public class PostgresWatchedAddressStore implements StorePorts.WatchedAddressStore {
    private final WatchedAddressMapper watchedMapper;

    public PostgresWatchedAddressStore(WatchedAddressMapper watchedMapper) {
        this.watchedMapper = watchedMapper;
    }

    @Override
    public List<PlatformModels.WatchedAddress> listWatchedAddresses(long chainNetworkId) {
        return watchedMapper.selectList(new LambdaQueryWrapper<WatchedAddressEntity>()
                        .eq(WatchedAddressEntity::getChainNetworkId, chainNetworkId)
                        .orderByAsc(WatchedAddressEntity::getId))
                .stream().map(PostgresWatchedAddressStore::toWatchedModel).toList();
    }

    @Override
    public List<PlatformModels.WatchedAddress> listWatchedAddressUpdatesSince(long chainNetworkId, long lastId, int limit) {
        int lim = limit <= 0 || limit > 1000 ? 500 : limit;
        return watchedMapper.selectList(new LambdaQueryWrapper<WatchedAddressEntity>()
                        .eq(WatchedAddressEntity::getChainNetworkId, chainNetworkId)
                        .gt(WatchedAddressEntity::getId, lastId)
                        .orderByAsc(WatchedAddressEntity::getId)
                        .last("LIMIT " + lim))
                .stream().map(PostgresWatchedAddressStore::toWatchedModel).toList();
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

    private static PlatformModels.WatchedAddress toWatchedModel(WatchedAddressEntity e) {
        return new PlatformModels.WatchedAddress(e.getId(), e.getChainNetworkId(), e.getAddress(), e.getLabel(),
                Boolean.TRUE.equals(e.getIsEnabled()), toInstant(e.getCreatedAt()), toInstant(e.getUpdatedAt()));
    }
}
