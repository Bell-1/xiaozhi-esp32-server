# 租户模型 V1 设计与迁移说明

## 1. 模型

```
tenant（平台/品牌/渠道）
  └── sys_user（平台后台账号）
  └── app_user（家长账号）
        └── app_family（家庭）
              └── app_family_member
              └── app_device_binding → ai_device(mac)
```

- 默认租户：`tenant_id=1`，名称「自营平台」，所有存量数据自动归属。
- 新租户只需插入 `tenant` 记录；业务数据写入时自动带当前租户。
- 平台后台使用 `sys_user.tenant_id`；家长端使用 `app_user.tenant_id`。

## 2. 数据迁移

文件：`main/manager-api/src/main/resources/db/changelog/202612031200.sql`

- 新增 `tenant` 表并插入默认租户。
- 业务表统一增加 `tenant_id bigint NOT NULL DEFAULT 1` + 索引，存量数据自动归属租户 1。
- `ai_rag_dataset` 历史字段为 `varchar(32)`，保留原类型，仅补索引并回填 `'1'`。
- 新增家长端表：`app_user`、`app_user_token`、`app_family`、`app_family_member`、`app_device_binding`。
- 新增提醒表：`app_reminder`（语音端与家长端共用）。

执行方式：manager-api 启动时由 Liquibase 自动执行；不可手动重复执行 ALTER。

## 3. 隔离实现

- `TenantContext`：ThreadLocal，默认租户 1。
- 平台后台：Shiro 认证成功后从 `sys_user.tenant_id` 写入上下文。
- 家长端：`AppAuthFilter` 校验 Bearer Token，从 `app_user_token` 找到用户并写入租户上下文。
- `TenantCleanupFilter`：请求结束清理 ThreadLocal。
- `TenantLineInnerInterceptor`：MyBatis-Plus 自动为 SQL 追加 `tenant_id = ?`，INSERT 自动补列。

以下表**不做自动过滤**（平台共享或认证前置）：

`tenant`、`sys_params`、`sys_dict_type`、`sys_dict_data`、`ai_model_provider`、`ai_model_config`、`sys_user`、`sys_user_token`、`app_user`、`app_user_token`。

说明：
- `sys_user` 登录需要在上下文建立前按用户名查询，因此不自动过滤；未来多租户登录时按 `tenant_id + username` 显式查询。
- `app_user`、`app_user_token` 同理。
- 模型供应商/配置、字典、服务器参数属于平台级共享配置。

## 4. 平台后台接口

`/xiaozhi/tenant/**`，仅超级管理员可访问：

- `GET /tenant/list`
- `POST /tenant/save`
- `PUT /tenant/update`
- `DELETE /tenant/delete/{id}`（默认租户不可删）

## 5. 提醒调度

- 唯一数据源：`app_reminder`，不再使用单机 `schedules.json`。
- 语音端每秒调用内部接口 `POST /internal/reminder/fetch-due` 原子认领到期任务（60 秒认领保护期），播报成功后 `complete`，失败或设备离线 `release`。
- 家长端通过 `/app/reminder/**` 增删查，和语音端看到同一份数据。
- 内部接口使用 `X-Service-Token` 鉴权，令牌配置：
  - manager-api：`application.yml` 的 `xiaozhi.service-token`，可用环境变量 `XIAOZHI_SERVICE_TOKEN` 覆盖。
  - xiaozhi-server：环境变量 `XIAOZHI_SERVICE_TOKEN` 或配置 `server.service_token`，默认值与 Java 一致。
- 首次升级时，Python 启动会把历史 `data/schedules.json` 导入数据库，成功后改名为 `.migrated`。
- 时区：数据库、JVM、Python 统一为 `Asia/Shanghai`；已修正 JDBC `serverTimezone`。

## 6. 升级到 B2B2C 时要补的

1. 租户管理员账号与角色（`sys_user.tenant_id` + 角色菜单裁剪）。
2. 登录支持租户标识（子域名/邀请码/手机号归属）。
3. 平台后台增加租户切换与数据范围校验；`sys_user` 查询显式按租户过滤。
4. 设备出厂批次/激活码绑定 `tenant_id`。
5. 套餐、用量、订单增加 `tenant_id` 与渠道分账字段。
6. AI Key、技能、内容包按租户配置（当前为平台共享）。

## 7. 运维注意事项

- 多实例部署时不能依赖单机定时任务；提醒调度需迁到数据库 + 分布式锁。
- 新增业务表必须带 `tenant_id`，否则会被自动 SQL 注入导致报错。
- 新表若属于平台共享，需要加入 `TenantLineHandlerImpl` 忽略列表。
- 数据导出、客服查询、日志检索都要带租户条件。
