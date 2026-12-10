# 家长端 API V1（后端已实现）

> 服务地址：`http://<host>:8002/xiaozhi`
> 所有返回统一为 `{ "code": 0, "msg": "success", "data": ... }`
> 当前数据库为单租户自营模式，所有数据默认 `tenant_id=1`；家长端账号自带租户，后续切换 B2B2C 不需要改接口。
> Long 类型在 JSON 中按字符串返回，前端按字符串处理即可。

## 1. 鉴权

除注册、登录外，所有 `/app/**` 接口必须带：

```
Authorization: Bearer <token>
```

- token 有效期 30 天，登录返回。
- token 失效返回 HTTP 401：`{"code":401,"msg":"未授权","data":null}`。

---

## 2. 账号

### 2.1 注册

`POST /app/auth/register`

```json
{
  "phone": "13800009999",
  "password": "abc123",
  "nickname": "贝希芮妈妈"
}
```

返回：

```json
{"code":0,"msg":"success","data":{"userId":"1","phone":"13800009999"}}
```

校验：手机号 11 位、密码至少 6 位、同租户手机号唯一。

### 2.2 登录

`POST /app/auth/login`

```json
{"phone":"13800009999","password":"abc123"}
```

返回：

```json
{
  "code":0,
  "msg":"success",
  "data":{
    "token":"<TEST_TOKEN>",
    "expireDate":"2027-01-02 09:22:43",
    "userId":"1",
    "tenantId":"1",
    "nickname":"测试家长"
  }
}
```

### 2.3 当前用户

`GET /app/auth/profile`

```json
{"code":0,"msg":"success","data":{"userId":"1","tenantId":"1","phone":"13800009999","nickname":"测试家长","avatar":null}}
```

### 2.4 修改昵称

`PUT /app/auth/profile`

```json
{"nickname":"贝希芮妈妈"}
```

- 昵称去除首尾空格后不能为空，最多 20 个字符。
- 返回：`{"userId":"1","nickname":"贝希芮妈妈"}`。

### 2.5 退出登录

`POST /app/auth/logout`，服务端删除当前 token。

---

## 3. 家庭

### 3.1 创建家庭

`POST /app/family/create`

```json
{"name":"贝希芮的家"}
```

返回：`{"familyId":"1","name":"贝希芮的家"}`

创建者自动成为 `owner`。

### 3.2 我的家庭

`GET /app/family/list`

```json
[
  {"familyId":"1","name":"贝希芮的家","role":"owner","deviceCount":1}
]
```

### 3.3 家庭成员

`GET /app/family/{familyId}/members`

```json
[{"userId":"1","role":"owner","nickname":"贝希芮妈妈"}]
```

### 3.4 生成家庭邀请码

`POST /app/family/{familyId}/invite`

```json
{"familyId":"1","familyName":"贝希芮的家","code":"J7QFW5","expireAt":"2026-12-10 14:27:43"}
```

- 仅家庭创建者可生成；7 天内有效，重复调用会复用未过期的邀请码。
- 邀请码 6 位，去除了易混淆字符。

### 3.5 使用邀请码加入家庭

`POST /app/family/join`

```json
{"code":"J7QFW5"}
```

- 邀请码无效或过期返回 `邀请码无效或已过期`。
- 已在家庭中时幂等返回家庭信息。

---

## 4. 设备

### 4.1 绑定设备

`POST /app/device/bind`

```json
{"macAddress":"84:c7:bb:5b:2e:8c","alias":"小智","familyId":"1"}
```

- 设备必须已在平台 `ai_device` 中登记（OTA 激活或后台录入）。
- `familyId` 可选：不传表示设备仅归绑定人个人所有；传入时要求是家庭成员，设备直接加入该家庭。
- 同一设备在租户内只能绑定一个账号；重复绑定会更新别名，所有者可调整所属家庭。
- 已绑定设备再次绑定且不传 `familyId` 时，保留原有家庭关系。

返回：

```json
{
  "macAddress":"84:c7:bb:5b:2e:8c",
  "alias":"小智",
  "familyId":null,
  "binderUserId":"5",
  "board":"bread-compact-wifi-s3cam",
  "appVersion":"2.6.0",
  "agentId":"2350856df1f94e9f88ad830bde99cc86",
  "lastConnectedAt":"2026-12-01 10:38:36"
}
```

### 4.2 设备列表

`GET /app/device/list`（我的全部设备）

`GET /app/device/list?familyId=1`（指定家庭）

- 不传 `familyId`：返回「自己绑定的设备 + 自己所在家庭的设备」，按更新时间倒序去重。
- 传 `familyId`：要求是家庭成员，只返回该家庭设备。

### 4.3 解绑设备

`DELETE /app/device/{macAddress}`

设备所有者或家庭成员可操作；解绑后设备从个人列表和家庭中同时移除，并清理该设备的声纹关联与提醒任务等用户相关数据。

### 4.4 加入家庭

`POST /app/device/{macAddress}/family`

```json
{"familyId":"1"}
```

- 仅设备所有者可操作，且必须是目标家庭成员。
- 设备可以随时加入或切换家庭。

### 4.5 移出家庭

`DELETE /app/device/{macAddress}/family`

- 仅设备所有者可操作。
- 移出后设备仍保留在个人设备列表，提醒不受影响。

### 4.6 设备实时状态与固件

`GET /app/device/{macAddress}/status`

```json
{
  "macAddress":"84:c7:bb:5b:2e:8c",
  "alias":"小智",
  "wakeupWord":"毛球毛球",
  "online":true,
  "lastConnectedAt":"2026-12-03 14:27:33",
  "board":"bread-compact-wifi-s3cam",
  "appVersion":"2.6.0",
  "autoUpdate":1,
  "batteryLevel":85,
  "batteryCharging":0,
  "volume":60,
  "wifiSsid":"Home-2.4G",
  "wifiRssi":-52,
  "wifiIp":"192.168.1.23",
  "networkQuality":"强",
  "metricsUpdatedAt":"2026-12-03 14:28:00",
  "latestVersion":"2.7.0",
  "upgradeAvailable":true,
  "otaStatus":"downloading",
  "otaProgress":30,
  "otaTargetVersion":"2.7.0",
  "otaUpdatedAt":"2026-12-03 14:28:10"
}
```

- `online`：最后连接时间在 2 分钟内视为在线。
- `latestVersion` 取该硬件型号 `ai_ota` 中最新固件；无固件时回退为当前版本。
- 电量、音量、网络来自设备上报：OTA 检查时更新网络信息，语音服务通过设备 MCP 工具读取电量/音量后上报。未上报时为 `null`。
- `networkQuality`：强（≥ -55dBm）/ 中（≥ -70dBm）/ 弱。
- `otaStatus`：`idle` 无升级 / `pending` 已触发等待设备联网 / `downloading` 下载安装中 / `success` 已完成 / `failed` 失败。
- `otaProgress` 支持固件上报真实百分比，未上报时为阶段估算（0/30/100）。
- `otaError`：升级失败原因（仅 `failed` 时有值）。
- `wakeupWord`：家长自定义的唤醒词，未自定义时为 `null`（使用平台默认唤醒词）。

### 4.7 触发固件升级（可选择版本）

`POST /app/device/{macAddress}/ota`

```json
{"otaId":"9f2c..."}
```

- 仅设备所有者可操作；`otaId` 可选，不传时升级到最新版本。
- 可升级/切换到列表中任意其他版本（降级需谨慎）；目标版本与当前版本一致时返回 `设备已是该版本`。
- 触发后升级状态置为 `pending`；设备下次联网检查 OTA 时自动下载安装，状态推进为 `downloading`，版本达到目标后变为 `success`。
- 升级期间需保持通电；无更新固件时返回 `当前已是最新固件`。

### 4.8 设备指标上报（内部接口）

`POST /internal/device/{mac}/metrics`，需 `X-Service-Token`。

```json
{"batteryLevel":85,"batteryCharging":0,"volume":60,"wifiSsid":"Home-2.4G","wifiRssi":-52,"wifiIp":"192.168.1.23","otaStatus":"downloading","otaProgress":45,"otaError":null}
```

- 语音服务在设备 MCP 工具 `get_device_status` 可用后上报，并每 5 分钟刷新。
- 字段均可选，仅更新传入项；`otaStatus=failed` 时 `otaError` 写入失败原因并同步升级历史。
- 固件也可在 OTA 检查请求的 `ota` 字段直接上报：`upgrade_status`、`upgrade_progress`、`upgrade_error`。

### 4.9 固件版本列表

`GET /app/device/{mac}/firmware`

```json
{
  "deviceId":"84:c7:bb:5b:2e:8c",
  "board":"bread-compact-wifi-s3cam",
  "currentVersion":"2.6.0",
  "latestVersion":"2.7.0",
  "owner":true,
  "items":[
    {"id":"...","version":"2.7.0","firmwareName":"小智固件","size":"8123456","remark":"修复唤醒误触发","updateDate":"2026-12-01 10:00:00","latest":true,"isCurrent":false,"downloadAvailable":true}
  ]
}
```

- 仅返回与设备硬件型号（board）匹配的固件，最新在前。
- `owner` 表示当前用户是否设备所有者，只有所有者可触发升级；`isCurrent` 标记设备当前版本。

### 4.10 固件下载链接

`GET /app/device/{mac}/firmware/{id}/download-url`

```json
{"url":"/public/firmware/download/9f2c...","fileName":"小智固件_2.7.0.bin","expireSeconds":600}
```

- 返回临时下载地址（拼接 `BASE_URL` 使用），10 分钟内有效，最多下载 3 次。
- `GET /public/firmware/download/{uuid}` 直接返回固件二进制，无需登录。

### 4.11 升级历史

`GET /app/device/{mac}/ota/history?limit=20`

```json
[
  {"id":"3","fromVersion":"2.6.0","toVersion":"2.7.0","status":"success","progress":100,"errorMessage":null,"createDate":"2026-12-03 15:01:00","updateDate":"2026-12-03 15:06:20"}
]
```

- 触发升级时创建 `pending` 记录；设备检查 OTA 或上报进度后推进为 `downloading`，达到目标版本后为 `success`；失败时记录 `errorMessage`。

### 4.12 重试升级

`POST /app/device/{mac}/ota/retry`

- 仅设备所有者可操作；针对最近一次的目标版本重新触发升级。
- 状态重置为 `pending/0`、清空失败原因，并新增一条升级历史；无目标版本时返回 `没有可重试的升级任务`。

---

### 4.13 设备声纹关联

`GET /app/device/{mac}/voiceprint`

```json
{
  "macAddress":"84:c7:bb:5b:2e:8c",
  "items":[
    {"id":"c016...","sourceName":"爸爸","introduce":"测试","associated":true}
  ]
}
```

- 返回当前用户全部声纹，并标记是否已关联到该设备；仅设备所有者可管理关联。

`POST /app/device/{mac}/voiceprint`

```json
{"voiceprintId":"c016..."}
```

`DELETE /app/device/{mac}/voiceprint/{voiceprintId}`

- 关联后，设备对话运行时会把该声纹加入说话人识别列表；取消关联立即移除。

### 4.14 设备唤醒词（可定制）

`GET /app/device/{mac}/wakeup-word`

```json
{
  "macAddress":"84:c7:bb:5b:2e:8c",
  "wakeupWord":"毛球毛球",
  "defaultWord":"你好小智",
  "custom":true,
  "owner":true,
  "maxLength":12
}
```

- `wakeupWord`：家长自定义的唤醒词；`custom=false` 时为 `null`，表示使用平台默认唤醒词。
- `defaultWord`：平台默认唤醒词（系统参数 `wakeup_words` 的第一项）。
- 家庭成员只读，仅设备所有者可修改。

`PUT /app/device/{mac}/wakeup-word`

```json
{"wakeupWord":"毛球毛球"}
```

```json
{
  "macAddress":"84:c7:bb:5b:2e:8c",
  "wakeupWord":"毛球毛球",
  "defaultWord":"你好小智",
  "custom":true,
  "effective":"after_reboot"
}
```

- 传空字符串或 `null` 表示清除自定义，恢复平台默认唤醒词。
- 校验：3~12 个字符，仅支持中文、字母、数字，不能包含空格和标点；拼音命令词至少 3 个音节（MultiNet 模型限制），如“小猪”过短会被拒绝，建议“小猪小猪”。
- 设置自定义唤醒词后，设备只识别该唤醒词，原平台默认唤醒词不再生效；清空后恢复平台默认唤醒词。
- 保存时服务端同时生成 MultiNet 拼音命令词（如 `bei bei xiao zhu shou`）。
- 语音服务立即按设备下发唤醒词，用于「唤醒词+问题」的前缀去除；设备端本地唤醒需重启后生效：设备启动时从 OTA 检查响应读取 `wakeup.word` / `wakeup.command` 并保存到本地 NVS。
- 注意：设备端实际唤醒由固件本地 MultiNet 模型决定，需固件支持自定义命令词；本接口负责保存、生成拼音命令词并下发配置。

## 5. 提醒 / 闹钟（已实现）

任务统一存储在服务端数据库，和语音端共用一套调度；设备在线时播报并响铃，离线时标记 missed，下次连接补播。

### 5.1 设备提醒列表

`GET /app/reminder/list?deviceId=84:c7:bb:5b:2e:8c`

```json
[
  {
    "id":"1",
    "deviceId":"84:c7:bb:5b:2e:8c",
    "familyId":"1",
    "content":"写作业",
    "kind":"reminder",
    "dueAt":"2026-12-03 18:30:00",
    "repeat":"weekly",
    "enabled":true,
    "missed":false
  }
]
```

### 5.2 创建提醒

`POST /app/reminder/create`

```json
{
  "deviceId":"84:c7:bb:5b:2e:8c",
  "content":"写作业",
  "dueAt":"2026-12-03 18:30:00",
  "kind":"reminder",
  "repeat":"weekly"
}
```

- `kind`：`reminder` 提醒 / `alarm` 闹钟。
- `repeat`：`none` / `daily` / `weekly`。
- 设备所有者或家庭成员可操作，设备未加入家庭时所有者仍可管理。
- 返回与列表项相同结构。

### 5.3 修改提醒

`PUT /app/reminder/{id}`

```json
{
  "content":"起床闹钟",
  "dueAt":"2026-12-04 07:00:00",
  "kind":"alarm",
  "repeat":"weekly"
}
```

- 可修改内容、时间、类型与重复规则；修改后重置错过状态并释放旧的认领，下一次调度按新配置执行。

### 5.4 取消提醒

`DELETE /app/reminder/{id}`

---

## 6. 对话记录与使用统计（P1，已实现）

聊天记录存于 `ai_agent_chat_history`，按设备 `mac_address` 归属；查看前会校验当前用户是该设备所有者或家庭成员。仅返回用户（`chat_type=1`）与设备（`chat_type=2`）消息，工具类消息（`chat_type=3`）不对外展示。

### 6.1 会话列表

`GET /app/device/{mac}/chat/sessions?limit=30`

```json
[
  {
    "sessionId":"7bcdb36e-135b-478c-8f36-eb431541d7d5",
    "lastMessage":"我退下啦，再见~",
    "chatCount":4,
    "lastAt":"1796277572109"
  }
]
```

- `limit` 默认 30，最大 100；按最后消息时间倒序。
- `lastAt` 为毫秒时间戳字符串。

### 6.2 会话消息

`GET /app/device/{mac}/chat/history?sessionId={sessionId}&limit=200`

```json
[
  { "id":"1628", "chatType":1, "content":"毛球", "createdAt":"1796063916233" },
  { "id":"1629", "chatType":2, "content":"我在呢", "createdAt":"1796063917000" }
]
```

- `chatType`：1 孩子说话 / 2 设备回应。
- 按时间正序返回；`limit` 默认 200，最大 500（取最近若干条）。
- 历史数据中 `{"speaker":...,"content":...}` 的 JSON 包装会被解开，只返回文本。

### 6.3 使用统计

`GET /app/usage/summary?deviceId=84:c7:bb:5b:2e:8c&days=7`

```json
{
  "deviceId":"84:c7:bb:5b:2e:8c",
  "days":7,
  "totalChatCount":411,
  "totalDurationSeconds":8910,
  "activeDays":6,
  "daily":[
    { "day":"2026-12-03", "chatCount":6, "messageCount":14, "durationSeconds":30 }
  ]
}
```

- `days` 默认 7，最大 30；缺失日期补 0。
- `chatCount` 为孩子的对话次数（`chat_type=1`），`messageCount` 为双边消息总数。
- `durationSeconds` 按每段会话的时间跨度累加估算。

---

## 7. 下期接口（V1.1 规划，当前未实现）

| 接口 | 说明 |
|---|---|
| `POST /app/auth/sms/send` | 短信验证码登录，替换密码登录 |
| `POST /app/auth/wechat/login` | 微信小程序 code 登录 |
| `GET /app/device/{mac}/status` 扩展 | 剩余电量、音量、网络质量（当前已实现在线状态与固件信息） |
| `DELETE /app/auth/account` | 注销账号并删除个人数据（合规必需） |

提醒功能说明：任务统一保存在 `app_reminder` 表，语音端通过内部接口认领、播报、回执；家长端与语音端看到的是同一份数据。

---

## 8. 错误码

| code | 含义 |
|---|---|
| 0 | 成功 |
| 401 | 未登录或 token 过期 |
| 500 | 业务异常，`msg` 为具体原因，如“该设备已绑定到其他家庭” |
| 10000 | 系统错误 |

---

## 9. 联调示例

```bash
BASE=http://127.0.0.1:8002/xiaozhi
curl -X POST $BASE/app/auth/register -H 'Content-Type: application/json' \
  -d '{"phone":"13800009999","password":"abc123","nickname":"测试家长"}'

TOKEN=$(curl -s -X POST $BASE/app/auth/login -H 'Content-Type: application/json' \
  -d '{"phone":"13800009999","password":"abc123"}' | jq -r .data.token)

curl -X POST $BASE/app/family/create -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"name":"贝希芮的家"}'
```

---

## 10. 角色、音色与声纹（M4）

> 运营在后台维护「设备默认角色（智能体）」与可复用的「系统角色模板」「音色库」。家长不能创建智能体，只能从内置角色中选择，覆盖设备默认角色。角色/音色切换仅设备所有者可操作，切换后下次对话生效。

### 10.1 设备角色

`GET /app/device/{mac}/role`

```json
{
  "macAddress": "84:c7:bb:5b:2e:8c",
  "owner": true,
  "currentRoleId": null,
  "currentRoleName": "毛球",
  "roleFallback": false,
  "currentVoiceId": "TTS_EdgeTTS0001",
  "currentVoiceName": "晓晓",
  "roles": [
    {"id": null, "name": "毛球", "intro": "运营配置的默认角色", "avatar": null, "isDefault": true, "hasVoice": false, "ttsVoiceId": null, "ttsVoiceName": null, "inUse": true},
    {"id": "t1", "name": "故事姐姐", "intro": "温柔讲故事的姐姐", "avatar": null, "isDefault": false, "hasVoice": true, "ttsVoiceId": "v1", "ttsVoiceName": "温柔女声", "inUse": false}
  ]
}
```

- 首项为运营后台配置的**默认角色**（`id=null`），其后为启用中的系统角色模板。
- `roleFallback=true` 表示设备曾选择过角色但该角色已停用，当前回退到默认角色。

`PUT /app/device/{mac}/role`（仅设备所有者）

```json
{"roleId": "t1", "switchVoice": true}
```

- `roleId` 为空时清空选择，回退默认角色。
- `switchVoice=true` 且角色模板关联了可用音色时，同时切换音色；模板未关联音色时返回 `voiceSwitchSkipped=true`。
- 返回 `{"roleId":"t1","roleName":"故事姐姐","voiceId":"v1","voiceName":"温柔女声","voiceChanged":true,"voiceSwitchSkipped":false,"effective":"next_chat"}`。
- 不修改设备的 `agent_id`，仅覆盖提示词（及可选音色），保留运营默认角色作为可回退基准。

### 10.2 设备音色（仅设备所有者）

`GET /app/device/{mac}/voice`

```json
{
  "macAddress": "84:c7:bb:5b:2e:8c",
  "owner": true,
  "currentVoiceId": "v1",
  "currentVoiceName": "温柔女声",
  "currentTtsModelId": "TTS_EdgeTTS",
  "currentTtsModelName": "EdgeTTS",
  "isDefault": false,
  "voices": [
    {"id": "v1", "name": "温柔女声", "languages": "普通话", "remark": "", "voiceDemo": "https://.../demo.mp3", "ttsModelId": "TTS_EdgeTTS", "ttsModelName": "EdgeTTS", "available": true, "inUse": true}
  ]
}
```

- 音色来源于运营后台「参数管理 → 音色管理」，每个音色关联一个 TTS 大模型。
- 选择音色时，服务端会优先使用该音色关联且已启用的 TTS 模型；模型不可用时回退设备默认模型。

`PUT /app/device/{mac}/voice`（仅设备所有者）

```json
{"voiceId": "v1"}
```

- `voiceId` 为空时清空覆盖，回退设备默认音色。
- 所选音色不存在或其 TTS 模型未启用时返回业务错误。
- 返回 `{"voiceId":"v1","voiceName":"温柔女声","ttsModelId":"TTS_EdgeTTS","ttsModelName":"EdgeTTS","effective":"next_chat"}`。

### 10.4 声纹（归属用户，可关联多台设备）

`GET /app/voiceprint?agentId={agentId}`

- `agentId` 可选，仅用于按历史智能体过滤；不传返回当前用户全部声纹。

```json
[{"id":"v1","sourceName":"爸爸","introduce":"低沉男声","agentId":"","createDate":"2026-12-03 16:00:00"}]
```

`POST /app/voiceprint`（multipart/form-data）

| 字段 | 说明 |
|---|---|
| sourceName | 声纹名称 |
| introduce | 描述（可选） |
| file | WAV 录音文件（16k 采样） |
| agentId | 可选，兼容字段 |
| deviceId | 可选，传入后自动关联到该设备 |

`PUT /app/voiceprint/{id}`：`{"sourceName":"...","introduce":"..."}`
`DELETE /app/voiceprint/{id}`：删除并注销外部声纹，同时移除全部设备关联。

#### 设备声纹关联（仅设备所有者）

| 接口 | 说明 |
|---|---|
| `GET /app/device/{mac}/voiceprint` | 返回 `{deviceId,items:[{id,sourceName,introduce,associated}]}` |
| `POST /app/device/{mac}/voiceprint` | `{"voiceprintId":"v1"}` 关联声纹 |
| `DELETE /app/device/{mac}/voiceprint/{voiceprintId}` | 解除关联 |

- 一台设备可关联多个声纹，用于区分家庭成员说话人。
- 设备下发配置时优先使用已关联声纹；无关联时兼容回退到智能体声纹。
- 声纹注册依赖系统参数 `server.voice_print`，未配置时返回明确错误。
- 声纹仅用于区分家庭说话人，不作为身份认证。
