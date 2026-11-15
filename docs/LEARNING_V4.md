# v4 零基础学习内容：从会用，到读懂，到能改

> 适用版本：v3 + v4 卡密（当前 `main` 分支）
> 适用对象：没写过 Java / Vue、只会在电脑上装软件的人
> 配套文档：[`LEARNING_MASTER.md`](LEARNING_MASTER.md)（总纲）、[`LEARNING_GUIDE.md`](LEARNING_GUIDE.md)（读代码）、[`CODE_TOUR.md`](CODE_TOUR.md)（四条链路）、[`ARCHITECTURE.md`](ARCHITECTURE.md)（架构）、[`V3.md`](V3.md)（v3 设计）
> 本文只解决一件事：**零基础的人，按什么顺序、学什么、怎么验证自己学会了。**

---

## 0. 先明确四件事

**第一，学习顺序不是"先学完 Java 再学项目"。**
零基础直接啃 16 周计划会卡在第 3 天。正确顺序是：

```
会跑（1 天） → 会点（1 天） → 顺一条请求读通（3 天）
→ 精读 v4 新功能（4 天） → 动手改小功能（4 天）
→ 会写测试（2 天） → 会部署（3 天） → 会讲（3 天）
```

**第二，每一节都有"验收"。**
看完不算学会，能不看文档回答出问题、能跑出结果，才算。本文件所有【验收】都是可执行的。

**第三，卡住超过 30 分钟就跳过。**
零基础最容易死在环境问题上。记录问题，先往下走，第二天回头再看，往往就懂了。

**第四，AI 可以写代码，边界和验收必须你来定。**
这是 AI coding 时代最值钱的能力，详见第 5 章。从 Day 2 起，每次让 AI 动手前先写 5 行边界说明。

---

## 1. 前置知识最小集（4 个半天，不必系统学完）

### 1.1 Web 是怎么跑起来的（半天）

必须搞懂 6 个词：

| 词 | 一句话解释 | 在本项目里 |
|---|---|---|
| 浏览器 / 客户端 | 负责显示页面、发请求 | Vue 页面跑在浏览器 |
| 服务器 / 后端 | 接收请求、算结果、读写数据库 | Spring Boot 进程 |
| URL | 请求的地址 | `http://localhost:5173/photo` |
| HTTP 方法 | 想干什么：GET 查、POST 增、PUT 改、DELETE 删 | 登录是 POST `/api/auth/login` |
| 状态码 | 结果：200 成功、400 参数错、401 没登录、403 没权限、409 冲突、429 太频繁 | v4 额度用完返回 **429** |
| JSON | 前后端传数据的格式，长得像 `{"code":0,"data":...}` | 所有接口都用它 |

【验收】打开浏览器 F12 → Network，登录一次，找到 `/api/auth/login` 请求，说出：方法、状态码、请求体、响应体各是什么。

### 1.2 Java 最小语法（1 天）

只需要能看懂这些，不用会写：

- 类与对象：`class User { String name; }`
- 方法：`public Result<User> login(...) { ... }`
- 接口：`interface UserMapper { ... }`（只有方法签名，实现由 MyBatis 生成）
- 注解：`@RestController`、`@Service`、`@Transactional`——本质是"给框架看的标签"
- 泛型：`Result<AiQuotaVO>` 表示"结果是 AiQuotaVO 类型的 Result"
- 异常：`throw new BusinessException(...)` + `@RestControllerAdvice` 统一兜底
- 集合：`List`、`Map`，以及 `stream().map(...)` 这种链式写法

推荐练习：把 `backend/src/main/java/com/kaoyan/platform/ai/service/AiQuotaService.java` 从头到尾抄一遍注释，遇到不认识的语法查一次，不要求背。

【验收】能解释 `public Pool tryConsume(Long userId)` 这行：返回值是什么、参数是什么、`Pool` 为什么是枚举。

### 1.3 数据库与 SQL 最小集（1 天）

必须理解：

- 表 = Excel 的一个 sheet，行 = 记录，列 = 字段
- 主键：唯一标识一行，如 `user.id`
- 唯一索引：不允许重复，如 `redemption_code.code`
- `SELECT ... WHERE ... ORDER BY ... LIMIT`
- `INSERT` / `UPDATE ... WHERE` / `DELETE`
- `JOIN`：把两张表按某个字段拼起来
- 事务：一组操作要么全成功、要么全回滚
- 并发：两个人同时改同一行会发生什么

本项目最关键的一条 SQL 在 `backend/src/main/resources/mapper/RedemptionCodeMapper.xml`：

```sql
UPDATE redemption_code SET status = 1, redeemed_by = ?, redeemed_at = ?
WHERE code = ? AND status = 0
```

【验收】不看答案回答：为什么这条 SQL 返回 1 才算"抢到码"？如果两个人同时兑换同一张码，数据库保证了几个人成功？

### 1.4 前端最小集（半天）

- HTML 是骨架，CSS 是样式，JavaScript 是行为
- Vue 的核心：数据变 → 页面自动变（响应式）；`ref()` 存数据，`v-if` 控制显示，`v-for` 循环
- `async/await`：等一个网络请求返回
- npm：前端包管理器，`npm install` / `npm test`

【验收】在 `frontend/src/views/PhotoSearchView.vue` 里找到 `showRedeem`，说出：它什么时候变 `true`、变了之后页面哪一块会出现。

---

## 2. Day 1：把项目跑起来

### 要学

- Docker 是什么：把"应用 + 依赖"打包成一个盒子
- `docker compose` 是什么：一次启动多个盒子
- 端口映射：容器 80 → 宿主机 5173

### 要做

```bash
cd "E:\the first ai program\kaoyan-math-platform"
copy .env.example .env      # 第一次
docker compose up -d --build
docker compose ps           # 四个容器都 healthy
```

打开 `http://localhost:5173`，注册一个账号并登录。

### 【验收】

1. `docker compose ps` 四个服务都是 healthy。
2. 能登录、能进 `/practice` 做一道题、能进 `/photo`。
3. 说得出四个容器各自负责什么：mysql 存数据、redis 存 token/限流、backend 算逻辑、frontend 发页面。

### 常见坑

- 端口被占用：改 `docker-compose.yml` 左侧端口。
- 页面 502：backend 还没健康，等 30 秒。
- 改了代码没生效：`docker compose up -d --build backend`（改前端就 build frontend）。

---

## 3. Day 2～4：顺着一条请求读通全栈

不要从第一行读到最后一行。**只跟一条请求走。**

### 3.1 登录链路（Day 2）

按这个顺序打开文件，每读完一个回答一个问题：

| 顺序 | 文件 | 要回答的问题 |
|---|---|---|
| 1 | `frontend/src/views/LoginView.vue` | 点"登录"后调用了哪个函数？ |
| 2 | `frontend/src/api/index.js` | 请求发到哪个路径？token 存哪了？ |
| 3 | `backend/.../auth/controller/AuthController.java` | 接口路径、入参、返回值分别是什么？ |
| 4 | `backend/.../auth/service/AuthService.java` | 密码怎么校验？JWT 里放了什么？ |
| 5 | `backend/.../auth/mapper/UserMapper.xml` | 查了哪张表、哪些列？ |
| 6 | `backend/.../auth/config/SecurityConfig.java` | 哪些接口不用登录？ |
| 7 | `backend/.../auth/security/JwtAuthenticationFilter.java` | 每个请求怎么从 header 里取出用户？ |

【验收】画一张 7 个格子的流程图，标出"密码在哪一步被比对""token 在哪一步生成"。

### 3.2 练习与判分（Day 3）

跟一条 `POST /api/practice/records/{recordId}/submit`：前端提交答案 → 后端判分 → 写 `practice_record` → 更新掌握度 → 生成/更新 `review_schedule`。

重点理解两个词：

- **掌握度**：答对答错累积出来的一个分数。
- **间隔复习（DSR）**：根据"稳定度"决定下次什么时候复习；稳定度足够高就"毕业"，不再出现。

【验收】回答：为什么毕业条件用"稳定度阈值"而不是"复习满 5 轮"？

### 3.3 日报 + AI 讲解 + 拍照搜题（Day 4）

- 日报：聚合当天练习记录，落一张 `daily_report` 快照。
- AI 讲解：`AiExplanationService`，先查缓存，没有再调模型，流式（SSE）推给前端。
- 拍照搜题：`PhotoSearchService`，压缩图片 → 调视觉模型 → 解析 JSON → 返回题干/答案/步骤。

【验收】说出 SSE 和普通请求的区别：为什么 AI 讲解要"边生成边显示"？

---

## 4. Day 5～8：v4 新功能精读（本版本重点）

v4 只做了一件事：**AI 次数从"每天固定"改成"每周免费 + 卡密购买"。**
但这一件事里塞了 7 个值得学的工程技巧。

### 4.1 每周额度：把"周一"写进日期字段

**概念**：如果要按自然周重置，最笨的做法是定时任务每周一清零。更简单的做法是——把"本周周一"当作这条用量记录的日期。

- 本周一算出来是 `2026-11-09`，就写 `ai_usage` 一行 `(user_id, 2026-11-09, count)`。
- 下周一时日期变成 `2026-11-16`，查不到旧行，`count` 自然是 0。
- 表结构一个字没改，也不需要定时任务。

代码：`AiQuotaService.weekStart()` 与 `tryConsume()`。

【验收】回答：如果服务器时区是 UTC，用户在周一 00:30（北京时间）使用，会不会算错周？项目是怎么避免的？

### 4.2 双池：免费次数和购买次数必须分开

**概念**：免费次数每周重置，购买次数永久有效。如果混在一个字段里，退款时就会把"免费次数"洗成"永久次数"。

所以有两个池：

- `FREE`：`ai_usage` 里本周的计数，上限每周 10。
- `BONUS`：`ai_bonus_quota.remaining`，兑换码加进来的，不随周重置。

消耗顺序：先免费、后付费；失败退款必须**回到原来的池**（`refund(userId, pool)`）。

代码：`AiQuotaService.Pool` 枚举、`tryConsume()`、`refund()`；调用方 `PhotoSearchService` 和 `AiExplanationService`。

【验收】回答：为什么退款不能统一退到 BONUS 池？举一个会被"薅羊毛"的场景。

### 4.3 卡密生成：随机 + 防混淆 + 防撞码

**概念**：

- 12 位、字符集去掉 `I/O/0/1`（人工抄写容易错），共 32 个字符。
- 32¹² ≈ 1.15×10¹⁸，暴力猜中的概率可以忽略。
- 展示时每 4 位加 `-`（`ABCD-EFGH-JKLM`），入库前去掉分隔符并转大写。
- 插入用 `INSERT IGNORE`，返回 1 才算成功；撞码就重试，重试次数有上限，避免死循环。

代码：`RedemptionCodeService.generate()`、`normalize()`。

【验收】回答：为什么入库要统一大写、去掉分隔符？如果不统一，用户输入 `abcd-efgh-jklm` 会怎样？

### 4.4 兑换：一个事务里"抢码 + 加次数"

**概念**：兑换有两个动作，必须同时成功：

1. 把码标记为已用（`UPDATE ... WHERE code=? AND status=0`）。
2. 给用户加次数（`ai_bonus_quota` 累加）。

第 1 步返回 1 才继续，返回 0 说明被别人抢了或已经用过 → 抛 `CONFLICT`（HTTP 409）。

代码：`RedemptionCodeService.redeem()`，方法上有 `@Transactional`。

【验收】回答：为什么不能"先查状态=未使用，再更新"？两个人同时点兑换会发生什么？

### 4.5 启动时建表：幂等迁移

**概念**：线上数据库不能靠人手动执行 SQL。项目在启动时检查 `information_schema`，缺表才建，已有就跳过——这叫**幂等**（执行一次和执行十次结果一样）。

代码：`common/migration/QuotaSchemaMigration.java`（`@Order(2)`）。

【验收】回答：为什么不用 `CREATE TABLE`（不加 IF NOT EXISTS）？重复启动会怎样？

### 4.6 错误码与 HTTP 状态：为什么是 429

**概念**：业务错误码 `4291 QUOTA_EXHAUSTED` 会映射成 HTTP **429 Too Many Requests**。前端不靠中文文案判断，靠 `code` 判断。

链路：

```
GlobalExceptionHandler（4291 → 429）
  → axios 响应拦截器（错误分支把 body.code 挂到 Error）
  → PhotoSearchView.search() catch：e.code === 4291 → 展开兑换面板
```

【验收】回答：如果只返回 HTTP 200 + `{code:4291}`，前端还能拿到吗？如果错误分支没有 `err.code = body?.code`，会发生什么？（提示：这正是本项目刚修掉的一个 bug。）

### 4.7 前端：兑换面板与管理员页

- `PhotoSearchView.vue`：顶部 chip 显示"本周免费 X 次 · 已购 Y 次"；额度用完自动展开兑换面板；兑换成功提示留在面板内。
- `AdminCodesView.vue`：管理员生成（数量、每张次数）、按状态筛选、复制卡密。
- **当前版本对外不展示任何微信/支付宝内容**，文案只说"兑换码可联系管理员获取"。

【验收】回答：兑换成功后为什么不能立刻把面板关掉？

---

## 5. AI 协作与边界设置（Day 2 起每天用）

> 可以提前读：Day 2 之前先看 5.1、5.2、5.3、5.5、5.6；5.4 和 5.7 等真正动手改代码时再看。

### 5.1 先修正一个判断

"大厂全程 AI coding"是真的，但真实流程不是"把需求丢给 AI"：

```
需求 → 人划边界 → AI 在边界内产出 → 人验结果 → 合并
```

说边界"几乎绝对重要"会漏掉另一半：**边界是必要条件，验证是充分条件。**

| 能力 | 作用 | 缺了会怎样 |
|---|---|---|
| 定边界 | 控制"改哪里、不改哪里" | diff 里塞满无关重构 |
| 给上下文 | 让 AI 知道现有约定 | 重复造轮子、绕过分层 |
| 验结果 | 用测试和真实请求证明 | 测试假绿、线上埋 bug |

只定边界不验证，等于让 AI 自己给自己判卷；只验证不定边界，改动范围会失控。两者必须成对出现。

### 5.2 边界的 6 个维度

| 维度 | 要写清什么 | 本项目的红线 |
|---|---|---|
| 范围 | 允许改哪些文件，禁止碰哪些 | 只改 `ai/` 包与对应前端页，不顺手重构 |
| 技术 | 版本、分层、是否允许新依赖 | 不加新依赖；controller 不写业务 |
| 数据 | 表结构能否改、迁移是否幂等 | `ai_usage` 结构不动；迁移必须幂等 |
| 接口 | URL、入参、返回结构、错误码 | 错误码只增不改；4291 必须映射 429 |
| 安全 | 权限、密钥、日志 | 不打印密钥；不把 `.env` 内容写进日志 |
| 验证 | 什么算完成 | 三套测试全绿 + 手动走一遍主流程 |

前 5 个维度决定"AI 不能做什么"，第 6 个决定"你怎么证明它做到了"。缺第 6 个，前 5 个都是纸面约定。

### 5.3 边界说明模板（复制即用）

```
目标：一句话，只写一个目标
背景：相关文件、现有约定、已知坑
允许改动：逐个列出文件或包
禁止改动：表结构 / 错误码 / 依赖 / 前端 / 其他模块
验收：具体命令 + 具体现象
失败时：不改需求，先报告差异再等确认
```

填好的例子（给卡密加过期时间）：

```
目标：redemption_code 增加 expires_at，兑换时拒绝过期码

背景：
- 表结构迁移在 QuotaSchemaMigration，必须幂等
- 兑换逻辑在 RedemptionCodeService.redeem，已是 @Transactional
- 错误码只增不改，参数错误复用 4001

允许改动：
- QuotaSchemaMigration、RedemptionCode（实体）
- RedemptionCodeMapper.xml、RedemptionCodeService
- RedemptionCodeServiceTest

禁止改动：
- ai_usage / ai_bonus_quota 表结构
- 现有错误码编号与 HTTP 状态映射
- 前端任何文件；不新增依赖

验收：
- mvn test 全绿，新增 1 条"过期码兑换失败"用例
- 手动：过期码返回 400，未过期正常加次数

失败时：不改需求，先报告差异
```

写边界说明本身只要 3 分钟，能省掉后面 30 分钟的返工。

### 5.4 三类高频越界

| 越界类型 | 表现 | 怎么发现 |
|---|---|---|
| 顺手重构 | diff 里出现和需求无关的文件 | `git diff --stat` 文件数对不上 |
| 偷换实现 | 新增依赖、跳过 service 直接查库 | `git diff` 看 `pom.xml` / `package.json` |
| 假绿 | 删断言、加 `@Disabled`、放宽期望值 | 单独看测试文件的 diff |

第四类更隐蔽：**需求漂移**。你只要一个字段，AI 顺手加了"顺便支持批量导出"。验收时只对照原需求，多出来的功能一律回退。

### 5.5 本项目的边界清单（背下来）

- `ai_usage` 表结构不动，周额度靠 `usage_date = 本周一` 实现。
- 配额判断只在 service 层，controller 不写业务逻辑。
- 错误码只增不改；`4291` 必须映射 HTTP 429。
- 迁移必须幂等：先查 `information_schema` 再建表/加列。
- 不引入新的前端 UI 库，不改路由结构。
- 任何改动以三套测试全绿为准，不接受"手动点过就行"。

### 5.6 每次 AI 改完的 60 秒检查

1. `git status --short` + `git diff --stat`：改动文件数是否等于边界里写的数量。
2. `git diff` 搜 `pom.xml`、`package.json`：有没有偷偷加依赖。
3. 只看测试文件 diff：有没有删断言、加 `@Disabled`、把期望值改小。
4. 跑三套测试：后端、前端、e2e。
5. **只测失败分支**：额度用完、重复兑换、越权访问。成功路径 AI 通常会测，失败路径最容易漏。

### 5.7 练习

1. 同一需求写两版提示（一版无边界、一版有边界），各让 AI 改一次，对比 `git diff --stat` 的文件数。
2. 故意把"允许改动"写成 2 个文件，看 AI 是否越界，记录它越界的方式。
3. 给 5.3 的例子再补两条你自己想到的禁止项，然后让 AI 只做 review、不改代码，看它能否指出你漏掉的边界。

### 5.8 面试怎么说

> AI 生成的代码占比高，我的价值在需求拆解、边界定义和验收设计。比如卡密功能我限定只改 `ai` 包、错误码只增不改、迁移必须幂等，验收要求后端 114 个单测、前端 40 个、3 条 e2e 全绿，并且单独验失败分支：重复兑换 409、乱码 400、越权 403、额度耗尽 429。

---

## 6. Day 9～12：动手改（按难度递增）

> 只做 3 个，不要全做。每做完一个，跑一次测试。

1. **改配置**：把每周免费次数改成 20。需要在 `.env`、`docker-compose.yml`、`application.yml` 三处确认默认值，重启后验证 `/api/ai/quota` 返回 20。
2. **加字段**：给 `redemption_code` 加 `expires_at`，兑换时校验是否过期。涉及迁移、实体、mapper XML、service、单测。
3. **加接口**：`GET /api/ai/quota` 之外再加一个"本月使用统计"，返回本周与累计消耗。
4. **前端小改**：兑换成功后 3 秒自动收起面板，并保留成功提示 3 秒。
5. **管理端小改**：卡密列表支持按生成时间倒序 + 导出 CSV。

【验收】每个改动都要满足：`mvn test` 全绿、前端 `npm test` 全绿、浏览器手动验证一次。

---

## 7. Day 13～14：会写测试

### 后端

- JUnit 5 + Mockito：`@Mock` 造假的 mapper，`@ExtendWith(MockitoExtension.class)` 注入。
- 重点看 `AiQuotaServiceTest`：固定 `Clock`，让"本周一"可预测。
- `RedemptionCodeServiceTest`：覆盖撞码重试、重复兑换、码不存在、长度不对。

【验收】给 `RedemptionCodeService.redeem` 补一个"码已过期"的用例（做完第 6 章任务 2 之后）。

### 前端

- Vitest 测纯逻辑：`frontend/src/api/http.test.js` 用自定义 `adapter` 模拟 200/429，验证 `Error.code`。
- Playwright 测真实页面：`frontend/e2e/smoke.spec.js`，三条冒烟用例。

【验收】回答：单测和 e2e 各自能发现哪类 bug？为什么两者都要有？

---

## 8. Day 15～17：部署

### 必须理解的三个词

- **反向代理**：Nginx 收下 443 的 HTTPS 请求，再转给容器里的 5173/8080。
- **realip**：两层 Nginx 时，后端看到的 IP 是内网 IP；要信任上游并读 `X-Real-IP`，否则限流会把所有人算成同一个 IP。
- **备案**：域名指向境内服务器必须备案；香港服务器不需要。没有备案就接不了微信/支付宝商户支付，所以当前走卡密。

### 要做

1. 买服务器（香港免备案 / 国内学生机需备案）。
2. 装 Docker，拉代码，写生产 `.env`（强密码、真实 SMTP、AI Key）。
3. `docker compose up -d --build`。
4. 宿主机 Nginx 配 443 + 80 跳转，`certbot` 申请证书。
5. 验证：外网 HTTPS 能打开、登录、拍照搜题、`/admin/codes` 能生成码。

【验收】用手机 4G（不连 Wi-Fi）打开一次线上地址并完成一次搜题。

---

## 9. Day 18～21：会讲

### 3 分钟项目介绍（背下来）

> 这是一个考研数学刷题平台，前端 Vue 3 + Tailwind，后端 Spring Boot 3 + MyBatis，MySQL 存数据、Redis 做 token 和限流，Docker Compose 四容器部署。
> 核心功能有题库练习与判分、基于 DSR 的间隔复习、AI 分步讲解和拍照搜题。
> 我最近做的是 AI 次数商业化：每周 10 次免费，用卡密兑换额外次数。实现上用"本周周一"作为用量日期，省掉了定时任务；免费和付费分两个池，退款回原池避免免费次数被洗成永久次数；卡密兑换用条件 UPDATE 在事务里抢码，防止并发重复兑换；额度用完返回业务码 4291 + HTTP 429，前端据此自动弹出兑换面板。
> 测试方面后端 114 个单测、前端 40 个、3 条 Playwright 冒烟，全部通过。

### 高频追问（先自己写答案，再对照代码）

1. 为什么用 JWT 不用 Session？
2. 多用户数据怎么隔离？在哪些层做的？
3. 免费次数为什么不用定时任务清零？
4. 两个人同时兑换一张卡密，怎么保证只有一个人成功？
5. 为什么退款要区分池？
6. 卡密怎么防暴力猜？12 位够吗？
7. 429 和 400 有什么区别？为什么额度用完不用 400？
8. 前端怎么知道该弹兑换面板？
9. 启动建表怎么保证重复执行不出错？
10. 如果要做"1 元买 10 次"的自动支付，需要补什么？（营业执照 + 备案域名 + 商户号 + 回调验签 + 幂等）

---

## 10. 21 天日程表（每天 3 小时）

| 天 | 内容 | 产出 |
|---|---|---|
| 1 | 第 1 章 Web 基础 + 第 2 章跑起来 | 能登录、能做题 |
| 2 | 第 1.2 Java 语法 + 登录链路 | 7 格流程图 |
| 3 | 第 1.3 SQL + 练习判分链路 | 说出判分写入了哪些表 |
| 4 | 第 1.4 前端 + 日报/AI 讲解/搜题 | 说出 SSE 的作用 |
| 5 | 4.1 每周额度 | 手画 usage_date 跨周示意 |
| 6 | 4.2 双池与退款 | 写出"薅羊毛"反例 |
| 7 | 4.3 卡密生成 | 解释 32¹² 与去混淆字符 |
| 8 | 4.4 兑换事务 + 4.5 迁移 + 4.6/4.7 前后端 | 画出兑换时序图 |
| 9 | 第 5 章边界模板 + 动手任务 1（改配额） | 一份 10 行边界说明 + 改完并跑通 |
| 10 | 动手任务 2（过期时间） | 迁移 + 单测 |
| 11 | 动手任务 4（面板自动收起） | 前端改完并验证 |
| 12 | 复盘：把 7 个技巧各写 3 行笔记 | 一页速查表 |
| 13 | 后端测试 | 补 1 个用例 |
| 14 | 前端测试 + e2e | 跑通三套测试 |
| 15 | 部署准备（服务器、域名、.env） | 线上能打开 |
| 16 | Nginx + HTTPS + realip | 手机 4G 验证 |
| 17 | 备份、日志、限流检查 | 运维清单 |
| 18 | 写 3 分钟讲稿 | 录音一遍 |
| 19 | 10 个追问答完 | 每题 5 行答案 |
| 20 | 简历项目描述 + 算法 3 题 | 简历一段 |
| 21 | 模拟面试：让别人随机抽问 | 查漏补缺 |

---

## 11. 自测 23 题（能答 18 题即可投简历）

1. 一次登录请求经过了哪些文件？
2. JWT 存在哪里？过期了怎么办？
3. `@Transactional` 保证什么？什么情况下会失效？
4. 唯一索引和普通索引的区别？
5. 条件 UPDATE 为什么能防并发？
6. 为什么兑换失败要回滚加次数？
7. `INSERT IGNORE` 和 `ON DUPLICATE KEY UPDATE` 的区别？
8. 每周额度为什么不用定时任务？
9. 免费池和付费池混用会出什么问题？
10. 4291 和 429 分别是什么层的东西？
11. axios 拦截器做了哪两件事？
12. 为什么退款要传 `Pool` 参数？
13. 幂等迁移怎么判断表已存在？
14. 两层 Nginx 为什么要配 realip？
15. 香港服务器和国内服务器在备案上的差别？
16. 为什么个人收款码不能直接放网站上远程收款？
17. 卡密方案为什么不构成"无证支付"？
18. 单测、集成测试、e2e 各测什么？
19. 固定 `Clock` 对测试有什么好处？
20. 如果让你把"1 元 10 次"做成自动支付，列出你需要补的 5 件事。
21. 给 AI 派活时，"允许改动"和"禁止改动"分别怎么写才可执行？
22. 怎么在 60 秒内判断 AI 有没有偷偷加依赖或放宽测试？
23. 为什么"边界 + 验证"缺一不可？只做其中一个会出什么问题？

---

## 12. 文档阅读顺序（不要乱读）

1. 本文（建立顺序）
2. [`LEARNING_GUIDE.md`](LEARNING_GUIDE.md)（跟着请求读代码）
3. [`CODE_TOUR.md`](CODE_TOUR.md)（四条主链路）
4. [`ARCHITECTURE.md`](ARCHITECTURE.md)（分层与取舍）
5. [`V3.md`](V3.md)（认证与配额的设计背景）
6. [`LEARNING_PLAN_4W.md`](LEARNING_PLAN_4W.md)（4 周节奏）
7. [`LEARNING_MASTER.md`](LEARNING_MASTER.md)（16 周总纲，最后再看）
8. [`AI_EVAL.md`](AI_EVAL.md)（AI 效果怎么量化，面试加分）

---

## 13. 每天不要做什么

- 不要一上来读 `common/`、`config/`、`migration/` 全部文件。
- 不要背注解，先知道"它在哪一层、解决什么问题"。
- 不要同时学 Java 和 Vue 两套语法，先跟一条后端链路。
- 不要为了"完整"去读没被任何接口调用的类。
- 不要在环境没跑通时开始读代码。
- 不要在没有边界说明的情况下让 AI 大范围重构。
