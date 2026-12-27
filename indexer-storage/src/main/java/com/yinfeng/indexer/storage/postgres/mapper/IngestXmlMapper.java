package com.yinfeng.indexer.storage.postgres.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/**
 * 复杂 PostgreSQL SQL Mapper（仅保留 MyBatis-Plus 单表 API 无法直接表达的语句）：
 * - 高并发 ON CONFLICT ... DO UPDATE RETURNING id
 * - 全局双向 alc: 防重 + NUMERIC(78,0) 强转 + ON CONFLICT DO NOTHING
 * - 跨表 JOIN 分页查询（chain_transfer JOIN chain_token、indexer_task LEFT JOIN indexer_cursor）
 * - TEXT[] 数组筛选与 JSONB 幂等入队
 *
 * Complex PostgreSQL XML mapper reserving raw SQL strictly for upserts, dedup, joins, and PG-specific casts.
 */
@Mapper
public interface IngestXmlMapper {

    Long upsertBlock(@Param("networkId") long networkId,
                     @Param("blockNumber") long blockNumber,
                     @Param("blockHash") String blockHash,
                     @Param("parentHash") String parentHash,
                     @Param("blockTime") long blockTime,
                     @Param("finalityStatus") String finalityStatus);

    Long upsertTransaction(@Param("networkId") long networkId,
                           @Param("blockId") long blockId,
                           @Param("blockNumber") long blockNumber,
                           @Param("txHash") String txHash,
                           @Param("txIndex") int txIndex);

    Long upsertToken(@Param("networkId") long networkId,
                     @Param("contractAddress") String contractAddress,
                     @Param("tokenType") String tokenType);

    boolean existsAlcTupleDup(@Param("networkId") long networkId,
                              @Param("txId") long txId,
                              @Param("tokenId") long tokenId,
                              @Param("fromAddress") String fromAddress,
                              @Param("toAddress") String toAddress,
                              @Param("amount") String amount,
                              @Param("transferType") String transferType);

    boolean existsCanonicalOrAlcDup(@Param("networkId") long networkId,
                                    @Param("txId") long txId,
                                    @Param("eventIndex") String eventIndex,
                                    @Param("tokenId") long tokenId,
                                    @Param("fromAddress") String fromAddress,
                                    @Param("toAddress") String toAddress,
                                    @Param("amount") String amount,
                                    @Param("transferType") String transferType);

    int insertTransferIgnoreConflict(@Param("networkId") long networkId,
                                     @Param("blockId") long blockId,
                                     @Param("blockNumber") long blockNumber,
                                     @Param("txId") long txId,
                                     @Param("txHash") String txHash,
                                     @Param("tokenId") long tokenId,
                                     @Param("taskKey") String taskKey,
                                     @Param("fromAddress") String fromAddress,
                                     @Param("toAddress") String toAddress,
                                     @Param("amount") String amount,
                                     @Param("transferType") String transferType,
                                     @Param("eventIndex") String eventIndex,
                                     @Param("decoderName") String decoderName,
                                     @Param("decoderVersion") String decoderVersion);

    void upsertCursor(@Param("networkId") long networkId,
                      @Param("taskKey") String taskKey,
                      @Param("lastHeight") long lastHeight,
                      @Param("lastHash") String lastHash);

    int rewindCursors(@Param("networkId") long networkId,
                      @Param("newHeight") long newHeight,
                      @Param("newHash") String newHash);

    void upsertTask(@Param("networkId") long networkId,
                    @Param("taskKey") String taskKey,
                    @Param("decoderName") String decoderName,
                    @Param("decoderVersion") String decoderVersion,
                    @Param("scopeName") String scopeName,
                    @Param("scopeParamsJson") String scopeParamsJson,
                    @Param("startHeight") long startHeight,
                    @Param("enabled") boolean enabled);

    List<Map<String, Object>> selectTaskOverviews(@Param("networkId") long networkId);

    List<Map<String, Object>> selectTransfersKeyset(@Param("networkId") long networkId,
                                                    @Param("taskKey") String taskKey,
                                                    @Param("tokenAddress") String tokenAddress,
                                                    @Param("address") String address,
                                                    @Param("hasCursor") boolean hasCursor,
                                                    @Param("cursorBlock") long cursorBlock,
                                                    @Param("cursorId") long cursorId,
                                                    @Param("limit") int limit);

    List<Long> selectTransferWebhookEndpointIds(@Param("networkId") long networkId);

    int enqueueWebhookDelivery(@Param("endpointId") long endpointId,
                               @Param("networkId") long networkId,
                               @Param("taskKey") String taskKey,
                               @Param("eventId") String eventId,
                               @Param("payloadJson") String payloadJson);
}
