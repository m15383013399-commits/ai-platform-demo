import { trace } from '../ontologyPoc/checks.js'
import { settlement, order, contract, byCode, pathOptions } from '../ontologyPoc/rules.js'
import { format } from '../ontologyPoc/model.js'
import { shortKey, summarize } from './review.js'

export const inquiry = '检查已付款并分析共同规律'
export const redirect = '先不看供应商，重点看首次付足后又付款'
export const amount = n => Number.isFinite(n) ? format(n) + ' 万元' : '金额缺失'
const unique = list => [...new Set(list)]
const money = value => Number(value.toFixed(8))

// 只截取本批的结算、发票、入库、订单、合同路径，探索不依赖已发布方案。
export function collect(m, data, scope, until = '') {
  const s = settlement(m), o = order(m), c = contract(m), inbound = byCode(m,'INBOUND')
  if (!s || !o) throw Error('请先配置结算单和采购订单。')
  const unit = t => t?.properties.find(p => p.code === 'amount')?.unit
  if ([s,o].some(t => unit(t) !== '万元')) throw Error('订单、结算的金额单位须为万元。')
  const allowed = new Set([s,o,c,inbound,byCode(m,'INVOICE')].filter(Boolean).map(t => t.id))
  const paths = [c,o,inbound].filter(Boolean).flatMap(t => pathOptions(m,t.id))
    .filter(ids => ids.every(id => allowed.has(m.relations.find(r => r.id === id)?.srcTypeId)))
  // 完整长链已包含短链，即使中断也保留到达的前缀。
  const routes = paths.filter(path => !paths.some(p => p.length > path.length &&
    p.slice(-path.length).join('/') === path.join('/')))
  const payments = [], gaps = [], seen = new Set()
  const rows = data.rows.filter(r => r.typeId === s.id)
  if (!rows.length) throw Error('未找到结算单来源。')
  for (const row of rows) {
    if (scope && !scope.entries.includes(row.name)) continue
    const v = row.values
    if (!v.status) gaps.push(row.name + ' 状态缺失')
    if (v.status !== '已付款') continue
    if (until && (!v.paid_on || v.paid_on > until)) {
      if (!v.paid_on) gaps.push(row.name + ' 缺少付款日期，未纳入')
      continue
    }
    if (!v.settlement_no) { gaps.push(row.name + ' 缺少结算单号'); continue }
    if (seen.has(v.settlement_no)) { gaps.push(row.name + ' 重复，未重复计入'); continue }
    seen.add(v.settlement_no)
    const evidence = routes.flatMap(path => trace(m,data,row,path)).map(({row: end,...p}) => p)
    const nodes = [...new Map(evidence.flatMap(p => p.nodes).map(n => [n.id,n])).values()]
    const of = t => nodes.filter(n => n.typeId === t?.id)
    const owners = of(o)
    if (owners.length !== 1) { gaps.push(row.name + ' 无法唯一归集到订单'); continue }
    const owner = owners[0]
    const receipts = of(inbound).map(n => ({ key:n.name, amount:n.unit === '万元' ? n.amount : null }))
    const contracts = of(c).map(n => n.name)
    if (contracts.length < 2 && (!c || evidence.some(p => p.missing) || contracts.length === 0))
      gaps.push(row.name + ' 归属依据不完整')
    payments.push({ key:row.name, date:v.paid_on, amount:v.amount, order:owner.name,
      limit:owner.amount, supplier:owner.supplier, contracts, receipts, evidence })
  }
  if (!payments.length) throw Error(gaps.join('，') || '当前范围内没有已付款记录可供分析。')
  return { payments, gaps, count:seen.size, until:scope?.until || until }
}

export function compare(items) {
  const first = items[0]
  const group = { key:first.order, limit:first.limit, supplier:first.supplier,
    items:[...items].sort((a,b) => (a.date || '').localeCompare(b.date || '')) }
  const result = (state, extra = {}) => ({ ...group, state, ...extra })
  if (items.some(p => p.contracts.length > 1)) return result('归属冲突')
  if (!Number.isFinite(first.limit) || first.limit <= 0 || items.some(p =>
    !Number.isFinite(p.amount) || p.amount < 0 || !/^\d{4}-\d{2}-\d{2}$/.test(p.date) || !Number.isFinite(Date.parse(p.date))))
    return result('金额或日期待核实')
  if (unique(items.map(p => p.date)).length !== items.length) return result('同日先后待核实')
  let total = 0
  const index = group.items.findIndex(p => {
    total = money(total + p.amount)
    return total >= first.limit
  })
  if (index < 0) return result('尚未付足')
  const extra = group.items.slice(index+1).filter(p => p.amount > 0)
  const kind = index === 0 ? '首次付足' : '累计付足'
  return result(kind + (extra.length ? '后追加' : ''), {
    fullAt:index, extra, days:extra.length ?
      (Date.parse(extra[0].date) - Date.parse(group.items[index].date)) / 86400000 : null,
  })
}

export function analyze(facts, suppliers) {
  const map = new Map()
  for (const payment of facts.payments) {
    if (!map.has(payment.order)) map.set(payment.order,[])
    map.get(payment.order).push(payment)
  }
  const groups = [...map.values()].map(compare)
  const matches = groups.filter(g => g.state === '首次付足后追加')
  const cumulative = groups.filter(g => g.state === '累计付足后追加')
  const conflicts = groups.filter(g => g.state === '归属冲突')
  const notices = [...facts.gaps]
  for (const group of groups) {
    if (group.state.includes('待核实')) notices.push(group.key + ' ' + group.state)
    for (const p of group.items) {
      if (!p.receipts.length) notices.push(p.key + ' 缺少入库关联，不能判断是否已入库')
      for (const r of p.receipts) if (!Number.isFinite(r.amount)) notices.push(r.key + ' 金额缺失，不能据此推断未入库')
    }
  }
  const ranking = new Map()
  if (suppliers) for (const g of groups) {
    if (!g.supplier || g.state === '归属冲突' || g.items.some(p => !Number.isFinite(p.amount))) continue
    const total = g.items.reduce((sum,p) => sum+p.amount,0)
    ranking.set(g.supplier,money((ranking.get(g.supplier)||0)+total))
  }
  return { groups, matches, cumulative, conflicts, notices:unique(notices).map(shortKey),
    ranking:[...ranking].sort((a,b) => b[1]-a[1]) }
}

export function describeOrder(group) {
  const {key, limit, state, items, extra, days} = group
  const prefix = shortKey(key) + ' 订单金额 ' + amount(limit) + '，'
  if (state === '归属冲突') return prefix + '合同归属冲突，单列复核。'
  if (state.includes('待核实')) return prefix + state + '，无法确定付款先后。'
  const first = items[0]
  const start = prefix + first.date + ' 首笔 ' + amount(first.amount) + (first.amount < limit ? '，首笔未足额' : '，已付足')
  if (!extra?.length) return start + '，' + state + '。'
  return start + (group.fullAt ? '，第 ' + (group.fullAt+1) + ' 笔累计付足' : '') +
    '，' + days + ' 天后再付 ' + amount(extra[0].amount) + (extra.length > 1 ? '，共追加 ' + extra.length + ' 笔' : '') + '。'
}

export function orderReply(group, no) {
  const details = group.items.map(p => shortKey(p.key) + ' · ' + (p.date || '日期缺失') + ' · ' + amount(p.amount) +
    ' · ' + (p.receipts.map(r => shortKey(r.key) + ' ' + amount(r.amount)).join('、') || '无入库关联'))
  if (group.items.some(p => p.receipts.some(r => !Number.isFinite(r.amount)))) details.push('入库金额缺失，需补查原始单据，不能推断未入库。')
  return ['依据第 ' + no + ' 批留存证据，' + describeOrder(group), ...details].join('\n')
}

export function sectionsFor(batch, facts, result) {
  const sections = []
  if (batch) {
    const s = summarize(batch)
    sections.push({ title:'方案检查', text:batch.name + ' v' + batch.v + ' · ' + batch.scope.entries.length +
      ' 笔，执行 ' + batch.groups.length + ' 条规则，' + s.hits.length + ' 项命中，涉及 ' + s.involved.size +
      ' 笔结算单。命中金额不能直接认定为损失。' + s.issues.join('。') })
  }
  sections.push({ title:'付款时序探索', text:(facts.until ? '截至 ' + facts.until + '，' : '可见期间内，') + facts.count + ' 笔已付款，归集到 ' + result.groups.length + ' 份订单。' +
    result.matches.length + ' 份首次付足后追加，' + result.cumulative.length + ' 份累计付足后追加。' +
    [...result.matches,...result.cumulative].map(describeOrder).join('') })
  sections.push({ title:'待核实事项', text:[...result.conflicts.map(describeOrder),...result.notices,
    '以上仅依据可见付款记录，不能推断完整历史或普遍规律。'].join('\n') })
  return sections
}
