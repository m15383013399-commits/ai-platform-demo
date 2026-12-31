import MarkdownIt from 'markdown-it'
import { parse, stringify } from 'yaml'
import { blank, checkText, isScriptReference, validate } from './model.js'

const md = new MarkdownIt({ html: false, breaks: true })
md.renderer.rules.link_open = () => '<span class="md-ref-link">'
md.renderer.rules.link_close = () => '</span>'
md.renderer.rules.image = (tokens, i) => md.utils.escapeHtml(tokens[i].content)

export const render = text => md.render(String(text || ''))

const FORBIDDEN_META_KEY_RE = /^(?:api[_-]?key|access[_-]?token|refresh[_-]?token|auth[_-]?token|client[_-]?secret|token|secret|password|passwd|authorization|credentials?|account(?:_auth)?|密钥|密码|授权码)$/i
const SCRIPT_META_KEY_RE = /^(?:scripts?|hooks?|commands?|exec|run)$/i

// 技能文件包含 YAML 和正文，附件原件独立限额。
const SKILL_LIMIT = 1024 * 1024
function checkSkillSize(bytes) {
  if (bytes > SKILL_LIMIT) throw Error('SKILL.md 大小不能超过 1 MB，请精简内容或将长文拆为参考资料')
}

export function linkedFiles(body) {
  const paths = new Set()
  for (const line of md.parse(String(body || ''), {})) {
    for (const token of line.children || []) {
      if (!['link_open', 'image'].includes(token.type)) continue
      const rawAttr = token.attrGet(token.type === 'image' ? 'src' : 'href') || ''
      const cleanPath = rawAttr.split(/[?#]/)[0].trim()
      if (cleanPath && !/^(?:[a-z][a-z0-9+.-]*:|\/\/|#)/i.test(cleanPath)) {
        let decoded
        try {
          decoded = decodeURIComponent(cleanPath)
        } catch {
          throw Error('正文中存在无效编码的参考资料路径：' + cleanPath)
        }
        const normalized = decoded.replace(/^\.\//, '')
        if (normalized) paths.add(normalized)
      }
    }
  }
  return [...paths]
}

export function withLinks(data) {
  const currentRefs = Array.isArray(data.references) ? data.references : []
  return {
    ...data,
    references: [...new Set([...currentRefs, ...linkedFiles(data.body)])],
  }
}

export function parseSkillWithNotes(text, fallback = 'skill-1') {
  const source = String(text ?? '').replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n')
  if (!source.trim()) throw Error('文件内容为空')
  checkText(source)

  const match = /^---[ \t]*\n([\s\S]*?)\n---[ \t]*(?:\n|$)/.exec(source)
  if (!match) {
    throw Error('请使用两行 --- 包围 YAML 文件头，填写 name 与 description，正文编写工作指引')
  }
  let meta
  try {
    // 仅用文本、列表和映射，保留纯数字编码的前导零和长整数精度。
    meta = parse(match[1], { schema: 'failsafe', maxAliasCount: 0, logLevel: 'error' })
  } catch {
    throw Error('YAML 文件头格式有误，请检查缩进、冒号空格或重复字段')
  }
  if (!meta || typeof meta !== 'object' || Array.isArray(meta)) {
    throw Error('文件头格式无效')
  }

  const notes = []
  const ignoredKeys = []
  let hasScriptMeta = false

  for (const key of Object.keys(meta)) {
    if (FORBIDDEN_META_KEY_RE.test(key)) {
      throw Error(`文件头包含不允许的密钥或账号授权字段（${key}），请移除后重试`)
    }
    if (SCRIPT_META_KEY_RE.test(key)) {
      hasScriptMeta = true
      continue
    }
  }

  const data = blank(fallback)
  const supportedKeys = new Set([...Object.keys(data), 'when', '适用描述', 'title'])
  for (const key of Object.keys(meta)) {
    if (SCRIPT_META_KEY_RE.test(key)) continue
    if (!supportedKeys.has(key) || key === 'files' || key === 'body') {
      if (key !== 'files' && key !== 'body') ignoredKeys.push(key)
      continue
    }
    if (Object.hasOwn(data, key) && meta[key] !== undefined && meta[key] !== null) {
      data[key] = meta[key]
    }
  }

  if (!data.description && typeof (meta.when || meta['适用描述']) === 'string') {
    data.description = meta.when || meta['适用描述']
  }

  if (!Object.hasOwn(meta, 'code') && typeof meta.name === 'string' && /^[a-z0-9][a-z0-9_-]{0,63}$/i.test(meta.name)) {
    data.code = meta.name
    if (typeof meta.title === 'string' && meta.title.trim()) {
      data.name = meta.title.trim()
    }
  }

  data.body = source.slice(match[0].length).replace(/^\n/, '').replace(/\n$/, '')
  validate(data)
  const result = withLinks(data)
  validate(result)

  const scriptRefs = result.references.filter(isScriptReference)
  if (hasScriptMeta || scriptRefs.length) {
    notes.push(
      scriptRefs.length
        ? `含脚本引用（${scriptRefs.join('、')}）：仅保留路径引用，不导入可执行原件且不会运行脚本。`
        : '已忽略文件头脚本声明，不会运行上传脚本。',
    )
  }
  if (ignoredKeys.length) {
    notes.push(`已忽略未使用的扩展字段：${ignoredKeys.join('、')}。`)
  }

  return { data: result, notes }
}

export function parseSkill(text, fallback = 'skill-1') {
  return parseSkillWithNotes(text, fallback).data
}

export function serializeSkill(data) {
  const clean = withLinks(data)
  validate(clean)
  const meta = {}
  for (const field of Object.keys(blank())) {
    if (['body', 'files'].includes(field)) continue
    if (field === 'category' && !clean.category) continue
    meta[field] = clean[field]
  }
  const text = '---\n' + stringify(meta, { lineWidth: 0 }) + '---\n\n' + clean.body + '\n'
  checkSkillSize(new TextEncoder().encode(text).byteLength)
  return text
}

export async function readText(file, skill = false) {
  if (!file || typeof file.name !== 'string') throw Error('请选择文件')
  if (!skill && isScriptReference(file.name)) {
    throw Error('不支持导入或运行脚本文件，参考原件仅支持 .md 或 .txt 文本')
  }
  if (!(skill ? /\.md$/i : /\.(md|txt)$/i).test(file.name)) {
    throw Error(skill ? '请选择 .md 格式的技能文件' : '参考原件仅支持 .md 或 .txt 文本')
  }
  if (skill) checkSkillSize(file.size)
  else if (file.size > 256 * 1024) throw Error('单份参考资料不能超过 256 KB')
  let text
  try {
    text = new TextDecoder('utf-8', { fatal: true }).decode(await file.arrayBuffer())
  } catch {
    throw Error('文件不是有效的 UTF-8 文本')
  }
  if (!text.trim()) throw Error('文件内容为空')
  checkText(text)
  return text
}

export function download(name, text) {
  const blob = new Blob([text], { type: 'text/markdown;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = name
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(url), 60000)
}
