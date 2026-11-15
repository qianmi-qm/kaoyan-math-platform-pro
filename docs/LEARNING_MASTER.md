# 学习总纲：从看懂项目到 AI 全栈面试

> 这是唯一入口。其他文档都是它的展开，不用一次全读。
> 适用：看过 Java / Spring / SQL 语法，但没独立写过项目；每天约 3 小时；目标 AI 全栈。

## 1. 先定预期

- 4 周：能跑、能讲清登录/练习/报告/AI、能改小功能
- 16 周：项目能讲能改 + 算法 250～300 题 + 八股一轮 + 模拟面试
- 大厂 offer：还取决于学历、实习、算法、内推和运气，项目只是其中一柱

**不要相信“4 周速成大厂”。**

## 2. 总路线

```mermaid
flowchart LR
  A[第0周<br/>跑起来] --> B[第1-4周<br/>项目入门]
  B --> C[第5-8周<br/>项目AI + 算法 + 八股]
  C --> D[第9-12周<br/>算法冲刺 + 系统设计]
  D --> E[第13-16周<br/>模拟面试 + 简历]
```

### 阶段一：第 1～4 周，项目入门

目标：

- 启动四容器
- 讲清登录/JWT
- 讲清练习/判分
- 讲清日报/整体分析
- 能改一个前端小功能

每天 3 小时：

- 2 小时项目
- 1 小时算法
- 笔记 20 分钟（从项目时间里挤）

详细：[`LEARNING_PLAN_4W.md`](LEARNING_PLAN_4W.md)

### 阶段二：第 5～8 周，AI + 算法 + 八股并行

项目：

- AI 讲解 SSE
- 拍照搜题 / 配额 / 失败退款
- 前端拍照页
- 一个全栈小功能

算法：

- 二叉树、堆、回溯、图、DP 入门
- 累计 120～150 题

八股：

- Java 并发/JVM
- MySQL 事务/MVCC
- Redis 缓存/锁
- Spring/MyBatis
- 网络/OS

### 阶段三：第 9～12 周，算法冲刺

- 算法每天 1.5 小时，累计 200～240 题
- 系统设计：缓存、限流、幂等、消息队列、可观测性
- 项目只维护，不再大改
- 开始整理 10 个项目追问

### 阶段四：第 13～16 周，面试

- 算法 250～300 题，错题二刷
- 八股按岗位复习
- 每周 2 次模拟面试
- 简历 3 条 + 5 分钟 demo
- 投递/内推

详细：[`LEARNING_PLAN_16W.md`](LEARNING_PLAN_16W.md)

## 3. 每天 3 小时怎么分

### 第 1～4 周

| 时间 | 内容 |
|---|---|
| 60 min | 算法：看题解 + 手写 1 题 |
| 100 min | 项目：按 CODE_TOUR 读一条链路 |
| 20 min | 笔记：今天看懂什么/没懂什么 |

### 第 5～8 周

| 时间 | 内容 |
|---|---|
| 60 min | 算法 |
| 60 min | 项目 |
| 60 min | 八股 |

### 第 9～16 周

| 时间 | 内容 |
|---|---|
| 90 min | 算法 |
| 60 min | 八股/系统设计 |
| 30 min | 项目表达/简历/复盘 |

每周 6 天，周日休息或补进度。

## 4. 项目怎么读

顺序不能反：

1. [`ARCHITECTURE.md`](ARCHITECTURE.md)：先看组件图和分层
2. [`CODE_TOUR.md`](CODE_TOUR.md)：四条链路
3. [`LEARNING_GUIDE.md`](LEARNING_GUIDE.md)：按请求走一遍
4. 动手改一个小功能

### 四条链路

| 链路 | 入口 | 必读 |
|---|---|---|
| 登录 | `LoginView.vue` | `AuthController` → `AuthService` → `JwtService` → `JwtFilter` |
| 练习 | `PracticeView.vue` | `PracticeController` → `PracticeServiceImpl` → `AnswerMatcher` → `ReviewService` |
| 报告 | `ReportView.vue` | `ReportController` → `ReportServiceImpl` / `LearningOverviewService` → `MasteryAggregator` |
| AI | `PhotoSearchView.vue` / `PracticeView` | `AiController` → `PhotoSearchService` / `AiExplanationService` → `AiChatClient` |

### 暂时不要读

- `V2SchemaMigration`
- `mock/`
- `Admin*`
- `SkeletonSmokeTest`

## 5. 算法计划

目标：250～300 题，不是刷完所有题。

| 周 | 专题 | 目标 |
|---|---|---:|
| 1 | 数组/哈希/双指针 | 15 |
| 2 | 滑动窗口/栈/二分 | 15 |
| 3 | 链表/二叉树 | 18 |
| 4 | 堆/回溯 | 15 |
| 5 | 图 BFS/DFS | 15 |
| 6 | DP 入门 | 15 |
| 7 | DP 进阶/贪心 | 18 |
| 8 | 混合复习 | 20 |
| 9～12 | Hot100/剑指/错题 | 80 |
| 13～16 | 模拟/错题二刷 | 60 |

每天流程：

1. 10 分钟看题/想思路
2. 25 分钟手写
3. 15 分钟看题解 + 记模板
4. 10 分钟隔天复习

## 6. 八股计划

### Java
- 集合、HashMap、ConcurrentHashMap
- 线程池、锁、CAS、AQS、ThreadLocal
- JVM 内存、GC、类加载、OOM 排查

### MySQL
- B+ 树、最左前缀、覆盖索引
- ACID、隔离级别、MVCC、幻读
- 行锁/间隙锁/死锁、explain、慢查询

### Redis
- 数据结构与场景
- 缓存穿透/击穿/雪崩
- 分布式锁、持久化、限流

### Spring / MyBatis
- Bean 生命周期、循环依赖
- 事务传播、事务失效
- AOP、MyBatis 缓存、`#{}` vs `${}`

### 网络 / OS
- TCP 三次握手/四次挥手
- HTTP/HTTPS、HTTP/2
- SSE vs WebSocket
- 进程/线程/协程、内存、IO

### 系统设计
- 缓存、限流、幂等、降级
- 消息队列、最终一致性
- 分库分表、可观测性

## 7. AI 全栈专项

每周 30 分钟，结合项目回答：

- 为什么用 SSE 不用 WebSocket？
- 视觉模型空输出/截断怎么处理？
- 如何控制 token 成本？
- 配额并发下怎么不超卖？
- 图片隐私怎么保证？
- 提示词注入怎么防？
- 模型失败怎么降级？
- 如何评估识别准确率？

## 8. 文档地图

| 文档 | 什么时候看 |
|---|---|
| [`LEARNING_V4.md`](LEARNING_V4.md) | 零基础起步，先看这份（v4 卡密版本配套） |
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | 第一天，建立地图 |
| [`CODE_TOUR.md`](CODE_TOUR.md) | 第 1～3 周，读四条链路 |
| [`LEARNING_GUIDE.md`](LEARNING_GUIDE.md) | 启动/排错/按请求读 |
| [`LEARNING_PLAN_4W.md`](LEARNING_PLAN_4W.md) | 前 4 周项目计划 |
| [`LEARNING_PLAN_16W.md`](LEARNING_PLAN_16W.md) | 完整 16 周计划 |
| 45 天实习冲刺 | 见 `D:\DeepSeek Harness Workspace\Learning\45-DAY-INTERNSHIP-PLAN.md` |
| [`V3.md`](V3.md) | 认证/JWT/多用户设计 |
| [`DECISION_LOG.md`](DECISION_LOG.md) | 面试前看设计取舍 |
| [`CONTENT.md`](CONTENT.md) | 题库内容说明 |
| [`AI_EVAL.md`](AI_EVAL.md) | AI 拍照搜题评测方法与指标 |

## 9. 里程碑

| 时间 | 应该达到 |
|---|---|
| 第 1 周 | 能启动，讲清登录 |
| 第 4 周 | 讲清练习/报告，算法 70 题 |
| 第 8 周 | 讲清 AI/拍照，算法 140 题，八股一轮 |
| 第 12 周 | 算法 220 题，系统设计入门，10 个项目追问 |
| 第 16 周 | 算法 280 题，10 次模拟，简历/投递 |

## 10. 第一周 Day 1～Day 7

| 天 | 读 | 做 |
|---|---|---|
| 1 | `LoginView`、`AuthController` | 启动、登录、看 Network |
| 2 | `AuthService`、`JwtService` | 画登录时序图 |
| 3 | `JwtAuthenticationFilter`、`CurrentUser` | 解释 token 怎么变 userId |
| 4 | `QuestionBank`、`QuestionService`、Mapper XML | 题库加难度筛选 |
| 5 | `PracticeView`、`PracticeService` | 提交一道题，看记录 |
| 6 | `ReportController`、`ReportService` | 看日报字段 |
| 7 | `ARCHITECTURE`、`Docker` | 画整体架构图 |

每天结束写三行：

- 今天看懂了什么
- 还没懂什么
- 明天先看哪个文件

## 11. 不要做

- 不要从 111 个 Java 文件第一个开始读
- 不要先重构 `PracticeView`
- 不要为了简历硬上微服务/K8s
- 不要只刷算法不做项目表达
- 不要只学项目不刷算法
- 不要连续三天不碰代码

## 12. 一句话

**先跑通，再读一条链路，再改一个小功能；算法每天碰，八股按周推，项目最后变成能讲的故事。**
