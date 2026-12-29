# multi-chain-indexer-java

对照 Go 版 `multi-chain-indexer` **1:1 复刻实现**的 **Java 21 + Spring Boot 3.5.16 + MyBatis-Plus 3.5.19 + Maven** 多链数据索引平台。

- **数据库 Schema 完全复用**：内置 Flyway 迁移 `V1__init_core.sql` ~ `V5__transfer_global_unique.sql`，与 Go 版表结构、全局唯一索引、级联删除（`ON DELETE CASCADE`）100% 一致。
- **REST API 契约完全兼容**：路径、鉴权 `Bearer Token`、Keyset 分页游标与 `amountRaw` 十进制字符串完全兼容，**可直接对接原 Go 仓库 `web/` Vue 3 管理后台**。
- **端口隔离**：默认测试 API `:18081`（Go `:18080`）、生产 API `:28081`（Go `:28080`），可与 Go 版并行对比验证。

---

## 代码组织（按业务分包，包内分层）

以转账查询为例：`TransferController → TransferService → StorePorts.QueryStore → PostgresQueryStore → IngestXmlMapper`。
单一实现的业务服务直接使用 `@Service`，只有需要切换实现的存储、链适配器等边界保留接口。

```text
indexer-app/src/main/java/com/yinfeng/indexer/app/
├── transfer/                    # TransferController、TransferService、TransferPage
├── chain/                       # 网络注册、链状态和任务查询
├── address/                     # 监听地址
├── webhook/                     # 回调端点和投递记录
├── failedevent/                 # 失败事件
├── backfill/                    # 历史回填
├── gap/                         # 同步缺口
├── auth/                        # 登录和当前用户
├── api/                         # 健康检查、全局异常、通用列表响应和参数解析
├── security/                    # AuthManager (HMAC Bearer) + AuthAndLoggingFilter
├── config/                      # IndexerProperties + StoreConfiguration
└── bootstrap/                   # IndexerBootstrap 管生命周期，ChainFactory 装配链，BackgroundJobs 调度任务

indexer-storage/src/main/java/com/yinfeng/indexer/storage/postgres/
├── entity/                      # 10 张表各一个独立 Entity（ChainNetwork / ChainBlock / ChainToken / IndexerCursor / WatchedAddress / WebhookEndpoint / WebhookDelivery / FailedEvent / BackfillJob / SyncGap）
├── mapper/                      # 每张表一个独立 DAO（extends BaseMapper<T>）+ IngestXmlMapper（仅保留复杂 JOIN / UPSERT / 防重 SQL）
├── typehandler/                 # PgStringArrayTypeHandler（PG TEXT[] ↔ List<String>）
├── Postgres*Store               # 按采集、查询、回填、地址、Webhook、失败事件、缺口、代币拆分
└── PostgresBatchWriter          # 实时和回填共享事务写入、去重与 Webhook 入队；仅实时推进游标
```

## 模块结构（Maven 多模块）

| 模块 | 职责 | 对应 Go 目录 |
| :--- | :--- | :--- |
| `indexer-core` | 纯 Java 21 `record` 领域模型、端口接口、分类异常与工具（零 Spring/DB 依赖） | `internal/core/` |
| `indexer-storage` | MyBatis-Plus 3.5.19 CRUD + Mapper XML 原子落库/双向 `alc:` 防重/级联回滚/Keyset + Flyway `V1~V5` + 专用物理连接 `pg_try_advisory_lock` + `MemoryIndexerStore` | `internal/storage/` + `migrations/` |
| `indexer-chains` | **EVM**（`FailoverEvmClient`、4444/区间超限分类、`eth_getLogs` 二分、原生 ETH 回执校验、ERC20/ERC721/Native、`AbiCodec`、`BlockTimeResolver`、`AlchemyHistoryProvider`）<br>**TRON**（纯 Java Base58Check 保留大小写、`MinInterval` 节流、`suspended for N s` 退避、`recentBlocks` 缓存、**1~5 任意 TRC-20 合约下推 + 404 自动回退**、TronGrid 回填） | `internal/chains/evm/` + `internal/chains/tron/` |
| `indexer-engine` | 注册表、`full/contract/address/composite` Scope、`AddressReloader` 热加载、`Ingestor` 一次采集扇出与 Reorg 深度熔断、JDK 21 虚拟线程 `ChainScheduler`、`TokenMetaWorker`、`BackfillWorker`、`WebhookWorker`（HMAC-SHA256） | `internal/engine/` + `internal/webhook/` |
| `indexer-app` | Spring Boot 3.5.16 主应用、启动编排与防混库强校验、`AuthManager` + 脱敏日志过滤器、全部 REST API、Actuator Prometheus `/actuator/metrics` | `cmd/indexer/` + `internal/api/` |

---

## 快速构建与验证

本机默认 `java` 可能是 JDK 8，请显式指定 JDK 21：

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/microsoft-21.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"

# 编译 + 跑全部单测 + 打包可执行 jar
mvn test package

# 测试环境启动（先 cp .env.example .env 按需填连接串与 RPC）
chmod +x scripts/start-test.sh scripts/start-prod.sh
./scripts/start-test.sh

# 生产环境启动（先 cp .env.production.example .env.production）
./scripts/start-prod.sh
```

> 提示：测试环境 `TEST_JDBC_URL` 留空时，会自动退回 `MemoryIndexerStore` 无库试跑；生产环境留空会 Fail-Fast 直接退出。
