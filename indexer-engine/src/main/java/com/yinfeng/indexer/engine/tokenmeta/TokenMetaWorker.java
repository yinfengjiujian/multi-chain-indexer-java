package com.yinfeng.indexer.engine.tokenmeta;

import com.yinfeng.indexer.core.model.PlatformModels;
import com.yinfeng.indexer.core.ports.ChainPorts;
import com.yinfeng.indexer.core.ports.StorePorts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 后台代币元数据自动补全 Worker（EVM/TRON 共用，失败合约冷却 10 分钟）。
 * Background token metadata enrichment worker shared by EVM and TRON with 10m failure cooldown.
 */
public class TokenMetaWorker {
    private static final Logger log = LoggerFactory.getLogger(TokenMetaWorker.class);
    private static final Duration FAILURE_COOLDOWN = Duration.ofMinutes(10);

    private final StorePorts.TokenMetaStore store;
    private final ChainPorts.TokenMetaResolver resolver;
    private final long chainNetworkId;
    private final Map<String, Instant> cooldowns = new ConcurrentHashMap<>();

    public TokenMetaWorker(StorePorts.TokenMetaStore store, ChainPorts.TokenMetaResolver resolver, long chainNetworkId) {
        this.store = store;
        this.resolver = resolver;
        this.chainNetworkId = chainNetworkId;
    }

    public int enrichOnce() {
        var pending = store.listPendingTokens(chainNetworkId, 20);
        int updated = 0;
        Instant now = Instant.now();
        for (PlatformModels.TokenMeta tm : pending) {
            Instant until = cooldowns.get(tm.contractAddress());
            if (until != null && now.isBefore(until)) continue;
            Optional<PlatformModels.TokenMeta> meta = resolver.resolve(tm.contractAddress());
            if (meta.isPresent()) {
                PlatformModels.TokenMeta m = meta.get();
                store.updateTokenMeta(tm.id(), m.symbol(), m.name(), m.decimals());
                cooldowns.remove(tm.contractAddress());
                updated++;
                log.debug("enriched token {} -> {} ({})", tm.contractAddress(), m.symbol(), m.decimals());
            } else {
                cooldowns.put(tm.contractAddress(), now.plus(FAILURE_COOLDOWN));
            }
        }
        return updated;
    }
}
