#!/bin/sh
# EIM NACOS 初始化脚本:等待 Nacos 就绪 -> 创建命名空间 cyanranye -> 发布三份配置
# 由 docker-compose 中的 nacos-init 容器执行(curlimages/curl 镜像自带 sh/tr/curl)。
# 注意:入口处已做 tr -d '\r' 处理,支持 Windows 换行。
set -e

BASE="http://nacos:8848"
echo "[nacos-init] 等待 Nacos 就绪..."

ready=""
for i in $(seq 1 60); do
  if curl -sf "$BASE/nacos/v1/console/health/readiness" >/dev/null 2>&1; then
    ready=1
    break
  fi
  sleep 2
done

if [ -z "$ready" ]; then
  echo "[nacos-init] 错误: Nacos 60 秒内未就绪,请检查 nacos 容器日志"
  exit 1
fi

echo "[nacos-init] Nacos 已就绪,创建命名空间 cyanranye(已存在则忽略)..."
curl -s -X POST "$BASE/nacos/v1/console/namespaces" \
  --data-urlencode "customNamespaceId=cyanranye" \
  --data-urlencode "namespaceName=cyanranye" \
  --data-urlencode "namespaceDesc=EIM" >/dev/null 2>&1 || true

echo "[nacos-init] 发布 Nacos 配置..."
for f in /config/*.yml /config/*.json; do
  case "$f" in
    # Spring Cloud Alibaba 的 spring.config.import: nacos:im 使用不带后缀的 dataId
    *.yml)  dataId=$(basename "$f" .yml); type="yaml" ;;
    *.json) dataId=$(basename "$f"); type="json" ;;
  esac
  echo "[nacos-init]   发布 $dataId"
  curl -s -X POST "$BASE/nacos/v1/cs/configs" \
    --data-urlencode "tenant=cyanranye" \
    --data-urlencode "dataId=$dataId" \
    --data-urlencode "group=DEFAULT_GROUP" \
    --data-urlencode "type=$type" \
    --data-urlencode "content=$(cat "$f")" >/dev/null || true
done

echo "[nacos-init] 完成"
exit 0