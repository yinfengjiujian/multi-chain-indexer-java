package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.FailedEventEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 死信队列表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the failed_events table.
 */
@Mapper
public interface FailedEventMapper extends BaseMapper<FailedEventEntity> {}
