package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.ChainNetworkEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 链网络注册表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the chain_network table.
 */
@Mapper
public interface ChainNetworkMapper extends BaseMapper<ChainNetworkEntity> {}
