package com.yinfeng.indexer.chains.evm.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants;
import com.yinfeng.indexer.core.model.CoreModels;
import com.yinfeng.indexer.core.ports.ChainPorts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.function.Function;

/**
 * EVM 主备多节点故障切换客户端（遇 4444 历史裁剪、-32701、429 或超时自动切换备用/归档节点）。
 * Multi-endpoint failover EVM client switching on pruned history (4444), -32701, rate limits, or timeouts.
 */
public class FailoverEvmClient implements ChainPorts.ChainAdapter, ChainPorts.FinalizedHeightProvider {
    private static final Logger log = LoggerFactory.getLogger(FailoverEvmClient.class);
    private final List<EvmRpcClient> clients;

    public FailoverEvmClient(List<EvmRpcClient> clients) {
        if (clients == null || clients.isEmpty()) {
            throw new IndexerException.FatalConfigException("FailoverEvmClient requires at least one endpoint");
        }
        this.clients = List.copyOf(clients);
    }

    public int endpointCount() {
        return clients.size();
    }

    @Override
    public ChainConstants.ChainType chainType() {
        return ChainConstants.ChainType.EVM;
    }

    @Override
    public String network() {
        return clients.get(0).network();
    }

    @Override
    public CoreModels.NetworkIdentity identity() {
        return executeWithFailover(EvmRpcClient::identity);
    }

    @Override
    public long latestHeight() {
        return executeWithFailover(EvmRpcClient::latestHeight);
    }

    @Override
    public long finalizedHeight() {
        return executeWithFailover(EvmRpcClient::finalizedHeight);
    }

    public JsonNode call(String method, List<?> params) {
        return executeWithFailover(c -> c.call(method, params));
    }

    public JsonNode batchCall(List<Object[]> methodAndParams) {
        return executeWithFailover(c -> c.batchCall(methodAndParams));
    }

    private <T> T executeWithFailover(Function<EvmRpcClient, T> op) {
        RuntimeException lastErr = null;
        for (int i = 0; i < clients.size(); i++) {
            try {
                return op.apply(clients.get(i));
            } catch (IndexerException.HistoryPrunedException | IndexerException.RetryableException ex) {
                lastErr = ex;
                if (i + 1 < clients.size()) {
                    log.warn("EVM RPC endpoint #{} failed for {}, failing over to #{}: {}",
                            i, network(), i + 1, ex.getMessage());
                }
            }
        }
        throw lastErr != null ? lastErr : new IndexerException.RetryableException("all EVM endpoints failed");
    }

    @Override
    public void close() {
        for (EvmRpcClient c : clients) {
            c.close();
        }
    }
}
