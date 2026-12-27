package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.WatchedAddressEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 监听地址表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the watched_address table.
 */
@Mapper
public interface WatchedAddressMapper extends BaseMapper<WatchedAddressEntity> {}
