# My ShortLink

这是一个独立实现的短链接系统。第一阶段按原项目的实际行为完成复刻，第二阶段以可复现的问题和测量结果为依据做改进。

## 参考基线

本地参考项目是 `D:\Java\Short-link`。已确认的 Git 提交为 `df1671e0a52323e22ca53973e2112b99c72bb80f`。参考目录还有本地改动，涉及限流、统计消费日志和 Docker 配置。需要复刻其中的行为时，在对应任务里注明来源和预期结果。

原项目的后端模块为 `project`、`admin`、`gateway`，前端目录为 `console-vue`。下表是根据参考源码梳理出的功能范围，接到对应任务时再补齐请求样例、异常分支和验收结果。

## 项目结构

本项目按微服务架构复刻。根 `pom.xml` 聚合 `project`、`admin` 和 `gateway`，并统一管理 Java 和 Spring Boot 版本。`project` 承载短链核心业务，`admin` 提供用户注册、登录和信息管理接口，`gateway` 提供直连路由与鉴权。

```text
D:\Java\My_ShortLink
├── pom.xml                   Maven 父工程
└── project/
    ├── pom.xml               短链核心服务的依赖与打包配置
    └── src/
        ├── main/java/        应用源码
        ├── main/resources/   应用配置
        └── test/java/        自动化测试
```

| 阶段 | 功能范围 | 验收重点 |
| --- | --- | --- |
| 工程起步 | 核心服务启动、自动化测试、本地构建 | 从干净的工作区按说明启动，能用一条命令执行测试 |
| 核心链路 | 单条创建、持久化、访问跳转、找不到短链 | 创建后可访问，重启后映射可查，状态码与跳转地址按参考行为验证 |
| 管理功能 | 用户注册与登录、分组与排序、批量创建、加锁创建、查询与编辑、有效期、回收站、恢复与删除、提取标题 | 覆盖主要操作路径，并验证用户之间的数据隔离 |
| 访问统计 | 短链和分组维度的统计、访问记录、异步消费与补偿 | 预先定义输入和预期计数，覆盖重复消息与失败重试 |
| 完整联调 | 网关路由与鉴权、后台服务、Vue 管理端、数据库与中间件、本地部署 | 从干净环境按文档启动三个应用，走通登录、创建、跳转与查看统计 |
| 改进 | 从复刻版发现的问题中选题 | 复刻验收通过后打基线标签，保存同口径的改进前后结果 |

## 本地构建

需要 JDK 17。在项目根目录使用 Maven Wrapper 构建。Wrapper 固定使用 Maven 3.9.16，首次运行会按需下载并校验 Maven。

```powershell
.\mvnw.cmd --version
.\mvnw.cmd -B clean verify
```

Linux 或 macOS 使用 `./mvnw -B clean verify`。

准备一个空的 MySQL 数据库和可执行建表操作的账号。以下示例使用本机的 `shortlink_project` 数据库。在项目根目录设置连接信息并启动 `project`。

```powershell
$env:SPRING_DATASOURCE_URL = 'jdbc:mysql://127.0.0.1:3306/shortlink_project'
$env:SPRING_DATASOURCE_USERNAME = '你的 MySQL 用户名'
$env:SPRING_DATASOURCE_PASSWORD = '你的 MySQL 密码'
$env:SHORT_LINK_REDIS_ADDRESS = 'redis://127.0.0.1:6379'
$env:SHORT_LINK_REDIS_PASSWORD = '你的 Redis 密码'
.\mvnw.cmd -pl project spring-boot:run
```

短码创建需要 Redis 布隆过滤器。Redis 无密码时可省略密码环境变量。过滤器参考原项目配置，预期容量为 1 亿、误判率为 0.001，按位图估算约需 171 MiB，实际内存取决于数据和 Redis 实现。已有数据库记录不会自动回填到过滤器，短码唯一索引仍会阻止重复写入。

`admin` 默认监听 8002，需预先准备独立的 `shortlink_admin` 数据库，并通过 `SHORT_LINK_ADMIN_DB_URL`、`SHORT_LINK_ADMIN_DB_USERNAME`、`SHORT_LINK_ADMIN_DB_PASSWORD` 和 `SHORT_LINK_REDIS_*` 环境变量提供连接信息。启动命令为 `.\mvnw.cmd -pl admin spring-boot:run`，健康检查地址为 `http://localhost:8002/actuator/health`。网关默认将 `/api/short-link/admin/**` 转发至该服务。`POST /api/short-link/admin/v1/user` 创建用户，`GET /api/short-link/admin/v1/user/has-username?username=...` 返回是否可注册。密码以 BCrypt 哈希保存；`POST /api/short-link/admin/v1/user/login` 校验密码并生成登录信息。

首次连接空库时，Flyway 会执行 `project/src/main/resources/db/migration/V1__create_short_link.sql`，并在 `flyway_schema_history` 中记录结果。健康检查自动化测试使用独立的测试配置，可直接用 `verify` 运行。

服务启动后，在另一个终端请求健康接口，预期返回 HTTP 200，JSON 的 `status` 字段为 `UP`。

```powershell
curl.exe -i http://localhost:8001/actuator/health
```

分组接口沿用 `/api/short-link/admin/v1/group`，支持新增、查询、修改、删除和 `POST /sort` 排序，调用时携带登录取得的 `username` 和 `token` 请求头。分组列表通过 `SHORT_LINK_PROJECT_URI` 指定的 `project` 服务查询短链数量。接口细节见 [参考接口文档](reference_api_docs.md)。

## 开发与验收

当前可通过 `POST /api/short-link/v1/create` 创建短链，JSON 请求包含 `originUrl` 和 `gid`。成功时返回 `code` 为 `0`，`data` 中包含 `shortUri`、`originUrl` 和 `gid`。例如：

```json
{"originUrl":"https://example.com/path","gid":"demo"}
```

目前返回的是短码，跳转接口和短链域名尚未配置。有效期、描述等字段暂不支持。业务接口成功、参数错误和服务异常统一返回 HTTP 200 和包含 `code`、`message`、`data`、`requestId`、`success` 的 Result。调用方根据 `code` 判断结果，`0` 表示成功，`A000001` 表示请求错误，`B000001` 表示服务异常。当前未接入请求 ID，`requestId` 为 null。

通过网关访问业务接口时，缺少或无效的登录凭证也返回 HTTP 200，`code` 为 `A000001`，`message` 为 `Token validation error`。

1. 每项需求写明目标、验收条件和参考行为。兼容原项目的接口时，记录请求、响应和关键边界。
2. 提交信息写清任务号和意图，例如 `feat: [SL-001] 启动短链核心服务`。
3. 提交前运行 `verify`，记录检查结果，自审改动及测试。接入 CI 后，用 PR 做评审并依赖 CI 提供合并前的构建结果。
4. 一个阶段通过验收后再打标签。做改进时记录问题、复现方式、修改和同口径的验证结果。

## SL-001 启动核心服务

- [x] 根 POM 登记 `project`，子模块可以构建为可启动的 Spring Boot JAR。
- [x] `project` 默认监听 `8001`，健康接口返回 HTTP 200，状态为 `UP`。
- [x] `mvnw.cmd -B clean verify` 运行健康检查测试。测试在随机端口启动应用，验证真实 HTTP 响应。

验收通过后进入 SL-002，先对照原项目确认单条创建与跳转的接口契约，再实现第一条完整的业务链路。
