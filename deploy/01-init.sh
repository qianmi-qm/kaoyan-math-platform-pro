#!/usr/bin/env bash
# 服务器首次初始化（只需跑一次）
# 用法：sudo bash /opt/kaoyan/deploy/01-init.sh
# 作用：设置时区、建目录、限制 Docker 日志大小、确认 swap 存在
set -euo pipefail

if [ "$(id -u)" != "0" ]; then
  echo "请用 root 执行：sudo bash $0" >&2
  exit 1
fi

echo "==> 1/4 设置时区为 Asia/Shanghai"
timedatectl set-timezone Asia/Shanghai
date

echo "==> 2/4 创建运行目录 /opt/kaoyan"
mkdir -p /opt/kaoyan/backups /opt/kaoyan/logs /opt/kaoyan/incoming
echo "    /opt/kaoyan 已就绪"

echo "==> 3/4 限制 Docker 日志大小（单文件 10MB × 2 个）"
# 腾讯云镜像里 daemon.json 可能已有镜像加速配置，这里做合并而不是覆盖
if ! grep -q '"max-size"' /etc/docker/daemon.json 2>/dev/null; then
  python3 - <<'PY'
import json, os
path = "/etc/docker/daemon.json"
data = {}
if os.path.exists(path):
    try:
        data = json.load(open(path))
    except Exception:
        data = {}
data["log-driver"] = "json-file"
data["log-opts"] = {"max-size": "10m", "max-file": "2"}
with open(path, "w") as f:
    json.dump(data, f, indent=2)
PY
  systemctl restart docker
  echo "    daemon.json 已更新并重启 docker"
else
  echo "    已配置过，跳过"
fi

echo "==> 4/4 检查 swap"
if [ -n "$(swapon --show --noheadings 2>/dev/null)" ]; then
  swapon --show
else
  echo "    未发现 swap，创建 2G 兜底（防止构建/峰值时 OOM Killer 杀掉 MySQL）"
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  swapon --show
fi

echo
echo "==> 环境检查"
echo "内存："; free -h
echo "磁盘："; df -h /
echo "Docker：$(docker --version)"
echo "Compose：$(docker compose version)"
echo
echo "初始化完成。下一步："
echo "  1) cp deploy/.env.prod.example deploy/.env.prod 并填写"
echo "  2) bash deploy/02-deploy.sh"
