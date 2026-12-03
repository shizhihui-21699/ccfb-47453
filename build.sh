#!/usr/bin/env bash
# 吊装方案助手 —— 零外部依赖构建脚本（仅需 JDK 17+）
# 用法: ./build.sh            编译 + 跑全部测试 + 打 jar
#       ./build.sh compile    只编译
#       ./build.sh test      编译并运行测试
set -euo pipefail
cd "$(dirname "$0")"

# ---------- 定位 JDK 17+ ----------
JDK_HOME=""
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JDK_HOME="$JAVA_HOME"
fi
if [ -z "$JDK_HOME" ]; then
  for p in \
    /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
    /opt/homebrew/opt/openjdk@17 \
    /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
    /opt/homebrew/opt/openjdk@21 \
    /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home \
    /opt/homebrew/opt/openjdk ; do
    if [ -x "$p/bin/javac" ]; then JDK_HOME="$p"; break; fi
  done
fi
if [ -z "$JDK_HOME" ] && command -v /usr/libexec/java_home >/dev/null 2>&1; then
  JH="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
  if [ -n "$JH" ] && [ -x "$JH/bin/javac" ]; then JDK_HOME="$JH"; fi
fi

if [ -n "$JDK_HOME" ]; then
  JAVAC="$JDK_HOME/bin/javac"
  JAVA="$JDK_HOME/bin/java"
  JAR_TOOL="$JDK_HOME/bin/jar"
else
  if ! command -v javac >/dev/null 2>&1; then
    echo "ERROR: 未找到 JDK 17+。请安装 JDK 17（例如 brew install openjdk@17）或设置 JAVA_HOME。" >&2
    exit 1
  fi
  JAVAC="javac"
  JAVA="java"
  JAR_TOOL="jar"
  JDK_HOME="$(command -v javac)"
fi
echo "[build] 使用 JDK: $JDK_HOME"
"$JAVA" -version 2>&1 | sed 's/^/[build] /'

MODE="${1:-all}"
rm -rf build/classes build/test-classes
mkdir -p build/classes build/test-classes

echo "[build] 编译主代码..."
find src/main/java -name '*.java' > build/main-sources.txt
"$JAVAC" --release 17 -encoding UTF-8 -nowarn -d build/classes @build/main-sources.txt

# 资源文件（Web 控制台等）
if [ -d src/main/resources ]; then
  cp -R src/main/resources/. build/classes/ 2>/dev/null || true
fi
# 示例数据同时打进 classes 作为 classpath 兜底（运行时优先读 ./data）
mkdir -p build/classes/data
cp -R data/. build/classes/data/

if [ "$MODE" = "compile" ]; then
  echo "[build] 编译完成: build/classes"
  exit 0
fi

echo "[build] 编译测试代码..."
find src/test/java -name '*.java' > build/test-sources.txt
"$JAVAC" --release 17 -encoding UTF-8 -nowarn -cp "build/classes" -d build/test-classes @build/test-sources.txt

echo "[build] 运行测试套件..."
"$JAVA" -Dfile.encoding=UTF-8 -cp "build/classes:build/test-classes" com.lifting.test.LiftingTestSuite

if [ "$MODE" = "test" ]; then
  echo "[build] 测试通过。"
  exit 0
fi

echo "[build] 打包可执行 jar..."
mkdir -p build/jar-stage
cat > build/manifest.mf <<'EOF'
Manifest-Version: 1.0
Main-Class: com.lifting.cli.LiftAssistantCli
Implementation-Title: lifting-assistant
Implementation-Version: 1.0.0

EOF
"$JAR_TOOL" --create --file build/lifting-assistant.jar --manifest build/manifest.mf -C build/classes .

echo "[build] 完成 -> build/lifting-assistant.jar"
echo "[build] 试跑: ./run.sh demo"
