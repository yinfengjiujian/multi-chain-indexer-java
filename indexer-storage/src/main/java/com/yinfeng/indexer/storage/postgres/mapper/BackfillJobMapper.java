package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.BackfillJobEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 历史回填任务表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the backfill_job table.
 */
@Mapper
public interface BackfillJobMapper extends BaseMapper<BackfillJobEntity> {}
