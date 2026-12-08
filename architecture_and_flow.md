# 当前核心架构与业务流程图

本文档基于 `D:\Java\My_ShortLink` 当前实际代码编写，描述现有系统架构、核心业务流程及全局异常处理链路。

---

## 一、当前系统架构

### 1. 模块与分层结构
当前 Maven 工程登记了 `project`（端口 `8001`）、`admin`（端口 `8002`）与 `gateway`（端口 `8000`）三个应用，并在 `console-vue/` 提供基于 Vue 3 + Vite（端口 `5173`）的管理控制台前端。前端开发服务器通过 `/api` 代理转发至网关（默认 `http://127.0.0.1:8000`），网关优先将 `/api/short-link/admin/**` 转发至 `admin`，将 `/api/short-link/**` 转发至 `project`，并通过 `TokenValidateGatewayFilterFactory` 校验 Redis 登录信息。两个目标地址当前均为直连，可通过环境变量配置。`admin` 已实现完整用户管理接口（注册、可用性查询、登录、检查登录、退出登录、脱敏/无脱敏查询、修改）。

```mermaid
flowchart LR
    Client["调用方 / 客户端"] --> Controller["Controller 层 (ShortLinkController)"]
    Controller -->|异常抛出| Advice["全局异常处理 (GlobalExceptionHandler)"]
    Controller --> Service["Service 层 (ShortLinkServiceImpl)"]
    Service -->|前置判重 / 写入| Redis["Redis (Redisson RBloomFilter)"]
    Service -->|持久化 / 唯一键兜底| Mapper["Mapper 层 (ShortLinkMapper)"]
    Mapper --> MySQL["MySQL (short_link 表)"]
```

- **接入层**：[ShortLinkController.java](file:///d:/Java/My_ShortLink/project/src/main/java/com/myshortlink/project/controller/ShortLinkController.java) 提供 `POST /api/short-link/v1/create`，结合 [GlobalExceptionHandler.java](file:///d:/Java/My_ShortLink/project/src/main/java/com/myshortlink/project/common/web/GlobalExceptionHandler.java) 统一返回 `Result<T>`（HTTP 200）。
- **业务层**：[ShortLinkServiceImpl.java](file:///d:/Java/My_ShortLink/project/src/main/java/com/myshortlink/project/service/impl/ShortLinkServiceImpl.java) 负责参数校验、6 位 Base62 随机短码生成、布隆过滤器判重及数据库冲突重试。
- **配置与存储层**：[BloomFilterConfiguration.java](file:///d:/Java/My_ShortLink/project/src/main/java/com/myshortlink/project/config/BloomFilterConfiguration.java) 配置 Redisson 客户端（`@Lazy`）与布隆过滤器（参数从 [application.yml](file:///d:/Java/My_ShortLink/project/src/main/resources/application.yml) 读取）；[ShortLinkMapper.java](file:///d:/Java/My_ShortLink/project/src/main/java/com/myshortlink/project/dao/mapper/ShortLinkMapper.java) 负责写入 `short_link` 表。

> [!NOTE]
> 访问统计的后台聚合接口，以及 `gateway` 的 Nacos 服务发现（`lb://`）尚待接入。

分组请求经网关校验和转发，`admin` 从 `UserContext` 获取当前用户。控制器依赖 `GroupService` 接口，分组业务由 `service.impl.GroupServiceImpl` 实现。新增分组在数据库事务中锁定该用户行，检查有效分组数量并插入，`gid` 冲突时有限重试。修改、删除和排序均按用户名和有效状态限定操作范围。删除分组前通过 `ShortLinkGroupCountClient` 调用 `project` 的 `GET /internal/groups/{gid}/non-deleted-count` 校验分组下不存在正常（`status=0`）或回收站（`status=1`）短链后再软删除，避免产生后台不可见的孤儿短链。排序在同一事务中执行，删除保留分组记录和标识。

`admin` 通过 OpenFeign 客户端 `ShortLinkGroupCountClient` 直连 `project`，批量查询列表中各分组的正常状态短链数。连接地址由 `SHORT_LINK_PROJECT_URI` 配置，连接超时为 3 秒，读取超时为 5 秒。计数接口 `POST /internal/groups/short-link-counts` 位于服务间网络，网关路由不匹配这个路径。

参考分组实现使用分片、Redis 分布式锁、布隆过滤器和独立的分组标识表。当前使用单表唯一约束和数据库行锁处理唯一性及并发上限。

后台创建、分页和修改经网关转发到 `admin`，由 `GroupService` 按当前用户校验有效分组，`ShortLinkManagementClient` 再通过 OpenFeign 调用 `project`。创建复用 `POST /api/short-link/v1/create`，分页使用 `GET /internal/short-links/page`，后台更新 `PUT /api/short-link/admin/v1/update` 转发到 `PUT /internal/short-links/update`。内部路径由服务间网络访问。前端后台操作使用 `/api/short-link/admin/**`，分组归属校验由该入口提供。

批量创建入口为 `POST /api/short-link/admin/v1/create/batch`。`admin` 校验一次分组归属，再通过 OpenFeign 向 `project` 提交整批请求。`project` 校验公共参数，复用单条创建的短码生成、布隆过滤器、短码锁和缓存预热逻辑，逐条写入。成功条目和失败明细一起返回给 `admin`，由 `admin` 使用 Apache POI 生成 Excel 下载。

修改会校验原分组和目标分组，`project` 以原分组、短码和正常状态作为 SQL 更新条件，一条语句更新 URL、分组、有效期和描述。普通分页按创建时间和主键倒序读取正常状态短链，结果包含总条数、页码、每页条数和总页数。

回收站的写操作由 `admin` 校验当前用户是否拥有请求中的有效分组，分页由 `admin` 查询当前用户的有效分组列表。四个操作通过现有的 `ShortLinkManagementClient` 调用 `project` 的内部接口。短链移入回收站后暂停跳转，恢复时保留原业务有效期，永久删除后保留数据库记录并禁止恢复。

公开短链入口 `GET /{shortUri}` 由网关直接转发到 `project`。Controller 通过 `sendRedirect()` 发出 HTTP 302，目的地为原始 URL 或 `/page/notfound`，两个分支均附带 `Cache-Control: no-store`。Tomcat 保留失效页面的相对跳转路径，浏览器继续请求同一个公开域名。完整短链由 `SHORT_LINK_PUBLIC_BASE_URL` 生成，默认 `http://127.0.0.1:8000`。

跳转先读取当前 `project` 实例的 Caffeine 本地缓存，本地未命中再读取 Redis 的 `my-shortlink:redirect:<shortUri>`。两层缓存均未命中时，已完成回填的布隆过滤器可筛掉不存在的短码。可能存在的短码按短码获取 Redisson 锁，再读一次缓存，最后才通过 MySQL 的区分大小写唯一索引查询。`project` 启动时分批回填旧短码，过滤器未就绪、就绪标记丢失或跳转读取 Redis 失败时通过 MySQL 核实记录。

Redis 中带业务有效期的短链缓存到业务到期时间，永久短链缓存 30 天，查库确认不存在或过期的短链缓存空值 30 分钟。带业务有效期的短链使用 Redis 的剩余 TTL 作为本地 TTL。永久短链、空值和缺少业务到期标记的旧缓存使用默认本地 TTL（2 秒），Redis 的剩余 TTL 更短时使用较短的值。Redis Key 无过期时间时也使用默认本地 TTL。

跳转缓存通过 `StringRedisTemplate` 和 Lua 一次读取 URL、剩余 TTL 和业务到期标记。写入时，带业务有效期的短链将标记与 URL 一起写入，两者同时过期。旧缓存保留原有 URL，回源重建后按数据库中的业务有效期写入。模板通过 `RedissonConnectionFactory` 复用现有 Redis 客户端，与布隆过滤器、分布式锁和 Pub/Sub 使用同一连接配置。本地缓存默认每实例最多 10,000 项，可通过 `SHORT_LINK_REDIRECT_LOCAL_CACHE_MAX_SIZE` 与 `SHORT_LINK_REDIRECT_LOCAL_CACHE_TTL` 调整容量和默认 TTL。

创建、修改、回收站状态变更与回源复用同一把短码锁。创建成功后预热两层缓存。修改或切换状态时，在锁内删除 Redis 中的跳转记录和业务到期标记，清理当前实例的本地缓存，通过 Redis Pub/Sub 通知其他实例后再写入 MySQL。等待锁的回源请求会在状态写入后查询 MySQL，只解析正常状态且仍在有效期内的短链。恢复时也会清理回收期间生成的空值缓存。其他实例的通知异步生效，通知丢失时，旧值最多保留其剩余的本地 TTL。永久短链默认最多保留 2 秒，带业务有效期的短链可能保留到原有缓存到期。

当前数据按短码定位单表。参考项目以完整短链为键，回源先查询路由表再按分组访问主表分片，跳转还会发送 RocketMQ 访问统计消息。

注册接口校验输入后将密码做 BCrypt 哈希，再写入 `t_user`。登录接口使用 `BCryptPasswordEncoder.matches` 验密后，将 `{id, username, realName}` 写入 Redis Hash `short-link:login:<username>`（30 分钟过期），供 `gateway` 鉴权使用。`admin` 通过 `UserTransmitFilter` 将网关透传的用户请求头写入 `UserContext`（请求结束时清理），修改用户与分组接口直接从 `UserContext` 读取当前登录用户，不再重复校验 Redis Token；当前不创建默认分组，也未接入参考项目的注册布隆过滤器、分布式锁或限流。

---

## 二、核心业务流程：短链接创建

### 1. 创建链路流程图

```mermaid
flowchart TD
    A["接收 POST /api/short-link/v1/create"] --> B["DTO 反序列化校验 (@JsonAnySetter 拒绝未知字段)"]
    B --> C["校验原始 URL、分组 ID、创建类型、有效期和描述"]
    C --> D["进入重试循环 (attempt = 0 .. 9)"]
    D --> E["SecureRandom 生成 6 位 Base62 短码"]
    E --> F{"shortUriBloomFilter.contains(shortUri)"}
    F -- "true (可能已存在)" --> G{"attempt < 9 ?"}
    F -- "false (过滤器未命中)" --> H["shortUriBloomFilter.add(shortUri)"]
    H --> I["加短码锁，清除跳转缓存，写入 MySQL"]
    I -- "成功" --> J["预热跳转缓存，释放锁并返回创建结果"]
    I -- "DuplicateKeyException" --> G
    G -- "是 (继续下一轮)" --> D
    G -- "否 (达到上限 10 次)" --> K["抛出 IllegalStateException"]
```

### 2. 关键链路时序图

```mermaid
sequenceDiagram
    actor User as 调用方
    participant Ctrl as ShortLinkController
    participant Svc as ShortLinkServiceImpl
    participant Redis as Redis
    participant DB as MySQL (short_link)

    User->>Ctrl: POST /api/short-link/v1/create
    Ctrl->>Svc: createShortLink(request)
    Svc->>Svc: 校验目标 URL、分组标识与短链属性

    loop 最多尝试 MAX_ATTEMPTS (10次)
        Svc->>Svc: SecureRandom 生成 6 位 Base62
        Svc->>Redis: 布隆过滤器 contains(shortUri)
        alt 已存在 / 误判
            Redis-->>Svc: true (跳过本轮重试)
        else 不存在
            Redis-->>Svc: false
            Svc->>Redis: 布隆过滤器 add(shortUri)
            Svc->>Redis: 获取短码锁并清除跳转缓存
            Svc->>DB: insert(shortLink)
            alt 插入成功
                DB-->>Svc: 1
                Svc->>Redis: 预热跳转缓存并释放锁
                Svc-->>Ctrl: ShortLink
                Ctrl-->>User: HTTP 200 Result(code="0", data)
            else 唯一索引冲突 DuplicateKeyException
                DB-->>Svc: 抛出异常 (未达上限则继续循环)
                Svc->>Redis: 释放短码锁
            end
        end
    end

    Note over Svc,Ctrl: 10次均失败则抛出 IllegalStateException
```

---

## 三、全局请求与异常处理流程

当前系统遵循“**业务与可处理异常统一返回 HTTP 200，通过 `Result.code` 区分结果**”的协议约定：

网关鉴权失败时直接返回 HTTP 200，响应字段为 `code`、`message`、`data`、`requestId`、`success`，其中 `code` 为 `A000001`。鉴权通过后请求才会转发到 `project`。网关当前使用本模块的响应对象实现相同的 JSON 结构。

网关使用 Hutool JSON 解析 Redis 中的用户信息，读取 `id` 和 `realName` 后写入下游请求头，并使用 Hutool JSON 序列化鉴权失败响应。参考项目使用 Fastjson2 处理 JSON。

网关以 INFO 级别记录白名单放行、鉴权成功和凭证校验失败，日志包含请求 ID 和请求方法，不记录凭证和用户信息。

```mermaid
flowchart LR
    Req["HTTP 请求"] --> Dispatch["DispatcherServlet"]
    Dispatch -- "正常处理" --> Ok["HTTP 200 + Result(code='0', data)"]
    Dispatch -- "IllegalArgumentException (参数/未知字段)" --> E1["HTTP 200 + Result(code='A000001', message)"]
    Dispatch -- "Spring MVC 4xx (JSON解析/方法不支持等)" --> E2["HTTP 200 + Result(code='A000001', 'Invalid request')"]
    Dispatch -- "其他未捕获 Exception / 5xx" --> E3["HTTP 200 + Result(code='B000001', 'Internal server error')"]
```
