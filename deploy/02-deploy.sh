#!/usr/bin/env bash
# 加载镜像并启动生产环境；可重复执行（更新时也用它）
# 用法：sudo bash /opt/kaoyan/deploy/02-deploy.sh
set -euo pipefail

cd /opt/kaoyan

if [ ! -f deploy/.env.prod ]; then
  echo "缺少 deploy/.env.prod，请先执行：" >&2
  echo "  cp deploy/.env.prod.example deploy/.env.prod && vi deploy/.env.prod" >&2
  exit 1
fi

# 读取 HTTP_PORT，用于最后的健康检查
set -a
# shellcheck disable=SC1091
. deploy/.env.prod
set +a
PORT="${HTTP_PORT:-80}"

echo "==> 1/3 加载镜像"
for f in incoming/backend.tar incoming/frontend.tar; do
  if [ -f "$f" ]; then
    echo "    load $f"
    docker load -i "$f"
  else
    echo "    跳过 $f（服务器上已有镜像）"
  fi
done

echo "==> 2/3 启动容器"
docker compose -f docker-compose.prod.yml --env-file deploy/.env.prod up -d

echo "==> 3/3 等待服务就绪（最多 120 秒）"
for i in $(seq 1 40); do
  code=$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:${PORT}/" || true)
  if [ "$code" = "200" ]; then
    echo "    前端已就绪（HTTP $code）"
    break
  fi
  sleep 3
  if [ "$i" = "40" ]; then
    echo "    超时未就绪，最近日志：" >&2
    docker compose -f docker-compose.prod.yml --env-file deploy/.env.prod logs --tail 50 >&2
    exit 1
  fi
done

echo
docker compose -f docker-compose.prod.yml --env-file deploy/.env.prod ps
echo
echo "内存占用："; free -h
echo "容器占用："; docker stats --no-stream --format 'table {{.Name}}\t{{.MemUsage}}'
echo
echo "部署完成，访问：http://$(curl -s https://ifconfig.me || echo '服务器IP')"
