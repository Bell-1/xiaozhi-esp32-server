#!/usr/bin/env bash
# 小智项目停止脚本
# 用法:
#   ./stop.sh               停止 manager-api / manager-web / xiaozhi-server
#   ./stop.sh api|web|server
#   ./stop.sh infra         停止 PowerContext / Redis / MySQL
#   ./stop.sh all           停止全部（含基础设施）
set -u

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RUN="$ROOT/.run"

export PATH="/opt/homebrew/bin:/opt/homebrew/opt/openjdk@21/bin:/opt/homebrew/opt/maven/bin:$HOME/.local/bin:$PATH"

port_up() { lsof -nP -iTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1; }

kill_port() {
  local pids
  pids=$(lsof -ti tcp:"$1" 2>/dev/null)
  [ -n "$pids" ] && echo "$pids" | xargs kill -9 >/dev/null 2>&1
}

stop_service() {
  local name=$1 port=$2 pidfile="$RUN/$1.pid"

  if [ -f "$pidfile" ]; then
    local pid
    pid=$(cat "$pidfile")
    if kill -0 "$pid" >/dev/null 2>&1; then
      echo "[停止] $name (pid $pid)"
      kill "$pid" >/dev/null 2>&1
    fi
  fi

  if port_up "$port"; then
    local i=0
    while [ "$i" -lt 10 ] && port_up "$port"; do sleep 1; i=$((i + 1)); done
  fi

  if port_up "$port"; then
    echo "  [强制] $name 仍在监听 ${port}，按端口结束进程"
    kill_port "$port"
    sleep 1
  fi

  [ -f "$pidfile" ] && rm -f "$pidfile"
  port_up "$port" && echo "  [WARN] $name 端口 $port 仍被占用" || echo "  [OK] $name 已停止"
}

stop_infra() {
  local vp_dir="/Users/bell/code/voiceprint-api"
  echo "[停止] 声纹服务"
  if port_up 8005; then
    if [ -x "$vp_dir/stop.sh" ]; then
      ( cd "$vp_dir" && ./stop.sh >/dev/null 2>&1 )
    else
      kill_port 8005
    fi
    echo "  [OK] 声纹服务已停止"
  else
    echo "  [跳过] 声纹服务未运行"
  fi

  echo "[停止] PowerContext"
  powercontext service stop >/dev/null 2>&1 && echo "  [OK] PowerContext 已停止" || echo "  [跳过] PowerContext 未运行"

  echo "[停止] Redis"
  if port_up 6379; then
    redis-cli shutdown nosave >/dev/null 2>&1 || kill_port 6379
    echo "  [OK] Redis 已停止"
  else
    echo "  [跳过] Redis 未运行"
  fi

  echo "[停止] MySQL"
  if port_up 3306; then
    brew services stop mysql >/dev/null 2>&1 && echo "  [OK] MySQL 已停止" || echo "  [WARN] MySQL 停止失败，可手动执行 brew services stop mysql"
  else
    echo "  [跳过] MySQL 未运行"
  fi

  echo "[可选] PowerContext 常驻服务仍在 launchd 中注册，如需彻底卸载: powercontext service uninstall"
}

targets=("$@")
[ ${#targets[@]} -eq 0 ] && targets=(server web api)

for t in "${targets[@]}"; do
  case "$t" in
    server) stop_service xiaozhi-server 8000 ;;
    web) stop_service manager-web 8001 ;;
    api) stop_service manager-api 8002 ;;
    infra) stop_infra ;;
    all)
      stop_service xiaozhi-server 8000
      stop_service manager-web 8001
      stop_service manager-api 8002
      stop_infra
      ;;
    *)
      echo "未知参数: $t"
      echo "用法: ./stop.sh [all|api|web|server|infra]"
      exit 1
      ;;
  esac
done

echo done
