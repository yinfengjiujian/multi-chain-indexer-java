package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.IndexerCursorEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 索引游标表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the indexer_cursor table.
 */
@Mapper
public interface IndexerCursorMapper extends BaseMapper<IndexerCursorEntity> {}
