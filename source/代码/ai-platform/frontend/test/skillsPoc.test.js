import test from 'node:test'
import assert from 'node:assert/strict'
import {
  abilities,
  blank,
  checks,
  clone,
  codeIssue,
  commit,
  current,
  examples,
  latest,
  legacyStorageKey,
  loadLibrary,
  missing,
  modes,
  nextCode,
  propose,
  readStoredLibrary,
  simulate,
  storageKey,
  validate,
} from '../src/skillsPoc/model.js'
import {
  linkedFiles,
  parseSkill,
  parseSkillWithNotes,
  readText,
  render,
  serializeSkill,
  withLinks,
} from '../src/skillsPoc/markdown.js'

function createMemoryStorage(initial = {}, { failOnSet = null } = {}) {
  const map = new Map(Object.entries(initial))
  return {
    getItem: k => (map.has(k) ? map.get(k) : null),
    setItem: (k, v) => {
      if (failOnSet) throw failOnSet
      map.set(k, String(v))
    },
    dump: () => Object.fromEntries(map),
  }
}

test('初始加载默认提供穿透式监管检查与自主探索分析两份已发布模板', () => {
  const rows = loadLibrary(null)
  assert.equal(rows.length, 2)
  assert.deepEqual(rows.map(r => r.code), ['regulatory-review', 'exploratory-analysis'])
  for (const row of rows) {
    assert.equal(row.disabled, false)
    assert.equal(row.draft, null)
    assert.equal(row.versions.length, 1)
    assert.doesNotThrow(() => validate(current(row)))
  }
})

test('手工创建草稿、发布快照隔离、恢复已发布与停用历史保留', () => {
  const storage = createMemoryStorage()
  const init = readStoredLibrary(storage, 'alice', 'http://127.0.0.1:5173')
  const custom = {
    ...blank(nextCode(init.rows)),
    name: '采购合同付款复核',
    category: '监管核查',
    description: '核查合同与订单付款一致性及证据链。',
    body: '## 步骤\n1. 查看合同与结算单据\n2. 核对 [口径说明](references/付款口径.md)',
    constraints: '缺证时单独列出，不得宣称全部正常。',
    output: '输出范围、异常与缺证清单。',
    abilities: [abilities[0], abilities[2], abilities[4]],
    mode: modes[0],
    check: checks[1],
    references: ['references/付款口径.md'],
    files: [{ name: 'references/付款口径.md', content: '# 付款口径\n按订单累计核对。' }],
  }

  let state = commit({
    storage,
    key: init.key,
    raw: init.raw,
    level: 1,
    action: 'save',
    code: '',
    data: custom,
  })
  let created = state.rows.find(r => r.code === 'skill-1')
  assert.ok(created)
  assert.equal(created.versions.length, 0)
  assert.equal(created.draft.name, '采购合同付款复核')

  const reloaded = readStoredLibrary(storage, 'alice', 'http://127.0.0.1:5173')
  assert.equal(reloaded.selected, 'skill-1')
  assert.equal(current(reloaded.rows[0]).files.length, 1)

  state = commit({
    storage,
    key: init.key,
    raw: state.raw,
    level: 2,
    action: 'publish',
    code: 'skill-1',
    data: custom,
  })
  created = state.rows.find(r => r.code === 'skill-1')
  assert.equal(created.versions.length, 1)
  assert.equal(created.draft, null)

  const editedDraft = { ...custom, name: '采购合同付款复核（草稿修订）', body: custom.body + '\n3. 补充供应商核查' }
  state = commit({
    storage,
    key: init.key,
    raw: state.raw,
    level: 1,
    action: 'save',
    code: 'skill-1',
    data: editedDraft,
  })
  created = state.rows.find(r => r.code === 'skill-1')
  assert.equal(latest(created).data.name, '采购合同付款复核')
  assert.equal(current(created).name, '采购合同付款复核（草稿修订）')

  state = commit({
    storage,
    key: init.key,
    raw: state.raw,
    level: 1,
    action: 'discardDraft',
    code: 'skill-1',
  })
  created = state.rows.find(r => r.code === 'skill-1')
  assert.equal(created.draft, null)
  assert.equal(current(created).name, '采购合同付款复核')

  state = commit({
    storage,
    key: init.key,
    raw: state.raw,
    level: 2,
    action: 'toggle',
    code: 'skill-1',
  })
  created = state.rows.find(r => r.code === 'skill-1')
  assert.equal(created.disabled, true)
  assert.equal(created.versions.length, 1)
  assert.throws(
    () => commit({ storage, key: init.key, raw: state.raw, level: 2, action: 'save', code: 'skill-1', data: editedDraft }),
    /已停用/,
  )
})

test('导出再导入 SKILL.md 主要字段与附件引用一致，原件分离且冲突不覆盖', () => {
  const rows = loadLibrary(null)
  const source = {
    ...clone(examples[0]),
    body: examples[0].body + '\n\n参考规范见 [制度摘录](docs/采购制度.md) 与 https://example.com/spec 。',
    references: ['references/核查底稿.txt'],
    files: [{ name: 'references/核查底稿.txt', content: '底稿字段说明' }],
  }

  const mdText = serializeSkill(source)
  assert.doesNotMatch(mdText, /底稿字段说明/)

  const parsed = parseSkillWithNotes(mdText, nextCode(rows))
  assert.equal(parsed.data.code, 'regulatory-review')
  assert.equal(parsed.data.name, source.name)
  assert.equal(parsed.data.category, source.category)
  assert.equal(parsed.data.description, source.description)
  assert.equal(parsed.data.constraints, source.constraints)
  assert.equal(parsed.data.output, source.output)
  assert.deepEqual(parsed.data.abilities, source.abilities)
  assert.equal(parsed.data.mode, source.mode)
  assert.equal(parsed.data.check, source.check)
  assert.deepEqual(parsed.data.references, ['references/核查底稿.txt', 'docs/采购制度.md'])
  assert.equal(parsed.data.files.length, 0)
  assert.deepEqual(missing(parsed.data), ['references/核查底稿.txt', 'docs/采购制度.md'])

  assert.match(codeIssue(parsed.data.code, rows), /编码已存在/)
  assert.match(codeIssue('REGULATORY-REVIEW', rows), /编码已存在/)
  const storage = createMemoryStorage()
  const init = readStoredLibrary(storage, 'bob', 'http://127.0.0.1:5173')
  assert.throws(
    () => commit({ storage, key: init.key, raw: init.raw, level: 2, action: 'save', code: '', data: parsed.data }),
    /编码已存在/,
  )

  const renamed = { ...parsed.data, code: nextCode(rows) }
  const saved = commit({ storage, key: init.key, raw: init.raw, level: 1, action: 'save', code: '', data: renamed })
  assert.equal(saved.rows.length, 3)
  assert.equal(current(saved.rows.find(r => r.code === 'regulatory-review')).name, '穿透式监管检查')
})

test('导入两份交接模板并拦截密钥、本机绝对路径与脚本原件，且不误伤正常业务斜杠', async () => {
  for (const tpl of examples) {
    const minimalMd = `---\nname: ${tpl.name}\ndescription: ${tpl.description}\n---\n\n${tpl.body}\n`
    const item = parseSkill(minimalMd, 'skill-import')
    assert.equal(item.code, 'skill-import')
    assert.equal(item.name, tpl.name)
    assert.equal(item.description, tpl.description)
  }

  const normalBiz = `---\nname: 单价复核\ndescription: 检查金额（万元/笔）及 /agent 页面引用，支持 docx / pdf / txt\n---\n核对 应收/应付 与 https://example.com/guide 指引。`
  assert.doesNotThrow(() => parseSkill(normalBiz, 'price-check'))

  const badSamples = [
    `---\nname: 泄漏密钥\ndescription: 测试\napi_key: sk-1234567890abcdef\n---\n正文`,
    `---\nname: 泄漏令牌\ndescription: 测试\n---\n请求头 Authorization: Bearer eyJhbGciOiJIUzI1NiJ9`,
    `---\nname: 本机路径Mac\ndescription: 测试\n---\n读取 /Users/lm/Documents/secret.md`,
    `---\nname: 本机路径Win\ndescription: 测试\n---\n读取 C:\\Users\\admin\\config.txt`,
    `---\nname: 本机路径Tilde\ndescription: 测试\n---\n读取 ~/Desktop/notes.md`,
  ]
  for (const sample of badSamples) {
    assert.throws(() => parseSkill(sample, 'bad-skill'), /密钥|授权|绝对路径/)
  }

  const withScript = `---\nname: 脚本引用测试\ndescription: 仅说明脚本位置\nscripts:\n  - scripts/run.py\n---\n说明文档见 [脚本](scripts/check.py)`
  const parsedScript = parseSkillWithNotes(withScript, 'script-ref')
  assert.deepEqual(linkedFiles(parsedScript.data.body), ['scripts/check.py'])
  assert.ok(parsedScript.notes.some(n => /不导入可执行原件|不会运行/.test(n)))

  assert.throws(() =>
    validate({
      ...parsedScript.data,
      files: [{ name: 'scripts/check.py', content: 'print(1)' }],
    }),
  /脚本/)

  const fakePyFile = {
    name: 'check.py',
    size: 12,
    arrayBuffer: async () => new TextEncoder().encode('print("hi")').buffer,
  }
  await assert.rejects(() => readText(fakePyFile, false), /脚本/)

  const htmlRendered = render('<script>alert(1)</script>\n\n**加粗**')
  assert.doesNotMatch(htmlRendered, /<script>/)
  assert.match(htmlRendered, /<strong>加粗<\/strong>/)
})

test('AI 辅助生成支持重试切换变体，试跑预览输出反映选用技能与输入', () => {
  const v0 = propose('分析供应商集中度异常并列出待补材料', 1, 0)
  const v1 = propose('分析供应商集中度异常并列出待补材料', 1, 1)
  const v2 = propose('分析供应商集中度异常并列出待补材料', 1, 2)
  assert.equal(v0.code, '')
  assert.notEqual(v0.body, v1.body)
  assert.notEqual(v1.body, v2.body)
  assert.doesNotThrow(() => validate({ ...v0, code: 'sim-1' }))

  const simOut = simulate({ ...withLinks(v0), code: 'sim-1' }, '排查近三个月供应商订单集中情况')
  assert.match(simOut, /选用技能/)
  assert.match(simOut, /排查近三个月供应商订单集中情况/)
})

test('按站点与账号隔离、兼容旧键读取、只读权限拦截与写入失败保留原记录', () => {
  const legacyKey = legacyStorageKey('admin')
  const customRows = loadLibrary(null)
  customRows[0].draft = { ...current(customRows[0]), name: '旧键继承草稿' }
  const storage = createMemoryStorage({
    [legacyKey]: JSON.stringify({ schema: 1, rows: customRows, selected: 'regulatory-review' }),
  })

  const admin5173 = readStoredLibrary(storage, 'admin', 'http://127.0.0.1:5173')
  assert.equal(current(admin5173.rows[0]).name, '旧键继承草稿')
  assert.notEqual(storageKey('admin', 'http://127.0.0.1:5173'), storageKey('admin', 'http://127.0.0.1:5174'))
  assert.notEqual(storageKey('admin', 'http://127.0.0.1:5173'), storageKey('viewer', 'http://127.0.0.1:5173'))

  const viewer5173 = readStoredLibrary(storage, 'viewer', 'http://127.0.0.1:5173')
  assert.equal(current(viewer5173.rows[0]).name, '穿透式监管检查')

  assert.throws(
    () => commit({
      storage,
      key: viewer5173.key,
      raw: viewer5173.raw,
      level: 0,
      action: 'save',
      code: 'regulatory-review',
      data: current(viewer5173.rows[0]),
    }),
    /权限不允许/,
  )
  assert.throws(
    () => commit({
      storage,
      key: viewer5173.key,
      raw: viewer5173.raw,
      level: 1,
      action: 'publish',
      code: 'regulatory-review',
      data: current(viewer5173.rows[0]),
    }),
    /权限不允许/,
  )

  const quotaErr = Object.assign(new Error('quota'), { name: 'QuotaExceededError' })
  const fullStorage = createMemoryStorage({}, { failOnSet: quotaErr })
  assert.throws(
    () => commit({
      storage: fullStorage,
      key: 'skills.poc.v1.local.u1',
      raw: null,
      level: 1,
      action: 'save',
      code: 'regulatory-review',
      data: current(viewer5173.rows[0]),
    }),
    /存储空间不足/,
  )
})

test('纯数字技能编码按文本保留前导零、长整数和冲突语义', () => {
  const document = code => `---\ncode: ${code}\nname: 核对\ndescription: 检查付款\n---\n核查单据`
  for (const code of ['0', '123', '00123', '98765432101234567890']) {
    const data = parseSkill(document(code))
    assert.equal(data.code, code)
    assert.equal(codeIssue(data.code, loadLibrary(null)), '')
    assert.match(codeIssue(data.code, [{ code }]), /编码已存在/)
    assert.equal(parseSkill(serializeSkill(data)).code, code)
  }
  assert.equal(codeIssue('00123', [{ code: '123' }]), '')
  assert.throws(() => parseSkill(document('[123]')), /编码须/)
  assert.match(codeIssue(123, loadLibrary(null)), /编码须/)
})

test('大于 256 KB 的技能文件可回读，保留 Markdown 首行缩进，导入导出统一计入文件头和中文字符', async () => {
  const body = '    保留缩进\n\n' + '核对付款。\n'.repeat(18000)
  const file = (text, name = 'SKILL.md') => {
    const bytes = new TextEncoder().encode(text)
    return { name, size: bytes.byteLength, arrayBuffer: async () => bytes.buffer }
  }
  const exported = file(serializeSkill({ ...examples[0], body }))
  assert.ok(exported.size > 256 * 1024)
  assert.equal(parseSkill(await readText(exported, true)).body, body)
  await assert.rejects(readText(exported), /256 KB/)
  const limit = 1024 * 1024
  const data = { ...examples[0], body: '核查' }
  const padding = limit - file(serializeSkill(data)).size
  data.body += 'a'.repeat(padding)
  const text = serializeSkill(data)
  assert.equal(file(text).size, limit)
  assert.equal(await readText(file(text), true), text)
  await assert.rejects(readText(file(text + '字'), true), /1 MB/)
  assert.throws(() => serializeSkill({ ...data, body: data.body + '字' }), /1 MB/)
})
