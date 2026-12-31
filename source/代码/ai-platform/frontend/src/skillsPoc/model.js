export const abilities = ['查看业务对象', '查询只读函数', '读取检查方案', '执行只读检查', '查阅证据', '检索知识库']
export const modes = ['只读', '允许提出变更建议']
export const checks = ['按指引自检', '核对覆盖与证据', '人工复核']
export const categories = ['监管核查', '自主探索', '制度解读', '证据溯源', '报告编制', '通用分析']
export const clone = data => JSON.parse(JSON.stringify(data))

const SCRIPT_EXT_RE = /\.(?:sh|bash|zsh|py|js|mjs|cjs|ts|bat|cmd|ps1|exe|dll|so|dylib|jar|rb|php|pl)$/i
const LOCAL_ABS_PATH_RE = /(?:file:\/\/\S+|(?:^|[\s("'=：:`])(?:[A-Za-z]:[\\/][^\s"'`)]+|\\\\[^\\\s/]+[\\/][^\s"'`)]+|~\/[^\s"'`)]+|\/(?:Users|home|root|private|var|tmp|etc|opt|Volumes|mnt|usr|Library|Applications|System|srv|proc|dev)\/[^\s"'`)]*))/im
const SECRET_RE = /(?:-----BEGIN [\w ]*PRIVATE KEY|\b(?:sk-[A-Za-z0-9_-]{10,}|gh[pousr]_[A-Za-z0-9_-]{12,}|AKIA[0-9A-Z]{16}|eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,})\b|\bBearer\s+[A-Za-z0-9._~+/=-]{8,}|(?:api[_-]?key|access[_-]?token|refresh[_-]?token|auth[_-]?token|client[_-]?secret|\btoken\b|\bpassword\b|\bpasswd\b|\bsecret\b|\bauthorization\b|密钥|密码|授权码|访问令牌)["']?\s*[:=：]\s*["']?[A-Za-z0-9._~+/=-]{4,}|https?:\/\/[^/\s:@]+:[^/\s@]+@)/i

export const isScriptReference = name => typeof name === 'string' && SCRIPT_EXT_RE.test(name.trim())

export function blank(code = '') {
  return {
    code,
    name: '',
    category: '',
    description: '',
    body: '',
    constraints: '',
    output: '',
    abilities: [],
    mode: modes[0],
    check: checks[0],
    references: [],
    files: [],
  }
}

export const examples = [
  {
    ...blank('regulatory-review'),
    name: '穿透式监管检查',
    category: '监管核查',
    description: '按已有方案、制度规则或明确监管口径核查业务，查看覆盖范围、命中结果和证据。',
    body: `## 1. 明确目标与核查范围
明确核查目标、期间和业务范围，读取当前获准使用的已发布检查方案。检查规则组合和数据范围是否满足请求，锁定方案及规则版本。

## 2. 执行必查项并核对覆盖
1. 按锁定方案执行适用规则中的全部必查项，按业务主键逐项核对结果去向与覆盖记录。
2. 对命中或冲突项按需查看业务对象关联路径、只读函数计算结果和制度条款，保留证据快照。
3. 区分一致、命中、归属冲突、缺证与不适用项，按实际范围、执行状态、风险线索、依据和未完成项汇报。`,
    constraints: '缺少可用方案时须说明限制，不能把临时探索当作已完成正式检查。没有批次记录或存在漏查时，不得声称“全部正常”。',
    output: '分列锁定方案与版本、核查范围与覆盖对账、规则命中与异常证据、缺证项及未完成范围。',
    abilities: abilities.slice(0, 5),
    mode: modes[0],
    check: checks[1],
  },
  {
    ...blank('exploratory-analysis'),
    name: '自主探索分析',
    category: '自主探索',
    description: '针对新的业务疑点、异常模式或待解释线索，自主设计调查方法，无需预设监管规则。',
    body: `## 1. 界定问题与可用数据
理解业务疑点，查看当前授权范围内的业务对象、属性、关联关系和可用只读计算口径。

## 2. 提出假设并验证反例
1. 提出可验证的调查假设，明确能够支持或反驳该假设的统计指标与对比维度。
2. 按口径筛选、分组、对比并主动寻找反例，根据中间结果调整下一步调查方向。
3. 保留关键证据和统计口径，严格区分已证实事实、可疑现象、其他合理解释与证据不足。
4. 说明当前数据无法验证的部分，并列出建议补充的业务资料。`,
    constraints: '不能仅凭统计相关性认定违规，也不能把临时筛选条件冒充为已发布的正式监管规则。不得擅自改变业务状态。',
    output: '分列调查发现（区分事实与推断）、支持与反驳证据、统计口径、未验证假设及待补充数据建议。',
    abilities: [abilities[0], abilities[1], abilities[4]],
    mode: modes[0],
    check: checks[0],
  },
]

export function propose(input, index = 0, retry = 0) {
  const task = String(input || '').trim()
  if (!task) throw Error('请先输入任务描述')
  const picked = examples[index] ? index : (/方案|规则|合规|必查|复核|制度/.test(task) ? 0 : 1)
  const template = clone(examples[picked])
  const variants = [
    {
      lead: '先确认时间窗口、业务对象范围与交付重点；存在实质歧义时先追问澄清，再按以下步骤推进。',
      suffix: '',
      outputPrefix: '先给出摘要结论，再',
    },
    {
      lead: '优先排查可能影响结论完整性的缺失字段与权限边界，锁定可核验依据后逐项回应疑点。',
      suffix: '- 对关键结论逐条标注单据或口径来源，缺少原件时单列待核实清单。',
      outputPrefix: '按“结论 → 证据明细 → 缺证限制”输出，并',
    },
    {
      lead: '拆解核心核验指标与对比基线，保留每一步筛选条件与业务主键，便于复盘与追问定位。',
      suffix: '- 区分已确认事实与待复核线索，不越权给出处置结论。',
      outputPrefix: '以结构化清单呈现关键指标、证据和待确认问题，同时',
    },
  ]
  const variant = variants[Math.abs(Number(retry) || 0) % variants.length]
  const head = task.split(/[，。！？；\n]/)[0].trim().slice(0, 26)
  const bodyParts = [
    '## 任务关注点\n围绕「' + task + '」开展工作。' + variant.lead,
    template.body,
  ]
  if (variant.suffix) bodyParts.push('## 补充要求\n' + variant.suffix)
  return {
    ...template,
    code: '',
    name: head || template.name,
    description: '当需要「' + task + '」时适用。' + template.description,
    body: bodyParts.join('\n\n'),
    output: variant.outputPrefix + template.output,
  }
}

export function simulate(data, input) {
  const question = String(input || '').trim()
  if (!question) throw Error('请输入测试任务')
  const absent = missing(data)
  const abilityLine = data.abilities?.length ? data.abilities.join('、') : '基础对话指引'
  const stageLine = data.check === checks[1]
    ? '1. 执行步骤：检索适用检查方案与规则版本，按主键核对覆盖记录与异常证据。'
    : '1. 执行步骤：查看授权业务对象与统计口径，提出可验证假设并记录筛选边界。'
  const refLine = data.references?.length
    ? `3. 参考资料：共 ${data.references.length} 份（${data.references.join('、')}）${absent.length ? `，其中缺少原件：${absent.join('、')}` : ''}。`
    : '3. 参考资料：无。'
  return [
    `选用技能：《${data.name || '未命名技能'}》（${data.code || '未分配编码'}${data.category ? ' · ' + data.category : ''}）`,
    `输入任务：${question}`,
    '',
    stageLine,
    `2. 能力与边界：${abilityLine}（${data.mode} · ${data.check}）。`,
    refLine,
    `4. 交付结构：${data.output || '按工作指引输出分析过程、依据与未完成项。'}`,
    `5. 约束条件：${data.constraints || '在获准范围内只读作答。'}`,
  ].join('\n')
}

export function nextCode(rows = []) {
  let n = 1
  const codes = new Set(rows.map(r => String(r.code || '').toLowerCase()))
  while (codes.has('skill-' + n)) n++
  return 'skill-' + n
}

export function codeIssue(code, rows = []) {
  if (typeof code !== 'string' || !/^[a-z0-9][a-z0-9_-]{0,63}$/i.test(code)) {
    return '编码须以字母或数字开头，限 64 位字母、数字、短横线或下划线'
  }
  if (rows.some(r => r.code.toLowerCase() === code.toLowerCase())) {
    return '编码已存在，请更换新编码'
  }
  return ''
}

export function checkText(text) {
  const str = String(text ?? '')
  if (/[\u0000\uFFFD]/.test(str)) throw Error('内容须为 UTF-8 文本')
  if (LOCAL_ABS_PATH_RE.test(str)) throw Error('请移除本机绝对路径，改用相对路径引用')
  if (SECRET_RE.test(str)) throw Error('检测到疑似密钥、令牌或账号授权信息，请移除后重试')
}

export function checkReference(name) {
  if (typeof name !== 'string' || !name.trim() || name.length > 180 ||
      name.split('/').some(part => !part || part === '.' || part === '..') || /[\\:*?"<>|\r\n]/.test(name)) {
    throw Error('参考资料请填写相对路径，如 references/检查口径.md')
  }
  checkText(name)
}

export function validate(data) {
  if (!data || typeof data !== 'object') throw Error('技能数据格式无效')
  const issue = codeIssue(data.code)
  if (issue) throw Error(issue)
  const requiredFields = {
    name: '技能名称',
    description: '适用描述',
    body: '工作指引',
  }
  for (const [field, label] of Object.entries(requiredFields)) {
    if (typeof data[field] !== 'string' || !data[field].trim()) throw Error('请填写' + label)
    checkText(data[field])
  }
  for (const [field, label] of Object.entries({ category: '技能分类', constraints: '工作约束', output: '输出要求' })) {
    if (data[field] !== undefined && typeof data[field] !== 'string') throw Error(label + '格式无效')
    if (typeof data[field] === 'string' && data[field].length > 80 && field === 'category') {
      throw Error('技能分类请控制在 80 字以内')
    }
    checkText(data[field] || '')
  }
  if (!modes.includes(data.mode) || !checks.includes(data.check) ||
      !Array.isArray(data.abilities) || data.abilities.some(v => !abilities.includes(v))) {
    throw Error('通用能力、读写限制或验收策略包含不受支持的选项')
  }
  if (!Array.isArray(data.references) || new Set(data.references).size !== data.references.length) {
    throw Error('参考资料应为不重复的相对路径列表')
  }
  data.references.forEach(checkReference)
  if (!Array.isArray(data.files)) throw Error('附件原件列表格式无效')
  const seenFiles = new Set()
  for (const file of data.files) {
    if (!file || typeof file.name !== 'string' || typeof file.content !== 'string') {
      throw Error('附件原件格式不完整')
    }
    if (isScriptReference(file.name)) {
      throw Error('不支持导入或执行脚本原件，仅支持 .md 或 .txt 文本')
    }
    if (seenFiles.has(file.name)) throw Error('存在重复的附件原件：' + file.name)
    seenFiles.add(file.name)
    if (!data.references.includes(file.name) || !/\.(md|txt)$/i.test(file.name) || !file.content.trim()) {
      throw Error('附件原件仅支持与参考引用对应的非空 .md 或 .txt 文本')
    }
    checkText(file.content)
  }
}

export const latest = row => row?.versions?.at(-1) || null
export const current = row => row.draft || latest(row)?.data
export const missing = data => (data?.references || []).filter(name => !(data?.files || []).some(f => f.name === name))

export function storageKey(username = 'guest', origin = globalThis.location?.origin || 'local') {
  return `skills.poc.v1.${encodeURIComponent(origin || 'local')}.${encodeURIComponent(username || 'guest')}`
}

export const legacyStorageKey = (username = 'guest') => 'skills.poc.v1.' + encodeURIComponent(username || 'guest')

export function bindingStorageKey(username = 'guest', origin = globalThis.location?.origin || 'local') {
  return `skills.poc.bindings.v1.${encodeURIComponent(origin || 'local')}.${encodeURIComponent(username || 'guest')}`
}

function normalizeSkill(code, item) {
  const base = blank(code)
  return {
    ...base,
    ...item,
    code: item?.code || code,
    category: typeof item?.category === 'string' ? item.category : '',
    abilities: Array.isArray(item?.abilities) ? item.abilities.filter(a => abilities.includes(a)) : [],
    references: Array.isArray(item?.references) ? [...item.references] : [],
    files: Array.isArray(item?.files) ? item.files.map(f => ({ name: f.name, content: f.content })) : [],
  }
}

export function loadLibrary(raw) {
  if (raw === null || raw === undefined || raw === '') {
    return examples.map(data => ({
      code: data.code,
      draft: null,
      disabled: false,
      versions: [{ version: 1, data: clone(data), time: '初始版本' }],
    }))
  }
  const stored = JSON.parse(raw)
  if (!stored || stored.schema !== 1 || !Array.isArray(stored.rows)) {
    throw Error('无法识别技能库数据结构版本')
  }
  return stored.rows.map(row => {
    if (!row || typeof row.code !== 'string' || !Array.isArray(row.versions)) {
      throw Error('技能记录结构不完整')
    }
    const versions = row.versions.map((item, idx) => ({
      version: item.version || idx + 1,
      time: (item.time && !/内置/.test(item.time)) ? item.time : '初始版本',
      data: normalizeSkill(row.code, item.data),
    }))
    const draft = row.draft ? normalizeSkill(row.code, row.draft) : null
    if (!draft && !versions.length) throw Error('技能记录缺少草稿与版本快照')
    const active = draft || versions.at(-1).data
    if (active.code !== row.code) throw Error('技能编码与记录不一致')
    return {
      code: row.code,
      draft,
      disabled: !!row.disabled,
      versions,
    }
  })
}

export function readStoredLibrary(storage, username = 'guest', origin = globalThis.location?.origin || 'local') {
  const key = storageKey(username, origin)
  const raw = storage.getItem(key)
  if (raw !== null && raw !== '') {
    const rows = loadLibrary(raw)
    const parsed = JSON.parse(raw)
    return { key, raw, legacyRaw: null, rows, selected: parsed?.selected || rows[0]?.code || '' }
  }
  const legacyKey = legacyStorageKey(username)
  const legacyRaw = legacyKey !== key ? storage.getItem(legacyKey) : null
  if (legacyRaw !== null && legacyRaw !== '') {
    const rows = loadLibrary(legacyRaw)
    const parsed = JSON.parse(legacyRaw)
    return { key, raw, legacyRaw, rows, selected: parsed?.selected || rows[0]?.code || '' }
  }
  const rows = loadLibrary(null)
  return { key, raw, legacyRaw: null, rows, selected: rows[0]?.code || '' }
}

export function loadBindingCounts(storage, username = 'guest', origin = globalThis.location?.origin || 'local') {
  try {
    const raw = storage?.getItem(bindingStorageKey(username, origin))
    if (!raw) return {}
    const parsed = JSON.parse(raw)
    const map = parsed?.agents && typeof parsed.agents === 'object' ? parsed.agents : parsed
    if (!map || typeof map !== 'object') return {}
    const counts = {}
    for (const list of Object.values(map)) {
      if (!Array.isArray(list)) continue
      for (const entry of list) {
        const code = typeof entry === 'string' ? entry : entry?.code
        if (code) counts[code] = (counts[code] || 0) + 1
      }
    }
    return counts
  } catch {
    return {}
  }
}

export function commit({ storage, key, raw, legacyRaw = null, level, action, code, data }) {
  if (!['save', 'publish', 'toggle', 'discardDraft'].includes(action)) throw Error('不支持的保存操作')
  const requiredLevel = ['save', 'discardDraft'].includes(action) ? 1 : 2
  if (level < requiredLevel) throw Error('当前权限不允许此操作')
  if (storage.getItem(key) !== raw) {
    throw Error('技能库已在其他标签页更新，请先导出备份后刷新页面')
  }
  const baseRaw = (raw !== null && raw !== '') ? raw : legacyRaw
  const rows = loadLibrary(baseRaw)
  const row = code ? rows.find(r => r.code === code) : null
  if (code && !row) throw Error('未找到对应技能记录，请刷新后重试')

  let targetCode = code
  if (action === 'toggle') {
    if (!row?.versions.length) throw Error('仅已发布的技能支持停用或启用')
    row.disabled = !row.disabled
  } else if (action === 'discardDraft') {
    if (!row?.versions.length || !row.draft) throw Error('当前没有可丢弃的草稿')
    if (row.disabled) throw Error('技能已停用，请先启用后再操作')
    row.draft = null
  } else {
    validate(data)
    if (row && row.code !== data.code) throw Error('已创建技能的编码不可更改')
    if (!row) {
      const issue = codeIssue(data.code, rows)
      if (issue) throw Error(issue)
    }
    const target = row || { code: data.code, draft: null, disabled: false, versions: [] }
    if (target.disabled) throw Error('该技能已停用，请先启用后再编辑或发布')
    if (action === 'publish') {
      target.versions.push({
        version: target.versions.length + 1,
        data: clone(data),
        time: new Date().toLocaleString('zh-CN', { hour12: false }),
      })
      target.draft = null
    } else {
      target.draft = clone(data)
    }
    if (!row) rows.unshift(target)
    targetCode = target.code
  }

  const next = JSON.stringify({ schema: 1, rows, selected: targetCode })
  try {
    storage.setItem(key, next)
  } catch (e) {
    throw Error(e?.name === 'QuotaExceededError' ? '存储空间不足，请精简附件原件或导出备份' : '无法写入存储，请检查浏览器权限')
  }
  return { rows, raw: next, legacyRaw: null }
}
