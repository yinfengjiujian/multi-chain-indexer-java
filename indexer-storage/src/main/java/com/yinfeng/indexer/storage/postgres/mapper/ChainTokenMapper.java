package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.ChainTokenEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 代币元信息表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the chain_token table.
 */
@Mapper
public interface ChainTokenMapper extends BaseMapper<ChainTokenEntity> {}
