# AI 拍照搜题评测

这是一个**小样本、可复现**的端到端评测，不是模型 benchmark。

## 指标

- **JSON 成功率**：`recognized=true` 且 `content`、`answer` 非空
- **答案准确率**：单选比较字母；填空/大题比较数值、分数、π
- **P50/P95 延迟**：客户端到 `/api/ai/photo-search` 的完整耗时
- **失败样本**：记录题号、模型答案、错误

## 数据集

- 10 道题：7 道填空 + 3 道大题
- 题干从题库 API 读取，脚本生成白底题目图片
- 不是真实拍照，清晰度/光照/倾斜都没有覆盖
- 因此 100% 只是**合成图基线**，不能当真实识别准确率

## 运行

```bash
cd "/f/the first ai program/kaoyan-math-platform"

# 1. 从题库生成 cases.json（会调用登录接口）
python scripts/ai-eval/build_cases.py --ids "14,15,16,17,18,19,20,24,25,26" \
  --output scripts/ai-eval/cases.json

# 2. 跑评测（会消耗 AI 每日配额）
python scripts/ai-eval/run_eval.py \
  --cases scripts/ai-eval/cases.json \
  --report scripts/ai-eval/report.json
```

> 每天 AI 配额 20 次，跑 10 条会消耗 10 次。建议用独立测试账号。

## 当前结果（2026-10-21）

| 指标 | 结果 |
|---|---:|
| 样本数 | 10 |
| JSON 成功率 | **100%** |
| 答案准确率 | **100%** |
| P50 延迟 | 2293 ms |
| P95 延迟 | 3708 ms |

样本：

- 14～20：填空
- 24～26：大题

## 这个评测能证明什么

- 拍照 → vision → JSON → 答案 → 返回的链路可用
- 结构化输出的基本稳定性
- 延迟量级

## 这个评测不能证明什么

- 真实拍照的识别准确率
- 手写体、倾斜、反光、模糊图片
- 不同题型/知识点的分布
- Prompt 版本之间的优劣
- 答案的语义等价（只做了数值/字母归一）

## 下一步

1. 扩到 30～50 张**真实拍照**，人工标注答案
2. 记录每类的失败原因：识别错、公式错、答案错、JSON 坏
3. 做 Prompt A/B 对比
4. 把指标写进简历前，注明“合成图小样本”

## 文件

- `build_cases.py`：从题库生成 cases
- `run_eval.py`：生成图片、调接口、算指标
- `recompute_eval.py`：只重算答案匹配，不重复调模型
- `cases.json` / `report.json`：当前结果（10 条：填空 + 大题）
