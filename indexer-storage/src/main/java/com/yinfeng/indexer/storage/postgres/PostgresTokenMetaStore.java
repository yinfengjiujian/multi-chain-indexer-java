package com.yinfeng.indexer.storage.postgres;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.storage.postgres.entity.ChainTokenEntity;
import com.yinfeng.indexer.storage.postgres.mapper.ChainTokenMapper;

import java.time.OffsetDateTime;
import java.util.List;

public class PostgresTokenMetaStore implements StorePorts.TokenMetaStore {
    private final ChainTokenMapper tokenMapper;

    public PostgresTokenMetaStore(ChainTokenMapper tokenMapper) {
        this.tokenMapper = tokenMapper;
    }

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
}
