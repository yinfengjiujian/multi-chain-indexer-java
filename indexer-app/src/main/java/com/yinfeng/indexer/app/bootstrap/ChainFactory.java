package com.yinfeng.indexer.app.bootstrap;

import com.yinfeng.indexer.app.chain.NetworkRegistry;
import com.yinfeng.indexer.app.config.IndexerProperties.ChainConfig;
import com.yinfeng.indexer.chains.evm.alchemy.AlchemyHistoryProvider;
import com.yinfeng.indexer.chains.evm.client.EvmRpcClient;
import com.yinfeng.indexer.chains.evm.client.FailoverEvmClient;
import com.yinfeng.indexer.chains.evm.finality.EvmFinalityPolicy;
import com.yinfeng.indexer.chains.evm.planner.EvmPlanner;
import com.yinfeng.indexer.chains.evm.scanner.EvmScanner;
import com.yinfeng.indexer.chains.evm.tokenmeta.EvmTokenMetaResolver;
import com.yinfeng.indexer.chains.tron.client.TronClient;
import com.yinfeng.indexer.chains.tron.planner.TronSupport;
import com.yinfeng.indexer.chains.tron.scanner.TronScanner;
import com.yinfeng.indexer.chains.tron.tokenmeta.TronTokenMetaResolver;
import com.yinfeng.indexer.chains.tron.trongrid.TronGridHistoryProvider;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.model.ChainConstants.ChainType;
import com.yinfeng.indexer.core.ports.ChainPorts;
import com.yinfeng.indexer.core.ports.StorePorts;
import org.springframework.stereotype.Component;

import java.util.ArrayList;

@Component
class ChainFactory {
    record Chain(long id, ChainPorts.ChainAdapter adapter, ChainPorts.RpcHistoryScanner scanner,
                 ChainPorts.QueryPlanner planner, ChainPorts.PlanMerger merger,
                 ChainPorts.FinalityPolicy finality, ChainPorts.TokenMetaResolver tokenResolver) {}

    private final StorePorts.IngestStore ingest;
    private final StorePorts.TokenMetaStore tokens;
    private final NetworkRegistry networks;

    ChainFactory(StorePorts.IngestStore ingest, StorePorts.TokenMetaStore tokens, NetworkRegistry networks) {
        this.ingest = ingest;
        this.tokens = tokens;
        this.networks = networks;
    }

    Chain create(ChainType type, ChainConfig config) {
        if (config.getRpcUrl() == null || config.getRpcUrl().isBlank()) {
            throw new IndexerException.FatalConfigException("rpc-url required for enabled chain: " + config.getKey());
        }
        return switch (type) {
            case EVM -> evm(config);
            case TRON -> tron(config);
            case SOLANA -> throw new IndexerException.FatalConfigException("Solana adapter is not available");
        };
    }

    private Chain evm(ChainConfig config) {
        var endpoints = new ArrayList<EvmRpcClient>();
        endpoints.add(endpoint(config, config.getRpcUrl()));
        if (config.getRpcUrls() != null) {
            for (String url : config.getRpcUrls()) {
                if (url != null && !url.isBlank()) endpoints.add(endpoint(config, url));
            }
        }
        var client = new FailoverEvmClient(endpoints);
        long id = ensureNetwork(config, client);
        String alchemy = config.getAlchemyRpcUrl();
        if (alchemy != null && !alchemy.isBlank()) {
            networks.providers().register(id, new AlchemyHistoryProvider(endpoint(config, alchemy)));
        }
        tokens.seedNativeToken(id, "ETH", "Ether", 18);
        var planner = new EvmPlanner();
        return new Chain(id, client, new EvmScanner(client, id, config.getHeaderBatchSize()), planner, planner,
                new EvmFinalityPolicy(config.getConfirmations(), config.isUseFinalizedHead(), config.getMaxReorgDepth()),
                new EvmTokenMetaResolver(client));
    }

    private EvmRpcClient endpoint(ChainConfig config, String url) {
        return new EvmRpcClient(config.getKey(), url, config.getRpcTimeout(), config.getRpcMaxRetries());
    }

    private Chain tron(ChainConfig config) {
        var client = new TronClient(config.getKey(), config.getRpcUrl(), config.getApiKey(),
                config.getRpcTimeout(), config.getRpcMaxRetries());
        long id = ensureNetwork(config, client);
        networks.providers().register(id, new TronGridHistoryProvider(client));
        tokens.seedNativeToken(id, "TRX", "TRON", 6);
        var planner = new TronSupport.TronPlanner();
        return new Chain(id, client, new TronScanner(client, id), planner, planner,
                new TronSupport.TronFinalityPolicy(config.getConfirmations(), config.isUseFinalizedHead(), config.getMaxReorgDepth()),
                new TronTokenMetaResolver(client));
    }

    private long ensureNetwork(ChainConfig config, ChainPorts.ChainAdapter adapter) {
        var identity = adapter.identity();
        String expected = config.getExpectedChainId();
        if (expected != null && !expected.isBlank() && !identity.nativeChainId().equalsIgnoreCase(expected.trim())) {
            throw new IndexerException.NetworkMismatchException("Chain " + config.getKey()
                    + " mismatch: expected=" + expected + ", actual=" + identity.nativeChainId());
        }
        return ingest.ensureNetwork(identity);
    }
}
