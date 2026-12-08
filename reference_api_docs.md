# 参考项目（Short-link）后端接口文档

本文档整理自参考项目 `D:\Java\Short-link` 的 `gateway`、`project` 与 `admin` 模块源码，涵盖鉴权约定、统一返回结构及全部接口定义。

---

## 一、全局约定

### 1. 网关路由与鉴权（`gateway`）
- **路由规则**（[application-dev.yaml](file:///d:/Java/Short-link/gateway/src/main/resources/application-dev.yaml)）：
  - `/api/short-link/admin/**` → `short-link-admin`
  - `/api/short-link/**` → `short-link-project`
- **Token 校验**（[TokenValidateGatewayFilterFactory.java](file:///d:/Java/Short-link/gateway/src/main/java/com/nageoffer/shortlink/gateway/filter/TokenValidateGatewayFilterFactory.java)）：
  - 除白名单外，请求头需携带：
    - `username`：用户名
    - `token`：登录凭证
  - **白名单接口**（无需登录即可访问）：
    - `POST /api/short-link/admin/v1/user`（用户注册）
    - `POST /api/short-link/admin/v1/user/login`（用户登录）
    - `GET /api/short-link/admin/v1/user/has-username`（校验用户名是否存在）
  - 校验失败返回 **HTTP 401**：`{"status": 401, "message": "Token validation error"}`。

### 2. 统一响应格式
除短链跳转（`302` 重定向）、404 页面跳转及 `admin` 批量创建（Excel 文件流下载）外，业务接口统一返回 `Result<T>`：

```json
{
  "code": "0",
  "message": null,
  "data": {},
  "requestId": null
}
```
- `code == "0"` 表示成功；非 `"0"` 为业务或系统错误码。

---

## 二、中台核心服务（`project`）

### 1. 短链接管理（[ShortLinkController.java](file:///d:/Java/Short-link/project/src/main/java/com/nageoffer/shortlink/project/controller/ShortLinkController.java)）

| 功能 | 方法 | 路径 | 请求参数 | 返回类型 |
| :--- | :--- | :--- | :--- | :--- |
| 短链接跳转 | `GET` | `/{short-uri}` | Path: `short-uri` | 无（`302` 重定向至原始链接） |
| 创建短链接 | `POST` | `/api/short-link/v1/create` | Body: `ShortLinkCreateReqDTO` (`domain`, `originUrl`, `gid`, `createdType`, `validDateType`, `validDate`, `describe`) | `Result<ShortLinkCreateRespDTO>` |
| 分布式锁创建短链接 | `POST` | `/api/short-link/v1/create/by-lock` | Body: `ShortLinkCreateReqDTO`（同上） | `Result<ShortLinkCreateRespDTO>` |
| 批量创建短链接 | `POST` | `/api/short-link/v1/create/batch` | Body: `ShortLinkBatchCreateReqDTO` (`originUrls`, `describes`, `gid`, `createdType`, `validDateType`, `validDate`) | `Result<ShortLinkBatchCreateRespDTO>` |
| 修改短链接 | `POST` | `/api/short-link/v1/update` | Body: `ShortLinkUpdateReqDTO` (`originUrl`, `fullShortUrl`, `originGid`, `gid`, `validDateType`, `validDate`, `describe`) | `Result<Void>` |
| 分页查询短链接 | `GET` | `/api/short-link/v1/page` | Query: `ShortLinkPageReqDTO` (`gid`, `orderTag`, 及分页参数 `current`, `size`) | `Result<IPage<ShortLinkPageRespDTO>>` |
| 查询分组内短链数量 | `GET` | `/api/short-link/v1/count` | Query: `requestParam` (`List<String>` 分组 `gid` 列表) | `Result<List<ShortLinkGroupCountQueryRespDTO>>` |

> [!NOTE]
> `POST /api/short-link/v1/create` 配置了 Sentinel 限流注解 `@SentinelResource("create_short-link")`。

### 2. 回收站管理（[RecycleBinController.java](file:///d:/Java/Short-link/project/src/main/java/com/nageoffer/shortlink/project/controller/RecycleBinController.java)）

| 功能 | 方法 | 路径 | 请求参数 | 返回类型 |
| :--- | :--- | :--- | :--- | :--- |
| 移入回收站 | `POST` | `/api/short-link/v1/recycle-bin/save` | Body: `RecycleBinSaveReqDTO` (`gid`, `fullShortUrl`) | `Result<Void>` |
| 分页查询回收站 | `GET` | `/api/short-link/v1/recycle-bin/page` | Query: `ShortLinkRecycleBinPageReqDTO` (`gidList`, `current`, `size`) | `Result<IPage<ShortLinkPageRespDTO>>` |
| 恢复短链接 | `POST` | `/api/short-link/v1/recycle-bin/recover` | Body: `RecycleBinRecoverReqDTO` (`gid`, `fullShortUrl`) | `Result<Void>` |
| 彻底删除短链接 | `POST` | `/api/short-link/v1/recycle-bin/remove` | Body: `RecycleBinRemoveReqDTO` (`gid`, `fullShortUrl`) | `Result<Void>` |

### 3. 监控统计（[ShortLinkStatsController.java](file:///d:/Java/Short-link/project/src/main/java/com/nageoffer/shortlink/project/controller/ShortLinkStatsController.java)）

| 功能 | 方法 | 路径 | 请求参数 | 返回类型 |
| :--- | :--- | :--- | :--- | :--- |
| 单个短链监控数据 | `GET` | `/api/short-link/v1/stats` | Query: `ShortLinkStatsReqDTO` (`fullShortUrl`, `gid`, `startDate`, `endDate`, `enableStatus`) | `Result<ShortLinkStatsRespDTO>` |
| 分组短链监控数据 | `GET` | `/api/short-link/v1/stats/group` | Query: `ShortLinkGroupStatsReqDTO` (`gid`, `startDate`, `endDate`) | `Result<ShortLinkStatsRespDTO>` |
| 单个短链访问记录 | `GET` | `/api/short-link/v1/stats/access-record` | Query: `ShortLinkStatsAccessRecordReqDTO` (`fullShortUrl`, `gid`, `startDate`, `endDate`, `enableStatus`, `current`, `size`) | `Result<IPage<ShortLinkStatsAccessRecordRespDTO>>` |
| 分组短链访问记录 | `GET` | `/api/short-link/v1/stats/access-record/group` | Query: `ShortLinkGroupStatsAccessRecordReqDTO` (`gid`, `startDate`, `endDate`, `current`, `size`) | `Result<IPage<ShortLinkStatsAccessRecordRespDTO>>` |

### 4. 辅助工具与页面（[UrlTitleController.java](file:///d:/Java/Short-link/project/src/main/java/com/nageoffer/shortlink/project/controller/UrlTitleController.java)、[ShortLinkNotfoundController.java](file:///d:/Java/Short-link/project/src/main/java/com/nageoffer/shortlink/project/controller/ShortLinkNotfoundController.java)）

| 功能 | 方法 | 路径 | 请求参数 | 返回类型 |
| :--- | :--- | :--- | :--- | :--- |
| 获取网站标题 | `GET` | `/api/short-link/v1/title` | Query: `url` (`String`) | `Result<String>` |
| 短链不存在页面 | `ANY` | `/page/notfound` | 无 | 视图模板 `"notfound"` |

---

## 三、后台管理服务（`admin`）

### 1. 用户管理（[UserController.java](file:///d:/Java/Short-link/admin/src/main/java/com/nageoffer/shortlink/admin/controller/UserController.java)）

| 功能 | 方法 | 路径 | 请求参数 | 返回类型 | 限流/鉴权 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 查询用户信息（脱敏） | `GET` | `/api/short-link/admin/v1/user/{username}` | Path: `username` | `Result<UserRespDTO>` | 需登录 |
| 查询用户信息（无脱敏） | `GET` | `/api/short-link/admin/v1/actual/user/{username}` | Path: `username` | `Result<UserActualRespDTO>` | 需登录 |
| 查询用户名是否存在 | `GET` | `/api/short-link/admin/v1/user/has-username` | Query: `username` | `Result<Boolean>` | 白名单 |
| 注册用户 | `POST` | `/api/short-link/admin/v1/user` | Body: `UserRegisterReqDTO` (`username`, `password`, `realName`, `phone`, `mail`) | `Result<Void>` | 白名单 + `@RateLimit` |
| 修改用户 | `PUT` | `/api/short-link/admin/v1/user` | Body: `UserUpdateReqDTO` (`username`, `password`, `realName`, `phone`, `mail`) | `Result<Void>` | 需登录 |
| 用户登录 | `POST` | `/api/short-link/admin/v1/user/login` | Body: `UserLoginReqDTO` (`username`, `password`) | `Result<UserLoginRespDTO>` | 白名单 + `@RateLimit` |
| 检查是否登录 | `GET` | `/api/short-link/admin/v1/user/check-login` | Query: `username`, `token` | `Result<Boolean>` | 需登录 |
| 退出登录 | `DELETE` | `/api/short-link/admin/v1/user/logout` | Query: `username`, `token` | `Result<Void>` | 需登录 |

### 2. 分组管理（[GroupController.java](file:///d:/Java/Short-link/admin/src/main/java/com/nageoffer/shortlink/admin/controller/GroupController.java)）

| 功能 | 方法 | 路径 | 请求参数 | 返回类型 |
| :--- | :--- | :--- | :--- | :--- |
| 新增分组 | `POST` | `/api/short-link/admin/v1/group` | Body: `ShortLinkGroupSaveReqDTO` (`name`) | `Result<Void>`（带 `@RateLimit`） |
| 查询分组集合 | `GET` | `/api/short-link/admin/v1/group` | 无（从登录上下文取当前用户） | `Result<List<ShortLinkGroupRespDTO>>` |
| 修改分组名称 | `PUT` | `/api/short-link/admin/v1/group` | Body: `ShortLinkGroupUpdateReqDTO` (`gid`, `name`) | `Result<Void>` |
| 删除分组 | `DELETE` | `/api/short-link/admin/v1/group` | Query: `gid` (`String`) | `Result<Void>` |
| 排序分组 | `POST` | `/api/short-link/admin/v1/group/sort` | Body: `List<ShortLinkGroupSortReqDTO>` (`gid`, `sortOrder`) | `Result<Void>` |

### 3. 后管聚合代理接口（经 OpenFeign 调用 `project`）

- **短链接管理**（[admin ShortLinkController.java](file:///d:/Java/Short-link/admin/src/main/java/com/nageoffer/shortlink/admin/controller/ShortLinkController.java)）：
  - `POST /api/short-link/admin/v1/create` → 创建短链接（带 `@RateLimit`）
  - `POST /api/short-link/admin/v1/create/batch` → 批量创建并**导出 Excel 文件流**（带 `@RateLimit`）
  - `POST /api/short-link/admin/v1/update` → 修改短链接
  - `GET /api/short-link/admin/v1/page` → 分页查询短链接（`gid`, `orderTag`, `current`, `size`）
- **回收站管理**（[admin RecycleBinController.java](file:///d:/Java/Short-link/admin/src/main/java/com/nageoffer/shortlink/admin/controller/RecycleBinController.java)）：
  - `POST /api/short-link/admin/v1/recycle-bin/save` → 移入回收站
  - `GET /api/short-link/admin/v1/recycle-bin/page` → 分页查询回收站（`admin` 层会补充当前用户的分组列表）
  - `POST /api/short-link/admin/v1/recycle-bin/recover` → 恢复短链接
  - `POST /api/short-link/admin/v1/recycle-bin/remove` → 彻底删除短链接
- **监控统计**（[admin ShortLinkStatsController.java](file:///d:/Java/Short-link/admin/src/main/java/com/nageoffer/shortlink/admin/controller/ShortLinkStatsController.java)）：
  - `GET /api/short-link/admin/v1/stats` → 单个短链监控
  - `GET /api/short-link/admin/v1/stats/group` → 分组监控
  - `GET /api/short-link/admin/v1/stats/access-record` → 单个短链访问记录
  - `GET /api/short-link/admin/v1/stats/access-record/group` → 分组访问记录
- **URL 标题**（[admin UrlTitleController.java](file:///d:/Java/Short-link/admin/src/main/java/com/nageoffer/shortlink/admin/controller/UrlTitleController.java)）：
  - `GET /api/short-link/admin/v1/title` → 根据 `url` 获取网站标题

---

## 四、当前 `My_ShortLink` 复刻进度对照

- **已实现**：
  - `project`：`POST /api/short-link/v1/create`、公开短链跳转 `GET /{shortUri}`、内部短链分页和修改、内部批量计数，以及 `/actuator/health`。
  - `admin`：用户模块的 8 个接口已全部实现：
    - `GET /api/short-link/admin/v1/user/has-username`：用户名可用性查询（`data=true` 表示可注册，`false` 表示已存在）。
    - `POST /api/short-link/admin/v1/user`：用户注册（BCrypt 加密存储密码，重复返回 `A000001`）。
    - `POST /api/short-link/admin/v1/user/login`：用户登录（使用 `BCryptPasswordEncoder.matches` 验密，写入 Redis Hash `short-link:login:<username>` 并设置 30 分钟过期；Redis 仅存 `id`、`username`、`realName`，不存密码）。
    - `GET /api/short-link/admin/v1/user/check-login`：检查用户是否登录（查询 Redis Hash）。
    - `DELETE /api/short-link/admin/v1/user/logout`：退出登录（校验已登录后删除对应 Redis 登录 Key）。
    - `GET /api/short-link/admin/v1/user/{username}`：查询脱敏用户信息（手机号脱敏为 `138****5678`）。
    - `GET /api/short-link/admin/v1/actual/user/{username}`：查询无脱敏用户信息。
    - `PUT /api/short-link/admin/v1/user`：修改用户信息（若传入新密码则重新 BCrypt 哈希，并通过 `UserContext` 校验目标用户与当前登录用户一致）。
  - `gateway`：健康检查，`/api/short-link/admin/**` 优先转发至 `admin`（默认 `http://127.0.0.1:8002`），`/api/short-link/**` 转发至 `project`（默认 `http://127.0.0.1:8001`），以及 `TokenValidateGatewayFilterFactory` 鉴权过滤器。注册、登录、用户名查询和公开短链跳转可匿名访问。
  - 当前网关鉴权失败返回 HTTP 200 和 `{"code":"A000001","message":"Token validation error","data":null,"requestId":null,"success":false}`，与参考项目的 HTTP 401 和 `status` 响应不同。`A000001` 为当前通用客户端错误码。
  - `admin` 分组接口已实现，路径、方法及参数见第三节分组管理表。经网关鉴权后，`admin` 通过 `UserTransmitFilter` 将请求头中的 `userId`、`username`、`realName` 写入 `UserContext`（请求结束清理），分组接口与修改用户接口直接从 `UserContext` 获取当前登录用户，不再重复查 Redis 验密；列表返回 `gid`、`name`、`sortOrder` 和 `shortLinkCount`，无短链的分组计数为 0。
  - 新增分组默认每人最多 20 个有效分组。修改、删除或排序中的分组不存在或不属于当前用户时返回 `A000001`。删除分组前会调用 `GET /internal/groups/{gid}/non-deleted-count` 校验该分组下是否仍存在正常或回收站状态的短链（不含已彻底删除的短链），若仍存在则拦截并返回 `A000001`（参考项目不校验分组是否为空，属于改进差异）。排序请求里的分组一起更新，失败时全部回滚。业务接口统一返回 HTTP 200。
  - `admin` 已实现短链单条创建、批量创建、分页和修改，校验当前用户的有效分组后通过 OpenFeign 访问 `project`。分组计数继续调用 `POST /internal/groups/short-link-counts`。
  - 短链回收站的四个后台接口已实现。`admin` 校验分组归属，通过 OpenFeign 调用 `project` 的 `/internal/short-links/recycle-bin/**`。
- **待实现**：
  - `project` 的四个访问统计与访问记录接口，以及参考项目的分组计数兼容路径 `GET /api/short-link/v1/count`。
  - `gateway` 模块接入 Nacos 服务发现（`lb://`）。
  - `admin` 的四个统计代理接口，以及参考分组新增接口的限流。
- **开发范围调整**：参考项目的分布式锁独立创建入口 `create/by-lock` 和网页标题接口已从当前项目的开发清单移除。

### 当前短链管理与跳转接口

| 接口 | 请求 | 成功响应 |
| --- | --- | --- |
| `POST /api/short-link/admin/v1/create` | 必填 `originUrl`、`gid`，可选 `createdType`、`validDateType`、`validDate`、`describe`、`domain` | `Result` 包含 `shortUri`、`fullShortUrl`、`originUrl`、`gid` |
| `GET /{shortUri}` | 路径传短码，可匿名访问 | HTTP 302。有效短链的 `Location` 为目标地址，不存在或已失效时为 `/page/notfound` |
| `GET /page/notfound` | 可匿名访问 | HTTP 200，返回提示短链不存在或已失效的 HTML 页面 |
| `GET /api/short-link/admin/v1/page` | 必填 `gid`，可选 `current`（默认 1）、`size`（默认 10，最大 100）、`orderTag`（默认按 `createTime` 倒序） | `Result` 包含 `records`、`total`、`current`、`size`、`pages` |
| `PUT /api/short-link/admin/v1/update` | 传 `fullShortUrl` 或 `shortUri`，同时传 `originGid`、`gid`、`originUrl`，可选 `validDateType`、`validDate`、`describe` | `Result<Void>` |

### 当前批量创建接口

| 调用方 | 端点 | 正常处理后的返回 |
| --- | --- | --- |
| 后台经网关访问 | `POST /api/short-link/admin/v1/create/batch` | HTTP 200 和 `short-links.xlsx`。成功项列出标题、短链接和原始链接。有失败项时附带失败明细表 |
| `admin` 经 OpenFeign 调用 | `POST /internal/short-links/create/batch` | `Result` 的 `data` 包含成功数 `total`、成功列表 `baseLinkInfos` 和失败列表 `failures` |

请求必填 `gid` 和 `originUrls`，每批 1–100 条。可选 `describes`，传入时按位置与 URL 一一对应。整批共用 `createdType`、`validDateType` 和 `validDate`。后台默认 `createdType=1`，内部调用默认 `0`。自定义有效期使用 `yyyy-MM-dd HH:mm:ss` 格式的北京时间。`domain` 为兼容字段，短链域名仍从公开地址配置读取。

分组归属或整批参数校验失败时，返回 HTTP 200 和业务码 `A000001`。单条 URL 或描述校验失败时，返回从 1 开始的输入序号与失败原因，继续处理其他条目。存储或短码生成出现异常时，保留已确认成功的条目，报告当前条目，并把剩余条目标记为未尝试。

参考项目的后台路径和 Excel 成功列与当前一致。当前通过内部路径访问 `project`，沿用网关鉴权，并用服务端每批 100 条的上限对齐参考控制台。Excel 增加失败明细，便于定位需要处理的输入。

### 当前回收站接口

后台接口经网关鉴权。三个写接口都要求 `gid`，以 `fullShortUrl` 或 `shortUri` 标识短链，同时提供时两者必须一致。分页的分组范围由 `admin` 从当前用户的有效分组确定。

| 后台端点 | 参数和行为 | 返回 |
| --- | --- | --- |
| `POST /api/short-link/admin/v1/recycle-bin/save` | 停用短链并移入回收站 | `Result<Void>` |
| `GET /api/short-link/admin/v1/recycle-bin/page` | `current` 默认 1，`size` 默认 10、最大 100。按移入时间和主键升序分页，无有效分组时返回空页 | `Result` 包含 `records`、`total`、`current`、`size`、`pages` |
| `POST /api/short-link/admin/v1/recycle-bin/recover` | 恢复回收站中的短链，保留原业务有效期 | `Result<Void>` |
| `POST /api/short-link/admin/v1/recycle-bin/remove` | 永久删除回收站中的短链，保留数据库记录及短码 | `Result<Void>` |

同一短链已经处于请求的目标状态时，重复请求返回成功。分组不匹配、短链不存在或状态不允许时，返回 HTTP 200 与业务码 `A000001`。移入回收站或永久删除后的短链从普通分页和分组计数中排除，公开跳转返回 302 至 `/page/notfound`。

管理接口使用 HTTP 200 和业务状态码。后台创建默认 `createdType=1`，直接调用 `project` 默认 `createdType=0`。`validDateType` 默认 `0`（永久有效，更新为永久时清除到期时间），值为 `1` 时必须提供 `yyyy-MM-dd HH:mm:ss` 格式的北京时间。`domain` 是兼容字段，完整短链统一使用 `SHORT_LINK_PUBLIC_BASE_URL`，默认 `http://127.0.0.1:8000`。

后台修改校验原分组和目标分组均属于当前用户，短码保持不变。分页记录包含目标 URL、分组、有效期、描述和创建时间。目前支持按创建时间排序，访问量排序和统计字段随统计功能接入。

参考项目通过公开 API 风格的 `project` 路径提供分页和修改。当前使用 `GET /internal/short-links/page` 与 `PUT /internal/short-links/update` 供 `admin` 调用。短链更新在参考项目使用 `POST`，当前后台和内部接口使用 `PUT`。当前跳转先查 Caffeine 本地缓存，再查 Redis，并使用布隆过滤器、空值缓存及按短码加锁回源。回源按短码查询单表，访问统计仍待接入。失效页面由静态 HTML 提供。
