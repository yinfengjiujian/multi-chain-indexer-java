package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.SyncGapEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 同步缺口表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the sync_gap table.
 */
@Mapper
public interface SyncGapMapper extends BaseMapper<SyncGapEntity> {}
