
# 服务
|服务|地址|
|--|--|
|智控台 Web|http://127.0.0.1:8001|
|管理 API|http://127.0.0.1:8002/xiaozhi （文档 /doc.html）|
|xiaozhi-server WS|ws://192.168.31.147:8000/xiaozhi/v1/|
|OTA / 视觉接口|http://192.168.31.147:8003/xiaozhi/ota/|
|PowerContext 记忆服务|http://127.0.0.1:8010 （健康检查 /health/ready）|
|声纹识别服务|http://127.0.0.1:8005/voiceprint/health?key=15373fc5-e9e1-4a7d-803e-d8ba1946ba70|
|MySQL / Redis|3306 / 6379|

# 启动 / 停止脚本
在项目根目录执行，日志写入 `logs/`，PID 写入 `.run/`

```bash
./start.sh              # 基础设施 + manager-api + manager-web + xiaozhi-server
./start.sh infra        # 只启动 MySQL / Redis / PowerContext
./start.sh api          # 只启动 manager-api (8002)
./start.sh web          # 只启动 manager-web (8001)
./start.sh server       # 只启动 xiaozhi-server (8000/8003)

./stop.sh               # 停止 manager-api / manager-web / xiaozhi-server
./stop.sh api|web|server
./stop.sh infra         # 停止 PowerContext / Redis / MySQL
./stop.sh all           # 停止全部（含基础设施）
```

# 手动启动命令（等价，备用）
## MySQL / Redis
brew services start mysql
redis-server --daemonize yes
powercontext service status

## manager-api
cd /Users/bell/code/xiaozhi-esp32-server/main/manager-api
JAVA_HOME=/opt/homebrew/opt/openjdk@21 PATH=/opt/homebrew/opt/openjdk@21/bin:/opt/homebrew/opt/maven/bin:$PATH mvn -B spring-boot:run

## manager-web
cd /Users/bell/code/xiaozhi-esp32-server/main/manager-web && npm run serve

## xiaozhi-server
cd /Users/bell/code/xiaozhi-esp32-server/main/xiaozhi-server && .venv/bin/python app.py

# 当前语音链路（智控台模型配置）
- ASR：阿里云智能语音交互（流式）ASR_AliyunStreamASR，上海
- TTS：阿里云智能语音交互（流式）TTS_AliyunStreamTTS，音色 zhimiao_emo（知妙_多情感）
- LLM：DeepSeek `deepseek-flash`（DeepSeek-V4.1-Flash，支持文本+图片）
- VLLM：新增 `VLLM_DeepSeekVLLM`（model_name `deepseek-flash`，api.deepseek.com/v1）并设为默认视觉模型；
  设备拍照走独立 `/vision` 接口，请求体同时带 question + base64 图片，与文本对话的 LLM 调用相互独立
- 备用视觉：`VLLM_ChatGLMVLLM` 配置智谱 `glm-4.6v-flashx`（输入 0.15 元/M，实测稳定），并设为当前默认视觉模型；
  `glm-4.6v-flash`（免费）高峰期常返回 1305 限流，`deepseek-flash` 仍作为备选保留
- VAD：本地 Silero
- 说明：自检脚本会按数据库里的默认模型自动选择 EdgeTTS / FunASR / 阿里云 NLS

# 记忆链路（PowerContext）
- 服务：PowerContext Server 1.6.0，监听 http://127.0.0.1:8010（避开小智 8000 端口）
- 数据/配置：`~/powercontext-data/.env`，SQLite 数据库 `~/Library/Application Support/powercontext/powercontext.db`
- 常驻：已安装 launchd 个人服务，开机自启
  ```
  powercontext service status
  powercontext service install --env-file ~/powercontext-data/.env
  ```
- 手动启动（调试用）
  ```
  cd ~/powercontext-data && powercontext server run --env-file .env --host 127.0.0.1 --port 8010 --role all
  ```
- 若启动报 `recovery_required`（上次进程被中断），先执行迁移
  ```
  powercontext server db-migrate status --env-file ~/powercontext-data/.env
  powercontext server db-migrate apply --env-file ~/powercontext-data/.env \
    --plan-id <上面输出的 plan_id> --backup auto --maintenance-confirmed --yes
  ```
- 小智接入：新增记忆 Provider `core/providers/memory/powercontext/powercontext.py`，
  智控台模型配置中已生成本地 `Memory_powercontext` 并设为默认；每台设备按 MAC 自动创建独立 Scope，
  作用域缓存写入 `main/xiaozhi-server/data/.powercontext_scopes.json`
- 记忆自检
  ```
  cd /Users/bell/code/xiaozhi-esp32-server/main/xiaozhi-server && .venv/bin/python check_powercontext_memory.py
  ```
- Embedding：阿里云百炼 DashScope `text-embedding-v4`（1024 维，OpenAI 兼容接口）
  - `~/powercontext-data/.env` 中的关键项
    ```
    POWERCONTEXT_SERVER_INFERENCE_EMBEDDING_MODEL=openai:text-embedding-v4
    POWERCONTEXT_SERVER_INFERENCE_EMBEDDING_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
    POWERCONTEXT_SERVER_INFERENCE_EMBEDDING_PROFILE_ID=aliyun-text-embedding-v4-1024
    POWERCONTEXT_SERVER_INFERENCE_EMBEDDING_DIMENSION=1024
    OPENAI_API_KEY=sk-你的百炼密钥
    ```
  - 说明：启用/更换 embedding 会改变存储结构（向量表 + `pc_server_storage_profile`），旧库无法原地升级；
    本次做法是停服务 → 备份旧库 `powercontext.db.bak-<时间>` → 重建库 → `powercontext service install --env-file ~/powercontext-data/.env` → `powercontext service start`
  - 检索模式变为 `hybrid`（文本 + 向量），语义相近的不同说法也能命中

# 本地故事库（朗读诗歌/故事）
- 目录：`main/xiaozhi-server/data/stories/`，支持 `.txt` / `.md`，文件名即篇目名
- 插件：`plugins_func/functions/play_story.py`，注册 `play_story(title)` 与 `list_stories()`
- 已加入 `plugin_executor.py` 的 necessary_functions，连接即生效（无需智控台配置）
- 返回 `Action.RESPONSE` 直接朗读原文，不经 LLM 改写；新增文件后重启 xiaozhi-server 生效

# 摄像头主动观察（固件 + 服务端）
- 固件 xiaozhi-esp32：板型 bread-compact-wifi-s3cam 改为 `PIXFORMAT_JPEG`，并开启 `CONFIG_XIAOZHI_CAMERA_ALLOW_JPEG_INPUT`，避免 RGB565 软件编码内存不足（Failed to encode image to JPEG）
- 服务端：连接建立后启动环境观察任务，默认每 300 秒调用一次 `self_camera_take_photo`，画面描述写入 system prompt 的 `<environment>`；可用 `vision.observe_interval` 覆盖间隔
- 需重新烧录固件后生效

# 已知修复
- 智控台模式下 `server.auth.allowed_devices` 会被 `config_loader.py` 丢弃：已改为保留 API 下发的 auth 字段（本地配置优先覆盖），白名单可生效
- 智能体「毛球」提示词已重写（声纹未知不猜身份、摄像头按需拍照），音色为 TTS_AliyunStreamTTS_0000（知妙_多情感）

# 视觉分析（拍照识别）
- 使用智控台模式时，`vision_explain` 只从 `main/xiaozhi-server/data/.config.yaml` 的 `server` 段读取，
  不读 `config.yaml` 也不读系统参数；缺这项会导致设备收到空地址，回复“Image explain URL or token is not set”
- 已配置：`vision_explain: http://你的ip或者域名:端口号/mcp/vision/explain`（启动时自动替换为本机局域网 IP:8003）
- 自检：`curl http://127.0.0.1:8003/mcp/vision/explain` 应返回“MCP Vision 接口运行正常…”
- 默认视觉模型：智谱 `glm-4.6v-flashx`

# 声纹识别（voiceprint-api / 3D-Speaker）
- 服务：`/Users/bell/code/voiceprint-api`，监听 8005，配置 `data/.voiceprint.yaml`（key、MySQL `voiceprint_db`）
- 已配置智控台系统参数 `server.voice_print` = `http://127.0.0.1:8005/voiceprint/health?key=...`，
  相似度阈值 `server.voiceprint_similarity_threshold` = 0.4
- 启动/停止：`start.sh infra` / `stop.sh infra` 会带起/停止该服务
- 使用：设备与智能体产生聊天录音后，在智控台「声纹识别」页选择录音注册（填写名称/介绍）；
  未注册任何声纹时，manager-api 不会下发 voiceprint 配置
- 自检：`curl "http://127.0.0.1:8005/voiceprint/health?key=<key>"` 应返回 `{"status":"healthy"}`

# 可用性自检
## 全量检查（端口 + LLM + TTS + ASR + VAD）
cd /Users/bell/code/xiaozhi-esp32-server/main/xiaozhi-server && .venv/bin/python check_llm_voice.py

## 只测大模型
cd /Users/bell/code/xiaozhi-esp32-server/main/xiaozhi-server && .venv/bin/python check_llm_voice.py --skip-tts --skip-asr --skip-vad

## 自定义测试文本 / 音色
.venv/bin/python check_llm_voice.py --text "用一句话介绍广州" --voice zh-CN-YunxiNeural

## 数据库密码不是 123456 时
.venv/bin/python check_llm_voice.py --mysql-password 你的密码
