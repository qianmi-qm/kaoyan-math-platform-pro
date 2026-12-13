import DOMPurify from 'dompurify'
import katex from 'katex'

// 将文本中的 $$...$$ 替换为 KaTeX 渲染的 HTML
// 支持行内 $...$ 和行间 $$...$$；markdown=true 时在 DOMPurify 之前安全处理换行与加粗，
// 且先用占位符隔离公式块，避免破坏 KaTeX 内部的 HTML/换行结构。
export function renderMath(text, { markdown = false } = {}) {
  if (!text) return ''
  let html = escapeHtml(text)
  // AI 模型习惯用 LaTeX 的 \(...\) 与 \[...\] 包裹公式，而站内只支持 $ / $$
  // 不先归一化的话，整段公式会以 \( \frac{1}{2} \) 这样的源码形式直接显示出来
  html = html
    .replace(/\\\[([\s\S]+?)\\\]/g, (_, expr) => `$$${expr}$$`)
    .replace(/\\\(([\s\S]+?)\\\)/g, (_, expr) => `$${expr}$`)

  const mathBlocks = []
  const stash = (rendered) => {
    const idx = mathBlocks.length
    mathBlocks.push(rendered)
    return `\u0000MATH_${idx}\u0000`
  }

  // 行间公式 $$...$$
  html = html.replace(/\$\$([^$]+?)\$\$/g, (_, expr) => {
    try {
      return stash('<div class="my-2 text-center">' + katex.renderToString(unescapeHtml(expr), { displayMode: true, throwOnError: false }) + '</div>')
    } catch {
      return stash('<code class="text-red-500">公式错误</code>')
    }
  })
  // 行内公式 $...$
  html = html.replace(/\$([^$\n]+?)\$/g, (_, expr) => {
    try {
      return stash(katex.renderToString(unescapeHtml(expr), { displayMode: false, throwOnError: false }))
    } catch {
      return stash('<code class="text-red-500">公式错误</code>')
    }
  })

  if (markdown) {
    html = html
      .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
      .replace(/\n/g, '<br>')
  }

  html = html.replace(/\u0000MATH_(\d+)\u0000/g, (_, idx) => mathBlocks[Number(idx)] || '')

  return DOMPurify.sanitize(html, {
    USE_PROFILES: { html: true, mathMl: true, svg: true, svgFilters: true },
  })
}

/**
 * 渲染标准答案：已带定界符（$/\(/\[）直接渲染；仅对不含中文的裸 LaTeX 命令补 $...$，
 * 避免对已有 $ 的答案做二次包裹把行内公式变成 $$ 块级或弄坏混排文本。
 */
export function renderAnswer(text) {
  if (!text) return ''
  const raw = String(text).trim()
  if (!raw) return ''
  if (raw.includes('$') || raw.includes('\\(') || raw.includes('\\[')) {
    return renderMath(raw)
  }
  if (/\\[a-zA-Z]+/.test(raw) && !/[\u4e00-\u9fa5]/.test(raw)) {
    return renderMath(`$${raw}$`)
  }
  return renderMath(raw)
}

function escapeHtml(s) {
  return s
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}
function unescapeHtml(s) {
  return s
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
}
