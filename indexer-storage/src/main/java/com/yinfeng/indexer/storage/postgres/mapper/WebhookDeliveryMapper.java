package com.yinfeng.indexer.storage.postgres.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yinfeng.indexer.storage.postgres.entity.WebhookDeliveryEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * Webhook 投递审计队列表 DAO（MyBatis-Plus BaseMapper）。
 * DAO mapper for the webhook_delivery table.
 */
@Mapper
public interface WebhookDeliveryMapper extends BaseMapper<WebhookDeliveryEntity> {}
