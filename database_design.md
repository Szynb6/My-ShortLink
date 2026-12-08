# 当前数据库设计文档

本文档基于 `D:\Java\My_ShortLink` 当前实际源码与 Flyway 迁移脚本编写，反映当前阶段的表结构与设计约定。

---

## 一、数据库与迁移基线

- **数据库引擎**：MySQL（InnoDB，默认字符集 `utf8mb4`）
- **迁移工具**：Flyway，脚本目录位于 [project/src/main/resources/db/migration](file:///d:/Java/My_ShortLink/project/src/main/resources/db/migration)
- **Admin 迁移**：默认连接独立数据库 `shortlink_admin`，迁移位置为 `classpath:db/admin-migration`，历史表为 `flyway_schema_history_admin`。V1 创建 `t_user`，V2 创建 `t_group`，数据库及连接账号需在启动前准备。
- **持久层框架**：MyBatis-Plus 3.5.17（开启驼峰映射 `map-underscore-to-camel-case: true`，主键策略 `id-type: auto`）

---

## 二、当前表结构设计

`project` 包含 `short_link`，`admin` 包含 `t_user` 和 `t_group`。两个模块的迁移历史独立管理。

### `t_user`（用户表）

`id` 自增主键；`username` 为非空 `VARCHAR(256)` 并建唯一索引，使用 `utf8mb4_unicode_ci` 排序规则；`password` 为非空 `VARCHAR(512)`，存储 BCrypt 哈希；`real_name`、`phone`、`mail` 可为空。`deletion_time` 可为空，`create_time`、`update_time` 由数据库填充，`del_flag` 默认 0。完整定义见 `admin/src/main/resources/db/admin-migration/V1__create_user.sql`。

### `t_group`（短链接分组表）

`id` 为自增主键。`gid` 为 `VARCHAR(32)`，使用 ASCII 不区分大小写排序规则和全表唯一索引，当前生成 6 位。唯一约束覆盖已逻辑删除的分组，防止重复分配标识。`name` 为非空 `VARCHAR(64)`，`username` 为非空 `VARCHAR(256)`，用作分组归属。`sort_order` 和 `del_flag` 默认均为 0，`create_time` 和 `update_time` 由数据库维护。`(username, del_flag)` 索引用于查询和统计用户的有效分组。

### `short_link`（短链接主表）

```mermaid
erDiagram
    short_link {
        BIGINT id PK "自增主键"
        VARCHAR_8 short_uri UK "6位Base62短码 (ascii_bin区分大小写)"
        VARCHAR_1024 origin_url "原始长链接 (HTTP/HTTPS)"
        VARCHAR_32 gid "分组标识"
        TINYINT created_type "创建类型"
        TINYINT valid_date_type "有效期类型"
        DATETIME valid_date "失效时间"
        VARCHAR_1024 description "描述"
        TINYINT status "短链状态"
        DATETIME_3 recycled_at "最近一次移入回收站的时间"
        DATETIME_3 created_at "创建时间 (毫秒精度)"
    }
```

#### 字段明细

| 字段名 | SQL 类型 | 字符集 / 排序规则 | 非空 | 默认值 | 实体属性 | 说明 |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `id` | `BIGINT` | - | 是 | `AUTO_INCREMENT` | `id` | 数据库自增主键（`@TableId`） |
| `short_uri` | `VARCHAR(8)` | `ascii` / `ascii_bin` | 是 | - | `shortUri` | 短链接短码；当前业务生成固定 6 位 Base62（预留 8 位宽度）；使用 `ascii_bin` 保证区分大小写 |
| `origin_url` | `VARCHAR(1024)` | `utf8mb4` | 是 | - | `originUrl` | 原始目标 URL，业务层限制 1~1024 字符且为合法 HTTP/HTTPS URL |
| `gid` | `VARCHAR(32)` | `utf8mb4` | 是 | - | `gid` | 所属分组 ID，业务层限制 1~32 字符 |
| `created_type` | `TINYINT` | - | 是 | `0` | `createdType` | `0` 接口创建，`1` 控制台创建 |
| `valid_date_type` | `TINYINT` | - | 是 | `0` | `validDateType` | `0` 永久有效，`1` 自定义有效期 |
| `valid_date` | `DATETIME` | - | 否 | `NULL` | `validDate` | 失效时间按北京时间解释，永久链接存 `NULL` |
| `description` | `VARCHAR(1024)` | `utf8mb4` | 否 | `NULL` | `description` | 可选描述，对应接口字段 `describe` |
| `status` | `TINYINT` | - | 是 | `0` | `status` | `0` 正常，`1` 回收站，`2` 永久删除。由 `chk_short_link_status` 限制取值 |
| `recycled_at` | `DATETIME(3)` | - | 否 | `NULL` | `recycledAt` | 移入回收站时由数据库写入，恢复时清空，永久删除后保留 |
| `created_at` | `DATETIME(3)` | - | 是 | `CURRENT_TIMESTAMP(3)` | `createdAt` | 记录创建时间（毫秒精度）；实体标注 `FieldStrategy.NEVER`，由数据库自动填充且不可修改 |

#### 索引设计

| 索引名 | 类型 | 索引字段 | 作用说明 |
| :--- | :--- | :--- | :--- |
| `PRIMARY` | 主键索引 | `id` | 聚簇索引，保证行记录唯一标识 |
| `uk_short_link_short_uri` | 唯一索引 | `short_uri` | 保证短码全局唯一，并在并发冲突或布隆过滤器未命中历史数据时触发 `DuplicateKeyException` 兜底 |
| `idx_short_link_gid_status_created_at_id` | 联合索引 | `gid, status, created_at, id` | V4 替换 V3 的分组分页索引，支持按分组和状态筛选，以及正常短链的计数和分页 |

V3 为已有短链填入默认创建类型和永久有效标记，保留原短码、目标 URL、分组和创建时间。修改时用原分组和短码共同限定更新范围，移动分组时更新同一行。

V4 为已有短链设置正常状态，保留原业务有效期。回收站按分组和状态筛选，按 `recycled_at, id` 升序返回。永久删除使用状态 `2` 保留记录，`short_uri` 唯一索引继续占用该短码。

---

## 三、关键设计说明与后续演进方向

1. **为什么 `short_uri` 使用 `ascii_bin`？**
   - Base62 字符集包含 `0-9`、`A-Z`、`a-z`，大小写代表不同短码（如 `aB3x9K` 与 `ab3x9k` 不同）。
   - MySQL 默认的 `utf8mb4_general_ci` / `utf8mb4_0900_ai_ci` 不区分大小写，若直接用于 `short_uri` 会把大小写不同的短码判定为唯一索引冲突；使用 `ascii_bin` 既节省存储空间，又严格按二进制编码区分大小写。
2. **`short_uri` 长度预留**：
   - 当前表结构为 `VARCHAR(8)`，业务层生成固定 **6 位** Base62 随机短码，兼容未来扩展到 7~8 位短码。
3. 完整短链由配置的公开地址和 `short_uri` 组成。当前使用 `status` 表示短链生命周期，参考项目通过 `enable_status`、`del_flag` 和 `del_time` 组合表示状态。
4. 短链访问监控统计表及分表策略待后续演进。
