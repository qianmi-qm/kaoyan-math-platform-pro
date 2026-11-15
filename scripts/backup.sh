#!/bin/sh
# 每天备份一次 MySQL，保留 7 天。由 docker-compose 的 mysql-backup 服务常驻执行。
# 密码通过容器环境变量 MYSQL_PWD 传入，不出现在进程参数里。
set -u

mkdir -p /backups

while true; do
  stamp=$(date +%Y%m%d-%H%M%S)
  file="/backups/kaoyan-$stamp.sql.gz"

  if mysqldump -h mysql -u root --single-transaction --quick --routines kaoyan > /tmp/dump.sql; then
    gzip -c /tmp/dump.sql > "$file"
    echo "[backup] ok $file ($(wc -c < "$file") bytes)"
  else
    echo "[backup] failed at $stamp" >&2
    rm -f "$file"
  fi
  rm -f /tmp/dump.sql

  # 只保留最近 7 天，避免磁盘被备份吃满
  find /backups -name 'kaoyan-*.sql.gz' -mtime +7 -delete

  sleep 86400
done
