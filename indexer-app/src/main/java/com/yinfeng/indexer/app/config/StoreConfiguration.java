package com.yinfeng.indexer.app.config;

import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.yinfeng.indexer.core.errors.IndexerException;
import com.yinfeng.indexer.core.ports.StorePorts;
import com.yinfeng.indexer.storage.memory.MemoryIndexerStore;
import com.yinfeng.indexer.storage.postgres.PostgresAdvisoryLockManager;
import com.yinfeng.indexer.storage.postgres.PostgresIndexerStore;
import com.yinfeng.indexer.storage.postgres.mapper.BackfillJobMapper;
import com.yinfeng.indexer.storage.postgres.mapper.ChainBlockMapper;
import com.yinfeng.indexer.storage.postgres.mapper.ChainNetworkMapper;
import com.yinfeng.indexer.storage.postgres.mapper.ChainTokenMapper;
import com.yinfeng.indexer.storage.postgres.mapper.FailedEventMapper;
import com.yinfeng.indexer.storage.postgres.mapper.IndexerCursorMapper;
import com.yinfeng.indexer.storage.postgres.mapper.IngestXmlMapper;
import com.yinfeng.indexer.storage.postgres.mapper.SyncGapMapper;
import com.yinfeng.indexer.storage.postgres.mapper.WatchedAddressMapper;
import com.yinfeng.indexer.storage.postgres.mapper.WebhookDeliveryMapper;
import com.yinfeng.indexer.storage.postgres.mapper.WebhookEndpointMapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.mybatis.spring.SqlSessionTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

/**
 * 存储层与事务自动装配：
 * - 有 DSN 时启用 PostgreSQL + Flyway + MyBatis-Plus 3.5，并注册 DataSourceTransactionManager 供上层 @Service 使用 @Transactional
 * - 底层高频批量写入（Ingestor / BackfillWorker / Reorg）继续使用显式 TransactionTemplate，确保短事务边界可控
 * - 仅 test 环境允许空 DSN 退回 MemoryIndexerStore
 *
 * Storage and transaction auto-configuration enabling both @Transactional on Services
 * and explicit TransactionTemplate for core ingest/backfill/reorg batches.
 */
@Configuration
@EnableTransactionManagement
public class StoreConfiguration {
    private static final Logger log = LoggerFactory.getLogger(StoreConfiguration.class);

    /** 统一存储门面容器（向后兼容所有接口注入）。/ Unified store holder exposing all port contracts. */
    public record StoreBundle(
            StorePorts.IngestStore ingest,
            StorePorts.QueryStore query,
            StorePorts.AdminStore admin,
            StorePorts.BackfillStore backfill,
            StorePorts.GapStore gap,
            StorePorts.TokenMetaStore tokenMeta,
            boolean postgresBacked
    ) {}

    @Bean(destroyMethod = "close")
    @ConditionalOnExpression("!'${indexer.database.url:}'.trim().isEmpty()")
    public HikariDataSource dataSource(IndexerProperties props) {
        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl(props.getDatabase().getUrl().trim());
        hc.setUsername(props.getDatabase().getUsername());
        hc.setPassword(props.getDatabase().getPassword());
        hc.setMaximumPoolSize(Math.max(5, props.getDatabase().getMaxPoolSize()));
        hc.setMinimumIdle(Math.max(1, props.getDatabase().getMinIdle()));
        return new HikariDataSource(hc);
    }

    @Bean
    @ConditionalOnExpression("!'${indexer.database.url:}'.trim().isEmpty()")
    public PlatformTransactionManager transactionManager(DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    @Bean
    public StoreBundle storeBundle(IndexerProperties props, ObjectMapper json,
                                   org.springframework.beans.factory.ObjectProvider<DataSource> dsProvider,
                                   org.springframework.beans.factory.ObjectProvider<PlatformTransactionManager> txManagerProvider) {
        String env = props.getEnvironment() == null ? "test" : props.getEnvironment().trim().toLowerCase();
        String url = props.getDatabase().getUrl();
        if (url == null || url.isBlank()) {
            if ("production".equals(env)) {
                throw new IndexerException.FatalConfigException("production requires non-empty indexer.database.url");
            }
            log.warn("database.url is empty in test environment; falling back to MemoryIndexerStore");
            MemoryIndexerStore mem = new MemoryIndexerStore();
            return new StoreBundle(mem, mem, mem, mem, mem, mem, false);
        }

        DataSource ds = dsProvider.getObject();
        PlatformTransactionManager txManager = txManagerProvider.getObject();

        // 1) 自动幂等执行 Flyway SQL 迁移（复用 V1~V5）
        Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .load()
                .migrate();
        log.info("Flyway migrations completed cleanly against PostgreSQL");

        // 2) 装配 MyBatis-Plus 3.5 SqlSessionFactory（加载 Mapper XML）
        try {
            MybatisSqlSessionFactoryBean factoryBean = new MybatisSqlSessionFactoryBean();
            factoryBean.setDataSource(ds);
            factoryBean.setMapperLocations(
                    new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/*.xml"));
            com.baomidou.mybatisplus.core.MybatisConfiguration mc = new com.baomidou.mybatisplus.core.MybatisConfiguration();
            mc.setMapUnderscoreToCamelCase(true);
            factoryBean.setConfiguration(mc);
            SqlSessionFactory sf = factoryBean.getObject();
            SqlSessionTemplate tpl = new SqlSessionTemplate(sf);
            PostgresAdvisoryLockManager lockMgr = new PostgresAdvisoryLockManager(
                    url.trim(), props.getDatabase().getUsername(), props.getDatabase().getPassword());

            PostgresIndexerStore pg = new PostgresIndexerStore(
                    tpl.getMapper(IngestXmlMapper.class),
                    tpl.getMapper(ChainNetworkMapper.class),
                    tpl.getMapper(ChainBlockMapper.class),
                    tpl.getMapper(ChainTokenMapper.class),
                    tpl.getMapper(IndexerCursorMapper.class),
                    tpl.getMapper(WatchedAddressMapper.class),
                    tpl.getMapper(WebhookEndpointMapper.class),
                    tpl.getMapper(WebhookDeliveryMapper.class),
                    tpl.getMapper(FailedEventMapper.class),
                    tpl.getMapper(BackfillJobMapper.class),
                    tpl.getMapper(SyncGapMapper.class),
                    new JdbcTemplate(ds),
                    new TransactionTemplate(txManager),
                    lockMgr,
                    json
            );
            return new StoreBundle(pg, pg, pg, pg, pg, pg, true);
        } catch (Exception e) {
            throw new IndexerException.FatalConfigException("initialize MyBatis-Plus PostgreSQL store failed: " + e.getMessage(), e);
        }
    }
}
