#!/usr/bin/env bash
# 吊装方案助手运行脚本
# 用法: ./run.sh demo            运行内置双场景端到端演示（单机 + 双机抬吊 + 审批）
#       ./run.sh serve           启动本地 Web 控制台 (http://127.0.0.1:8080)
#       ./run.sh chat           交互式口述录入
#       ./run.sh --help         查看全部命令
set -euo pipefail
cd "$(dirname "$0")"

find_java() {
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then echo "$JAVA_HOME/bin/java"; return 0; fi
  for p in \
    /opt/homebrew/opt/openjdk@17/bin/java \
    /opt/homebrew/opt/openjdk@21/bin/java \
    /opt/homebrew/opt/openjdk/bin/java ; do
    if [ -x "$p" ]; then echo "$p"; return 0; fi
  done
  if command -v java >/dev/null 2>&1 && java -version >/dev/null 2>&1; then command -v java; return 0; fi
  return 1
}

JAVA_BIN="$(find_java || true)"
if [ -z "$JAVA_BIN" ]; then
  echo "ERROR: 未找到可用的 Java 17+ 运行时，请先执行 ./build.sh 或安装 JDK 17。" >&2
  exit 1
fi

if [ ! -f build/lifting-assistant.jar ]; then
  echo "[run] 未发现 build/lifting-assistant.jar，先执行构建..."
  ./build.sh
fi

exec "$JAVA_BIN" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 \
  -jar build/lifting-assistant.jar "$@"
