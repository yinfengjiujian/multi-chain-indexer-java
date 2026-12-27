package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.WebhookEndpointEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * Webhook 端点表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the webhook_endpoint table.
 */
@Mapper
public interface WebhookEndpointMapper extends BaseMapper<WebhookEndpointEntity> {}
