import { object, relation } from './sample.js'
import { emptyBehavior, emptyAction, roles, bindings } from './behaviors.js'
import { byCode, defaultRule, saveVersion, refKey, latest } from './rules.js'
import { validate } from './model.js'

const sources = { PURCHASE_CONTRACT:'pts_contract', PURCHASE_ORDER:'pts_order', INBOUND:'pts_inbound' }
const examples = [
  {
    code:'SUPPLIER', name:'供应商', color:'#4285da', table:'poc_supplier', key:'supplier_code',
    description:'签订合同并承接订单的供货方。',
    metric:['score','履约评分','score','INTEGER','分'],
    links:[['PURCHASE_CONTRACT','签订合同'],['PURCHASE_ORDER','承接订单']],
    fn:'累计签约金额', rule:'履约评分偏低', op:'<', threshold:80,
    behavior:'供应商复核', behaviorCode:'SUPPLIER_REVIEW', before:'待复核', after:'已复核', participants:['PROCUREMENT_ORG'],
    purpose:'采购组织结合履约评分和累计签约金额，复核供应商的合作资格。',
    action:'发起资质复核', effect:'生成复核申请，交采购负责人确认。', param:'复核原因',
  },
  {
    code:'MATERIAL', name:'物料', color:'#24a69a', table:'poc_material', key:'material_code',
    description:'采购和验收的物资。',
    metric:['stock','可用库存','stock','INTEGER','件'],
    links:[['INBOUND','验收入库'],['PURCHASE_ORDER','列入订单']],
    fn:'累计入库单数', rule:'库存低于安全线', op:'<', threshold:15,
    behavior:'物料补货', behaviorCode:'REPLENISH_MATERIAL', before:'待补货', after:'已申请', participants:['PROCUREMENT_ORG'],
    purpose:'核对可用库存和历史入库记录，由采购组织提出补货需求。',
    action:'提交补货申请', effect:'生成补货申请，等待采购组织确认。', param:'补货说明',
  },
  {
    code:'PROCUREMENT_ORG', name:'采购组织', color:'#9768da', table:'poc_org', key:'poc_org_code',
    description:'负责签约、下单与预算管理的组织。',
    metric:['budget_rate','预算使用率','budget_rate','DECIMAL','%'],
    links:[['PURCHASE_ORDER','下达订单'],['PURCHASE_CONTRACT','经办合同']],
    fn:'累计下单金额', rule:'预算使用率预警', op:'>', threshold:90,
    behavior:'采购预算复审', behaviorCode:'REVIEW_BUDGET', before:'待复审', after:'已复审', participants:['PURCHASE_ORDER'],
    purpose:'汇总组织下达的订单，结合预算使用率复审后续采购安排。',
    action:'提交预算复审', effect:'提交本期预算使用情况，等待审批。', param:'复审说明',
  },
]

// 一次性扩充本地样例。保留已有的类型、映射和历史版本，不在每次打开页面时补回用户删除的定义。
export function upgradeBusinessObjects(m) {
  if (m.businessCatalog) return m
  const added = new Map()
  for (const x of examples) {
    if (m.types.some(t => t.code === x.code || t.name === x.name)) continue
    const t = object(m.next++,x.name,x.code,x.color,x.description,x.table,[
      [x.key,x.name+'编码',x.key],['display_name',x.name+'名称','display_name'],x.metric,
    ])
    added.set(x.code,t)
    m.types.splice(added.size,0,t)
  }
  const ids = codes => codes.map(c => byCode(m,c)?.id).filter(Boolean)
  for (const b of m.behaviors) {
    if (b.owner === byCode(m,'PURCHASE_CONTRACT')?.id && ['SIGN_CONTRACT','CHANGE_CONTRACT'].includes(b.code)) {
      if (!b.participants?.length) b.participants = ['SUPPLIER','PROCUREMENT_ORG'].map(c=>added.get(c)?.id).filter(Boolean)
    }
    b.participants ||= []
  }
  for (const x of examples) {
    const t = added.get(x.code)
    if (!t) continue
    const b = { ...emptyBehavior(t.id,m.next++), code:x.behaviorCode, name:x.behavior,
      actors:[roles[0],roles[2]], before:x.before, after:x.after, description:x.purpose,
      participants:ids(x.participants), outcome:x.effect }
    m.behaviors.push(b)
    for (const [index,[code,name]] of x.links.entries()) {
      const doc = byCode(m,code)
      if (doc?.mapping?.table !== sources[code] || !doc.mapping.columns) continue
      const r = relation(m.next++,name,t.id,doc.id,x.key)
      m.relations.push(r)
      const fieldName = x.name + '编码'
      if (!doc.properties.some(p=>p.code===x.key || p.name===fieldName)) {
        doc.properties.push({code:x.key,name:fieldName,dataType:'TEXT',source:'NATIVE',unit:'',identity:false,required:false})
        doc.mapping.columns[x.key] = {field:x.key,factor:1}
      }
      if (index !== 0) continue
      const count = code === 'INBOUND'
      const f = { id:m.next++,name:x.fn,code:'history_total', owner:t.id,target:doc.id,paths:[[r.id]],
        operation:count?'COUNT':'SUM',key:doc.properties.find(p=>p.identity)?.code,value:count?'':'amount',
        date:'',from:'',until:'',filter:'',equals:'',bind:'history_total' }
      t.properties.push({code:f.bind,name:x.fn,dataType:count?'INTEGER':'DECIMAL',unit:count?'':'万元',
        source:'DERIVED',identity:false,required:false})
      if (validate(m,f)) t.properties.pop()
      else { m.functions.push(f); b.functions.push(f.id) }
    }
    const action = { ...emptyAction(m.next++),name:x.action,code:'REQUEST_'+x.behaviorCode,roles:[roles[0]],
      binding:bindings[4],approval:'发起审批',effect:x.effect,receipt:'申请编号、提交时间',
      params:[{name:x.param,code:'note',type:'文本',required:true}] }
    while (m.actions.some(a=>a.code===action.code)) action.code += '_'+action.id
    m.actions.push(action)
    b.actions.push(action.id)
    const code = x.code+'_ALERT'
    if (!m.rules.some(record=>(record.draft || latest(record))?.code===code)) {
      const rule = saveVersion(m,'rules',{ ...defaultRule(m,'number',t.id),code,name:x.rule,
        basis:'业务预警阈值',description:x.metric[1]+(x.op==='<'?'低于':'高于')+x.threshold+x.metric[4]+'时提示复核。',
        field:x.metric[0],op:x.op,threshold:x.threshold,hit:'请检查'+x.metric[1]+'，建议进行'+x.behavior,
        behaviors:[b.id] },true)
      b.rules.push(refKey(rule))
    }
  }
  m.businessCatalog = 1
  return m
}
