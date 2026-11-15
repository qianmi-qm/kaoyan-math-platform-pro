# 上线部署手册（2C2G 单机 / 30 人内测）

目标机器：腾讯云轻量 2核2G、50G 盘、Ubuntu 24.04 + Docker 预装。

整体流程：**本地构建镜像 → 上传 → 服务器初始化 → 填配置 → 启动**。
服务器不编译代码，避免 Maven/npm 构建把内存吃满导致 MySQL 被杀。

---

## 一、本地：构建并上传

在项目根目录（`E:\the first ai program\kaoyan-math-platform`）打开 PowerShell：

```powershell
.\deploy\build-local.ps1 -ServerIp 你的公网IP
```

脚本做四件事：构建前后端镜像 → 打标签 `kaoyan-backend:1.0.0` / `kaoyan-frontend:1.0.0` → 导出到 `deploy\build\` → 打包源码并 scp 上传。

首次会提示确认服务器指纹，输 `yes`，再输入服务器密码。
如果服务器登录用户是 `ubuntu`，加 `-SshUser ubuntu`。

---

## 二、服务器：解包 + 初始化

SSH 登录服务器（`ssh root@公网IP` 或控制台「免密连接」），执行：

```bash
cd /opt/kaoyan
tar -xzf incoming/app.tar.gz -C /opt/kaoyan
sudo bash deploy/01-init.sh
```

`01-init.sh` 只跑一次：设置时区、建目录、限制 Docker 日志、确认 swap（腾讯镜像已自带 1.9G，会跳过）。

---

## 三、填写生产配置

```bash
cp deploy/.env.prod.example deploy/.env.prod
vi deploy/.env.prod
```

必须改的 4 个值：

| 变量 | 怎么填 |
|---|---|
| `MYSQL_ROOT_PASSWORD` | 自己生成强密码 |
| `JWT_SECRET` | `openssl rand -base64 48` 的输出 |
| `ADMIN_PASSWORD` | 管理员登录密码 |
| `APP_BASE_URL` | 备案前填 `http://公网IP`，备案后改成域名 |

其他按需：AI key、邮件 SMTP、`AI_GLOBAL_DAILY_LIMIT`（30 人保持 500）。

---

## 四、启动

```bash
bash deploy/02-deploy.sh
```

脚本会：加载镜像 → 启动 5 个容器 → 轮询直到首页返回 200 → 打印内存和容器占用。

浏览器打开 `http://公网IP`，用 `ADMIN_USERNAME / ADMIN_PASSWORD` 登录后台。

---

## 五、验收（逐条确认）

```bash
docker compose -f docker-compose.prod.yml --env-file deploy/.env.prod ps   # 5 个 Up，2 个 healthy
free -h                                                                    # available > 300M
ls -lh backups/                                                            # 有一份 sql.gz
docker stats --no-stream                                                  # 无容器接近 mem_limit
```

功能抽查：注册（真实邮箱）→ 登录 → 做一道题 → 拍照搜题 → 后台生成 1 张卡密 → 用户兑换。

---

## 六、日常更新

```powershell
# 本地：改完代码，换个版本号
.\deploy\build-local.ps1 -ServerIp 你的公网IP -Tag 1.0.1
```

```bash
# 服务器：解包、改 APP_VERSION、重启
cd /opt/kaoyan && tar -xzf incoming/app.tar.gz -C /opt/kaoyan
sed -i 's/^APP_VERSION=.*/APP_VERSION=1.0.1/' deploy/.env.prod
bash deploy/02-deploy.sh
```

只改 `.env.prod`（不改代码）时不需要重新构建，直接：

```bash
docker compose -f docker-compose.prod.yml --env-file deploy/.env.prod up -d
```

---

## 七、回滚

镜像按版本号保留在服务器上，改回上一个 tag 重启即可（数据库不动）：

```bash
sed -i 's/^APP_VERSION=.*/APP_VERSION=1.0.0/' deploy/.env.prod
docker compose -f docker-compose.prod.yml --env-file deploy/.env.prod up -d
```

---

## 八、常见问题

| 现象 | 原因 / 处理 |
|---|---|
| `02-deploy.sh` 卡在等待就绪 | `docker compose ... logs backend --tail 100`；常见是 `.env.prod` 里 JWT_SECRET 太短或数据库密码为空 |
| 后端容器反复重启 | `docker stats` 看内存；确认 `-Xmx384m` 生效（`docker exec kaoyan-backend env | grep JAVA`） |
| 首页 502 | backend 未 healthy；`docker compose ... logs backend` |
| 80 端口打不开 | 腾讯云控制台防火墙是否放行 80；容器内 `curl localhost` 是否 200 |
| MySQL 起不来 | `docker compose ... logs mysql`；多半是数据卷已用旧密码初始化，改 `.env.prod` 密码不会生效，需 `docker compose down` 后删卷重来（会丢数据） |
| 注册提示频繁 | 同 IP 限流（每 IP 每小时 10 次），校园网共用出口会误伤，代码侧需放宽（见待办） |

---

## 九、待办（未包含在本手册内）

- [ ] 注册限流从 10 次/小时放宽到 30~50 次/小时（校园网共用 IP 必需）
- [ ] nginx 开 gzip + 静态资源缓存
- [ ] 域名备案通过后：加 HTTPS（certbot）并把 `APP_BASE_URL` 改成 https
