#!/usr/bin/env bash
# 小智项目一键启动脚本
# 用法:
#   ./start.sh               启动基础设施 + manager-api + manager-web + xiaozhi-server
#   ./start.sh api          只启动 manager-api (8002)
#   ./start.sh web          只启动 manager-web (8001)
#   ./start.sh server       只启动 xiaozhi-server (8000/8003)
#   ./start.sh infra        只启动 MySQL / Redis / PowerContext
set -u

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RUN="$ROOT/.run"
LOGS="$ROOT/logs"
mkdir -p "$RUN" "$LOGS"

# 加载本地环境变量（.env 已被 .gitignore 忽略）
if [ -f "$ROOT/.env" ]; then
  set -a
  # shellcheck disable=SC1091
  . "$ROOT/.env"
  set +a
fi

export PATH="/opt/homebrew/bin:/opt/homebrew/opt/openjdk@21/bin:/opt/homebrew/opt/maven/bin:$HOME/.local/bin:$PATH"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}"

port_up() { lsof -nP -iTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1; }

wait_port() {
  local port=$1 timeout=$2 name=$3 i=0
  while [ "$i" -lt "$timeout" ]; do
    port_up "$port" && { echo "  [OK] $name 已就绪 (端口 $port)"; return 0; }
    sleep 1; i=$((i + 1))
  done
  echo "  [WARN] $name 在 ${timeout}s 内未监听端口 ${port}，请查看日志: $LOGS"
  return 1
}

start_service() {
  local name=$1 port=$2 dir=$3 log=$4
  shift 4
  if port_up "$port"; then
    echo "[跳过] $name 已在运行 (端口 $port)"
    return 0
  fi
  echo "[启动] $name ..."
  ( cd "$dir" && nohup "$@" >"$log" 2>&1 & echo $! >"$RUN/$name.pid" )
  wait_port "$port" 180 "$name"
}

start_infra() {
  if port_up 3306; then
    echo "[跳过] MySQL 已在运行 (3306)"
  else
    echo "[启动] MySQL ..."
    brew services start mysql >/dev/null 2>&1 || echo "  [WARN] brew services start mysql 失败"
    wait_port 3306 30 MySQL
  fi

  if port_up 6379; then
    echo "[跳过] Redis 已在运行 (6379)"
  else
    echo "[启动] Redis ..."
    redis-server --daemonize yes >/dev/null 2>&1 || brew services start redis >/dev/null 2>&1
    wait_port 6379 20 Redis
  fi

  if curl -sf -m 3 http://127.0.0.1:8010/health/ready >/dev/null 2>&1; then
    echo "[跳过] PowerContext 已在运行 (8010)"
  else
    echo "[启动] PowerContext ..."
    powercontext service start >/dev/null 2>&1 \
      || powercontext service install --env-file "$HOME/powercontext-data/.env" >/dev/null 2>&1
    local i=0
    while [ "$i" -lt 30 ]; do
      curl -sf -m 3 http://127.0.0.1:8010/health/ready >/dev/null 2>&1 && break
      sleep 1; i=$((i + 1))
    done
    if curl -sf -m 3 http://127.0.0.1:8010/health/ready >/dev/null 2>&1; then
      echo "  [OK] PowerContext 已就绪 (8010)"
    else
      echo "  [WARN] PowerContext 未就绪，执行 powercontext service status 排查"
    fi
  fi

  local vp_dir="/Users/bell/code/voiceprint-api"
  if port_up 8005; then
    echo "[跳过] 声纹服务已在运行 (8005)"
  elif [ -x "$vp_dir/start.sh" ]; then
    echo "[启动] 声纹服务 ..."
    ( cd "$vp_dir" && ./start.sh >/dev/null 2>&1 )
    wait_port 8005 60 声纹服务
  else
    echo "[跳过] 未找到 $vp_dir/start.sh，声纹服务不启动"
  fi
}

start_api() {
  start_service manager-api 8002 "$ROOT/main/manager-api" "$LOGS/manager-api.log" \
    mvn -B spring-boot:run
}

start_web() {
  start_service manager-web 8001 "$ROOT/main/manager-web" "$LOGS/manager-web.log" \
    npm run serve
}

start_server() {
  start_service xiaozhi-server 8000 "$ROOT/main/xiaozhi-server" "$LOGS/xiaozhi-server.log" \
    .venv/bin/python app.py
}

targets=("$@")
[ ${#targets[@]} -eq 0 ] && targets=(all)

for t in "${targets[@]}"; do
  case "$t" in
    infra) start_infra ;;
    api) start_api ;;
    web) start_web ;;
    server) start_server ;;
    all)
      start_infra
      start_api
      start_web
      start_server
      ;;
    *)
      echo "未知参数: $t"
      echo "用法: ./start.sh [all|infra|api|web|server]"
      exit 1
      ;;
  esac
done

echo
LAN_IP="$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || echo 127.0.0.1)"
echo "服务地址:"
echo "  智控台      http://127.0.0.1:8001"
echo "  管理API     http://127.0.0.1:8002/xiaozhi/doc.html"
echo "  设备WS      ws://${LAN_IP}:8000/xiaozhi/v1/"
echo "  OTA/视觉    http://${LAN_IP}:8003/xiaozhi/ota/"
echo "  记忆服务    http://127.0.0.1:8010/health/ready"
echo "日志目录: $LOGS"
