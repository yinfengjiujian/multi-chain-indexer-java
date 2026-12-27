package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.ChainBlockEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 规范链区块表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the chain_block table.
 */
@Mapper
public interface ChainBlockMapper extends BaseMapper<ChainBlockEntity> {}
