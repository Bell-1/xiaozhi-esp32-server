-- 新增PowerContext记忆模型供应器
INSERT INTO `ai_model_provider` (`id`, `model_type`, `provider_code`, `name`, `fields`, `sort`, `creator`, `create_date`, `updater`, `update_date`)
VALUES ('SYSTEM_Memory_powercontext', 'Memory', 'powercontext', 'PowerContext记忆', '[
  {"key":"base_url","label":"服务地址","type":"string"},
  {"key":"token","label":"访问令牌","type":"string"},
  {"key":"limit","label":"检索条数","type":"integer"},
  {"key":"mode","label":"检索模式(auto/text/vector)","type":"string"},
  {"key":"kind","label":"记忆类型","type":"string"},
  {"key":"scope_prefix","label":"作用域前缀","type":"string"},
  {"key":"auto_create_scope","label":"自动创建设备作用域","type":"boolean"},
  {"key":"timeout","label":"超时秒数","type":"integer"}
]', 5, NULL, NOW(), NULL, NOW())
ON DUPLICATE KEY UPDATE `name`=VALUES(`name`), `fields`=VALUES(`fields`), `update_date`=NOW();

-- 新增PowerContext记忆模型配置
INSERT INTO `ai_model_config` (`id`, `model_type`, `model_code`, `model_name`, `is_default`, `is_enabled`, `config_json`, `doc_link`, `remark`, `sort`, `creator`, `create_date`, `updater`, `update_date`)
VALUES ('Memory_powercontext', 'Memory', 'powercontext', 'PowerContext记忆', 0, 1,
  '{"type":"powercontext","base_url":"http://127.0.0.1:8010","token":"","limit":5,"mode":"auto","kind":"conversation","scope_prefix":"xiaozhi","auto_create_scope":true,"timeout":10}',
  'https://powercontext.oceanbase.io/zh/docs/get-started/quickstart/',
  'PowerContext 是 OceanBase 的 Agent 记忆服务，通过本地 Server 提供长期记忆存取。
部署方式：powercontext config init --template -o .env，然后 powercontext server run --env-file .env --host 127.0.0.1 --port 8010
每台设备按 MAC 自动创建独立 Scope，实现记忆隔离。

【base_url】PowerContext Server 地址，默认 http://127.0.0.1:8010
【token】服务端开启认证时填写，关闭认证时留空
【limit】单次检索返回的记忆条数（1-50）
【mode】检索模式：auto（推荐）/text/vector；未配置 embedding 模型时自动使用 text
【kind】写入记忆的类型标识，默认 conversation
【scope_prefix】设备作用域标题前缀
【auto_create_scope】设备首次使用且无对应作用域时是否自动创建',
  5, NULL, NOW(), NULL, NOW())
ON DUPLICATE KEY UPDATE `config_json`=VALUES(`config_json`), `remark`=VALUES(`remark`), `update_date`=NOW();

-- PowerContext记忆配置说明
UPDATE `ai_model_config` SET
`doc_link` = 'https://powercontext.oceanbase.io/zh/docs/get-started/quickstart/',
`remark` = 'PowerContext 是 OceanBase 的 Agent 记忆服务，通过本地 Server 提供长期记忆存取。
部署方式：powercontext config init --template -o .env，然后 powercontext server run --env-file .env --host 127.0.0.1 --port 8010
每台设备按 MAC 自动创建独立 Scope，实现记忆隔离。

【base_url】PowerContext Server 地址，默认 http://127.0.0.1:8010
【token】服务端开启认证时填写，关闭认证时留空
【limit】单次检索返回的记忆条数（1-50）
【mode】检索模式：auto（推荐）/text/vector；未配置 embedding 模型时自动使用 text
【kind】写入记忆的类型标识，默认 conversation
【scope_prefix】设备作用域标题前缀
【auto_create_scope】设备首次使用且无对应作用域时是否自动创建'
WHERE `id` = 'Memory_powercontext';

-- 新增DeepSeek视觉模型（DeepSeek-V4.1-Flash 支持文本+图片多模态输入）
INSERT INTO `ai_model_config` (`id`, `model_type`, `model_code`, `model_name`, `is_default`, `is_enabled`, `config_json`, `doc_link`, `remark`, `sort`, `creator`, `create_date`, `updater`, `update_date`)
VALUES ('VLLM_DeepSeekVLLM', 'VLLM', 'DeepSeekVLLM', 'DeepSeek视觉', 0, 1,
  '{"type":"openai","api_key":"你的api_key","base_url":"https://api.deepseek.com/v1","model_name":"deepseek-flash"}',
  'https://api-docs.deepseek.com/',
  'DeepSeek-V4.1-Flash（模型 id: deepseek-flash），支持文本+图片多模态输入。
注意：它是推理模型，会先输出 reasoning_content，正文在 content 中，需要足够的 max_tokens。
请在控制台把 api_key 替换为 DeepSeek API Key 后使用。',
  5, NULL, NOW(), NULL, NOW())
ON DUPLICATE KEY UPDATE `model_name`=VALUES(`model_name`), `remark`=VALUES(`remark`), `update_date`=NOW();

