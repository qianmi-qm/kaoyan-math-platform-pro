import { describe, expect, it } from 'vitest'
import { renderAnswer, renderMath } from './math.js'

/**
 * renderMath 是唯一把"后端/AI 返回的字符串"变成 HTML 的地方，
 * 一旦被绕过就是存储型 XSS。这里除了验证公式渲染，重点是验证消毒没失效。
 */
describe('renderMath', () => {
  it('空值返回空字符串', () => {
    expect(renderMath('')).toBe('')
    expect(renderMath(null)).toBe('')
  })

  it('行内公式 $...$ 渲染为 KaTeX', () => {
    const html = renderMath('已知 $x^2$ 求导')
    expect(html).toContain('katex')
    expect(html).toContain('已知')
  })

  it('行间公式 $$...$$ 渲染为块级', () => {
    const html = renderMath('$$\\frac{1}{2}$$')
    expect(html).toContain('katex-display')
  })

  it('AI 输出的 \\(...\\) 行内公式也能渲染', () => {
    const html = renderMath('极限为 \\(\\frac{1}{2}\\)')
    expect(html).toContain('katex')
    expect(html).not.toContain('\\(')
  })

  it('AI 输出的 \\[...\\] 行间公式渲染为块级', () => {
    const html = renderMath('\\[\n1-\\cos x=2\\sin^2\\frac{x}{2}.\n\\]')
    expect(html).toContain('katex-display')
  })

  it('非法公式不让整页崩掉', () => {
    expect(() => renderMath('$\\frac{1}{$')).not.toThrow()
  })

  it('普通文本原样保留', () => {
    expect(renderMath('求极限')).toBe('求极限')
  })

  it('剥离脚本标签', () => {
    const html = renderMath('<script>alert(1)</script>')
    expect(html).not.toContain('<script')
  })

  it('HTML 被转义成纯文本，不会生成可执行的 img 标签', () => {
    const html = renderMath('<img src=x onerror="alert(1)">')
    // 输出里允许出现 "onerror" 这几个字，但它必须是被转义后的文本，
    // 不能是真实标签属性
    expect(html).not.toContain('<img')
    expect(html).toContain('&lt;img')
  })

  it('文本里的 & < > 会被转义而不是当标签解析', () => {
    const html = renderMath('a < b & c > d')
    expect(html).not.toContain('<b')
    expect(html).toContain('&amp;')
  })

  it('markdown 模式在 DOMPurify 之前渲染加粗与换行，且不破坏公式块', () => {
    const html = renderMath('**步骤 1**\n计算 $$\\frac{1}{2}$$\n<img src=x onerror=alert(1)>', { markdown: true })
    expect(html).toContain('<strong>步骤 1</strong>')
    expect(html).toContain('<br>')
    expect(html).toContain('katex-display')
    expect(html).not.toContain('<img')
  })

  it('renderAnswer 不对已有 $ 的答案二次包裹，裸 LaTeX 自动补 $', () => {
    const wrapped = renderAnswer('$\\frac{1}{2}$')
    expect(wrapped).toContain('katex')
    expect(wrapped).not.toContain('katex-display')

    const bare = renderAnswer('\\frac{1}{2}')
    expect(bare).toContain('katex')

    const cn = renderAnswer('收敛')
    expect(cn).toBe('收敛')
  })
})
