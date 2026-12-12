# 千米考研 · 考研高等数学智能学习平台

> **声明**：本项目为个人学习与技术演示项目，所有功能（含兑换码/卡密模块）仅作并发控制与配额治理功能测试，不涉及任何商业收费或营利行为。

Spring Boot 3.2 + MyBatis + MySQL 8 + Redis 7 + Vue 3 的考研高等数学刷题与 AI 讲解平台，覆盖 **JWT 双 Token 认证与多用户隔离、题库与个人题库管理、DSR 间隔复习调度、学习分析日报与趋势、DeepSeek SSE 流式错题讲解、GLM-4V 拍照搜题与录题、内存向量语义召回、只读 MCP 工具端点、三层 AI 配额与兑换码额度管理**，支持 Docker Compose 五容器一键部署（2C2G 单机实测运行）。

> 架构与工程文档：[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)（系统架构与取舍）、[`docs/CODE_TOUR.md`](docs/CODE_TOUR.md)（核心主链路）、[`docs/DECISION_LOG.md`](docs/DECISION_LOG.md)（架构决策日志）、[`docs/AI_EVAL.md`](docs/AI_EVAL.md)（AI 拍照搜题评测基线）、[`docs/V3.md`](docs/V3.md)（认证与多用户设计）、[`deploy/README.md`](deploy/README.md)（2C2G 上线部署手册）。

## 核心能力与工程基线

| 模块 | 实现说明 |
|------|----------|
| **AI 流式讲解** | OpenAI 兼容 SSE 流式输出；有界线程池（核心 4 / 最大 8 / 队列 32 / `AbortPolicy`）防长连接排队；「公共共享缓存 → 用户缓存 → 模型 → 参考解析」多级降级；UUID + Lua 原子删锁防并发击穿重复扣减额度 |
| **成本与配额治理** | 三层配额（每周免费 10 次 + 兑换码扩展池 + 全站每日上限）+ 单条条件 `UPDATE` 原子扣减 + 扣减凭证快照（支持跨周/跨日准确返还额度）+ 公共题预热缓存 |
| **拍照搜题与录题** | 视觉模型直读图片（不落盘、文件头魔数校验、`Semaphore(4)` 并发保护）；`ModelJsonRepair` 字符上下文容错修复 LaTeX 与 JSON 转义冲突；答案缺失自动文本模型补算 |
| **语义召回与查重** | 1024 维 Embedding 进程内向量索引（L2 归一化暴力点积 <1ms），相似题推荐采用 `0.85 × 余弦 + 0.15 × 知识点重合` 精排，拍照查重按纯余弦阈值判定 |
| **MCP 只读服务** | JSON-RPC 2.0 端点 `/api/mcp`，暴露 `query_my_mastery` / `query_review_plan` 两个只读工具；复用 JWT 鉴权（`userId` 仅取自 `SecurityContext`），单用户 30 次/分限流 |
| **认证与安全** | JWT（access 2h + refresh 7d 单次轮换）+ `token_version` 改密/登出即时撤销 + BCrypt 慢哈希 + Redis 登录/注册多维度限流 + DOMPurify 防 XSS |
| **复习调度与分析** | DSR（Difficulty / Stability / Retrievability）间隔重复调度模型（180 天毕业阈值）；当天实时计算 + 历史快照日报 + 7/30/90 天综合掌握度分析 |
| **部署与测试** | Docker Compose 五容器（MySQL / Redis / 后端 / 前端 / 每日备份，JVM 384M / InnoDB 256M 适配 2C2G）；后端 JUnit 5 单测 + 前端 42 Vitest + 3 Playwright E2E |

## 运行

### 方式一：Docker 一键启动（推荐，装好 Docker 后）

```bash
docker compose up -d --build
# 前端 http://localhost:5173
# 后端 http://localhost:8080  Swagger http://localhost:8080/swagger-ui.html
# Redis 只在 compose 内部使用（6379，不映射宿主）
# MySQL 默认映射宿主 3306（root/root）；公网/共享环境建议：
#   cp .env.example .env && 修改 MYSQL_ROOT_PASSWORD / JWT_SECRET
# JWT_SECRET 无默认值，且示例值会被启动校验拒绝
# access token 默认 2h，refresh token 默认 7d；可用 JWT_EXPIRE_HOURS / JWT_REFRESH_DAYS 调整
# 本地演示需显式设 DEMO_USER_ENABLED=true + 非默认 DEMO_USER_PASSWORD；默认关闭
# 生产设置 ADMIN_USERNAME / ADMIN_PASSWORD 创建独立管理员；ADMIN_REQUIRED=true 时缺失会启动失败
# 默认不会覆盖管理员在页面改过的密码；需要 env 轮换时设 ADMIN_PASSWORD_FORCE=true
# 演示账号由部署者配置，不再是固定的 learner123
# AI 讲解可选：在 .env 填 AI_API_KEY；不填则自动降级为参考解析
# 拍照搜题需要另行配置 AI_VISION_API_KEY / AI_VISION_BASE_URL / AI_VISION_MODEL
# 免费额度：AI_FREE_QUOTA_PER_WEEK（默认 10，每周一重置）；用完靠卡密兑换
# 全站兜底：AI_GLOBAL_DAILY_LIMIT（默认 300 次/天，所有用户合计）
# 演示兑换码：管理员登录 → /admin/codes 生成测试码 → 页面输入兑换（仅作功能测试，不涉及任何收费）
# 本机 3306 已被占用时（常见）：
#   MYSQL_PORT=3307 docker compose up -d --build
# schema 变更后需要重建数据库卷（会清空数据）：
#   docker compose down -v && docker compose up -d --build
# 注意：v2 answer_hash 与 v3 password_hash 都已内置启动迁移，通常不需要清库

# 构建需要代理时（可选）：把 HTTP_PROXY / HTTPS_PROXY / MAVEN_OPTS 作为 build args 传入，
# 其中 Maven 还需要 MAVEN_OPTS 里的 -Dhttps.proxyHost / -Dhttps.proxyPort。
```

### 方式二：本地开发

1. 准备 JDK 17+、Maven、Node 18+、MySQL 8；v2 还需要 Redis 7（没有 Redis 时缓存自动降级）
2. 建库：`mysql -uroot -p < backend/src/main/resources/db/schema.sql`
3. 后端：`cd backend && mvn spring-boot:run`（`JWT_SECRET`、`AI_API_KEY` 通过环境变量传入）
4. 前端：`cd frontend && npm install && npm run dev`（已配 /api 代理到 8080）

启动后先访问 `/login`；演示账号是否可用取决于 `.env` 的 `DEMO_USER_ENABLED` / `DEMO_USER_PASSWORD`，管理员可由 `ADMIN_USERNAME` / `ADMIN_PASSWORD` 独立创建。新用户默认 USER，只能管理自己的学习数据；题库写接口和题目详情需要 ADMIN。

### 前端 Mock 模式（不启动后端也能体验完整界面）

前端内置 mock 数据层（12 道真题 + 14 天趋势数据）。访问 `http://localhost:5173/?mock=1` 即可开启；
`?mock=0` 关闭后走真实后端接口。mock 与真实后端的字段差异统一在 `src/api/normalize.js` 适配，
页面代码不用改；跑真实接口后可以用 `npm run check:contract` 做一次字段契约检查。

### 验证命令

```bash
cd backend
mvn compile        # 编译
mvn test           # 后端单元测试

cd ../frontend
npm install        # 首次安装（Docker 构建走 npm ci，锁文件已同步）
npm test           # Vitest：契约层 / token 持久化 / 答案比对 / 公式归一化 42 个用例
npm run test:e2e   # Playwright：登录页、忘记密码、注册后进入复习页（首次先跑 npx playwright install chromium）
```

## 目录结构

```
backend/
  src/main/java/com/kaoyan/platform/
    common/      # Result 统一响应 / 全局异常 / Clock / CurrentUser / 启动迁移
    auth/        # JWT / Spring Security / 登录注册与限流
    user/        # 用户实体与 UserMapper
    question/    # 公共题库与知识点模块
    questionbank/# 个人题库与 Excel 导入
    practice/    # 练习、服务端计时与判分模块
    report/      # 日报、趋势分析 + Redis 缓存
    review/      # DSR 间隔重复调度与复习队列
    ai/          # SSE 讲解 / 配额与卡密 / 拍照搜题 / 语义召回 / JSON 容错
    mcp/         # 只读 MCP JSON-RPC 2.0 端点与限流
  src/main/resources/
    db/          # DDL 与题库初始化脚本
    mapper/      # MyBatis SQL
  src/test/java/ # JUnit 5 后端单元测试
frontend/
  src/views/     # 登录 / 题库 / 拍照 / 练习 / 报告 / 复习 / 账号 / 管理后台
  src/auth.js    # token 持久化 / 登录态 / mock 模式 / 多标签同步
  src/api/       # 请求封装 + 401 拦截 + 字段契约适配
  src/mock/      # 前端 mock 数据层（无后端演示用）
  scripts/       # contract-check.mjs：接口字段契约检查
  src/utils/     # math.js 公式渲染 / ui.js 公共样式映射
docs/ARCHITECTURE.md     # 系统架构与关键取舍
docs/CODE_TOUR.md        # 核心业务主链路说明
docs/DECISION_LOG.md     # 架构决策与排障日志
docs/AI_EVAL.md          # AI 拍照搜题评测方法与基线
docs/V3.md               # 认证 / 多用户 / JWT 设计文档
deploy/                  # 2C2G 生产部署脚本与手册
docker-compose.yml       # 本地一键编排
docker-compose.prod.yml  # 2C2G 生产编排（内存与日志限制）
```
