package com.yinfeng.indexer.app.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 强类型多链索引配置属性（对应 Go configs/test.yaml 与 production.yaml）。
 * Strongly typed multi-chain indexer configuration properties.
 */
@ConfigurationProperties(prefix = "indexer")
public class IndexerProperties {
    private String environment = "test";
    private String mode = "all"; // all | indexer | api
    private DatabaseConfig database = new DatabaseConfig();
    private AuthConfig auth = new AuthConfig();
    private List<ChainConfig> chains = new ArrayList<>();

    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public DatabaseConfig getDatabase() { return database; }
    public void setDatabase(DatabaseConfig database) { this.database = database; }
    public AuthConfig getAuth() { return auth; }
    public void setAuth(AuthConfig auth) { this.auth = auth; }
    public List<ChainConfig> getChains() { return chains; }
    public void setChains(List<ChainConfig> chains) { this.chains = chains; }

    public static class DatabaseConfig {
        private String url = "";
        private String username = "";
        private String password = "";
        private int maxPoolSize = 20;
        private int minIdle = 5;

        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public int getMaxPoolSize() { return maxPoolSize; }
        public void setMaxPoolSize(int maxPoolSize) { this.maxPoolSize = maxPoolSize; }
        public int getMinIdle() { return minIdle; }
        public void setMinIdle(int minIdle) { this.minIdle = minIdle; }
    }

    public static class AuthConfig {
        private String username = "admin";
        private String password = "admin123";
        private String secret = "";
        private Duration ttl = Duration.ofHours(24);

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
        public Duration getTtl() { return ttl; }
        public void setTtl(Duration ttl) { this.ttl = ttl; }
    }

    public static class ChainConfig {
        private String key;
        private String adapter; // evm | tron | solana
        private boolean enabled;
        private String rpcUrl = "";
        private List<String> rpcUrls = new ArrayList<>();
        private String apiKey = "";
        private String alchemyRpcUrl = "";
        private String gapPolicy = "halt";
        private String expectedChainId = "";
        private long confirmations = 6;
        private boolean useFinalizedHead = false;
        private long maxReorgDepth = 64;
        private long batchSize = 10;
        private int headerBatchSize = 10;
        private Duration pollInterval = Duration.ofSeconds(12);
        private Duration rpcTimeout = Duration.ofSeconds(15);
        private int rpcMaxRetries = 3;
        private List<TaskConfig> tasks = new ArrayList<>();

        public String getKey() { return key; }
        public void setKey(String key) { this.key = key; }
        public String getAdapter() { return adapter; }
        public void setAdapter(String adapter) { this.adapter = adapter; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getRpcUrl() { return rpcUrl; }
        public void setRpcUrl(String rpcUrl) { this.rpcUrl = rpcUrl; }
        public List<String> getRpcUrls() { return rpcUrls; }
        public void setRpcUrls(List<String> rpcUrls) { this.rpcUrls = rpcUrls; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getAlchemyRpcUrl() { return alchemyRpcUrl; }
        public void setAlchemyRpcUrl(String alchemyRpcUrl) { this.alchemyRpcUrl = alchemyRpcUrl; }
        public String getGapPolicy() { return gapPolicy; }
        public void setGapPolicy(String gapPolicy) { this.gapPolicy = gapPolicy; }
        public String getExpectedChainId() { return expectedChainId; }
        public void setExpectedChainId(String expectedChainId) { this.expectedChainId = expectedChainId; }
        public long getConfirmations() { return confirmations; }
        public void setConfirmations(long confirmations) { this.confirmations = confirmations; }
        public boolean isUseFinalizedHead() { return useFinalizedHead; }
        public void setUseFinalizedHead(boolean useFinalizedHead) { this.useFinalizedHead = useFinalizedHead; }
        public long getMaxReorgDepth() { return maxReorgDepth; }
        public void setMaxReorgDepth(long maxReorgDepth) { this.maxReorgDepth = maxReorgDepth; }
        public long getBatchSize() { return batchSize; }
        public void setBatchSize(long batchSize) { this.batchSize = batchSize; }
        public int getHeaderBatchSize() { return headerBatchSize; }
        public void setHeaderBatchSize(int headerBatchSize) { this.headerBatchSize = headerBatchSize; }
        public Duration getPollInterval() { return pollInterval; }
        public void setPollInterval(Duration pollInterval) { this.pollInterval = pollInterval; }
        public Duration getRpcTimeout() { return rpcTimeout; }
        public void setRpcTimeout(Duration rpcTimeout) { this.rpcTimeout = rpcTimeout; }
        public int getRpcMaxRetries() { return rpcMaxRetries; }
        public void setRpcMaxRetries(int rpcMaxRetries) { this.rpcMaxRetries = rpcMaxRetries; }
        public List<TaskConfig> getTasks() { return tasks; }
        public void setTasks(List<TaskConfig> tasks) { this.tasks = tasks; }
    }

    public static class TaskConfig {
        private String taskKey;
        private String decoder;
        private String decoderVersion = "v1";
        private String scope = "full";
        private Map<String, Object> scopeParams = new HashMap<>();
        private long startBlock = 0;
        private boolean enabled = false;

        public String getTaskKey() { return taskKey; }
        public void setTaskKey(String taskKey) { this.taskKey = taskKey; }
        public String getDecoder() { return decoder; }
        public void setDecoder(String decoder) { this.decoder = decoder; }
        public String getDecoderVersion() { return decoderVersion; }
        public void setDecoderVersion(String decoderVersion) { this.decoderVersion = decoderVersion; }
        public String getScope() { return scope; }
        public void setScope(String scope) { this.scope = scope; }
        public Map<String, Object> getScopeParams() { return scopeParams; }
        public void setScopeParams(Map<String, Object> scopeParams) { this.scopeParams = scopeParams; }
        public long getStartBlock() { return startBlock; }
        public void setStartBlock(long startBlock) { this.startBlock = startBlock; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }
}
