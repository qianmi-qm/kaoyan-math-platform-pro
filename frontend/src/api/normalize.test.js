import { describe, expect, it } from 'vitest'
import {
  flattenKnowledgePoints,
  normalizeImportResult,
  normalizePracticeRecord,
  normalizeQuestionPage,
  normalizeReport,
  normalizeReviewStats,
  normalizeReviewTask,
  parseOptions,
} from './normalize.js'

/**
 * 这一层是"后端契约 → 页面结构"的唯一转换点。
 * 后端字段改名时，改动应该只发生在这里，页面不该跟着改；
 * 所以这里的测试重点是：两种命名都认、缺字段不炸。
 */
describe('parseOptions', () => {
  it('数组原样返回', () => {
    expect(parseOptions(['A', 'B'])).toEqual(['A', 'B'])
  })

  it('JSON 字符串解析为数组', () => {
    expect(parseOptions('["A","B"]')).toEqual(['A', 'B'])
  })

  it('非法 JSON 与空值都降级为 null', () => {
    expect(parseOptions('A.B.C')).toBeNull()
    expect(parseOptions('{"a":1}')).toBeNull()
    expect(parseOptions('')).toBeNull()
    expect(parseOptions(null)).toBeNull()
  })
})

describe('normalizeQuestionPage', () => {
  it('兼容 list 与 records 两种字段名', () => {
    expect(normalizeQuestionPage({ list: [{ id: 1 }] }).records).toHaveLength(1)
    expect(normalizeQuestionPage({ records: [{ id: 2 }] }).records).toHaveLength(1)
  })

  it('数字类型转成枚举名并补中文标签', () => {
    const [row] = normalizeQuestionPage({ list: [{ type: 1, difficulty: 3 }] }).records
    expect(row.type).toBe('SINGLE')
    expect(row.typeLabel).toBe('单选')
    expect(row.difficultyLabel).toBe('难')
  })

  it('后端已给枚举名时保持原样，不清空标签', () => {
    const [row] = normalizeQuestionPage({ list: [{ type: 'FILL', typeLabel: '填空' }] }).records
    expect(row.type).toBe('FILL')
    expect(row.typeLabel).toBe('填空')
  })

  it('数据为空时不抛异常', () => {
    expect(normalizeQuestionPage(null).records).toEqual([])
  })
})

describe('flattenKnowledgePoints', () => {
  it('树结构按层级铺平', () => {
    const flat = flattenKnowledgePoints([
      { id: 1, name: '高等数学', children: [{ id: 2, name: '极限' }] },
    ])
    expect(flat).toHaveLength(2)
    // 节点其它字段（含 children）原样保留，这里只断言层级相关字段
    expect(flat[0]).toMatchObject({ id: 1, name: '高等数学', level: 1, parentId: null })
    expect(flat[1]).toMatchObject({ id: 2, name: '极限', level: 2, parentId: null })
  })

  it('已经是扁平结构（带 level）时原样返回', () => {
    const input = [{ id: 1, name: '极限', level: 1 }]
    expect(flattenKnowledgePoints(input)).toBe(input)
  })

  it('非数组返回空数组', () => {
    expect(flattenKnowledgePoints(null)).toEqual([])
  })
})

describe('normalizePracticeRecord', () => {
  it('isCorrect 与 correct 两种字段都能识别', () => {
    expect(normalizePracticeRecord({ isCorrect: true }).correct).toBe(true)
    expect(normalizePracticeRecord({ correct: false }).correct).toBe(false)
  })

  it('未判定时为 null，而不是默认算错', () => {
    expect(normalizePracticeRecord({ id: 1 }).correct).toBeNull()
  })
})

describe('normalizeReport', () => {
  it('知识点掌握度缺 name 时用 kpName 兜底', () => {
    const report = normalizeReport({ kpMastery: [{ kpName: '极限', mastery: 60 }] })
    expect(report.kpMastery[0].kpName).toBe('极限')
  })

  it('后端未给总体掌握度时按知识点平均计算', () => {
    const report = normalizeReport({ kpMastery: [{ mastery: 40 }, { mastery: 80 }] })
    expect(report.avgMastery).toBe(60)
  })

  it('后端给了总体掌握度就以后端为准', () => {
    const report = normalizeReport({ overallMastery: 72, kpMastery: [{ mastery: 10 }] })
    expect(report.avgMastery).toBe(72)
  })

  it('没有知识点时平均分为 0，不出现 NaN', () => {
    expect(normalizeReport({}).avgMastery).toBe(0)
  })
})

describe('normalizeReviewTask', () => {
  it('reviewId 映射为页面用的 id，并带出题干预览', () => {
    const task = normalizeReviewTask({ reviewId: 9, content: '求极限' })
    expect(task.id).toBe(9)
    expect(task.questionPreview).toBe('求极限')
  })
})

describe('normalizeReviewStats', () => {
  it('byStage 转成 stageCounts，缺完成数时补 0', () => {
    const stats = normalizeReviewStats({ byStage: [{ stage: 1, count: 3 }] })
    expect(stats.stageCounts).toHaveLength(1)
    expect(stats.completedTotal).toBe(0)
  })
})

describe('normalizeImportResult', () => {
  it('后端返回 total 时按新结构透传', () => {
    const raw = { total: 10, success: 8 }
    expect(normalizeImportResult(raw)).toBe(raw)
  })

  it('旧结构 totalRows/imported 转换并映射失败行', () => {
    const result = normalizeImportResult({
      totalRows: 5,
      imported: 3,
      duplicated: 1,
      failed: 1,
      failures: [{ rowIndex: 7, reason: '题干为空' }],
    })
    expect(result).toEqual({
      total: 5,
      success: 3,
      duplicate: 1,
      failed: 1,
      failedRows: [{ row: 7, reason: '题干为空' }],
    })
  })
})
