package com.yinfeng.indexer.app.config;

import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.storage.memory.MemoryIndexerStore;
import com.yinfeng.indexer.storage.postgres.PostgresAdvisoryLockManager;
import com.yinfeng.indexer.storage.postgres.PostgresBackfillStore;
import com.yinfeng.indexer.storage.postgres.PostgresBatchWriter;
import com.yinfeng.indexer.storage.postgres.PostgresFailedEventStore;
import com.yinfeng.indexer.storage.postgres.PostgresGapStore;
import com.yinfeng.indexer.storage.postgres.PostgresIngestStore;
import com.yinfeng.indexer.storage.postgres.PostgresQueryStore;
import com.yinfeng.indexer.storage.postgres.PostgresTokenMetaStore;
import com.yinfeng.indexer.storage.postgres.PostgresWatchedAddressStore;
import com.yinfeng.indexer.storage.postgres.PostgresWebhookStore;
import com.yinfeng.indexer.storage.postgres.mapper.IngestXmlMapper;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.mybatis.spring.annotation.MapperScan;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import javax.sql.DataSource;

@Configuration(proxyBeanMethods = false)
public class StoreConfiguration {
    @Bean
    @ConditionalOnExpression("'${indexer.database.url:}'.trim().isEmpty()")
    MemoryIndexerStore memoryStore(IndexerProperties props) {
        if ("production".equalsIgnoreCase(String.valueOf(props.getEnvironment()).trim())) {
            throw new IndexerException.FatalConfigException("production requires non-empty indexer.database.url");
        }
        LoggerFactory.getLogger(StoreConfiguration.class).warn("database.url is empty; using MemoryIndexerStore");
        return new MemoryIndexerStore();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnExpression("!'${indexer.database.url:}'.trim().isEmpty()")
    @MapperScan(basePackageClasses = IngestXmlMapper.class)
    @Import({PostgresBatchWriter.class, PostgresIngestStore.class, PostgresQueryStore.class,
            PostgresWatchedAddressStore.class, PostgresWebhookStore.class, PostgresFailedEventStore.class,
            PostgresBackfillStore.class, PostgresGapStore.class, PostgresTokenMetaStore.class})
    static class PostgresConfiguration {
        @Bean(destroyMethod = "close")
        HikariDataSource dataSource(IndexerProperties props) {
            var db = props.getDatabase();
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(db.getUrl().trim());
            config.setUsername(db.getUsername());
            config.setPassword(db.getPassword());
            config.setMaximumPoolSize(Math.max(5, db.getMaxPoolSize()));
            config.setMinimumIdle(Math.max(1, db.getMinIdle()));
            return new HikariDataSource(config);
        }

        @Bean(initMethod = "migrate")
        Flyway flyway(DataSource dataSource) {
            return Flyway.configure().dataSource(dataSource).baselineOnMigrate(true).load();
        }

        @Bean
        PostgresAdvisoryLockManager lockManager(IndexerProperties props) {
            var db = props.getDatabase();
            return new PostgresAdvisoryLockManager(db.getUrl().trim(), db.getUsername(), db.getPassword());
        }
    }
}
