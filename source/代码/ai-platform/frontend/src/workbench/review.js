import { runPlan } from '../ontologyPoc/checks.js'
import { clone } from '../ontologyPoc/model.js'
import { latest, version, settlement, contract, order } from '../ontologyPoc/rules.js'

export const example = '帮我查一下已经支付的采购款有没有问题'
export const shortKey = key => key.replace(/\b([A-Z]+)-2026-(\d+)\b/g, '$1-$2')

export function interpret(question, previous) {
  const text = question.trim()
  if (/^(你好|您好|你是谁|你能做什么|帮助|怎么用|hi|hello)[啊呀吗呢！!？?。]*$/i.test(text))
    return { reply: '我可以核对采购付款的合同归属、检查累计付款上限。输入“' + example + '”即可开始。' }
  if (/什么是|是什么意思|怎么理解|为什么/.test(text) && /核销|已付/.test(text))
    return { reply: '这里按结算单的“已付款”状态筛选。已核销只反映核销状态，需要另查付款凭证才能确认资金去向。' }
  if (/什么是|什么意思|怎么算/.test(text) && /归属|累计|命中/.test(text))
    return { reply: '归属核对会沿不同单据路径比对合同。累计检查会分别按合同、订单汇总已付款，超过相应上限就记一项命中。同一笔款可以参与两项累计。' }
  if (/提交|审批|执行付款|发起付款|转账|修改|删除/.test(text))
    return { reply: '这里只能核查记录，无法提交审批或变更业务数据。' }
  const paidOnly = /(?:只|仅)(?:检查|查|看|核对|限)?已付款|不(?:要)?(?:纳入|含|算|查|看).*核销|排除.*核销/.test(text)
  const include = !paidOnly && /(?:纳入|加上|包括|包含|算上|加进).*核销|核销.*(?:也查|纳入|一起|算上|加进|重算)/.test(text)
  const only = /只.*归属|仅.*归属|已付款归属复核/.test(text)
  const check = /查|检查|核对|复核|核验|问题|异常|超额|超付|冲突|重算/.test(text)
  const subject = /采购款|采购.*(?:付|结算)|付款|已付|已经支付|支付.*采购/.test(text)
  if (/未付|未支付|申请|(?:只|仅)(?:看|查|检查)?已核销|不查已付款|不要查|上月|本月|去年|今年|\d+月|\d{4}年|[A-Z]+-\d|工资|销售|报销|天气|写诗|取消|停止/.test(text) ||
    !(subject && (check || only || include) || previous && (include || only || paidOnly))) {
    return { reply: '当前支持按已发布方案核查采购付款。请说明要检查已付款，还是只核对合同归属。其他问题可返回普通对话。' }
  }
  return { only, include, paidOnly }
}

function describe(m, rule) {
  if (rule.kind === 'match') return '归属'
  if (rule.kind === 'cap' && rule.owner === contract(m)?.id) return '合同上限'
  if (rule.kind === 'cap' && rule.owner === order(m)?.id) return '订单上限'
  return rule.name
}

export function plansFor(m) {
  return m.plans.map(latest).filter(Boolean).map(plan => {
    const rules = plan.items.map(item => version(m.rules, item.id, item.v))
    const areas = rules.filter(Boolean).map(rule => describe(m, rule))
    const score = new Set(areas.filter(area => ['归属', '合同上限', '订单上限'].includes(area))).size
    return { plan, areas, score, valid: rules.every(Boolean),
      only: rules.length === 1 && rules[0]?.kind === 'match' }
  }).filter(item => item.plan.statuses.includes('已付款'))
}

export function selectPlan(m, { only, include, selection }) {
  const choices = plansFor(m)
  const eligible = choices.filter(item => !include || item.plan.statuses.includes('已核销'))
  if (selection) {
    const choice = eligible.find(({ plan }) => plan.id === selection.id && plan.v === selection.v)
    if (!choice) throw Error('方案版本或适用状态有变化，请重新选择方案和范围。')
    if (only && !choice.only) throw Error('请切换到只核对归属的方案。')
    if (!choice.valid) throw Error('方案引用的规则版本缺失，请核实后再查。')
    return choice
  }
  const auto = eligible.filter(item => item.valid && item.score && (!only || item.only))
    .sort((a, b) => b.score - a.score || Number(b.plan.code === 'PAY_REVIEW') - Number(a.plan.code === 'PAY_REVIEW'))
  if (!auto.length) throw Error('没有适用于所选范围的已发布' + (only ? '归属复核' : '采购付款') + '方案，请核对方案及规则版本。')
  return auto[0]
}

export function inspectPayments(m, data, choice, include, skill, until = '') {
  const { plan, areas } = choice
  const statuses = include ? ['已付款', '已核销'] : ['已付款']
  const result = runPlan(m, data, plan, { statuses, until })
  const { scope, groups } = result
  const rows = data.rows.filter(({ typeId, values: v }) => typeId === settlement(m)?.id &&
    (!scope.from || v.paid_on >= scope.from) && (!scope.until || v.paid_on <= scope.until))
  const entries = new Set(scope.entries)
  const countByStatus = list => ['已付款', '已核销', '已申请'].map(status => ({
    status, keys: list.filter(row => row.values.status === status).map(row => row.name),
  })).filter(group => group.keys.length)
  scope.selected = countByStatus(rows.filter(row => entries.has(row.name)))
  scope.excluded = countByStatus(rows.filter(row => !statuses.includes(row.values.status)))
  const rules = plan.items.map(item => version(m.rules, item.id, item.v))
  groups.forEach((group, index) => { group.area = areas[index] })
  return clone({ ...result, plan, rules, skill })
}

export function summarize(batch) {
  const { groups, scope } = batch
  const rows = groups.flatMap(group => group.checks.map(check => ({ group, check })))
  const hits = rows.filter(row => row.check.state === '命中')
  const involved = new Set(hits.flatMap(row => row.check.keys))
  const gaps = rows.filter(row => ['缺证', '报错'].includes(row.check.state))
  const conflicts = hits.filter(row => row.group.area === '归属')
  const missing = ['归属', '合同上限', '订单上限'].filter(area => !groups.some(group => group.area === area))
  const incomplete = groups.filter(group => !group.sources.ok || !group.coverage.ok)
  const issues = [
    ...scope.unresolved.map(key => shortKey(key) + ' 未归集'),
    ...incomplete.map(g => g.name + ' 的' + [!g.sources.ok && '来源', !g.coverage.ok && '归集键'].filter(Boolean).join('和') + '未对齐'),
    ...gaps.map(({ group, check }) => shortKey(check.key) + ' ' + group.name + check.state + '，' + check.reason),
  ]
  const extra = scope.selected.find(row => row.status === '已核销')?.keys || []
  const exceptions = rows.filter(row => row.check.state === '不适用' && !extra.includes(row.check.key))
  return { rows, hits, involved, gaps, conflicts, missing, incomplete, issues, extra, exceptions }
}
