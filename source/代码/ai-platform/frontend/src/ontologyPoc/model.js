import { tables } from './sample.js'

export const clone = data => JSON.parse(JSON.stringify(data))
export const native = type => type?.properties?.filter(p => p.source !== 'DERIVED') || []
export const numeric = p => ['INTEGER', 'DECIMAL'].includes(p?.dataType)
export const getType = (model, id) => model.types.find(t => t.id === id)
export const columns = type => Object.keys(tables[type?.mapping?.table]?.[0] || {})
export const format = v => v == null ? '—' : Number(v).toLocaleString('zh-CN', { maximumFractionDigits: 8 })
export const ops = { SUM: '求和', COUNT: '计数', MAX: '最大值', MIN: '最小值' }
export const samePath = (a, b) => a.join('/') === b.join('/')
const blank = v => v == null || v === ''
const validDate = v => /^\d{4}-\d{2}-\d{2}$/.test(v) && !isNaN(Date.parse(v)) && new Date(v).toISOString().slice(0, 10) === v

// 预览、图谱和试算共用这份投影，关联只匹配非空键。
export function project(model) {
  const rows = [], links = [], problems = {}, groups = new Map()
  for (const type of model.types) {
    const m = type.mapping || {}
    const data = m.source === 'TABLE' && tables[m.table]
    const keys = data ? data.map(row => row[m.key]) : []
    const issues = problems[type.id] = []
    if (!data) issues.push('数据来源未绑定')
    else if (!m.key || keys.some(blank) || new Set(keys).size !== keys.length) issues.push('身份键缺失或重复')
    if (issues.length) continue
    const props = native(type)
    for (const p of props) {
      if (!columns(type).includes(m.columns[p.code]?.field)) issues.push(p.name + '未映射')
    }
    const group = data.map((raw, i) => {
      const values = Object.create(null)
      for (const p of props) {
        const c = m.columns[p.code]
        if (!c?.field || blank(raw[c.field])) continue
        const v = raw[c.field]
        values[p.code] = numeric(p) ? Number((Number(v) * c.factor).toFixed(8)) : v
        if ((numeric(p) && !Number.isFinite(values[p.code])) || (p.dataType === 'INTEGER' && !Number.isInteger(values[p.code])) ||
          (p.dataType === 'DATE' && !validDate(v)) || (p.dataType === 'BOOLEAN' && !['true','false'].includes(String(v)))) {
          values[p.code] = null
          if (!issues.includes(p.name + '格式错误')) issues.push(p.name + '格式错误')
        }
      }
      return { id: type.id * 1000 + i + 1, name: String(raw[m.key]), typeId: type.id, raw, values }
    })
    groups.set(type.id, group)
    rows.push(...group)
  }
  for (const r of model.relations) {
    const issues = problems[r.id] = []
    const a = groups.get(r.srcTypeId), b = groups.get(r.dstTypeId)
    const { left, right } = r.mapping || {}
    if (!a || !b) issues.push('请先绑定两端对象的来源和身份键')
    else if (!Object.hasOwn(a[0].raw, left) || !Object.hasOwn(b[0].raw, right)) issues.push('关联键未配置')
    else {
      const before = links.length
      for (const s of a) for (const t of b) {
        if (!blank(s.raw[left]) && s.raw[left] === t.raw[right]) {
          links.push({ id: links.length + 1, source: s.id, target: t.id, relationTypeId: r.id, relationName: r.name })
        }
      }
      if (links.length === before) issues.push('关联键没有匹配记录')
    }
  }
  return { rows, links, problems }
}

export function pathsTo(model, owner, target) {
  const paths = []
  function walk(id, path, visited) {
    if (id === target) { paths.push(path); return }
    for (const r of model.relations) {
      if (r.srcTypeId !== id || visited.includes(r.dstTypeId)) continue
      walk(r.dstTypeId, [...path, r.id], [...visited, r.dstTypeId])
    }
  }
  walk(owner, [], [owner])
  return paths
}

export function signature(model, f) {
  const field = native(getType(model, f.target)).find(p => p.code === f.value)
  return f.operation === 'COUNT' ? { dataType: 'INTEGER', unit: '' } : { dataType: field?.dataType, unit: field?.unit || '' }
}

export function validate(model, f) {
  if (!f.name.trim() || !/^[\p{Script=Han}A-Za-z0-9_-]{1,64}$/u.test(f.code)) return '请填写名称和有效编码'
  const others = model.functions.filter(x => x.id !== f.id)
  if (others.some(x => x.owner === f.owner && x.code === f.code)) return '该对象已有同编码函数'
  const owner = getType(model, f.owner)
  const target = getType(model, f.target)
  if (!owner || !target) return '请选择计算对象'
  const options = pathsTo(model, f.owner, f.target)
  if (!f.paths.length || f.paths.some(p => !options.some(o => samePath(p,o)))) return '请选择从输入对象到计算对象的完整路径'
  // 首版计算仅允许原生字段作为操作数，从源头排除直接和间接循环。
  const field = code => native(target).find(p => p.code === code)
  if (!field(f.key)) return '请选择原生去重字段'
  if (!Object.hasOwn(ops, f.operation) || (f.operation !== 'COUNT' && !numeric(field(f.value)))) return '聚合需要原生数值字段'
  if (f.filter && (!field(f.filter) || blank(f.equals))) return '请补全过滤条件'
  if (f.date && field(f.date)?.dataType !== 'DATE') return '请选择原生日期字段'
  if (f.date && ((f.from && !validDate(f.from)) || (f.until && !validDate(f.until)) || (f.from && f.until && f.from > f.until))) return '请检查起止日期'
  if (f.bind) {
    const p = owner.properties.find(p => p.code === f.bind)
    const sig = signature(model, f)
    if (p?.source !== 'DERIVED' || p.dataType !== sig.dataType || (p.unit || '') !== sig.unit) return '派生属性的类型和单位须与返回值一致'
    if (others.some(x => x.owner === f.owner && x.bind === f.bind)) return '派生属性已绑定其他函数'
  }
  return ''
}

export function compute(model, projection, f, rowId) {
  const result = { details: [], hits: 0, excluded: 0, value: null, unit: signature(model, f).unit }
  const stop = (state, reason) => ({ ...result, state, reason })
  const error = validate(model, f)
  if (error) return stop('配置错误', error)
  const { rows, links, problems } = projection
  const origin = rows.find(r => r.id === rowId && r.typeId === f.owner)
  if (!origin) return stop('无数据', problems[f.owner]?.[0] || '请选择输入实例')
  const target = getType(model, f.target)
  const codes = [f.key, f.date, f.filter, f.operation !== 'COUNT' && f.value].filter(Boolean)
  for (const code of codes) {
    const col = target.mapping?.columns?.[code]?.field
    if (!columns(target).includes(col)) return stop('缺证', target.properties.find(p => p.code === code).name + '未映射')
  }
  const broken = f.paths.flat().find(id => problems[id]?.length)
  if (broken) return stop('缺证', model.relations.find(r => r.id === broken).name + ' · ' + problems[broken][0])
  const byId = new Map(rows.map(r => [r.id, r]))
  const distinct = new Map(), evidence = new Map()
  // 同一条末端记录经不同路径命中多次，只按选定业务键归集一次。
  for (const path of f.paths) {
    let traces = [[origin]]
    for (const id of path) {
      traces = traces.flatMap(trace => links.filter(e => e.source === trace.at(-1).id && e.relationTypeId === id)
        .map(e => [...trace, byId.get(e.target)]))
    }
    for (const trace of traces) {
      const row = trace.at(-1), v = row.values
      if (codes.some(c => blank(v[c]))) return stop(codes.some(c => v[c] === null) ? '计算错误' : '缺证', row.name + ' 的计算字段缺失或格式不符')
      if (f.date && !validDate(v[f.date])) return stop('计算错误', row.name + ' 日期无效')
      if ((f.filter && String(v[f.filter]) !== f.equals) ||
        (f.date && ((f.from && v[f.date] < f.from) || (f.until && v[f.date] > f.until)))) {
        result.excluded++
        continue
      }
      if (!evidence.has(row.id)) evidence.set(row.id, new Set())
      evidence.get(row.id).add(path.join('/'))
      const key = v[f.key], value = f.operation === 'COUNT' ? 1 : v[f.value]
      if (!Number.isFinite(value)) return stop('计算错误', row.name + ' 金额无效')
      if (!distinct.has(key)) distinct.set(key, { key, value, row, traces: [], date: v[f.date] })
      const entry = distinct.get(key)
      if (entry.value !== value) return stop('缺证', '同一去重键 ' + key + ' 对应多个不同值')
      entry.traces.push({ path, names: trace.map(r => r.name) })
      result.hits++
    }
  }
  result.details = [...distinct.values()]
  if (!result.hits) return stop('无数据', result.excluded ? '没有符合时间与过滤条件的记录' : '当前路径未关联到记录')
  if (f.paths.length > 1) {
    for (const [id, hits] of evidence) {
      const missing = f.paths.find(p => !hits.has(p.join('/')))
      if (missing) {
        const names = missing.map(id => model.relations.find(r => r.id === id).name)
        return stop('缺证', byId.get(id).name + ' 未能通过以下路径核对归属 · ' + names.join(' → '))
      }
    }
  }
  const values = result.details.map(d => d.value)
  const total = f.operation === 'MAX' ? Math.max(...values) : f.operation === 'MIN' ? Math.min(...values) : values.reduce((a,b) => a+b,0)
  if (!Number.isFinite(total)) return stop('计算错误', '计算结果超出范围')
  return { ...result, state: '已计算', value: Number(total.toFixed(8)) }
}
