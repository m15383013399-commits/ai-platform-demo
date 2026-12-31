import { availability } from '../ontologyPoc/behaviors.js'
import { blank, abilities } from '../skillsPoc/model.js'
import { clone } from '../ontologyPoc/model.js'
import { byCode } from '../ontologyPoc/rules.js'
import { analyze } from './explore.js'
import { shortKey, summarize } from './review.js'

export const roleChoices = ['采购经办人','审批人','审计人员']
export const numberOf = t => t.frame?.no || t.batch?.no
export const reviewIntent = text => /供应商.*复核|资质复核|发起.*复核|申请.*复核|付款复核|复核.*(?:JS-|S\d{3})/i.test(text) &&
  !/归属复核|怎么|什么是|不要|取消/.test(text)

export function requestFor(text, turn, reference) {
  const type = /供应商|资质|S\d{3}/i.test(text) ? 'SUPPLIER' : 'SETTLEMENT'
  const no = turn && numberOf(turn)
  const list = turn?.frame ? analyze(turn.frame.facts,false).groups : []
  const key = text.match(/CG-(?:2026-)?\d+/i)?.[0]?.toUpperCase() || reference
  const group = key && list.find(g => shortKey(g.key) === shortKey(key))
  let keys
  if (type === 'SUPPLIER') {
    keys = text.toUpperCase().match(/S\d{3,}/g) || (group?.supplier ? [group.supplier] : [])
  } else {
    const targets = key ? [group].filter(Boolean) : list.filter(g => g.extra?.length)
    keys = text.toUpperCase().match(/JS-(?:2026-)?\d+/g) || targets.flatMap(g => (g.extra || []).map(p => p.key))
  }
  return { type, keys:[...new Set(keys)], no, order:group?.key }
}

// 动作必须属于该对象的复核行为。只解释已支持的申请参数，其他定义不推断。
export function reviewOptions(m, data, type) {
  const owner = byCode(m,type)
  const behavior = m.behaviors.find(b => b.owner === owner?.id &&
    b.code === (type === 'SUPPLIER' ? 'SUPPLIER_REVIEW' : 'PAYMENT_REVIEW'))
  const action = behavior && m.actions.find(a => behavior.actions.includes(a.id) &&
    a.code === 'REQUEST_' + behavior.code)
  const objects = data.rows.filter(r => r.typeId === owner?.id).map(r => ({
    key:r.name, name:r.values.display_name || '', state:r.values.status,
  }))
  return { behavior,action,objects }
}
export function evaluate(options, form, permitted, records = []) {
  const { behavior, action, objects } = options
  const deny = (label,reason) => ({label,reason})
  if (!action || !behavior) return deny('未定义', form.type === 'SUPPLIER' ? '未找到供应商复核申请动作。' : '结算单未定义付款复核动作，无法提交。')
  if (!permitted) return deny('无权','当前账号无申请权限。')
  const object = objects.find(r => r.key === form.object)
  if (!object) return deny('待选择','请指定一份有效的业务对象。')
  const context = {role:form.role,state:object.state || form.state,stage:'未创建'}
  const result = availability(behavior,action,context)
  if (result.label !== '可用') return result
  if (action.params.some(p => p.type !== '文本')) return deny('未绑定','当前申请表尚未绑定所需参数类型。')
  if (records.some(r => r.actionId === action.id && r.object === object.key && r.status !== '已退回'))
    return deny('已有申请','该对象已有复核申请，请在成果中心查看。')
  return {label:action.approval === '发起审批' ? '需审批' : '可申请', ready:true, reason:action.effect}
}
export function preview(options, form, permitted, records) {
  const state = evaluate(options,form,permitted,records)
  if (!state.ready) throw Error(state.reason)
  const { behavior,action } = options
  for (const p of action.params) if (p.required && !form.values[p.code]?.trim()) throw Error('请填写' + p.name)
  return clone({ ...form, actionId:action.id, name:action.name, behavior:behavior.name,
    params:action.params, effect:action.effect, approval:action.approval, condition:[behavior.condition,action.condition].filter(Boolean).join('。'),
    binding:action.binding, before:behavior.before })
}
export function confirmRequest(options, form, permitted, records, seen) {
  const next = preview(options,form,permitted,records)
  if (JSON.stringify(next) !== JSON.stringify(seen)) throw Error('参数或动作已变更，请重新预览。')
  return { ...next, status:next.approval === '发起审批' ? '待审批' : '已登记', created:Date.now() }
}

export function freezeResult(task, turn, id) {
  return clone({id,taskId:task.id,turnId:turn.id,no:numberOf(turn),created:Date.now(),
    turn:{batch:turn.batch, frame:turn.frame, doc:turn.doc, job:turn.doc && {suppliers:turn.job.suppliers}}})
}
export function newTemplate(task, turn, id) {
  return { id,taskId:task.id,turnId:turn.id,no:numberOf(turn),created:Date.now(),
    planId:turn.batch?.plan.id, planName:turn.batch?.name, include:!!turn.batch?.scope.statuses.includes('已核销'),
    explore:!!turn.doc, suppliers:!!turn.job?.suppliers, layout:turn.doc?.layout.slice(), until:turn.until || '' }
}
export function exportText(turn) {
  const lines = ['# 采购付款分析 · 第 ' + numberOf(turn) + ' 批']
  if (turn.doc) {
    lines.push('修订 ' + turn.doc.revision + ' · ' + turn.frame.skill.name + ' v' + turn.frame.skill.version)
    for (const section of turn.doc.sections) lines.push('## ' + section.title,section.text)
    lines.push('## 付款依据',...turn.frame.facts.payments.map(p =>
      [p.order,p.key,p.date,p.amount == null ? '金额缺失' : p.amount + ' 万元'].join(' · ')))
  }
  if (turn.batch) {
    const b = turn.batch
    const s = summarize(b)
    lines.push('## ' + b.name + ' v' + b.v + ' · ' + b.scope.entries.length + ' 笔',
      '状态 ' + b.scope.statuses.join('、') + ' · ' + (b.scope.from || '起始不限') + ' 至 ' + (b.scope.until || '截止不限'),
      b.groups.map(g => g.name + ' v' + g.v).join('、'),
      ...s.hits.map(({group,check}) => group.name + ' · ' + check.key + ' · ' + check.summary + ' · ' + check.keys.join('、')),
      ...s.issues,'命中金额不能直接认定为损失。')
  }
  return lines.join('\n\n')
}
export function downloadReport(turn) {
  const url = URL.createObjectURL(new Blob([exportText(turn)],{type:'text/markdown;charset=utf-8'}))
  const a = document.createElement('a')
  a.href=url
  a.download='采购付款分析-第'+numberOf(turn)+'批.md'
  a.click()
  setTimeout(()=>URL.revokeObjectURL(url),1000)
}

// 只从通用方法清单生成共享内容。私有文本、单号、链接及源任务引用不进入角色视图。
const methods = {
  sequence:'按订单对已付款结算单去重，比较首次付款与订单上限。区分首次付足后追加和累计付足后追加，同日付款不推断先后。',
  owner:'从登记合同、发票订单及入库订单分别回溯合同，归属冲突单列复核。',
  cap:'合同和订单分别按业务键汇总已付款，重叠记录不相加，不把命中金额直接认定为损失。',
}
export function extract(turn,kind,role) {
  const topics = []
  if (turn.doc) topics.push('sequence')
  if (turn.batch?.groups.some(g=>g.area==='归属')) topics.push('owner')
  if (turn.batch?.groups.some(g=>['合同上限','订单上限'].includes(g.area))) topics.push('cap')
  if (!topics.length) throw Error('没有适用的提炼方法。')
  return { kind, topics, role, status:'草稿' }
}
export function sharedView(entry, role) {
  if (entry.status !== '已共享' || !roleChoices.includes(role) || entry.role !== role) return null
  return { kind:entry.kind, text:methodText(entry), prompt:reuseText(entry) }
}
export function methodText(entry) {
  const steps = entry.topics.map(k=>methods[k])
  if (entry.kind === '规则草稿') {
    const criteria = {
      sequence:'首笔金额达到订单金额后，存在付款日期更晚且金额为正的结算单',
      owner:'多条完整归属路径指向不同的合同编号',
      cap:'按结算单号去重后的累计付款超过对应合同或订单金额',
    }
    return ['适用范围为已付款的采购结算单。分别检查以下条件，逐项列示结果。',
      ...entry.topics.map(k=>'· '+criteria[k]+'。'),
      '来源、关键字段或支付顺序不足以判断时单列待核实，保留单据路径。'].join('\n')
  }
  if (entry.kind === '技能草稿') return steps.map((text,i) => (i+1)+'. '+text).join('\n')
  return steps.join('\n')
}
export function skillDraft(entry) {
  return {
    ...blank('payment-'+entry.topics.join('-')), name:'采购付款追溯与复核', category:'监管核查',
    description:'用于核查可见期间内的采购付款并追溯单据依据。',
    body:'## 工作步骤\n'+methodText(entry),
    constraints:'仅查阅获准范围。缺少关键依据时说明缺口，不将命中认定为损失。',
    output:'分列范围、核查结果、探索发现和待复核事项。', abilities:abilities.slice(0,5),
  }
}
export function reuseText(entry) {
  return entry.topics.includes('sequence') ? '检查已付款并分析首次付足后追加付款' :
    entry.topics.includes('cap') ? '检查已付款的采购款' : '只核对已付款的合同归属'
}
