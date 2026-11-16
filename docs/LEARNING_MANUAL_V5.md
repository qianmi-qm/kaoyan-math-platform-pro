# 千米考研 · 零基础到面试通关学习手册（V5）

这份手册只讲这一个项目：`kaoyan-math-platform`（千米考研，AI 数学刷题平台）。
读者设定：会一点电脑操作，但没系统学过前端、后端、数据库、Linux；目标是 4 个月项目经验的实习/初级全栈岗位面试。

全篇原则：**先讲人话，再指代码，最后给面试话术。** 每个术语第一次出现都会用一句大白话解释。

---

## 开篇 · 这份手册怎么用

### 你现在手里有什么

- 一个已经写完、测试过、并且部署到腾讯云轻量服务器（2 核 2G）上、能用公网 IP 打开的真实项目。
- 5 个容器：MySQL、Redis、Spring Boot 后端、Nginx 前端、MySQL 每日备份。
- 后端 133 个单元/接口测试，前端 42 个单元测试，3 条 Playwright 端到端测试。
- 一堆旧文档（LEARNING_V4、CODE_TOUR、ARCHITECTURE 等），它们记录的是开发过程，**内容有过期**。本手册以代码为准，冲突处在最后一章统一列出。

### 三种阅读路径

| 路径 | 适合场景 | 安排 |
|---|---|---|
| 7 天速通 | 一周后就要面试，先保证能讲清楚 | 第 0、1 天合并；第 2~6 天各 1 天；第 7、8 天合并；第 9 天挑 3 个坑；第 10 天全天背 |
| 10 天稳扎（推荐） | 还有两周以上 | 严格按第 0~10 天顺序，每天 4~6 小时 |
| 考前 1 天急救 | 明天就面 | 开篇 + 第 0 章 + 第 10 天 + 附录 B、C |

### 每天投入多少

| 天数 | 建议时长 | 其中"动手"至少 |
|---|---|---|
| 第 0 天 | 2 小时 | 30 分钟（把图画一遍） |
| 第 1 天 | 4 小时 | 2 小时（真的把项目跑起来） |
| 第 2~6 天 | 各 4~5 小时 | 各 1.5 小时（改代码、发请求、看日志） |
| 第 7 天 | 3 小时 | 1 小时（自己加一个测试） |
| 第 8 天 | 4 小时 | 1 小时（本地构建一次镜像） |
| 第 9 天 | 3 小时 | 1 小时（在服务器上敲命令） |
| 第 10 天 | 6 小时 | 3 小时（录音自述、模拟问答） |

### 不要做的事（很重要）

1. **不要背代码行号。** 面试官不会问你第 87 行是什么，只会问"你怎么做的、为什么这么做"。
2. **不要声称项目是团队做的。** 这是个人项目，被问到时如实说"AI 辅助 + 我负责设计、验收、部署"。
3. **不要编造没有的功能。** 本项目没有支付、没有 HTTPS 证书、没有向量数据库、没有多机集群。被问到就说"当前版本没做，我的下一步方案是……"。
4. **不要只读不跑。** 只看文档，面试时一被追问细节就会露馅。
5. **不要一上来读完全部旧文档。** 旧文档 8 份、几万字，信息互相矛盾，会把你带偏。以本手册 + 代码为准。
6. **不要为了简历好看写"微服务""高并发"。** 这是单体应用、单机部署，写清楚反而显得你懂边界。

---

## 第 0 章 · 心智模型

### 0.1 用三句话说明白这个项目

1. 考研学生遇到不会的数学题，用手机拍下来传上去，AI 会给出分步骤讲解。
2. 讲解不是免费的：每个注册用户每周有 10 次免费额度，用完了可以买卡密兑换更多次数。
3. 平台还会记录你每道题做对做错，按遗忘曲线安排复习，并生成学习报告。

### 0.2 技术视角：一张分层图

```
┌──────────────────────────────────────────────────────────────┐
│ 浏览器（手机/电脑）                                            │
│  Vue 3 单页应用：路由切页面，axios 发请求，KaTeX 渲染公式        │
└───────────────────────────┬──────────────────────────────────┘
                            │ HTTP  /api/...
┌───────────────────────────▼──────────────────────────────────┐
│ Nginx 容器（kaoyan-frontend，宿主机 80 端口）                  │
│  1) 把 Vue 打包出来的静态文件发给浏览器                         │
│  2) 把 /api/ 开头的请求反向代理给后端                           │
│  3) gzip 压缩、静态资源长缓存                                   │
└───────────────────────────┬──────────────────────────────────┘
                            │ 容器内部网络 backend:8080
┌───────────────────────────▼──────────────────────────────────┐
│ Spring Boot 容器（kaoyan-backend）                             │
│  Controller 接参数 → Service 写业务 → Mapper 访问数据库         │
│  JWT 过滤器鉴权、限流、全局异常、AI 调用、配额扣减               │
└──────────┬──────────────────────────────┬────────────────────┘
           │ JDBC                         │ HTTPS
┌──────────▼──────────┐        ┌──────────▼───────────────────┐
│ MySQL（kaoyan-mysql）│        │ DeepSeek / OpenAI 兼容 API    │
│ 14 张表，题目/记录/  │        │ 文本讲解 + 图片识别（vision）  │
│ 配额/卡密            │        └──────────────────────────────┘
└──────────┬──────────┘
           │
┌──────────▼──────────┐        ┌──────────────────────────────┐
│ Redis（kaoyan-redis）│        │ 备份容器（kaoyan-mysql-backup）│
│ 报告缓存、全站 AI 日 │        │ 每天 mysqldump，保留 7 天      │
│ 计数器              │        └──────────────────────────────┘
└─────────────────────┘
```

一句话记法：**前端管好看，Nginx 管分发，后端管规则，MySQL 管存数据，Redis 管临时计数，AI 管讲解。**

### 0.3 五个容器分别干什么

| 容器名 | 镜像来源 | 干什么 | 对外端口 |
|---|---|---|---|
| `kaoyan-frontend` | 本地构建（Nginx + dist） | 发静态文件 + 反向代理 `/api` | 生产只开 80；开发 5173 |
| `kaoyan-backend` | 本地构建（JRE + jar） | 所有业务逻辑 | 开发 `127.0.0.1:8080`，生产不对外 |
| `kaoyan-mysql` | `mysql:8.0` | 持久化数据 | 开发 `127.0.0.1:3306→3306`（可用 `MYSQL_PORT` 覆盖成 3307），生产不对外 |
| `kaoyan-redis` | `redis:7-alpine` | 缓存 + 全站计数器 | 不对外 |
| `kaoyan-mysql-backup` | `mysql:8.0` | 启动即备份一次，此后每 24 小时一次，保留 7 天 | 无 |

记忆点：**只有 Nginx 暴露在公网，其余四个都在 Docker 内部网络里。** 这是安全基线。

### 0.4 一次"拍照提问 → AI 讲解"的完整链路

以生产环境为例，用户在拍照搜题页选了一张图并点"识别"：

| 步 | 发生什么 | 代码位置 |
|---|---|---|
| 1 | 前端把图片塞进 FormData，POST `/api/ai/photo-search` | `frontend/src/views/PhotoSearchView.vue` |
| 2 | axios 请求拦截器取出 localStorage 里的 accessToken，加 `Authorization: Bearer ...` | `frontend/src/api/index.js` |
| 3 | Nginx 匹配 `/api/`，转发到 `http://backend:8080` | `frontend/nginx.conf` |
| 4 | Spring Security 过滤器链先跑 JWT 过滤器，解析 token、查用户、比对 token_version | `backend/.../auth/security/JwtAuthenticationFilter.java` |
| 5 | 进入 Controller，校验文件大小（≤8MB）、限流/信号量（同时最多 4 个识别任务） | `AiController`、`PhotoSearchService` |
| 6 | 调 DeepSeek（或 OpenAI 兼容）vision 接口，把图片转成 base64 data URL 一起发过去 | `PhotoSearchService.recognize` |
| 7 | 拿到 JSON，解析题干、答案、知识点，写入 `photo_search_record` | `PhotoSearchMapper` |
| 8 | 前端进入"AI 讲解"页，POST `/api/ai/explain/{recordId}`（SSE 流式） | `PracticeView.vue` |
| 9 | 后端先做配额判定：全站日上限 → 每周免费池 → 卡密付费池 | `AiQuotaService.tryConsume` |
| 10 | 配额通过后，把题目和用户答案拼成 prompt，调用文本模型，边收边推给浏览器 | `AiExplanationService.stream` |
| 11 | 成功后写 `ai_explanation` 缓存讲解、`ai_usage` 记一次用量、Redis 全站计数器 +1 | 同上 |
| 12 | 浏览器用 KaTeX 把 `$...$` 渲染成数学公式 | `frontend/src/utils/math.js` |

第 9 步里：免费池和付费池都空 → 业务码 `4291`；全站日上限到了 → `4292`，HTTP 状态 429。注意 AI 讲解走 SSE，额度不足时是以 SSE `error` 事件把文案推给前端，不是普通 JSON 错误体（详见第 5 天）。

### 0.5 项目的边界（面试时一定要能主动说出来）

| 已经做了 | 当前没做（可作为改进方向） |
|---|---|
| 注册登录、邮箱验证、找回密码、JWT 刷新轮换 | 第三方登录（微信/QQ） |
| 题库导入、题目管理、知识点标签 | 题目富文本编辑器（现在是文本 + LaTeX） |
| 做题判分、错题复习、学习报告 | 移动端 App / 小程序 |
| AI 讲解（流式）、拍照搜题 | 多轮对话、追问 |
| 每周免费额度 + 卡密付费额度 + 全站日上限 | 在线支付（现在是人工发卡密） |
| Docker Compose 五容器部署、每日备份 | HTTPS/域名、K8s、多实例 |

### 自测 5 问（第 0 章）

1. 五个容器分别叫什么？哪个是唯一对公网暴露的？
2. 用户在浏览器里点"识别"后，请求经过哪三层才到数据库？
3. 为什么生产环境后端不需要对外开 8080？
4. 配额判定顺序是什么？三个池子分别叫什么？
5. 说出三个"项目没做"的功能，并各给一句改进方向。

### 面试可能怎么问（第 0 章）

- "用一句话介绍你的项目。" → 参考第 10 天 90 秒模板的第一句。
- "这个项目几个人做的？" → 个人项目，AI 辅助开发，我负责需求、架构取舍、验收和部署。
- "画一下架构图。" → 照 0.2 的图口述：浏览器 → Nginx → Spring Boot → MySQL/Redis/DeepSeek。

---

## 第 1 天 · 把它跑起来

### 今天要搞懂什么

1. Docker 是什么：**把"程序 + 它依赖的运行环境"打成一个盒子，换台机器也能一样跑。**
2. Compose 是什么：**用一个 yml 文件描述"要起哪几个盒子、怎么连"。**
3. 环境变量是什么：**不写死在代码里、启动时从外面传进去的配置**，比如数据库密码。
4. 怎么看容器健康状态、怎么看日志。

### 必读代码

| 文件 | 看什么 |
|---|---|
| `docker-compose.yml` | 开发环境五个服务、端口映射、healthcheck、`depends_on` 条件 |
| `.env.example` | 需要复制成 `.env` 的变量：`JWT_SECRET`、`MYSQL_*`、`REDIS_*`、`DEEPSEEK_*` |
| `backend/Dockerfile` | 多阶段构建：Maven 编译 → JRE 运行 |
| `frontend/Dockerfile` | 多阶段构建：Node 打包 → Nginx 托管 |
| `frontend/nginx.conf` | `/api` 反向代理、gzip、SPA 的 `try_files` |
| `backend/src/main/resources/application.yml` | 数据源、Redis、JWT、AI 配置项 |

### 动手实验

#### 实验 1：准备环境变量（本地 PowerShell）

```powershell
cd "E:\the first ai program\kaoyan-math-platform"
Copy-Item .env.example .env
# 生成一个随机 JWT 密钥（至少 32 字节）
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes)
# 把输出粘到 .env 的 JWT_SECRET= 后面
notepad .env
```

`docker-compose.yml` 里写的是 `${JWT_SECRET:?JWT_SECRET is required}`，意思是**没配就直接拒绝启动**，这是故意的，防止用默认弱密钥上线。

#### 实验 2：启动

```powershell
docker compose up -d --build
docker compose ps
```

第一次会下载 MySQL/Redis 镜像并编译前后端，5~15 分钟正常。

#### 实验 3：五个容器的健康检查

```powershell
# 1) 容器是否都在 running
docker compose ps

# 2) 后端是否活着：项目没有专门的健康接口，用受保护接口验证
#    未带 token 应返回 401（说明 Spring 已经接住请求），而不是连接失败
curl.exe -s -o NUL -w "%{http_code}\n" http://localhost:8080/api/auth/me

# 3) 容器健康状态（backend 的健康检查是探测 8080 端口）
docker inspect --format='{{.State.Health.Status}}' kaoyan-backend

# 4) MySQL 是否能连（容器名 kaoyan-mysql）
docker exec kaoyan-mysql mysqladmin ping -uroot -p"$env:MYSQL_ROOT_PASSWORD"

# 5) Redis 是否响应
docker exec kaoyan-redis redis-cli ping

# 6) 前端 Nginx 是否在发页面
curl.exe -I http://localhost:5173
```

通过标准：`ps` 里 MySQL/Redis/backend 是 `healthy`（frontend 没有 healthcheck，`Up` 即可），`auth/me` 返回 `401`，`mysqladmin ping` 返回 `mysqld is alive`，`redis-cli ping` 返回 `PONG`，前端 `curl -I` 返回 200。

#### 实验 4：页面点一遍（验收清单）

| 顺序 | 操作 | 预期 |
|---|---|---|
| 1 | 打开 `http://localhost:5173` | 看到登录页，不是白屏 |
| 2 | 注册一个新账号 | 自动登录并跳到题库 |
| 3 | 题库页筛选知识点、翻页 | 列表变化，URL/分页正确 |
| 4 | 点一道题开始练习，提交选项 | 立刻显示对错和解析 |
| 5 | 点"AI 讲解" | 文字逐字出现（流式），公式正常显示 |
| 6 | 拍照搜题上传一张题目截图 | 识别出题干，或明确提示配额不足 |
| 7 | 学习报告页 | 有今日数据、正确率、连续天数 |
| 8 | 复习页 | 有到期题目或"今天没有待复习" |
| 9 | 账户页改邮箱/改密码 | 有明确成功提示 |
| 10 | 用管理员账号进后台生成卡密 | 能生成并在列表看到 |

#### 实验 5：看日志的 5 个命令

```powershell
docker compose logs -f backend                 # 实时看后端
docker compose logs --tail=200 frontend        # 看 Nginx 访问/错误日志
docker compose logs backend | Select-String "ERROR"
docker exec kaoyan-mysql tail -n 50 /var/log/mysql/error.log
docker stats --no-stream                       # 看五个容器 CPU/内存
```

#### 实验 6：确认数据真的写进去了

```powershell
docker exec -it kaoyan-mysql mysql -uroot -p
# 输入 .env 里的 root 密码后：
USE kaoyan;
SELECT COUNT(*) FROM question;
SELECT id, username, role FROM user ORDER BY id DESC LIMIT 5;
SELECT * FROM ai_usage ORDER BY id DESC LIMIT 5;
```

### 常见启动失败原因

| 现象 | 原因 | 处理 |
|---|---|---|
| `JWT_SECRET is required` | 没建 `.env` 或没填密钥 | 复制 `.env.example` 并填 32 字节以上随机串 |
| backend 一直 restart | MySQL 还没 ready / 密码不一致 | 看 `docker compose logs backend`，确认 `.env` 里 MySQL 密码与数据卷初始化时一致 |
| 3306 端口被占用 | 本机已装 MySQL | 在 `.env` 里设 `MYSQL_PORT=3307` |
| 前端 502 Bad Gateway | backend 没起来或健康检查没过 | 先访问后端健康接口，再看 Nginx 错误日志 |
| 页面空白、控制台 404 | 前端没构建成功 | `docker compose build frontend` 看报错 |
| 中文乱码 | 数据库连接没指定 utf8mb4 | 检查 JDBC URL 的 `characterEncoding=utf8` 与 `SET NAMES` |

### 自测 5 问

1. 为什么要先 `Copy-Item .env.example .env`？
2. 五个容器里哪个负责把 `/api` 转给后端？
3. `docker compose logs -f backend` 里 `-f` 是什么意思？
4. 为什么开发环境 MySQL 只绑定 `127.0.0.1`？默认端口是 3306，什么情况下要改成 3307？
5. 前端 502 时你应该先查哪两个东西？

### 面试可能怎么问

- "你怎么保证本地和服务器环境一致？" → Docker 镜像把 JDK/Node 版本、启动命令都固化；Compose 固化网络和依赖顺序；配置走环境变量。
- "为什么用 docker compose 而不是直接装？" → 一条命令起五个服务、依赖顺序可控、换机器不用重装 MySQL/Redis。
- "容器挂了怎么排查？" → ps 看状态 → logs 看错误 → exec 进容器验证网络/端口 → 看 healthcheck。

---

## 第 2 天 · 前端

### 今天要搞懂什么

| 名词 | 人话解释 |
|---|---|
| Vue 3 | 写页面的框架：把页面拆成一个个组件，数据变了页面自动更新 |
| 单页应用（SPA） | 整个网站只有一个 HTML，切换页面是 JS 换组件，不重新请求整页 |
| Vite | 前端的"打包 + 本地开发服务器"，改代码秒级热更新 |
| Tailwind CSS | 不写 CSS 文件，直接用 `class="p-4 text-sm"` 这种小类名拼样式 |
| Pinia | 官方状态管理库（本项目只用了很轻的响应式对象，没有引入 Pinia） |
| axios | 发 HTTP 请求的库，支持拦截器 |
| 拦截器 | 请求发出前/响应回来前统一插一脚，比如自动加 token |
| 路由守卫 | 进页面前检查"登录了没、是不是管理员" |

### 必读代码

| 文件 | 看什么 |
|---|---|
| `frontend/src/router/index.js` | 路由表、`meta.public` / `meta.admin`、守卫的 4 个分支 |
| `frontend/src/api/index.js` | axios 实例、请求加 token、401 刷新与重放 |
| `frontend/src/api/http.js` | 单飞刷新、错误对象归一化 |
| `frontend/src/auth.js` | 登录态读写、过期判断、跨标签页同步 |
| `frontend/src/utils/math.js` | 转义 → KaTeX → DOMPurify |
| `frontend/src/views/PracticeView.vue` | 做题提交、SSE 讲解、公式渲染 |

### 组件树与路由表

```
App.vue（整体布局 + 顶部导航 + 登录态恢复）
└── <RouterView>
    ├── 公开页：LoginView / ForgotPasswordView / ResetPasswordView / VerifyEmailView
    └── AppLayout（登录后带侧边/顶部导航）
        ├── QuestionBankView        题库列表 + 筛选 + 分页
        ├── PhotoSearchView         拍照搜题
        ├── PhotoHistoryView        搜题历史
        ├── PracticeView            做题 + AI 讲解（核心页面）
        ├── ReportView              今日/历史学习报告
        ├── ReportOverviewView      总览
        ├── ReviewView              错题复习
        ├── AccountView             账号设置
        └── 管理端：AdminUsersView / AdminQuestionsView / AdminCodesView
```

路由表（`frontend/src/router/index.js`）：

| 路径 | 组件 | 权限 |
|---|---|---|
| `/login` | LoginView | 公开 |
| `/forgot-password` | ForgotPasswordView | 公开 |
| `/reset-password` | ResetPasswordView | 公开（凭邮件 token） |
| `/verify-email` | VerifyEmailView | 公开（凭邮件 token） |
| `/bank` | QuestionBankView | 需登录 |
| `/photo` | PhotoSearchView | 需登录 |
| `/photo/history` | PhotoHistoryView | 需登录 |
| `/practice` | PracticeView | 需登录 |
| `/report` | ReportView | 需登录 |
| `/report/overview` | ReportOverviewView | 需登录 |
| `/review` | ReviewView | 需登录 |
| `/account` | AccountView | 需登录 |
| `/admin` | AdminUsersView | `meta.admin` |
| `/admin/questions` | AdminQuestionsView | 管理员 |
| `/admin/codes` | AdminCodesView | 管理员 |

守卫逻辑很朴素：没有 token 且不是公开页 → 跳 `/login?redirect=原地址`；有 token 但不是管理员却访问 `meta.admin` 页面 → 跳 `/bank`；已登录还访问 `/login` → 跳 `/bank`；`/` 重定向到 `/bank`；未知路径也回 `/bank`。**前端守卫只是体验优化，真正权限在后端。**

### api 封装与拦截器

文件：`frontend/src/api/index.js`。

关键设计：

| 设计点 | 做法 | 为什么 |
|---|---|---|
| 统一 baseURL | `baseURL: '/api'` | 生产环境同源，Nginx 直接代理，避免跨域 |
| 请求拦截 | 每次请求从 localStorage 取 `accessToken` 加 `Authorization` | 业务代码不用每处手写 |
| 401 处理 | 先尝试用 refreshToken 换新 token，换成功后**重放原请求一次** | 用户无感知，不会突然被踢 |
| 并发 401 | 只允许一个刷新请求在飞，其他请求排队等结果 | 避免 5 个请求同时刷新、互相把对方 token 作废 |
| 刷新失败 | 清 localStorage，跳 `/login?expired=1` | 状态干净，避免死循环 |
| 业务错误 | 拦截器在成功和失败两条分支里都读取 `code`，统一抛成同一种错误对象 | 页面只处理一种错误形态，不用区分"HTTP 错了"还是"业务错了" |

Token 放在 `localStorage`（三个键：`accessToken`、`refreshToken`、`user`），不是 Cookie。面试被问 XSS 时要说清楚：**localStorage 会被 XSS 读到，所以后端对 AI 输出做了转义/白名单，前端渲染前也用 DOMPurify 清洗；更严格的方案是 HttpOnly Cookie + CSRF Token，当前版本没做。**

### 公式怎么渲染

文件：`frontend/src/utils/math.js`。

1. 先把 HTML 特殊字符转义（`<`、`>`、`&`），防止题目文本里的标签被执行。
2. 用 KaTeX 识别 `$$...$$`（块级）和 `$...$`（行内），替换成渲染后的 HTML。
3. 再用 DOMPurify 清洗，只放行 KaTeX 需要的标签/属性（MathML、SVG）。
4. `v-html` 上屏。

注意点：KaTeX 比 MathJax 快、体积小，但语法支持少一些；考研数学够用。DOMPurify 是"消毒剂"，把危险的 `<script>`、`onerror=` 之类洗掉。

AI 讲解的文本还要额外处理：`**加粗**` 转 `<strong>`、换行转 `<br>`，然后同样过 DOMPurify。这段在 `PracticeView.vue` 的渲染函数里。

### 状态怎么存

- **登录态**：`frontend/src/auth.js` 里一个 `reactive` 对象 + localStorage 双写；`window.addEventListener('storage')` 监听其他标签页登出。
- **页面数据**：每个 View 自己的 `ref/reactive`，请求回来赋值；没有全局 store。
- **为什么不用 Pinia**：项目只有登录态需要跨页面共享，一个模块足够；引入 Pinia 是过度设计。面试时这是加分回答。

### 前端 42 个测试分别在测什么

| 文件 | 数量 | 覆盖内容 |
|---|---|---|
| `frontend/src/api/http.test.js` | 2 | 401 后刷新并重放、刷新失败清登录态 |
| `frontend/src/auth.test.js` | 10 | 登录态存取、过期判断、storage 同步、mock 模式开关 |
| `frontend/src/api/normalize.test.js` | 20 | 后端字段到前端模型的归一化：空值、类型、选项解析、分页兜底 |
| `frontend/src/utils/math.test.js` | 8 | 数学文本转义、行内/块级公式、危险标签清洗 |

测试工具是 Vitest + jsdom，命令 `npm test`。

### 动手实验

```powershell
cd "E:\the first ai program\kaoyan-math-platform\frontend"
npm install
npm test                 # 跑 42 个单元测试
npm run dev              # 本地 5173，后端要另起
```

1. 打开浏览器 DevTools → Network，登录后随便点一个页面，找一条 `/api/...` 请求，看 Request Headers 里的 `Authorization`。
2. 在 DevTools → Application → Local Storage 里把 `accessToken` 改坏一个字符，再点页面，观察 401 → 刷新 → 失败 → 跳登录。
3. 打开 `utils/math.js`，把 `escapeHtml` 临时注释掉，跑 `math.test.js`，看哪条测试变红，再改回来。
4. 在题库页用手机模拟器（DevTools 左上角设备图标）看响应式布局。

### 自测 5 问

1. SPA 刷新页面为什么不会 404？Nginx 里哪一行保证的？
2. axios 响应拦截器收到 401 后做了哪两件事？
3. 为什么并发 401 只允许一个刷新请求？
4. KaTeX 渲染前为什么要先转义再 DOMPurify？
5. 前端路由守卫能不能当权限控制用？为什么？

### 面试可能怎么问

- "讲讲你的前端架构。" → Vue 3 + Vite + Tailwind，按页面拆 View，公共请求收敛到 api 层，登录态一个轻模块，路由守卫做体验、后端做真权限。
- "token 存哪？有什么风险？" → localStorage，方便但要防 XSS；已用 DOMPurify，进一步可用 HttpOnly Cookie。
- "公式怎么渲染的？" → KaTeX + 转义 + DOMPurify 白名单，`$` 行内、`$$` 块级。
- "42 个测试怎么分的？" → 工具函数占大头（normalize 20、math 10），auth 10，http 2，因为工具函数最容易回归。

---

## 第 3 天 · 后端入口

### 今天要搞懂什么

| 名词 | 人话解释 |
|---|---|
| Spring Boot | Java 的后端框架，内置 Tomcat，一个 jar 就能跑 |
| Controller | 接 HTTP 请求，收参数、返结果，不写业务 |
| Service | 写业务规则，比如"配额够不够、能不能扣" |
| Mapper | 只负责跟数据库说话（MyBatis 的接口） |
| DTO / VO | DTO 是进来的参数对象，VO 是出去给前端看的对象 |
| 依赖注入 | 对象不自己 new，由 Spring 创建好传进来（构造器注入） |
| 过滤器 Filter | 请求进 Controller 之前的一道关卡，JWT 校验就在这里 |
| AOP | 面向切面，把日志/事务这种横切逻辑抽出来，不污染业务代码 |

分层调用方向永远是单向的：

```
Controller → Service → Mapper → MySQL
     ↑ 参数校验在这里    ↑ 事务在这里
```

### 必读代码

| 文件 | 看什么 |
|---|---|
| `backend/.../auth/security/JwtAuthenticationFilter.java` | 取 token、验签、查用户、比对版本、写 SecurityContext |
| `backend/.../auth/security/JwtService.java` | 签发/解析、access 与 refresh 的区别、弱密钥校验 |
| `backend/.../auth/config/SecurityConfig.java` | 哪些路径公开、哪些要登录、无状态配置 |
| `backend/.../auth/controller/AuthController.java` | 登录/注册/刷新/登出接口 |
| `backend/.../common/exception/GlobalExceptionHandler.java` | 业务码到 HTTP 状态的映射 |
| `backend/.../common/result/Result.java` | `{code,message,data}` 统一返回 |

### JWT 过滤器怎么拦截

文件：`backend/src/main/java/com/kaoyan/platform/auth/security/JwtAuthenticationFilter.java`。

流程：

1. 从 `Authorization` 头取 `Bearer xxx`，没有就直接放行（后面由 Spring Security 决定要不要 401）。
2. `JwtService.parse` 验签 + 验过期，失败则放行（匿名）。
3. 从 token 里取 `uid`、`ver`，调 `UserMapper.selectAuthStateById` 查当前用户。
4. **比对 `ver` 和数据库里的 `token_version`**，不一致说明用户改过密码/登出过，这个 token 作废。
5. 一致则构造认证对象放进 `SecurityContextHolder`，Controller 里就能用 `CurrentUser.get()` 拿用户。

为什么每个请求都查一次数据库？为了支持"立刻踢下线"。代价是每请求一次主键查询（很便宜）。优化方向：把 `id + token_version` 缓存进 Redis，TTL 5 分钟，接受最多 5 分钟的失效延迟。

### 参数校验

DTO 上打注解，Controller 参数加 `@Valid`：

```java
// RegisterRequest.java
@NotBlank(message = "用户名不能为空")
@Pattern(regexp = "[A-Za-z0-9_]{3,50}", message = "用户名需为 3~50 位字母、数字或下划线")
private String username;

@NotBlank @Size(min = 6, max = 64, message = "密码需为 6~64 位")
private String password;

@Email(message = "邮箱格式不正确") @Size(max = 120)
private String email;
```

校验失败会抛 `MethodArgumentNotValidException`，被全局异常处理器接住，返回第一个字段错误信息：**HTTP 400 + 业务码 `4001`**。这里 HTTP 状态码和业务码是一致的，不是"永远 200"。

### 全局异常处理与业务错误码

文件：`backend/src/main/java/com/kaoyan/platform/common/exception/GlobalExceptionHandler.java`。

返回结构统一为 `Result<T>`：

```json
{ "code": 0, "message": "ok", "data": { } }
```

`code = 0` 表示成功，非 0 表示业务失败。HTTP 状态码由业务码映射而来（`GlobalExceptionHandler` 里一个 `switch`）：参数错误 400、未登录 401、无权限 403、限流 429、不存在 404、冲突 409、其它 500。**前端既看 HTTP 状态，也看业务码**：状态码负责让 axios 走错误分支，业务码负责决定提示什么文案、要不要跳登录。

| 业务码 | HTTP | 含义 | 前端表现 |
|---|---|---|---|
| 0 | 200 | 成功 | 正常渲染 |
| 4001 | 400 | 参数校验失败 | 表单下方红字 |
| 4010 | 401 | 未登录 / token 失效 | 跳登录 |
| 4030 | 403 | 无权限（非管理员） | 提示无权限 |
| 4090 | 409 | 冲突（用户名已存在等） | 表单提示 |
| 4290 | 429 | 通用限流 | 提示"操作太频繁" |
| 4291 | 429 | **免费池和卡密池都空了** | 引导兑换卡密/下周再来 |
| 4292 | 429 | **全站当日 AI 总量到上限** | 提示明天再试 |
| 5001 | 500 | 资源不存在（题目/记录等） | 提示"内容不存在" |
| 9999 | 500 | 未预期异常 | "服务开小差了" |

4291/4292 是本项目自定义的，比"429 Too Many Requests"更具体：4291 是个人额度问题，4292 是全站保护。面试时可以主动说：**错误码分层，通用码给机器，业务码给人。**

### 一次请求的代码走读（登录）

| 步 | 文件 | 方法 |
|---|---|---|
| 1 | `auth/controller/AuthController.java` | `login(LoginRequest, HttpServletRequest)` |
| 2 | `auth/service/AuthService.java` | `login` |
| 3 | `auth/service/AuthService.java` | `checkLogin`（查用户 + BCrypt 校验 + 状态检查） |
| 4 | `user/mapper/UserMapper.java` + `resources/mapper/UserMapper.xml` | `selectByUsername` |
| 5 | `auth/service/AuthRateLimiter.java` | 登录前先 `checkLogin`（用户名+IP 5 次/5 分钟，IP 30 次/5 分钟） |
| 6 | `auth/service/AuthService.java` | `onLoginSuccess` → `buildResponse` |
| 7 | `auth/security/JwtService.java` | `generateAccess` / `generateRefresh` |
| 8 | `auth/service/AuthService.java` | `buildResponse` 组装 `AuthResponse`；refresh 不落库，`/auth/refresh` 时递增 token_version 做轮换 |

之后再请求任意受保护接口：`JwtAuthenticationFilter.doFilterInternal` → `JwtService.parse` → `UserMapper.selectAuthStateById` → `SecurityContextHolder`。

### 动手实验

```powershell
# 1) 健康检查
curl.exe -s -o NUL -w "%{http_code}\n" http://localhost:8080/api/auth/me

# 2) 未登录访问受保护接口，看 401 和错误码
curl.exe -i http://localhost:8080/api/auth/me

# 3) 登录拿 token（用 ConvertTo-Json 生成合法 JSON，避免手写转义）
$body = @{ username = "你的用户名"; password = "你的密码" } | ConvertTo-Json
curl.exe -s -X POST http://localhost:8080/api/auth/login `
  -H "Content-Type: application/json" -d $body

# 4) 带 token 再访问
curl.exe -s http://localhost:8080/api/auth/me -H "Authorization: Bearer 粘贴token"

# 5) 触发参数校验：密码只填 1 位
$bad = @{ username = "a"; password = "1" } | ConvertTo-Json
curl.exe -s -X POST http://localhost:8080/api/auth/login `
  -H "Content-Type: application/json" -d $bad

# 6) 连续登录错 6 次，观察第 6 次返回 4290
```

实验 6 之后去 Redis 看限流 key（key 前缀是 `login:`、`login-ip:`、`register:`、`forgot:`、`email-send:`，没有统一的 `auth:` 前缀）：

```powershell
docker exec -it kaoyan-redis redis-cli
KEYS login*
TTL "login:你的用户名:你的IP"
```

### 自测 5 问

1. Controller、Service、Mapper 各自不许做什么？
2. JWT 过滤器为什么要查数据库？查的是哪几列？
3. `@Valid` 失败后是谁把它转成 4001 的？
4. 4291 和 4292 的区别是什么？为什么 4291 是"个人问题"、4292 是"全站保护"？
5. 既然有 HTTP 状态码，为什么还要业务码？两者怎么映射？

### 面试可能怎么问

- "说说你的后端分层。" → Controller 只做参数接收和结果包装；Service 承载业务和事务；Mapper 只做 SQL；DTO/VO 隔离内外模型。
- "JWT 怎么失效？" → 用户表 `token_version`，token 里带版本号，过滤器比对；登出/改密就 +1。
- "参数校验在哪做？" → DTO 注解 + `@Valid`，全局异常统一转业务码，避免每个 Controller 写 if。
- "为什么既有 HTTP 状态码又有业务码？" → HTTP 码给通用客户端/网关/监控用（401 就该刷新登录、429 就该退避），业务码给前端做精确提示（4291 引导兑换、4292 提示明天再来）。

---

## 第 4 天 · 数据库

### 今天要搞懂什么

| 名词 | 人话解释 |
|---|---|
| 表 | 一类数据的二维表格 |
| 主键 | 一行数据的唯一身份证 |
| 唯一索引 | 这一列不许重复，数据库层面兜底 |
| 普通索引 | 像书的目录，帮查询快速定位，代价是写入变慢、占空间 |
| 外键 | 数据库层面保证"引用的行一定存在"（本项目只在题目侧用了，见 4.3） |
| 事务 | 一组操作要么全成功要么全回滚 |
| 幂等 | 同样的操作做多次，结果和做一次一样 |
| 覆盖索引 | 查询要的列都在索引里，不用回表 |

### 必读代码

| 文件 | 看什么 |
|---|---|
| `backend/src/main/resources/db/schema.sql` | 12 张表的 DDL、索引、生成列、外键 |
| `backend/.../common/migration/QuotaSchemaMigration.java` | 启动时幂等补 `ai_bonus_quota`、`redemption_code` |
| `backend/src/main/resources/mapper/QuestionMapper.xml` | 分页、筛选、`selectRandomFromId` |
| `backend/src/main/resources/mapper/PracticeRecordMapper.xml` | 统计、最近 N 条、窗口函数 |
| `backend/.../question/service/impl/QuestionServiceImpl.java` | `content_hash` 计算与导入去重 |
| `backend/src/main/resources/db/seed.sql` | 首行 `SET NAMES utf8mb4;`、初始知识点 |

### 14 张表

`schema.sql` 建了 12 张（含后加的 `ai_explanation_public` 公共讲解缓存），启动时 `QuotaSchemaMigration` 又补了 2 张（卡密和付费额度），合计 14 张。`question` 表另有 `owner_id`（NULL=公共题），由启动迁移补列。

| 表 | 作用 | 关键字段 / 约束 |
|---|---|---|
| `user` | 账号 | `username` 唯一、`email` 唯一、`password_hash`、`role`、`token_version` |
| `auth_token` | 一次性邮件 token（重置密码/验证邮箱） | 只存 `token_hash`，`type`、`expires_at`、`used_at`；refresh token 是无状态 JWT，不存表 |
| `question` | 题目 | `content_hash` 唯一、`type`（1 单选/2 填空/3 大题）、`content`、`options`（JSON）、`answer`、`analysis`、`difficulty` |
| `knowledge_point` | 知识点树 | `name` 唯一、`parent_id`（自关联外键） |
| `question_kp` | 题 ↔ 知识点 多对多 | 联合主键 `(question_id, kp_id)`，两个外键 |
| `practice_record` | 每次作答 | `user_id`、`question_id`、`submitted_answer`、`is_correct`（大题未自评可为 NULL）、`duration_sec`、`started_at`、`submitted_at`、`practice_date` |
| `review_schedule` | 复习队列（DSR） | `stage`、`next_review_date`、`status`（0 待复习/1 完成）、`difficulty`、`stability`、`last_review_date`、`active_key` 生成列 |
| `daily_report` | 每日报告快照 | `(user_id, report_date)` 唯一，`total_count`/`submitted_count`/`graded_count`/`correct_count`/`avg_duration_sec`/`overall_mastery`/`kp_mastery` JSON/`weak_points` JSON |
| `ai_explanation` | AI 讲解缓存 | `(user_id, question_id, answer_hash)` 唯一，`practice_record_id`、`content`、`model` |
| `ai_usage` | 每周免费额度用量 | `(user_id, usage_date)` 唯一，`usage_date` 存的是**本周周一**；`request_count`、`token_estimate` |
| `photo_search_record` | 拍照搜题历史 | `content`、`options_json`、`answer`、`steps_json`、`knowledge_points_json`、`confidence`、`warnings_json`、`favorite`；**不存原图** |
| `ai_bonus_quota` | 卡密兑换来的付费次数 | 主键 `user_id`（一人一行）、`remaining` 用条件 UPDATE 扣 |
| `redemption_code` | 卡密 | `code` 唯一、`times`（兑换后加多少次）、`status`（0 未用/1 已用）、`redeemed_by`、`redeemed_at`、`created_by` |

### 表关系（文字 ER 图）

```
user 1 ── N practice_record N ── 1 question
user 1 ── N review_schedule  N ── 1 question
user 1 ── N daily_report
user 1 ── N ai_explanation   N ── 1 question
user 1 ── 1 ai_usage（每周一行）
user 1 ── 1 ai_bonus_quota（一人一行余额）
user 1 ── N photo_search_record
user 1 ── N auth_token
question N ── N knowledge_point（通过 question_kp）
redemption_code N ── 1 user（redeemed_by 可空）
```

### 索引与唯一约束为什么这么设计

| 索引 | 解决什么 |
|---|---|
| `user.username` / `user.email` 唯一约束 | 注册查重、登录查询；唯一约束防并发注册出两个同名 |
| `question.content_hash` 唯一约束 | 导入题库时按题干哈希去重，重复导入不产生脏数据 |
| `idx_practice_user_date (user_id, practice_date)` | 报告页按"某用户某天"聚合，最左前缀命中 |
| `idx_practice_user_correct (user_id, is_correct, question_id)` | 错题列表和正确率统计，第三列让索引覆盖题目 ID |
| `idx_review_user_due (user_id, status, next_review_date)` | 复习页查"我的、待复习、今天到期" |
| `uk_active (active_key)` | 同一题只允许一条"活跃"复习计划，`active_key` 是生成列 |
| `uk_user_date (daily_report)` | 一人一天只有一份报告，重复生成走 UPDATE |
| `uk_user_date (ai_usage)` | 一人一周只有一行免费额度 |
| `uk_user_question_answer (ai_explanation)` | 同一题同一答案指纹只缓存一份讲解 |
| `ai_bonus_quota` 主键 `user_id` | 一人只有一行付费余额，天然防重复行 |
| `uk_code (redemption_code)` | 卡密不允许重复 |
| `idx_user_created` / `idx_user_favorite`（photo） | 搜题历史按时间倒序分页、按收藏筛选 |

**外键用在哪、为什么不全用**：`knowledge_point.parent_id`、`question_kp` 的两个字段、`practice_record.question_id` 都建了物理外键，因为这些是"题目域"内部强引用，删错会直接脏数据。反过来，所有 `user_id` 都**没有**建外键——用户可能被归档/删除，业务上也要保留历史记录，而且以后按 user_id 分库时外键会成为障碍。面试时要说清这是"按域取舍"，不是统一不用。

**`active_key` 生成列**：MySQL 8 支持 `GENERATED ALWAYS AS (...)`。表达式是 `status = 0 ? CONCAT(user_id, ':', question_id) : NULL`。MySQL 唯一索引允许多个 NULL，于是"同一题只能有一条待复习计划、但可以有多条已完成历史"用一个唯一索引就解决了。

### 题目 content_hash 幂等去重

`QuestionServiceImpl.importExcel` 里：

1. 取题干 `content.trim()`（只按题干，不含选项和答案）。
2. 用 Guava 的 `Hashing.sha256Hex(...)` 算 SHA-256 得到 `content_hash`。
3. 插入前先 `selectByContentHash` 查重，有就跳过并计入"重复数"；编辑题目时如果哈希撞到别的题，抛 4090 冲突。

效果：**同一份 Excel 导入 10 次，题库还是那么多题。** 这就是幂等。面试常问"重复导入怎么办"，这是标准答案。

### 分页与统计 SQL

**分页**（`resources/mapper/QuestionMapper.xml`）：

```sql
SELECT ... FROM question q
WHERE (#{kpId} IS NULL OR EXISTS (
  SELECT 1 FROM question_kp qk WHERE qk.question_id = q.id AND qk.kp_id = #{kpId}
))
ORDER BY q.id DESC
LIMIT #{size} OFFSET #{offset}
```

- 用 `LIMIT/OFFSET` 而不是 `SQL_CALC_FOUND_ROWS`（后者在 MySQL 8 已废弃且更慢）。
- 总数单独一条 `COUNT(*)`，条件相同，前端拿 `total` 算页数。
- 深分页（OFFSET 很大）会慢，优化方案是"游标分页：WHERE id < 上一页最后一个 id"，本项目题量不大暂未做。

**统计**（`PracticeRecordMapper.xml`）：

```sql
SELECT
  COUNT(*) AS total,
  SUM(is_correct = 1) AS correct,
  COUNT(DISTINCT question_id) AS distinctQuestions
FROM practice_record
WHERE user_id = #{userId} AND practice_date = #{date}
```

`SUM(is_correct = 1)` 是 MySQL 的技巧：条件表达式返回 1/0，求和就是正确数。比 `COUNT(CASE WHEN ...)` 短。

**随机抽题**没有用 `ORDER BY RAND()`（会全表排序），而是先 `SELECT MIN(id), MAX(id)`，再在区间内随机取，最后按 id 查。

**最近 N 条**用窗口函数：

```sql
SELECT * FROM (
  SELECT pr.*, ROW_NUMBER() OVER (PARTITION BY question_id ORDER BY id DESC) rn
  FROM practice_record WHERE user_id = #{userId}
) t WHERE rn = 1
```

### 动手实验

```powershell
docker exec -it kaoyan-mysql mysql -uroot -p
```

```sql
USE kaoyan;

-- 1) 看表清单
SHOW TABLES;

-- 2) 看题目表的索引
SHOW INDEX FROM question;

-- 3) 验证 content_hash 去重：查重复哈希（应该 0 行）
SELECT content_hash, COUNT(*) c FROM question GROUP BY content_hash HAVING c > 1;

-- 4) 验证复习计划唯一约束
SELECT user_id, question_id, COUNT(*) c FROM review_schedule
WHERE status = 'ACTIVE' GROUP BY user_id, question_id HAVING c > 1;

-- 5) 看一条执行计划
EXPLAIN SELECT * FROM practice_record
WHERE user_id = 1 AND practice_date = CURDATE();

-- 6) 看本周免费额度
SELECT * FROM ai_usage ORDER BY id DESC LIMIT 5;

-- 7) 看卡密使用情况
SELECT code, times, status, redeemed_by FROM redemption_code LIMIT 10;
```

实验 5 要看 `key` 列是否命中 `idx_practice_user_date`，`rows` 估算是否很小。这就是"慢 SQL 怎么看"的入门。

### 自测 5 问

1. 为什么 `question.content_hash` 要加唯一索引？
2. `(user_id, practice_date)` 联合索引能加速哪些查询？不能加速哪些？
3. 为什么不用 `ORDER BY RAND()` 抽题？
4. `active_key` 生成列解决了什么问题？
5. 深分页为什么慢？怎么优化？

### 面试可能怎么问

- "设计一下题库和做题记录的表。" → 按 4.1 讲：题目、知识点、多对多、作答记录、复习计划，各自索引。
- "怎么防止重复导入题目？" → 内容哈希 + 唯一索引 + 幂等写入。
- "这条 SQL 慢怎么优化？" → EXPLAIN 看 type/key/rows → 补联合索引 → 避免函数运算和前置通配符 → 覆盖索引 → 深分页改游标。
- "为什么不用外键？" → 写入性能、分库扩展、应用层可控；代价是要靠测试保证一致性。

---

## 第 5 天 · AI 功能（项目最大亮点）

### 今天要搞懂什么

| 名词 | 人话解释 |
|---|---|
| LLM | 大语言模型，输入文字输出文字 |
| Prompt | 给模型的指令，决定它扮演什么角色、按什么格式回答 |
| Token | 模型计费的最小单位，约等于 1 个汉字或 0.75 个英文单词 |
| Vision | 能看图的模型能力，图片会被编码成 token |
| SSE | 服务器单向流式推送，浏览器能边收边显示（打字机效果） |
| 降级 | 主方案不可用时退到备用方案，保证功能不崩 |
| 配额 | 免费用量的上限 |
| 熔断/限流 | 流量太大时主动拒绝一部分，保护系统 |

### 必读代码

| 文件 | 看什么 |
|---|---|
| `backend/.../ai/controller/AiController.java` | 4 个入口：拍照、讲解、额度、兑换 |
| `backend/.../ai/service/AiQuotaService.java` | `checkGlobalBudget` / `tryConsume` / `refund` 的完整顺序 |
| `backend/.../ai/service/AiExplanationService.java` | 缓存、降级、线程池、SSE、退款条件 |
| `backend/.../ai/service/PhotoSearchService.java` | 8MB 校验、base64、vision 请求、JSON 解析 |
| `backend/.../ai/service/AiChatClient.java` | `WebClient` 流式与同步两套调用 |
| `backend/.../ai/config/AiProperties.java` | 所有 `app.ai.*` 默认值 |
| `frontend/src/views/PracticeView.vue` | 前端如何读 SSE 流 |

### 两条 AI 链路

| 链路 | 入口 | 是否流式 | 模型 | 用途 |
|---|---|---|---|---|
| 拍照搜题 | `POST /api/ai/photo-search` | 否，一次性 JSON | vision 模型 | 图片 → 题干/答案/步骤/知识点 |
| AI 讲解 | `POST /api/ai/explain/{recordId}` | 是，SSE | 文本模型 | 某条做题记录 → 分步讲解 |
| 额度查询 | `GET /api/ai/quota` | 否 | 无 | 免费剩余 + 付费剩余 |
| 卡密兑换 | `POST /api/ai/redeem` | 否 | 无 | 兑换后返回最新额度 |

### 调用 DeepSeek 的完整链路

以文本讲解为例：

1. 前端 `PracticeView` 用 `fetch` + `ReadableStream` 发 POST（不能用 EventSource，因为 EventSource 只支持 GET、不能带 Authorization 头）。URL 里带的是**做题记录 ID**：`/api/ai/explain/${recordId}`。
2. `AiController.explain(recordId)` 创建 `SseEmitter`（超时 120 秒），把任务丢进 `ai-explain` 线程池。
3. `AiExplanationService.doStream`：
   - 按 `recordId` 查 `practice_record`，并校验 `record.userId == 当前用户`（防越权看别人的讲解）。
   - 按 `questionId` 查题目和知识点。
   - 用 `AnswerFingerprint.hash(用户答案)` 查 `ai_explanation` 缓存，命中就分片推送，**不扣配额、不调模型**。
   - 没有 key 或 AI 关闭 → 直接推送本地参考解析（降级），也不扣配额。
   - 需要调模型 → `AiQuotaService.tryConsume(userId)`，返回 `FREE` 或 `BONUS`；返回 null 说明两个池都空。
   - 拼 prompt，通过 `AiChatClient.webClient(...)` 调 `/chat/completions`，`stream=true`、`temperature=0.3`。
   - 逐块解析上游 SSE 的 `choices[0].delta.content`，用 `SseEmitter.event().data(delta)` 推给前端。
   - 正常结束：写 `ai_explanation`（upsert），累加 token 估算，发 `done` 事件。
   - 没有产出任何内容就失败：`refund` 退回原池；已经有部分输出：保留内容并补一段参考解析，**不退**（token 已经花掉了）。
4. 前端收到 `delta` 就追加文本，收到 `done` 收尾。

`AiChatClient` 用 Spring `WebClient`（Reactor）：讲解用 `bodyToFlux(ServerSentEvent)` 流式，拍照/补答案用 `bodyToMono().block(timeout)` 同步取 JSON。好处是流式和非流式一套客户端；坏处是要自己处理超时、SSE 解析和错误码。

超时配置：文本默认 60 秒（`app.ai.timeout-seconds`），vision 默认 90 秒（`app.ai.vision-timeout-seconds`）。`maxContextChars=4000`，防止把整本题库塞进 prompt。

### Prompt 怎么设计的

设计要点（对应 `AiExplanationService` 里的字符串拼接）：

| 要点 | 代码里的实际做法 |
|---|---|
| 角色 | "你是考研数学辅导老师" |
| 输入 | 题干、选项、用户答案、正确答案、参考解析、知识点名称 |
| 输出结构 | 固定讲三点：用户可能为什么错、正确思路、易错点 |
| 语言风格 | "用高中生能懂的话" |
| 约束 | 不要编造教材原文，不确定就明确说不确定 |
| 截断 | `max(500, maxContextChars)`，默认 4000 字符，超了直接 `substring` |
| 温度 | 讲解 `temperature=0.3`；vision 识别 `0.1`；补最终答案 `0` |
| 输出上限 | 讲解**没有显式设置** `max_tokens`，依赖模型默认；vision 设了 4096，补答案设了 600 |

注意：当前 prompt **没有强制要求** `$...$` 数学格式，也没有版本号。前端 KaTeX 只对 `$...$` 生效，所以模型偶尔会输出不渲染的公式。改进方向：prompt 里明确 LaTeX 约定、抽到配置文件并加版本号、做 A/B 测试。面试时把这点当"我发现的不足"讲，比硬吹更加分。

### 图片 vision 怎么传

`PhotoSearchService.search`：

1. 校验 `MultipartFile` 非空、大小 ≤ 8MB（`app.ai.vision-max-image-mb`），再用魔数判断是不是 JPG/PNG/WebP。
2. 读成 byte[]，转 base64，拼成 `data:image/...;base64,...`。
3. 消息体是 OpenAI 兼容的多模态格式：`content` 数组里一段 `{"type":"text"}` + 一段 `{"type":"image_url"}`，`temperature=0.1`、`max_tokens=4096`。
4. 要求模型返回 JSON，字段实际是：`recognized`、`content`（题干）、`options`、`answer`、`steps`、`knowledgePoints`、`confidence`、`warnings`。
5. 解析失败不假装成功：把模型原文放进 `answer`，加一条 warning "模型未返回结构化 JSON"；识别不出题目则抛"没有识别出数学题"。
6. 如果只识别出题干没有答案，会再用文本模型补算一次最终答案（`temperature=0`、`max_tokens=600`），并提示"请核对"。

**图片不落盘、不进数据库**，只在内存里转 base64 发走。原因：2C2G 磁盘小、图片涉及隐私、也避免清理逻辑。代价是无法回看原图，只能回看 OCR 文本。

并发控制：`Semaphore(4)`，同时最多 4 个识别任务，超出的请求快速失败或排队，防止 2G 内存被 4 张大图 + base64 撑爆。

### 流式输出：有，但只在一处

- **有**：AI 讲解用 SSE 流式，用户能看到打字机效果，体验好、首字延迟低。
- **没有**：拍照搜题是一次性返回 JSON。因为识别要先完整解析 JSON 才能用，流式意义不大。
- 如果面试官问"为什么不全用流式"：**结构化 JSON 不适合边生成边解析，半截 JSON 无法使用；而且 vision 的耗时主要在图片编码和首 token，流式收益小。**

### 配额双层池（核心）

`AiQuotaService` 的判定顺序，一步都不能乱：

```
请求讲解
  │
  ├─ 1. 全站日上限检查（Redis 计数器）
  │     超了 → 4292（保护钱包），直接拒绝
  │
  ├─ 2. 每周免费池（MySQL ai_usage，本周周一那一行）
  │     有剩余 → 条件 UPDATE used = used + 1，成功则放行
  │     没剩余 → 进入 3
  │
  ├─ 3. 卡密付费池（MySQL ai_bonus_quota，remaining > 0）
  │     条件 UPDATE remaining = remaining - 1，成功则放行
  │     没剩余 → 4291（提示兑换卡密/下周再来）
  │
  └─ 4. 记录本次用的是哪个池（用于失败退款退到原池）
```

| 池 | 存储 | 重置规则 | 常量 |
|---|---|---|---|
| 每周免费 | `ai_usage`，`usage_date` = 本周周一 | 每周一自然重置 | `app.ai.free-quota-per-week`，默认 10 |
| 卡密付费 | `ai_bonus_quota` | 不重置，用完为止 | 由卡密 `times` 决定，默认 10 次/张 |
| 全站日上限 | Redis `ai:global:yyyy-MM-dd` | 每天 0 点（TTL 2 天） | 开发 300，生产 500（`AI_GLOBAL_DAILY_LIMIT`）；`<=0` 表示不限 |

**为什么免费池不放 Redis？** 因为要可审计、要能查"这周用了多少"、要能在数据库里对账。Redis 只放"全站日计数"这种丢了也不致命的数。

**为什么全站上限在 Redis？** 高频自增，放 MySQL 会成为热点行。丢一点计数可以接受。

**Redis 挂了怎么办？** 代码策略是**故障放行**：捕获异常、打 warn 日志、当作没超限。理由：Redis 是保护措施，不是业务正确性的一部分；宁可多花点钱，也不能让用户完全用不了 AI。同时每周/付费池仍在 MySQL 里，真正的额度不会失控。

**失败退款**：`tryConsume` 返回 `Pool.FREE` 或 `Pool.BONUS`（枚举，记录用了哪个池），失败时 `refund` 按原池退回，并同步回退 Redis 全站计数。这就避免了"模型超时但次数被扣"的客诉。注意退款只在**完全没有产出**时发生；已经生成了一部分内容，token 已经花掉，就不退。

### 超时 / 失败降级

| 情况 | 行为 |
|---|---|
| `app.ai.enabled=false` | 不调模型，直接推本地参考解析 |
| `apiKey` / `baseUrl` 为空 | 同上，不发网络请求，也不扣配额 |
| 讲解线程池排队满（4 核 8 最大 32 队列） | 立刻发 `error` 事件"当前排队人数过多"，不让 SSE 干等 |
| 上游 401/403/超时（无任何输出） | 记 warn 日志，退款，推降级解析 |
| 流式中途断开（已有输出） | 保留已生成内容，补一段参考解析并收尾，不退款 |
| vision 调用失败 | 退款，抛"拍照搜题失败"；非 JSON 则把原文返回并加 warning |
| 缓存命中 | 不扣配额、不调模型 |
| 全站日上限到了 | `checkGlobalBudget` 抛 4292；讲解线程里会被 catch 成通用 error 文案（见文末不一致清单） |

### 成本估算（粗算）

计费公式：`费用 = 输入 token × 输入单价 + 输出 token × 输出单价`。
本项目用 `maxContextChars=4000` 控制输入上限；讲解没有显式 `max_tokens`，所以下面的输出 token 是按"典型回答长度"估的，不是硬上限。

按一次典型讲解估算：

| 项 | 估算 |
|---|---|
| 输入 | 题干 300 字 + prompt 200 字 ≈ 500 token |
| 输出 | 讲解 700 字 ≈ 500 token |
| 合计 | 约 1000 token |

若按 deepseek-chat 公开价约 **输入 2 元/百万 token、输出 8 元/百万 token**（价格会变，以官网为准）：

```
0.0005 × 2 + 0.0005 × 8 = 0.001 + 0.004 = 0.005 元/次
```

即**一次讲解大约半分钱**。拍照搜题的图片会额外消耗 vision token（一张图通常几百到一两千 token），按更贵的 vision 单价，**单次约 1~3 分钱**。

全站日上限 500 次时的最坏成本：`500 × 0.03 = 15 元/天`，一个月上限约 450 元。这就是为什么要设全站上限——**它不是防用户，是防账单。**

### 动手实验

```powershell
# 1) 查我的配额
curl.exe -s http://localhost:8080/api/ai/quota -H "Authorization: Bearer 你的token"

# 2) 连续请求讲解，直到额度用尽
#    先提交一次做题拿到 recordId，再用它请求讲解
curl.exe -s -N -X POST http://localhost:8080/api/ai/explain/123 `
  -H "Authorization: Bearer 你的token"

# 3) 看 Redis 全站计数
docker exec -it kaoyan-redis redis-cli GET "ai:global:$(Get-Date -Format yyyy-MM-dd)"

# 4) 看本周用量
docker exec -it kaoyan-mysql mysql -uroot -p -e "USE kaoyan; SELECT * FROM ai_usage;"

# 5) 把 DeepSeek key 改错，再请求一次，确认会退款
#    改 .env 后 docker compose up -d backend，再对比 ai_usage.request_count 有没有变
#    注意：只有"完全没有输出"才退；已经有输出不退
```

实验 5 是面试金句的来源：**"我实测过失败退款，扣了会退。"**

### 自测 5 问

1. 配额三层判定的顺序是什么？为什么全站上限放最前面？
2. 免费池为什么用 MySQL，全站计数为什么用 Redis？
3. Redis 挂掉时 AI 还能不能用？为什么这么设计？
4. 讲解失败后配额怎么处理？靠什么记住退到哪个池？
5. 一次讲解大概多少钱？怎么算出来的？

### 面试可能怎么问

- "AI 功能怎么防止被刷？" → 登录才能用、每周免费池、卡密池、全站日上限、拍照信号量、登录限流。
- "为什么不用官方 SDK？" → JDK HttpClient 足够，少一个依赖、超时和 SSE 自己可控。
- "流式怎么实现的？" → 后端读上游 SSE 再转发，前端 fetch + ReadableStream 逐块渲染。
- "模型返回格式不稳定怎么办？" → 低温度、严格 JSON 指令、解析失败重试一次、最终降级提示。
- "成本怎么控制？" → 限上下文、限输出、缓存讲解、全站日上限、免费+付费分层。

### 5.7 后续迭代：个人题库、共享讲解缓存与免费视觉模型

这一节是项目上线后又加的一轮功能，面试时可以用来说明「上线之后怎么按成本反馈继续演进」。

**一、个人题库（数据隔离 + 权限边界）**

- `question.owner_id`：`NULL` 表示公共题，非空表示某个用户的私有题；列表查询条件变成 `owner_id IS NULL OR owner_id = 当前用户`。
- 私有题的 `content_hash` 拼上 `u{userId}|` 前缀，只在该用户自己的题里判重——两个用户导入同一道题不会撞唯一索引。
- 删除私有题时若已有 `practice_record` 外键引用，直接拒绝，避免统计和错题本出现空洞。
- 管理员接口收紧到 `owner_id IS NULL`，只能管公共题库，兑现「私有题库完全私有」。

**二、公共题讲解共享缓存（省钱的核心）**

- 表 `ai_explanation_public`：按「题目 + 答案指纹」缓存讲解，一份内容对所有用户有效。
- 判价顺序变成：个人缓存 → 公共题共享缓存（命中不扣费不调模型）→ 配额判定 → 调模型。
- 管理员接口 `POST /api/admin/ai/warmup?limit=N` 可以批量预热，把公共题的讲解先算好。

**三、拍照录入题库：免费视觉模型 + 独立限流**

- 图片识别走智谱 `GLM-4V-Flash`（免费），失败的配置为空时回退到通用 vision 模型。
- 识别只产出「题干/选项/答案/难度」，**解析留空**——AI 编的解析一旦入库就成了错误知识。
- 录入不消耗用户 AI 配额（模型本身免费），改用「每人每日 50 次」的 Redis 计数挡脚本；Redis 故障时放行。
- 仍保留 `Semaphore(4)`，同步调用最多 4 张图同时在内存里，2G 机器不会被撑爆。

**面试金句**：「公共题讲解我做了共享缓存并预热，之后所有用户看讲解都是零 token；用户自建题库的拍照识别换成了免费的 GLM-4V-Flash，但加了每日次数限制防止被脚本刷。」

---

## 第 6 天 · 认证与安全

### 今天要搞懂什么

| 名词 | 人话解释 |
|---|---|
| 哈希 | 单向加密，能算出指纹但不能反推原文 |
| bcrypt | 专门存密码的哈希算法，自带随机盐、故意算得慢 |
| 盐（salt） | 随机串，让相同密码算出不同哈希，防彩虹表 |
| JWT | 一段自带签名的身份凭证，服务器不用存会话 |
| 签名 | 用密钥对内容算出的校验值，改一个字符就验不过 |
| 限流 | 单位时间内只允许 N 次操作 |
| NAT | 一个校园网/公司出口 IP 后面有几百人共享 |
| 时序攻击 | 通过响应时间差猜出信息 |
| 条件 UPDATE | `UPDATE ... WHERE 余额 > 0`，靠数据库行锁保证不超卖 |

### 必读代码

| 文件 | 看什么 |
|---|---|
| `backend/.../auth/service/AuthService.java` | 注册/登录/改密/找回、`token_version` 递增点 |
| `backend/.../auth/service/AuthRateLimiter.java` | 5 组阈值、`reserve`/`release`、Redis 降级 |
| `backend/.../auth/security/JwtService.java` | 签名算法、过期时间、版本号字段 |
| `backend/.../ai/service/RedemptionCodeService.java` | 字符集、生成、条件 UPDATE |
| `backend/src/main/resources/mapper/UserMapper.xml` | `updatePasswordHash` 同时 `token_version + 1` |
| `backend/src/main/resources/mapper/RedemptionCodeMapper.xml` | 卡密核销 SQL |

### bcrypt 与 JWT 的分工

| 问题 | 答案 |
|---|---|
| 密码怎么存 | bcrypt 哈希 + 随机盐，数据库只存 `$2a$...` 这串 |
| 登录怎么验 | `BCryptPasswordEncoder.matches(明文, 哈希)`，不是解密 |
| 为什么不用 MD5/SHA | 太快，GPU 一秒算几十亿次；bcrypt 故意慢（cost=10 约 100ms） |
| 登录后怎么证明身份 | 发 JWT，客户端每次带上 |
| JWT 里有什么 | `uid`、`ver`（token_version）、`role`、签发/过期时间 |
| JWT 能不能改 | 不能，改了签名就废；密钥只在服务器 |
| 过期了怎么办 | 用 refresh token 换新的 |
| 服务器要不要存 JWT | 不存。这是 JWT 相对 Session 的最大区别 |

**JWT vs Session（必背）**：

| 维度 | Session | JWT |
|---|---|---|
| 状态存哪 | 服务器内存/Redis | 客户端 |
| 水平扩展 | 要共享 Session | 天然无状态 |
| 主动失效 | 删 Session 即可 | 难，需要额外版本号/黑名单 |
| 体积 | Cookie 里只有 sessionId | 每请求带完整 token，略大 |
| 适用 | 传统 Web | 前后端分离、多端 |

本项目的折中：**JWT 无状态 + `token_version` 实现主动失效**，每请求查一次用户表（只查 4 列）。

### token_version 是什么

`user` 表的一个整数，默认 0。

- 登录时签发 token，把当前版本写进 `ver`。
- 过滤器每次请求比对 `token.ver == user.token_version`。
- 登出、改密码、管理员重置密码 → `token_version + 1`。
- 旧 token 的 `ver` 对不上，立刻失效。

等价于"给所有已发出的 token 打一个作废标记"。比维护黑名单简单，比等 2 小时自然过期体验好。

**刷新轮换**：refresh 时用 `UPDATE user SET token_version = token_version + 1 WHERE id = ? AND token_version = ?`，只有第一个并发请求能成功，防止同一个 refresh token 被用两次（重放）。

### 五组计数器、四类限流场景

文件：`backend/src/main/java/com/kaoyan/platform/auth/service/AuthRateLimiter.java`（优先 Redis，Redis 不可用时降级到本地内存计数）。

| 场景 | 计数器 key 维度 | 阈值 | 防什么 |
|---|---|---|---|
| 登录（账号维度） | `用户名 + IP` | 5 次 / 5 分钟 | 防定向爆破某个账号 |
| 登录（IP 维度） | `客户端 IP` | 30 次 / 5 分钟 | 防一台机器换着用户名撞库 |
| 注册 | `客户端 IP` | **50 次 / 小时** | 防脚本批量注册小号薅 AI 额度 |
| 找回密码 | `邮箱 + IP` | 3 次 / 15 分钟 | 防邮件轰炸、防探测账号是否存在 |
| 邮件发送 | `用户 ID` | 1 次 / 30 秒，且 5 次 / 小时 | 防把邮件服务打爆、防被当发信机 |

为什么登录要两个维度：只按账号限，攻击者换账号就绕过；只按 IP 限，校园网 NAT 下会误伤。**两个一起才既有精度又有覆盖面。**

实现上有个容易讲错的细节：登录限流是"先 `INCR` 占位，再判断是否超限"，超限就把这次占位 `DECR` 回去；登录成功时 `onLoginSuccess` 也会退还占位。这样语义是"只统计失败次数"，同时避免"先读后写"下并发请求都读到 0 而全部放行。注册则是先 `check` 再在成功后 `increment`。

限流实现要点：

- Redis `INCR` + `EXPIRE`，第一次计数时立刻设过期，否则计数器永不过期。
- 超限返回 `4290` + HTTP 429。
- Redis 异常时**降级到本地 `ConcurrentHashMap` 计数**，单机仍然能限流；同时 30 秒内不再重试 Redis，避免每个请求都卡一次超时。
- key 里带时间窗口，天然滚动过期，不需要定时清理。

### 为什么注册从 10 放宽到 50

原来 10 次/小时/IP。真实场景：一个宿舍/一间自习室共用一个校园网出口 IP，十几个人同时注册，第 11 个人就被拦，用户以为是网站坏了。

改成 50 次/小时后：正常校园网够用，脚本批量注册仍然会被挡住（因为还有登录限流、每周免费额度、全站上限三道闸）。

面试话术：**"限流阈值不是拍脑袋，要按真实网络拓扑调。安全性和可用性是一对矛盾，我选择在别的层补安全性。"**

### 卡密 12 位字符集为什么去掉 I/O/0/1

`RedemptionCodeService` 生成规则：

| 项 | 值 |
|---|---|
| 长度 | 12 位 |
| 字符集 | 26 个大写字母去掉 `I`、`O`，加数字 2~9，共 32 个 |
| 展示格式 | 每 4 位一组：`ABCD-EFGH-JKLM` |
| 组合数 | 32^12 ≈ 1.15 × 10^18 |
| 默认次数 | 10 次/张，最大 1000 |
| 单批上限 | 100 张 |

去掉 `I/O/0/1` 的原因：**人工抄写会混淆**（I 和 1、O 和 0）。卡密是印在纸卡/发在微信里的，用户手输概率高。这是可用性设计，不是技术限制。

生成时用 `SecureRandom`，并在数据库 `code` 唯一索引兜底；插入冲突就重试。

### 并发抢码怎么保证不超发

用户兑换卡密时，两个请求可能同时读到"还剩 1 次"，然后都扣，变成 -1。解决方案是**把判断和扣减压进一条 SQL**：

```sql
-- 卡密核销：只有未被使用时才能标记成功
UPDATE redemption_code
SET status = 'USED', redeemed_by = #{userId}, redeemed_at = NOW()
WHERE code = #{code} AND status = 'UNUSED';
-- 影响行数 = 0 说明被别人抢了
```

```sql
-- 付费额度扣减：余额 > 0 才扣
UPDATE ai_bonus_quota
SET remaining = remaining - 1
WHERE user_id = #{userId} AND remaining > 0;
-- 影响行数 = 0 说明没余额
```

原理：InnoDB 的 UPDATE 会给匹配的行加排他锁，两个事务串行执行，第二个看到的已经是扣过的值，`WHERE remaining > 0` 不成立，影响行数为 0。

**不要写成"先 SELECT 再 UPDATE"**，那中间有窗口，就是超卖的经典写法。

整个兑换在一个 `@Transactional` 里：核销卡密 → 加额度 → 写记录。任一步失败全部回滚。

### 其他安全细节（面试加分）

| 点 | 做法 |
|---|---|
| 密码长度 | 6~64，前端也校验；bcrypt 有 72 字节上限，所以限 64 字符 |
| 用户不存在 | 也执行一次 dummy bcrypt 校验，避免"响应快 = 用户不存在"的时序探测 |
| 找回密码 | 无论账号是否存在，都返回"如果存在会发邮件"，防账号枚举 |
| 邮件 token | 只存哈希，一次使用即作废，有有效期 |
| refresh token | 只存哈希，轮换 + 版本号 |
| 题目详情 | 普通用户拿不到 `answer`，只有管理员接口返回答案 |
| AI 输出 | 前端 DOMPurify 清洗后才 `v-html` |
| 上传 | 限 8MB、限图片类型，不落盘 |
| 密钥 | 全部走环境变量，`.env` 不进 git |
| SQL 注入 | MyBatis 全部用 `#{}` 预编译，不用 `${}` 拼用户输入 |
| 客户端 IP | 只信 Nginx 传来的 `X-Real-IP`/`X-Forwarded-For`，且 Nginx 只信任内网来源 |

### 动手实验

```powershell
# 1) 看密码是不是 bcrypt（应该是 $2a$ 开头，不是明文）
docker exec -it kaoyan-mysql mysql -uroot -p -e "USE kaoyan; SELECT username, LEFT(password_hash,7) FROM user LIMIT 3;"

# 2) 连错 6 次密码，观察 4290
$bad = @{ username = "testuser"; password = "wrong" } | ConvertTo-Json
1..6 | ForEach-Object {
  curl.exe -s -X POST http://localhost:8080/api/auth/login `
    -H "Content-Type: application/json" -d $bad
}

# 3) 看限流 key
docker exec -it kaoyan-redis redis-cli KEYS "login:*"

# 4) 登录后登出，再用旧 token 请求，应该 401
#    因为 logout 会把 token_version +1

# 5) 生成一张卡密并兑换（管理员账号）
$codeBody = @{ count = 1; times = 10 } | ConvertTo-Json
curl.exe -s -X POST http://localhost:8080/api/admin/redemption-codes `
  -H "Content-Type: application/json" -H "Authorization: Bearer 管理员token" `
  -d $codeBody
```

### 自测 5 问

1. 为什么密码用 bcrypt 而不是 SHA-256？
2. token_version 解决了 JWT 的什么缺陷？
3. 登录为什么既按账号限流又按 IP 限流？
4. 卡密为什么去掉 I、O、0、1？
5. 条件 UPDATE 为什么能防超发？影响行数为 0 代表什么？

### 面试可能怎么问

- "JWT 和 Session 怎么选？" → 见 6.1 对比表，最后落到本项目"无状态 + 版本号"的折中。
- "用户改密码后旧 token 还能用吗？" → 不能，`updatePasswordHash` 同时 `token_version + 1`。
- "怎么防刷？" → 五组计数器 + 每周额度 + 全站上限 + 信号量，分层防护。
- "卡密超卖怎么解决？" → 条件 UPDATE + 事务 + 唯一索引，讲影响行数判断。
- "你项目有什么安全问题？" → 主动说 localStorage 的 XSS 风险、没上 HTTPS、IP 可伪造的边界，再说缓解措施。

---

## 第 7 天 · 测试

### 今天要搞懂什么

| 名词 | 人话解释 |
|---|---|
| 单元测试 | 只测一个函数/一个类，不启动整个系统 |
| 集成测试 | 启动 Spring 容器，测 Controller 到数据库的整条链路 |
| Mock | 假对象，用来替代真实的 Redis/模型，让测试可控 |
| 断言 | 判断结果是否符合预期，不符合就失败 |
| 端到端（E2E） | 真开浏览器，像用户一样点 |
| 测试金字塔 | 单元测试多、集成测试中、E2E 少 |

### 必读代码

| 文件 | 看什么 |
|---|---|
| `backend/src/test/java/.../AiQuotaServiceTest.java` | 池子顺序、退款、全站上限怎么 Mock |
| `backend/src/test/java/.../RedemptionCodeServiceTest.java` | 字符集/长度/重复兑换 |
| `backend/src/test/java/.../SpacedRepetitionSchedulerTest.java` | 复习算法的边界用例 |
| `backend/src/test/java/.../SecurityAccessTest.java` | 公开/登录/管理员的访问矩阵 |
| `frontend/src/api/http.test.js` | 401 刷新与重放怎么测 |
| `frontend/e2e/smoke.spec.js` | 3 条 E2E 的真实断言 |

### 后端 133 个用例（27 个测试类）

| 测试类 | 数量 | 大致覆盖 |
|---|---|---|
| `SpacedRepetitionSchedulerTest` | 14 | 间隔重复：答对/答错/边界日期/掌握度推进 |
| `ReviewServiceImplTest` | 13 | 复习计划生成、到期查询、状态流转 |
| `QuestionServiceImplTest` | 10 | 题目导入、content_hash 去重、分页与筛选 |
| `MasteryCalculatorTest` | 10 | 知识点掌握度计算 |
| `AiQuotaServiceTest` | 9 | 免费池/付费池顺序、全站上限、退款 |
| `RedemptionCodeServiceTest` | 8 | 字符集、长度、批量生成、兑换、重复兑换 |
| `SecurityAccessTest` | 6 | 公开/登录/管理员接口的访问矩阵 |
| `AuthServiceTest` | 5 | 注册、登录、改密、登出、token 版本 |
| `SkeletonSmokeTest` | 4 | 上下文启动、核心 Bean 装配 |
| `AdminUserInitializerTest` | 4 | 管理员初始化幂等 |
| `AnswerMatcherTest` | 3 | 选择题/填空题判分匹配 |
| `EbbinghausSchedulerTest` | 3 | 艾宾浩斯间隔曲线 |
| `AdminUserServiceTest` | 3 | 用户列表、角色调整 |
| `PhotoSearchServiceTest` | 3 | 大小限制、类型校验、JSON 解析 |
| `PhotoHistoryServiceTest` | 3 | 历史保存、收藏、越权 |
| `JwtServiceTest` | 3 | 签发/解析、过期、篡改、弱密钥拒绝 |
| `AuthRateLimiterTest` | 3 | 登录/注册/邮件阈值与本地降级 |
| `CurrentUserTest` | 2 | 从 SecurityContext 取用户 |
| `AuthTokenServiceTest` | 2 | refresh token 存取与轮换 |
| `MasteryAggregatorTest` | 2 | 掌握度聚合 |
| `PracticeServiceImplTest` | 2 | 提交判分、记录落库 |
| `AnswerFingerprintTest` | 1 | 答案指纹归一化 |
| `MapperXmlWellFormedTest` | 1 | MyBatis XML 可解析、namespace 正确 |
| `ReportCacheServiceTest` | 1 | 报告缓存 TTL 与降级 |
| `AiChatClientTest` | 1 | URL 拼接、SSE 解析 |

合计 133，27 个测试类。数字会随代码变化，**以 `mvn test` 的实际输出为准**；面试时说"一百多个后端测试"也安全。

### 前端 42 个用例

见第 2 天表格。特点：**大部分是纯函数测试**，不依赖浏览器和网络，跑得快（几秒）。

### Playwright 3 条 E2E

文件：`frontend/e2e/smoke.spec.js`。

| # | 用例 | 验证什么 |
|---|---|---|
| 1 | 登录页品牌与"注册/登录"切换 | 页面能打开、能切表单、无前端运行时报错 |
| 2 | 忘记密码提示统一文案 | 不泄露"邮箱是否存在" |
| 3 | 注册新账号 → 进入复习页 | 真实注册链路打通，登录态生效，受保护路由可访问 |

E2E 只放 3 条的原因：慢、脆、维护贵。**核心业务用集成测试覆盖，E2E 只保"主流程没断"。**

### 怎么自己加一个测试

后端（JUnit 5 + Mockito，下面是示意，真实方法签名以对应测试类为准）：

```java
@Test
void 密码错误时抛未登录异常() {
    when(userMapper.selectByUsername("u")).thenReturn(userWithHash);
    when(passwordEncoder.matches("wrong", userWithHash.getPasswordHash())).thenReturn(false);

    LoginRequest req = new LoginRequest();
    req.setUsername("u");
    req.setPassword("wrong");

    BusinessException ex = assertThrows(BusinessException.class,
        () -> authService.login(req, "1.2.3.4"));
    assertEquals(ErrorCode.UNAUTHORIZED, ex.getCode());
}
```

前端（Vitest）：

```js
it('缺字段时补默认值', () => {
  expect(normalizeQuestion({ id: 1 })).toMatchObject({ id: 1, options: [], answer: '' });
});
```

原则：**一个测试只验证一件事；名字写清楚"在什么条件下得到什么结果"；不要依赖执行顺序。**

### 测试跑不起来怎么排查

| 现象 | 原因 | 处理 |
|---|---|---|
| `mvn test` 编译失败 | Lombok/Java 版本不对 | 用项目要求的 JDK 17+，确认注解处理器开启 |
| 测试连真实数据库超时 | 配置没走 test profile | 单测用 Mock，集成测试用 H2 或 Testcontainers |
| `npm test` 报 `document is not defined` | 缺 jsdom 环境 | 检查 vitest 配置的 `environment: 'jsdom'` |
| Playwright 报浏览器未安装 | 没下 Chromium | `npx playwright install chromium` |
| E2E 全部超时 | 前端/后端没启动 | 先起 compose，再跑 e2e |
| 偶发失败 | 共享状态、时间依赖 | 每个用例独立造数据，时间用可注入的 Clock |

### 动手实验

```powershell
# 后端
cd "E:\the first ai program\kaoyan-math-platform\backend"
mvn test
mvn test -Dtest=AiQuotaServiceTest          # 只跑一个类
mvn test -Dtest=AuthServiceTest#登录成功      # 只跑一个方法

# 前端
cd "..\frontend"
npm test
npm test -- src/utils/math.test.js           # 只跑一个文件

# E2E（先确保 compose 已启动）
npx playwright test
npx playwright test --headed                 # 看得见浏览器
```

自己加一条测试：在 `frontend/src/utils/math.test.js` 里加"公式里带 HTML 标签应被清洗"，跑红 → 修代码 → 跑绿。这个过程面试可以讲。

### 自测 5 问

1. 单元测试和集成测试的边界在哪？
2. 为什么 E2E 只有 3 条？
3. 测试 AI 服务时怎么避免真的花钱？
4. 一个测试应该验证几件事？
5. 偶发失败的测试通常有哪些根因？

### 面试可能怎么问

- "项目有测试吗？" → 133 后端 + 42 前端 + 3 E2E，说清分层和重点。
- "AI 怎么测？" → Mock `AiChatClient`，覆盖缓存、配额、超时、降级、退款，不打真实 API。
- "并发怎么测？" → 多线程 + CountDownLatch 同时兑换同一张卡密，断言只有 1 次成功。
- "测试覆盖率多少？" → 如实说没接 JaCoCo，重点是核心链路覆盖；改进方向是加覆盖率门禁。

---

## 第 8 天 · 部署上线（真实过程复盘）

### 今天要搞懂什么

| 名词 | 人话解释 |
|---|---|
| 镜像（image） | 只读的"程序 + 环境"模板 |
| 容器（container） | 镜像跑起来的一个实例 |
| 镜像分层 | 镜像由一层层文件系统叠加，复用的层不重复传 |
| 反向代理 | 用户只知道 Nginx，Nginx 在内部转发给后端 |
| gzip | 传输前压缩文本，省流量、加载快 |
| swap | 硬盘上划一块当"假内存"，内存不够时救命（但很慢） |
| JVM 堆 | Java 程序放对象的内存区，`-Xmx` 是上限 |

### 必读代码

| 文件 | 看什么 |
|---|---|
| `docker-compose.prod.yml` | 五个服务、`mem_limit`、`depends_on: condition: service_healthy`、只映射 80 |
| `deploy/build-local.ps1` | 构建哪两个镜像、为什么按镜像名 tag、为什么注释是纯 ASCII |
| `deploy/02-deploy.sh` | 启动顺序：MySQL/Redis → 等健康 → backend → frontend → backup |
| `deploy/mysql/my.cnf` | 2C2G 下的 MySQL 参数：buffer pool、连接数、关闭 performance_schema |
| `frontend/nginx.conf` | 反向代理、gzip、静态缓存、SPA 回退、真实 IP |
| `scripts/backup.sh` | 备份命令、保留天数、循环方式 |

### 为什么要构建镜像

服务器只有 2C2G，在上面跑 `mvn package` + `npm run build` 会：

1. 占满 CPU 几分钟，网站卡死；
2. Maven/Node 编译峰值内存超过 1G，直接 OOM 把 MySQL 挤掉；
3. 服务器还要装 JDK、Maven、Node，污染环境。

所以流程是：**本地构建镜像 → 导出 tar → scp 上传 → 服务器 load → compose up。**

### 真实部署流程

| 步 | 在哪执行 | 命令/脚本 |
|---|---|---|
| 1 | 本地 PowerShell | `deploy/build-local.ps1`：`docker compose build backend frontend` |
| 2 | 本地 | 按**镜像名**打 tag（如 `kaoyan-math-platform-backend:latest`） |
| 3 | 本地 | `docker save -o kaoyan-images.tar 镜像名...` |
| 4 | 本地 | 压缩：`tar -czf kaoyan-images.tar.gz kaoyan-images.tar` |
| 5 | 本地 | `scp kaoyan-images.tar.gz ubuntu@公网IP:/home/ubuntu/` |
| 6 | 服务器 SSH | `gunzip -c ... | docker load` |
| 7 | 服务器 | `deploy/01-init.sh`（首次）：装 Docker、配 swap、建目录、配防火墙 |
| 8 | 服务器 | `deploy/02-deploy.sh`：起 MySQL/Redis → 等健康 → 起后端 → 起前端 → 起备份 |
| 9 | 服务器 | `curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1/api/auth/me`，返回 401 说明 Nginx 和后端都通了 |
| 10 | 浏览器 | 公网 IP 打开 |

`build-local.ps1` 里有一条重要注释：**必须用镜像名而不是镜像 ID**。原因见第 9 天踩坑 2。

### 五个容器的编排（生产）

`docker-compose.prod.yml` 的关键点：

| 服务 | 内存上限 | 说明 |
|---|---|---|
| `kaoyan-mysql` | 720M | 挂 `deploy/mysql/my.cnf`，数据卷持久化 |
| `kaoyan-redis` | 96M | `--appendonly yes --maxmemory 80mb --maxmemory-policy noeviction` |
| `kaoyan-backend` | 800M | `-Xms256m -Xmx384m -XX:MaxMetaspaceSize=192m` |
| `kaoyan-frontend` | 64M | Nginx，只映射 80 |
| `kaoyan-mysql-backup` | 64M | 定时备份 |

加上系统本身，2G 内存刚好够。**每个服务都设上限，防止一个容器把整机吃光。**

### Nginx 反向代理与 gzip

`frontend/nginx.conf`：

| 配置 | 作用 |
|---|---|
| `location /api/ { proxy_pass http://backend:8080; }` | 同源代理，前端不用配跨域 |
| `proxy_set_header X-Real-IP $remote_addr` | 后端能拿到真实客户端 IP（限流要用） |
| `set_real_ip_from 172.16.0.0/12` | 只信任 Docker 内网来的转发头，防伪造 |
| `gzip on; gzip_comp_level 5; gzip_min_length 1024` | JS/CSS/JSON 压缩，5 是压缩率与 CPU 的平衡点 |
| `location /assets/ { expires 1y; immutable; }` | 带哈希的静态文件长缓存 |
| `location / { try_files $uri $uri/ /index.html; }` | SPA 刷新不 404 |
| `index.html` 不缓存 | 保证发版后用户能拿到新资源 |

**为什么 SPA 要 `try_files`？** 用户直接访问 `/report` 时，服务器上没有 `report` 这个文件，必须回退到 `index.html` 让前端路由接管。

### 2C2G 上的三处关键调优

| 调优 | 值 | 不调会怎样 |
|---|---|---|
| JVM 堆上限 | `-Xmx384m`（初始 256m，元空间 192m） | 默认堆按物理内存比例算，可能占 512M+，加上元空间/线程栈/直接内存，容易触发 OOM Killer |
| InnoDB 缓冲池 | `innodb_buffer_pool_size=256M` | 默认 128M 偏小、或按比例给太大；256M 能缓存热数据又不挤爆内存 |
| swap | 2G（`01-init.sh` 检测不到就 `fallocate` 建 swapfile 并写 `/etc/fstab`） | 构建/突发流量时内存尖峰直接 OOM；swap 是保险丝，不是常规内存 |

MySQL 其他配套（`deploy/mysql/my.cnf`）：`max_connections=60`、`table_open_cache=400`、`performance_schema=OFF`（省 100~200M）、`tmp_table_size=32M`、`skip_name_resolve=1`、`character-set-server=utf8mb4`。

**面试要点：调优不是抄参数，是"先算内存账"。** 2G 总内存 = 系统 200M + MySQL 720M + 后端 800M + Redis 96M + Nginx/备份 128M ≈ 1.94G，留一点余量给页缓存。

### 只暴露 80 端口的原因

| 端口 | 是否暴露 | 理由 |
|---|---|---|
| 80 | 是 | 用户访问入口 |
| 8080 | 否 | 后端只在 Docker 内网，外部打不到，减少攻击面 |
| 3306 | 否 | 数据库绝不能上公网，否则几小时就会被爆破 |
| 6379 | 否 | Redis 未授权访问是经典漏洞 |
| 22 | 仅密钥 + 安全组限 IP | 运维通道 |

腾讯云安全组只放行 80（和受限的 22），其余全部拒绝。

### 每日备份与保留 7 天

`scripts/backup.sh` + `kaoyan-mysql-backup` 容器：

- 容器启动后立即备份一次，然后每 24 小时一次（`sleep 86400`）。**不是固定 03:30**，容器重启会重置计时，这是可以改进的点。
- `mysqldump --single-transaction --quick --routines`（InnoDB 下不锁表）。
- 文件名带时间戳，gzip 压缩。
- 删除 7 天前的备份。
- 备份目录挂载到宿主机，容器重建不丢。

**`--single-transaction` 的意义**：InnoDB 下用一致性快照导出，不阻塞线上写入。小项目也必须这么写。

**没做的**：备份没传到对象存储。面试被问就说"当前是同机备份，机器挂了备份也没了，下一步要传到 COS 并做恢复演练"。

### 动手实验

```powershell
# 本地构建（不要在服务器上跑）
cd "E:\the first ai program\kaoyan-math-platform"
.\deploy\build-local.ps1

# 看镜像
docker images | Select-String "kaoyan"

# 导出（文件名以脚本实际输出为准）
docker save -o kaoyan-images.tar kaoyan-math-platform-backend:latest kaoyan-math-platform-frontend:latest

# 上传
scp .\kaoyan-images.tar.gz ubuntu@你的公网IP:/home/ubuntu/
```

```bash
# 服务器 SSH
cd /home/ubuntu
gunzip -c kaoyan-images.tar.gz | docker load
docker compose -f docker-compose.prod.yml up -d
docker compose -f docker-compose.prod.yml ps
curl -s -o /dev/null -w "%{http_code}\n" http://127.0.0.1/api/auth/me
free -h
df -h
```

### 自测 5 问

1. 为什么不在 2C2G 服务器上构建镜像？
2. `docker save` 和 `docker load` 分别做什么？
3. Nginx 的 `try_files` 解决什么问题？
4. 三个内存调优参数分别是什么？各自防什么？
5. 为什么只开 80 端口？

### 面试可能怎么问

- "怎么部署的？" → 本地构建镜像 → 导出 → scp → load → compose，配 5 容器和健康检查。
- "2G 内存怎么跑得动？" → 内存预算表 + JVM/InnoDB 上限 + swap + 每容器 limit。
- "Nginx 干了什么？" → 静态托管、反向代理、gzip、缓存、真实 IP 透传、SPA 回退。
- "怎么保证发版不挂？" → 健康检查 + `depends_on: condition: service_healthy` + 先备后发 + 回滚用旧镜像。

---

## 第 9 天 · 运维与排障

### 今天要搞懂什么

排障的核心不是背命令，而是**建立证据链**：现象 → 看哪里的日志/指标 → 缩小范围 → 验证假设 → 修复 → 防复发。

### 必读代码

| 文件 | 看什么 |
|---|---|
| `deploy/01-init.sh` | 系统初始化：Docker、swap、目录、防火墙；注意它**不会**自动把你加进 docker 组 |
| `deploy/02-deploy.sh` | 健康等待逻辑、失败退出、容器启动顺序 |
| `backend/src/main/resources/db/seed.sql` | 第一行 `SET NAMES utf8mb4;` 和它防的乱码问题 |
| `docker-compose.yml` | backend 的 healthcheck 是 TCP 探测 8080，不是 HTTP 健康接口 |
| `scripts/backup.sh` | 备份周期、保留策略、`mysqldump` 参数 |

### 常用命令速查

```powershell
# 本地 PowerShell
docker compose ps
docker compose logs -f --tail=100 backend
docker compose restart backend
docker stats --no-stream
docker exec -it kaoyan-mysql mysql -uroot -p
docker exec -it kaoyan-redis redis-cli
docker system df
```

```bash
# 服务器 SSH
docker compose -f docker-compose.prod.yml ps
docker compose -f docker-compose.prod.yml logs --tail=200 backend
free -h
df -h
top -o %MEM
ss -lntp
du -sh /var/lib/docker
docker exec -it kaoyan-mysql mysql -uroot -p
tail -f /var/log/nginx/access.log
```

### 六个真实踩坑复盘

#### 坑 1：seed.sql 缺 SET NAMES utf8mb4，中文双重编码乱码

| 项 | 内容 |
|---|---|
| 现象 | 题库里的中文显示成"æ•°å­¦"这类字符；同一个字在页面和数据库里长得不一样；`SELECT HEX(content)` 发现是 UTF-8 字节又被当 latin1 存了一遍 |
| 原因 | 客户端连接字符集是 latin1（或 utf8 而非 utf8mb4），`mysql < seed.sql` 时中文按错误字符集解释，写进去就已经坏了。之后再按 utf8mb4 读出来，就是"双重编码" |
| 怎么修 | 在 `seed.sql` 开头加 `SET NAMES utf8mb4;`；导入命令加 `--default-character-set=utf8mb4`；确认库/表/列都是 `utf8mb4_unicode_ci` |
| 怎么预防 | 所有 SQL 脚本第一行固定写 `SET NAMES utf8mb4;`；CI 里加一条"插入中文再读回比对"的测试；JDBC URL 显式 `characterEncoding=utf8` |

补充：`utf8` 在 MySQL 里是"阉割版"，最多 3 字节，存不了 emoji 和部分生僻字；`utf8mb4` 才是完整 UTF-8。这也是为什么建库必须 `utf8mb4`。

#### 坑 2：containerd 镜像存储下，`docker compose images -q` 返回的 ID 不能用于 `docker tag`

| 项 | 内容 |
|---|---|
| 现象 | 脚本里 `docker tag $(docker compose images -q backend) kaoyan-backend:latest` 报 `No such image`，或 tag 出来的镜像 `docker save` 时提示找不到 |
| 原因 | Docker 换成 containerd 镜像存储后，`docker images` 显示的 ID 是**镜像 manifest 的 digest/短 ID**，不是传统 image ID；`docker tag` 只认后者 |
| 怎么修 | 改用**镜像名**：`docker tag kaoyan-math-platform-backend:latest kaoyan-backend:latest`；或 `docker compose config --images` 拿到 compose 解析出的完整镜像名再 tag |
| 怎么预防 | 脚本里禁止用 `images -q` 的输出去 tag/save；统一"以名为准"，并在脚本注释里写清原因 |

真实影响：这个坑会让"本地构建 → 导出"整条链断掉，而且报错信息很误导，容易以为是构建失败。

#### 坑 3：腾讯云轻量禁用密码登录，ssh 报 Connection closed

| 项 | 内容 |
|---|---|
| 现象 | `ssh ubuntu@IP` 输入密码后立刻 `Connection closed by ...`，或一直提示密码错误；换密码、重置密码都无效 |
| 原因 | 腾讯云轻量默认镜像（Ubuntu）在 `sshd_config` 里设了 `PasswordAuthentication no`，只允许密钥；部分镜像还有 `AllowUsers` 限制 |
| 怎么修 | 在控制台"密钥对"里绑定密钥 → 本地 `ssh-keygen -t ed25519` 生成密钥 → 把公钥绑到实例 → `ssh -i 私钥 ubuntu@IP`；或进 VNC 登录后改 `sshd_config` 再 `systemctl restart ssh` |
| 怎么预防 | 买机器第一件事就是配密钥并验证；不要在生产上长期开密码登录（会被爆破）；本地 `~/.ssh/config` 配 Host 别名，省得每次敲 `-i` |

#### 坑 4：ubuntu 不在 docker 组，报 permission denied /var/run/docker.sock

| 项 | 内容 |
|---|---|
| 现象 | `docker ps` 报 `permission denied while trying to connect to the Docker daemon socket at unix:///var/run/docker.sock`；`sudo docker` 却正常 |
| 原因 | Docker 守护进程的 socket 属于 `root:docker`，权限 660；当前用户不在 `docker` 组，读不了 |
| 怎么修 | `sudo usermod -aG docker $USER`，然后**退出重新登录**（组关系在登录时加载，`newgrp docker` 只对当前 shell 生效） |
| 怎么预防 | 把 `usermod -aG docker $USER` 写进初始化清单，并在文档里加粗"必须重新登录"；也可以先 `newgrp docker` 验证，再退出重连 |

安全提醒：加入 docker 组等同于给了 root 权限（能挂载宿主机目录），生产上要限制成员。

#### 坑 5：PowerShell 5.1 把无 BOM 的 UTF-8 脚本按 GBK 解析

| 项 | 内容 |
|---|---|
| 现象 | 运行 `build-local.ps1` 报一堆莫名其妙的语法错误，比如"字符串缺少终止符"；用 VS Code 看明明没问题 |
| 原因 | Windows PowerShell 5.1 对**没有 BOM 的 UTF-8** 文件按系统 ANSI 代码页（简体中文是 GBK）解码，中文注释/字符串被拆成乱码字节，引号配对就断了 |
| 怎么修 | 把脚本内容改成**纯 ASCII**（注释也用英文），彻底绕开编码问题；或存成"UTF-8 with BOM" |
| 怎么预防 | 所有 `.ps1` 只用 ASCII；需要中文说明就写在 README；或统一改用 PowerShell 7（默认 UTF-8） |

这是一个典型的"环境差异"问题：同样的文件在同事机器上能跑，在你机器上不行。

#### 坑 6：生成图片/构建镜像在本机会 OOM，必须在本地构建

| 项 | 内容 |
|---|---|
| 现象 | 在 2C2G 服务器上跑 `docker compose build`，SSH 卡死、网站 502，`dmesg` 看到 `Out of memory: Killed process ... java/node`；甚至 MySQL 被 OOM Killer 干掉 |
| 原因 | Maven/Node 构建是内存密集型；2G 机器上 MySQL 已占几百 M，构建峰值一上来就触发内核 OOM Killer，它会挑"占内存最多"的进程杀，往往是数据库 |
| 怎么修 | 改成本地构建镜像 → `docker save` → `scp` → 服务器 `docker load`；服务器只负责运行 |
| 怎么预防 | 部署脚本里禁止出现 build；服务器加 2G swap 作为保险；构建机和运行机分离；`docker stats` 观察内存曲线 |

同类问题：AI 生成大图、批量导入题库也在本机做，服务器只处理请求。

### 排障方法论（面试可讲）

1. **先看影响面**：全体挂了还是个别用户？接口挂了还是页面挂了？
2. **再看最近变更**：刚发版？刚改配置？刚导入数据？80% 的故障来自变更。
3. **分层排查**：浏览器 → Nginx → 后端 → MySQL/Redis → 外部 AI。
4. **用证据说话**：日志、`docker stats`、`free -h`、`EXPLAIN`，不要猜。
5. **先止血再根治**：回滚/重启/扩容先恢复，再定位根因。
6. **写复盘**：现象、时间线、根因、修复、预防，五段式。

### 自测 5 问

1. 中文乱码为什么要加 `SET NAMES utf8mb4`？
2. 为什么 containerd 下不能拿 `images -q` 的 ID 去 tag？
3. `usermod -aG docker` 之后为什么必须重新登录？
4. PowerShell 5.1 的编码坑怎么彻底避免？
5. 2G 服务器上构建镜像为什么会把 MySQL 杀掉？

### 面试可能怎么问

- "讲一个你印象最深的问题。" → 选坑 2 或坑 6，按"现象-原因-修复-预防"讲。
- "线上 CPU/内存飙高怎么查？" → `top`/`docker stats` 定位进程 → 看日志和 GC → 判断是流量、死循环还是内存泄漏 → 先限流/重启止血。
- "怎么防止同类问题再发生？" → 脚本注释写原因、加健康检查、加测试、写 runbook。

---

## 第 10 天 · 面试冲刺

### 10.1 90 秒项目自我介绍（可直接背）

> 我叫 XXX，过去几个月独立做了一个考研数学 AI 刷题平台，叫"千米考研"，已经部署在腾讯云上，公网可以访问。
>
> 用户侧有三件事：拍照搜题，AI 分步骤讲解；做题后自动记录错题、按遗忘曲线安排复习；每天生成学习报告。
>
> 技术栈是 Vue 3 + Vite + Tailwind 做前端，Spring Boot + MyBatis + MySQL 8 + Redis 做后端，Docker Compose 编排五个容器，Nginx 做静态托管和反向代理，AI 接的是 DeepSeek 的 OpenAI 兼容接口，图片识别用 vision 模型。
>
> 我重点解决了三个问题。第一，AI 会烧钱，所以做了三层配额：每人每周 10 次免费、卡密兑换的付费池、以及 Redis 的全站每日上限，失败会自动退款。第二，卡密和额度涉及并发扣减，我用条件 UPDATE 加事务保证不超发，并写了并发测试。第三，服务器只有 2 核 2G，我在本地构建镜像再上传，给 JVM、InnoDB 和每个容器都设了内存上限，并加了 swap 兜底。
>
> 质量方面有一百多个后端测试、四十个前端测试和三条端到端测试，部署脚本、备份和排障流程也都跑通了。

练习方法：掐表读 5 遍，录下来听，删掉所有"然后""就是"，控制在 90~110 秒。

### 10.2 STAR 讲三个亮点

**亮点一：AI 配额体系**

| 项 | 内容 |
|---|---|
| S 情境 | AI 调用按 token 计费，公网开放后可能被脚本刷爆，也可能单个用户无意中反复点 |
| T 任务 | 既要让新用户免费用到价值，又要把成本锁死，还不能因为限流把正常用户挡在门外 |
| A 行动 | 设计三层池：每周免费 10 次（MySQL，可审计）、卡密付费池（MySQL，条件 UPDATE 扣减）、全站日上限（Redis，高频计数）；判定按"全站 → 免费 → 付费"；失败退款回原池；Redis 故障放行；前端用 4291/4292 区分提示 |
| R 结果 | 单次讲解成本约半分钱，全站日上限 500 次时最坏月成本可控在几百元；用户侧无感知，失败不扣次数 |

**亮点二：卡密并发安全**

| 项 | 内容 |
|---|---|
| S | 卡密是人工发放的付费凭证，可能被同一用户多端同时兑换，也可能两个用户抢最后一张 |
| T | 保证一张卡只能成功兑换一次，额度不能被扣成负数 |
| A | 用 `UPDATE ... WHERE status='UNUSED'` 和 `UPDATE ... WHERE remaining > 0` 把校验与扣减压成一条原子语句，靠 InnoDB 行锁串行化；判断影响行数；整体加事务；卡密 12 位、32 字符集、去易混淆字符；数据库唯一索引兜底 |
| R | 并发测试（多线程 + CountDownLatch）验证只有一次成功；线上未出现超发 |

**亮点三：2C2G 部署调优**

| 项 | 内容 |
|---|---|
| S | 腾讯云轻量 2 核 2G，五个容器 + MySQL + JVM，内存非常紧 |
| T | 在不加钱的前提下稳定运行，且能发版 |
| A | 本地构建镜像避免服务器 OOM；JVM `-Xmx384m`；InnoDB buffer pool 256M、连接数 60、关 performance_schema；每容器 memory limit；2G swap；只开 80 端口；每日备份保留 7 天 |
| R | 稳定运行，`free -h` 仍有可用内存和页缓存；发版不影响数据库 |

### 10.3 高频面试问答（24 题）

**1. 为什么选这套技术栈？**
想听：你有取舍，不是随大流。
骨架：Vue 3 上手快、生态成熟，适合个人全栈；Spring Boot 企业里最常见，面试价值高；MySQL 关系模型适合题目/记录这种强关联数据；Redis 只用在计数和缓存这种高频轻量场景；Docker Compose 对单机足够，K8s 对这个规模是过度设计。

**2. JWT 和 Session 怎么选？**
想听：知道两者代价。
骨架：Session 服务端有状态、要好扩共享存储、能立刻失效；JWT 无状态、易扩展、但主动失效难。我用 JWT + token_version 折中，每请求一次主键查询换"可踢下线"。

**3. Redis 在你项目里用在哪？**
想答全：登录/注册/找回密码/邮件四类限流计数；AI 全站日计数；学习报告缓存（今日 60 秒、历史长 TTL）；都设了过期，Redis 挂了走降级。

**4. 限流怎么做的？**
骨架：Redis `INCR` + `EXPIRE`，按"用户名"和"IP"两个维度；登录 5 次/5 分钟 + 30 次/5 分钟，注册 50 次/小时，找回 3 次/15 分钟，邮件 1 次/30 秒且 5 次/小时；超限 4290；Redis 异常放行。

**5. 为什么注册限额是 50 而不是 10？**
骨架：校园网 NAT 几十人共用一个出口 IP，10 会误伤；50 兼顾正常注册和脚本拦截；安全性由登录限流、每周额度、全站上限共同兜底。

**6. 慢 SQL 怎么优化？**
骨架：`EXPLAIN` 看 type/key/rows/Extra；补联合索引并遵守最左前缀；避免列上函数、避免前置 `%`；用覆盖索引减少回表；深分页改游标；必要时加缓存。

**7. 并发扣减怎么防超卖？**
骨架：不要"先查再改"；用条件 UPDATE 把判断写进 WHERE；看影响行数；加事务；唯一索引兜底；用多线程测试验证。

**8. AI 调用失败了怎么办？**
骨架：超时/异常 → 退还配额到原池 → 返回明确错误码 → 前端提示重试；连续失败可降级到本地模板；流式中断保留已生成内容。

**9. 怎么防止 AI 被刷？**
骨架：必须登录；三层配额；全站日上限；拍照信号量 4；登录/注册限流；讲解结果缓存，同题同答案不重复调用。

**10. Docker 和虚拟机的区别？**
骨架：虚拟机虚拟整套硬件、跑完整 OS，重、启动慢；容器共享宿主内核，只隔离进程/文件系统/网络，轻、秒级启动；隔离性 VM 更强。

**11. 镜像分层是什么？**
骨架：每条 Dockerfile 指令生成一层，层只读、可复用；把变化少的放前面（依赖）、变化多的放后面（源码），能命中缓存；多阶段构建让最终镜像只含运行时，体积小。

**12. Nginx 在你项目里干什么？**
骨架：发 Vue 打包后的静态文件；`/api` 反代到后端；gzip；静态资源一年缓存、index.html 不缓存；`try_files` 支持 SPA 刷新；透传真实 IP。

**13. 为什么后端不直接对外？**
骨架：减少攻击面；数据库/Redis 更不能上公网；同源部署顺带解决跨域；以后加 HTTPS/限流/WAF 都集中在 Nginx。

**14. 项目最大的难点是什么？**
骨架：不是写 CRUD，是"资源受限下的取舍"——AI 成本控制、2G 内存下的部署、并发下的额度一致性。各举一句方案。

**15. 用户涨到 1000 人（或 1 万人）怎么改？**
骨架：先测量（QPS、慢 SQL、内存）；后端无状态可水平扩 + Nginx 负载均衡；Session 已无状态所以不用改；Redis 独立部署；MySQL 加读库/索引优化/分表（按 user_id）；AI 调用改异步队列 + 结果回调；图片走对象存储；加监控告警；HTTPS + 域名。

**16. 为什么 AI 讲解用流式，拍照不用？**
骨架：讲解是长文本，流式首字快、体验好；拍照要完整 JSON 才能解析，半截没用，且耗时在图片编码和首 token。

**17. Prompt 怎么保证输出稳定？**
骨架：角色 + 输入 + 格式 + 约束四段式；低 temperature；要求 `$...$` 数学格式；限制长度；解析失败重试一次再降级；prompt 应该版本化。

**18. 怎么保证题目不重复？**
骨架：题干+选项+答案规范化后 SHA-256 得 content_hash，唯一索引 + 幂等写入，重复导入不产生新行。

**19. 复习计划怎么排的？**
骨架：DSR 风格的间隔重复，表里存 `difficulty`、`stability`、`last_review_date`、`stage`；答对推进、答错重置；间隔到 180 天视为毕业；有到期日索引；同一题只保留一条待复习计划（`active_key` 唯一）。

**20. 报告为什么用缓存？**
骨架：报告是聚合查询，重复打开很浪费；今日数据 60 秒短缓存保证新鲜，历史数据长 TTL 加随机抖动防雪崩；Redis 故障直接查库。

**21. 你怎么做测试？**
骨架：单测覆盖工具和业务规则；集成测试覆盖接口契约和权限；并发测试验证扣减；E2E 只保主流程；AI 全部 Mock。

**22. 上线后发现 502 怎么排查？**
骨架：先看 Nginx error.log 确认上游；`docker compose ps` 看后端是否 healthy；看后端日志和 `docker stats`；`curl -i 127.0.0.1:8080/api/auth/me` 看是否有 401（有响应说明进程活着）；再看 MySQL/Redis 连接；必要时回滚。

**23. 数据怎么备份和恢复？**
骨架：每天 `mysqldump --single-transaction`，gzip，保留 7 天，挂宿主机目录；恢复用 `gunzip | mysql`；不足是没做异地备份和恢复演练。

**24. 如果重做一次，你会改什么？**
骨架：prompt 配置化 + 版本管理；加 HTTPS 和域名；备份传对象存储；加 Micrometer + Prometheus 监控；把 AI 调用改成异步任务队列；补 JaCoCo 覆盖率门禁。

### 10.4 简历上怎么写（3 条 bullet）

- 独立开发考研数学 AI 刷题平台（Vue 3 + Spring Boot + MySQL + Redis），Docker Compose 编排 5 容器部署于 2C2G 云服务器，支持注册登录、题库练习、拍照搜题、AI 流式讲解、错题复习与学习报告。
- 设计三层 AI 配额体系（每周免费 10 次 + 卡密付费池 + Redis 全站日上限），配合失败退款与 Redis 故障放行，将单次讲解成本控制在约 0.005 元并把最坏月成本锁定在数百元。
- 基于条件 UPDATE + 事务实现卡密与额度并发安全扣减，编写 133 个后端测试、42 个前端测试与 3 条 Playwright E2E；通过 JVM/InnoDB/容器内存上限与 swap 调优保障 2C2G 环境稳定运行。

写法要点：**动词开头、技术栈具体、数字可验证、不吹"高并发"**。

### 10.5 被追问"这是你写的吗 / AI 写的你怎么保证质量"

按四层回答，语气平稳，不要防御：

1. **承认协作方式**：需求、架构、技术选型、验收标准是我定的；具体代码大量借助 AI 生成，我再逐段读懂、改错、补测试。这在现在的开发里是正常效率工具。
2. **说清边界设置**：我先把接口契约、表结构、错误码、配额规则定死，AI 只在我划的框里写实现；涉及并发、事务、鉴权的关键路径我要求逐行解释并自己复核。
3. **拿测试当证据**：133 个后端测试 + 42 个前端测试 + 3 条 E2E，核心业务（登录、配额、卡密、判分）都有用例；AI 生成的代码必须跑绿才算完成。
4. **讲评审习惯**：每次改动我看三件事——SQL 有没有注入和全表扫描、事务边界对不对、异常有没有吞掉；部署前在本地完整跑一遍 compose，再按脚本上线。

收尾一句：**"AI 能写代码，但不能替我负责。能讲清楚每一行为什么这么写，才是我的价值。"**

### 10.6 面试前 30 分钟速查

- 五个容器名 + 只开 80。
- 三层配额顺序：全站 → 免费 → 付费，失败退款。
- 两个错误码：4291 免费池+付费池都空，4292 全站日上限到顶。
- 两个并发 SQL：`WHERE status='UNUSED'`、`WHERE remaining > 0`。
- 三个内存参数：`-Xmx384m`、`innodb_buffer_pool_size=256M`、2G swap。
- 三个数字：测试 133 / 42 / 3；免费 10 次/周；卡密 12 位。
- 一句边界："当前没做 HTTPS、支付、多实例，下一步是……"

### 必读代码（面试前只复查这 6 处）

| 文件 | 只记一件事 |
|---|---|
| `backend/.../ai/service/AiQuotaService.java` | `tryConsume` 的三段判定和 `refund` |
| `backend/.../ai/service/AiExplanationService.java` | SSE 线程池参数、缓存优先、降级分支 |
| `backend/.../ai/service/RedemptionCodeService.java` | 32 字符集、12 位、条件 UPDATE |
| `backend/.../auth/service/AuthRateLimiter.java` | 5 组阈值、占位/退还、本地降级 |
| `backend/.../auth/security/JwtAuthenticationFilter.java` | 解析 → 查库 → 比对版本 → 放 SecurityContext |
| `deploy/mysql/my.cnf` + `docker-compose.prod.yml` | 三个内存数字 |

### 动手实验（模拟面试）

1. 手机计时 90 秒，对着镜子讲 10.1，录下来回听，超时就删形容词。
2. 让朋友随机抽 10.3 的题号提问，每题必须说满 45 秒、且包含"我为什么这么做"。
3. 打开 GitHub/本地仓库，随机指一个文件，30 秒内说出它属于哪一层、解决什么问题。

### 自测 5 问

1. 90 秒自述能否不看稿、不超时？
2. 三个 STAR 能否各用 2 分钟讲完，并带数字？
3. 24 道题里哪三道你最虚？虚的原因是不会还是没做过？
4. 被问"AI 写的吗"时，你的四层回答是否完整？
5. 能否主动说出三个项目缺陷和对应改进方案？

### 面试可能怎么问（反向确认）

- "你还有什么问题问我们？" → 问团队当前最痛的技术问题、代码评审流程、新人前三个月做什么。
- "期望薪资？" → 给区间 + 说清依据（城市、岗位、自身项目经验），不要只说"都可以"。
- "多久能到岗？" → 如实说，能实习就明确每周天数。

---

## 附录 A · 命令速查表

### A.1 本地开发（PowerShell，项目根目录）

| 目的 | 命令 |
|---|---|
| 首次准备 | `Copy-Item .env.example .env` |
| 启动全部 | `docker compose up -d --build` |
| 看状态 | `docker compose ps` |
| 看后端日志 | `docker compose logs -f --tail=200 backend` |
| 重启后端 | `docker compose restart backend` |
| 进 MySQL | `docker exec -it kaoyan-mysql mysql -uroot -p` |
| 进 Redis | `docker exec -it kaoyan-redis redis-cli` |
| 后端探活 | `curl.exe -s -o NUL -w "%{http_code}" http://localhost:8080/api/auth/me`（401 即正常） |
| 资源占用 | `docker stats --no-stream` |
| 后端测试 | `cd backend; mvn test` |
| 单个测试类 | `mvn test -Dtest=AiQuotaServiceTest` |
| 前端测试 | `cd frontend; npm test` |
| 前端开发 | `npm run dev` |
| E2E | `npx playwright test` |
| 构建镜像 | `.\deploy\build-local.ps1` |
| 停止 | `docker compose down` |
| 停止并删数据（慎用） | `docker compose down -v` |

### A.2 服务器运维（SSH，Ubuntu）

| 目的 | 命令 |
|---|---|
| 看容器 | `docker compose -f docker-compose.prod.yml ps` |
| 看日志 | `docker compose -f docker-compose.prod.yml logs --tail=200 backend` |
| 加载镜像 | `gunzip -c kaoyan-images.tar.gz \| docker load` |
| 起服务 | `docker compose -f docker-compose.prod.yml up -d` |
| 内存 | `free -h` |
| 磁盘 | `df -h` / `du -sh /var/lib/docker` |
| 进程 | `top -o %MEM` |
| 端口 | `ss -lntp` |
| 进容器 | `docker exec -it kaoyan-backend sh` |
| 连数据库 | `docker exec -it kaoyan-mysql mysql -uroot -p` |
| 手动备份 | `bash scripts/backup.sh` |
| 看备份 | `ls -lh backups/` |
| 全链路探活 | `curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1/api/auth/me`（401 即正常） |
| 磁盘大文件 | `du -ah /var/lib/docker \| sort -rh \| head -20` |
| 内核 OOM 记录 | `dmesg -T \| grep -i "out of memory"` |
| 重启全部 | `docker compose -f docker-compose.prod.yml restart` |

---

## 附录 B · 术语表（30 个）

| # | 术语 | 一句话解释 |
|---|---|---|
| 1 | 前端 | 用户看得见、点得到的部分 |
| 2 | 后端 | 在服务器上处理规则和数据、用户看不见的部分 |
| 3 | API | 前后端约定好的"点菜菜单"，按格式请求就按格式返回 |
| 4 | HTTP | 浏览器和服务器说话的协议 |
| 5 | JSON | 一种 `{ "键": 值 }` 格式的数据，人和机器都好读 |
| 6 | 路由 | 网址和页面的对应关系 |
| 7 | 组件 | 页面里可复用的一块 UI，比如按钮、题目卡片 |
| 8 | 响应式 | 数据变了，页面自动更新，不用手动刷新 |
| 9 | 打包/构建 | 把源码编译压缩成浏览器能直接用的文件 |
| 10 | 依赖 | 项目用到的别人写好的库 |
| 11 | 注解 | Java 里以 `@` 开头的标记，用来告诉框架额外信息 |
| 12 | 依赖注入 | 对象由框架创建并传进来，不用自己 new |
| 13 | 事务 | 一组操作要么全成功，要么全失败 |
| 14 | 回滚 | 撤销未完成的事务，恢复到之前状态 |
| 15 | 索引 | 数据库的目录，加速查询但拖慢写入 |
| 16 | 主键 | 一行数据的唯一 ID |
| 17 | 外键 | 指向另一张表主键的字段，用来保证引用有效 |
| 18 | 联合索引 | 多个列一起建的索引，查询要遵守最左前缀 |
| 19 | 回表 | 索引里找不到需要的列，再回主表查一次 |
| 20 | 幂等 | 同样操作做多次，结果和做一次一样 |
| 21 | 缓存 | 把计算结果临时存起来，下次直接取 |
| 22 | TTL | 缓存/数据的存活时间，到点自动删除 |
| 23 | 限流 | 单位时间只允许 N 次操作，保护系统 |
| 24 | 哈希 | 单向指纹，能算不能反推 |
| 25 | 盐 | 随机串，让相同密码哈希出不同结果 |
| 26 | JWT | 带签名的身份令牌，服务器不用存会话 |
| 27 | 容器 | 把程序和运行环境打包在一起的轻量隔离单元 |
| 28 | 镜像 | 容器的只读模板，容器是它跑起来的实例 |
| 29 | 反向代理 | 用户访问 A，A 在内部转发给 B，用户无感 |
| 30 | 降级 | 主方案不可用时退到备用方案，保证能用 |

---

## 附录 C · 自测清单（勾选式，40 项）

### 第 0 章（4 项）

- [ ] 能用 3 句话向非技术朋友解释这个项目
- [ ] 能默画分层图：浏览器 → Nginx → 后端 → MySQL/Redis/AI
- [ ] 能说出 5 个容器名和各自职责
- [ ] 能完整口述"拍照 → 讲解"的 12 步链路

### 第 1 天（4 项）

- [ ] 能独立从零启动五个容器
- [ ] 能写 5 条健康检查命令
- [ ] 能按验收清单把 10 个页面点一遍
- [ ] 遇到 502 能说出先查哪两处

### 第 2 天（4 项）

- [ ] 能说出 Vue 3 / Vite / Tailwind 各是什么
- [ ] 能背出至少 8 条路由及权限
- [ ] 能解释 401 刷新与重放的完整流程
- [ ] 能解释 KaTeX + DOMPurify 的渲染顺序

### 第 3 天（4 项）

- [ ] 能画 Controller → Service → Mapper
- [ ] 能讲 JWT 过滤器的 5 个步骤
- [ ] 能背 4291 / 4292 / 4010 / 4001 的含义
- [ ] 能对着真实文件走读一次登录请求

### 第 4 天（4 项）

- [ ] 能说出 14 张表的名字和用途
- [ ] 能解释 5 个关键索引为什么建
- [ ] 能讲清 content_hash 幂等去重
- [ ] 能用 EXPLAIN 判断是否命中索引

### 第 5 天（4 项）

- [ ] 能画三层配额判定顺序
- [ ] 能解释为什么免费池用 MySQL、全站计数用 Redis
- [ ] 能讲失败退款和 Redis 故障放行
- [ ] 能现场粗算一次讲解的成本

### 第 6 天（4 项）

- [ ] 能对比 JWT 与 Session 至少 4 个维度
- [ ] 能解释 token_version 如何让旧 token 失效
- [ ] 能说出五组限流阈值和各自防什么
- [ ] 能写出两条防超发的条件 UPDATE

### 第 7 天（3 项）

- [ ] 能说出 133 / 42 / 3 分别是什么
- [ ] 能解释为什么 E2E 只写 3 条
- [ ] 能自己加一个前后端测试并跑绿

### 第 8 天（4 项）

- [ ] 能讲本地构建 → scp → load 的完整流程
- [ ] 能说出三处内存调优参数
- [ ] 能解释 Nginx 的 6 项职责
- [ ] 能解释为什么只开 80

### 第 9 天（3 项）

- [ ] 能完整复盘至少 3 个踩坑（现象/原因/修复/预防）
- [ ] 能背 10 条服务器排查命令
- [ ] 能说出排障的 6 步方法论

### 第 10 天（2 项）

- [ ] 90 秒自我介绍能脱稿、不超时
- [ ] 24 道高频题每道能说 1 分钟

---

## 附：文档与代码不一致清单（以代码为准）

读旧文档时如果看到下面这些说法，请以本清单为准：

| 旧文档说法 | 代码事实 |
|---|---|
| "四容器" | 实际 5 个：多了 `kaoyan-mysql-backup` |
| "后端 114 个单测" | 实际 `@Test` 共 133 个（27 个测试类） |
| "每日 20 次免费额度"（V3/DECISION_LOG） | 当前是**每周 10 次**，`ai_usage.usage_date` 存本周周一 |
| "注册限流 10 次/小时，待放宽" | 代码已是 **50 次/小时** |
| "nginx 开 gzip 是待办" | `frontend/nginx.conf` 已实现 gzip 与长缓存 |
| "11 张表" | schema.sql 12 张 + 启动迁移补的 `ai_bonus_quota`、`redemption_code`，共 14 张 |
| "拍照搜题流式输出" | 拍照是一次性 JSON；只有 AI 讲解走 SSE 流式 |
| "AI 讲解可多轮追问" | 未实现，当前是单轮生成 |
| "已上 HTTPS" | 未实现，当前是 80 端口 HTTP，可作为改进方向 |
| "MySQL 宿主端口默认 3307" | `docker-compose.yml` 默认是 `${MYSQL_PORT:-3306}`；3307 只是本机 3306 被占用时的覆盖值 |
| "4291 是免费额度用完、4292 是总额度用完" | 4291 是免费池+付费池都空；4292 是全站当日总量到顶 |
| "AI 接口统一返回 4291/4292 JSON" | 拍照搜题会返回 JSON 错误码；讲解走 SSE，额度不足是 `error` 事件文案，且全站上限的异常在异步线程里会被兜底成"AI 讲解暂时不可用"，丢了具体码（可改进） |
| "后端有 /api/health/live" | 代码里没有健康接口；Compose 用 TCP 探测 8080，验证用 `/api/auth/me` 是否返回 401 |
| "备份每天 03:30" | `backup.sh` 是启动即备份一次、之后 `sleep 86400` 循环，不是固定时刻 |
| "AI 客户端用 JDK HttpClient" | 实际是 Spring `WebClient`（Reactor），流式用 `bodyToFlux`，同步用 `block(timeout)` |

手册到此结束。最后提醒一句：**面试考的不是你记得多少，而是你能不能把做过的事讲清楚。** 把第 10 天的三个 STAR 和 24 道题练到能脱口而出，这个项目就足够撑起一场 40 分钟的深挖。
