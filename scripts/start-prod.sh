#!/usr/bin/env bash
set -euo pipefail

# 生产环境启动脚本（强校验 .env.production 与 PROD_JDBC_URL，默认端口 :28081 与 Go 版 :28080 隔离）
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/Library/Java/JavaVirtualMachines/microsoft-21.jdk/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"

if [[ ! -f "$ROOT_DIR/.env.production" ]]; then
  echo "ERROR: .env.production not found. Copy .env.production.example first." >&2
  exit 1
fi

set -a
# shellcheck disable=SC1091
source "$ROOT_DIR/.env.production"
set +a

if [[ -z "${PROD_JDBC_URL:-}" ]]; then
  echo "ERROR: PROD_JDBC_URL is required in production mode." >&2
  exit 1
fi

export SPRING_PROFILES_ACTIVE=production
export APP_ENV=production
cd "$ROOT_DIR"
mvn -pl indexer-app -am -DskipTests package
exec java -jar "$ROOT_DIR/indexer-app/target/indexer-app-1.0.0.jar"
