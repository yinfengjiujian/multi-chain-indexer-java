#!/usr/bin/env bash
set -euo pipefail

# 测试环境启动脚本（使用本机 JDK 21，默认端口 :18081 与 Go 版 :18080 隔离）
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/Library/Java/JavaVirtualMachines/microsoft-21.jdk/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"

if [[ -f "$ROOT_DIR/.env" ]]; then
  set -a
  # shellcheck disable=SC1091
  source "$ROOT_DIR/.env"
  set +a
fi

export SPRING_PROFILES_ACTIVE=test
export APP_ENV=test
cd "$ROOT_DIR"
mvn -pl indexer-app -am -DskipTests package
exec java -jar "$ROOT_DIR/indexer-app/target/indexer-app-1.0.0.jar"
