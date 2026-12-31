import { clone, getType, numeric, pathsTo } from './model.js'
import { exampleRule, isPaidFunction } from './behaviors.js'

export const statuses = ['已付款','已申请','已核销']
export const kinds = { match:'多路径归属核对', cap:'累计付款上限', number:'数值阈值', change:'变更金额核对' }
export const findings = ['命中','缺证','报错','一致','不适用']
export const latest = record => record?.versions.at(-1)
export const version = (records,id,v) => records.find(x => x.id === id)?.versions.find(x => x.v === v)
export const refKey = r => 'rule/' + r.id + '/' + r.v
export const allPublished = records => records.flatMap(r => [...r.versions].reverse())
export const byCode = (model,code) => model.types.find(t => t.code === code)
export const settlement = m => byCode(m,'SETTLEMENT')
export const contract = m => byCode(m,'PURCHASE_CONTRACT')
export const order = m => byCode(m,'PURCHASE_ORDER')
export const label = (m,id) => getType(m,id)?.name || '未找到对象'
export const relation = (m,id) => m.relations.find(r => r.id === id)
export const unit = (m,r) => r.kind === 'match' ? settlement(m)?.id : r.owner
export const involved = (m,r) => new Set([r.owner,unit(m,r),...r.paths.flat().flatMap(id => {
  const edge = relation(m,id)
  return [edge?.srcTypeId,edge?.dstTypeId]
})])
export const paidFunctions = m => m.functions.filter(f => isPaidFunction(m,f))
export const ruleOptions = (m,id) => allPublished(m.rules).filter(r => involved(m,r).has(id))
export const dateRange = (a,b) => [a || '起始不限',b || '截止不限'].join(' 至 ')
export const pathOptions = (m,id) => pathsTo(m,id,settlement(m)?.id).sort((a,b) => a.length-b.length)
export const ruleName = (model,key) => {
  const ref = allPublished(model.rules).find(r => refKey(r) === key)
  return ref ? ref.name + ' · V' + ref.v : key + '（旧名称，待关联）'
}
export const appliesTo = (rule,b) => rule.behaviors.includes(b.id) || b.rules.includes(refKey(rule))
export function changeCheck(r, amount, paid) {
  if (!Number.isFinite(amount) || !Number.isFinite(paid)) return { state:'缺证', reason:'需要拟变更金额和累计已付款金额' }
  const limit = +(paid * r.threshold / 100).toFixed(8)
  return { state:amount < limit ? '命中' : '一致', reason:'拟变更金额下限为 ' + limit + ' 万元' }
}

export function defaultRule(m,kind='match',owner=contract(m)?.id) {
  const fn = paidFunctions(m)[0]
  const paths = pathOptions(m,owner)
  return {
    name:'',code:'',kind,owner,description:'',basis:'',behaviors:[],missing:'缺证',
    field:kind === 'match' ? 'contract_no' : 'amount',threshold:100,op:'>',
    hit:'请复核相关业务单据',statuses:kind === 'cap' ? ['已付款'] : [...statuses],
    paths:kind === 'match' ? paths : kind === 'cap' ? paths.slice(0,1) : kind === 'change' ? clone(fn?.paths || []) : [],
    fnId:['cap','change'].includes(kind) && owner === contract(m)?.id ? fn?.id : null,
    from:'', until:'',
  }
}
export function defaultPlan(m) {
  return {name:'',code:'',description:'',entry:settlement(m)?.id,reportBy:contract(m)?.id,
    statuses:[...statuses], from:'',until:'',dedup:'单据',items:[]}
}
export const ruleRef = (rule,required=true) => ({ id:rule.id,v:rule.v,required })
export function checkDefinition(m,section,d) {
  if (!d.name?.trim() || !/^[\p{Script=Han}A-Za-z0-9_-]{1,64}$/u.test(d.code)) throw Error('请填写名称和编码，编码可使用汉字、字母、数字、短横线及下划线')
  if (m[section].some(x => x.id !== d.id && (x.draft || latest(x)).code === d.code)) throw Error('编码已存在')
  if (!d.statuses.length || d.statuses.some(s => !statuses.includes(s))) throw Error('请选择有效的结算状态')
  if (d.from && d.until && d.from > d.until) throw Error('起始日期不能晚于截止日期')
  if (section === 'plans') {
    if (!d.items.length) throw Error('请至少选择一条规则')
    if (new Set(d.items.map(row => row.id)).size !== d.items.length) throw Error('同一方案仅可选取同一条规则的一个版本')
    for (const row of d.items) {
      const r = version(m.rules,row.id,row.v)
      if (!r || r.kind==='change' || (r.kind==='number' && r.owner !== settlement(m)?.id)) throw Error('请引用支持结算检查的已发布版本')
    }
    if (![contract(m)?.id,order(m)?.id,settlement(m)?.id].includes(d.entry) || !getType(m,d.reportBy)) throw Error('请选择检查入口和报告主体')
    return
  }
  const t=getType(m,d.owner)
  if (!t || !kinds[d.kind]) throw Error('请检查规则对象或计算方式')
  const prop=t.properties.find(p=>p.code===d.field && p.source!=='DERIVED')
  if (!prop || (d.kind!=='match' && !numeric(prop))) throw Error('请选择有效的证据属性')
  if (d.kind!=='match' && !Number.isFinite(d.threshold)) throw Error('请填写有效的阈值')
  if (['cap','change'].includes(d.kind) && (d.threshold<0 || prop.unit!=='万元')) throw Error('请选择万元金额字段，比例须非负')
  if (d.kind==='match' && d.paths.length<2) throw Error('请至少选择两条证据路径')
  if (d.kind==='cap' && d.paths.length!==1) throw Error('请选择一条归集路径')
  if (d.kind==='cap' && (d.statuses.length!==1 || d.statuses[0]!=='已付款')) throw Error('累计付款只允许已付款记录')
  if (d.kind==='number' && !['>','<','='].includes(d.op)) throw Error('请选择比较条件')
  const choices=pathOptions(m,d.owner)
  if (d.paths.some(path=>!choices.some(p=>p.join('/')===path.join('/')))) throw Error('证据路径失效，请重新选择')
  if (d.fnId && !paidFunctions(m).some(f=>f.id===d.fnId && f.owner===d.owner)) throw Error('请重新选择累计已付款函数')
  if (d.kind==='change' && !d.fnId) throw Error('请关联累计已付款函数')
  if (d.behaviors.some(id=>!m.behaviors.some(b=>b.id===id))) throw Error('关联行为已移除，请重新选择')
}
export function saveVersion(m,section,input,publish) {
  const d=clone(input)
  d.name=d.name.trim()
  d.code=d.code.trim()
  checkDefinition(m,section,d)
  let record=m[section].find(x=>x.id===d.id)
  if (!record) {
    d.id=m.next++
    record={id:d.id,versions:[],draft:null}
    m[section].push(record)
  }
  d.v=publish ? record.versions.length+1 : 0
  if (section==='rules') {
    d.fn=clone(m.functions.find(f=>f.id===d.fnId)||null)
    if (d.fn && d.kind==='cap') d.fn={...d.fn,paths:clone(d.paths),from:d.from,until:d.until,bind:''}
    if (d.kind==='change') d.paths=clone(d.fn.paths)
  }
  if (publish) {
    record.versions.push(d)
    record.draft=null
  } else record.draft=d
  return d
}

// 独立发布规则和方案，方案仅引用已发布的规则 ID 和版本号。
export function upgradeRules(m) {
  if (m.rules) return m
  Object.assign(m,{rules:[],plans:[],reports:[]})
  const c=contract(m),o=order(m),s=settlement(m)
  if (!c || !o || !s) return m
  function seed(d,name,code,description,hit,extra={}) {
    const data={...d,name,code,description,hit,basis:'采购付款核查样例，非正式制度',...extra}
    try { return saveVersion(m,'rules',data,true) }
    catch { return null } // 旧模型可能已调整对象、属性或路径，不重置用户模型。
  }
  const match=seed(defaultRule(m),'合同归属一致性','PAY_OWNER','从结算单沿不同路径追溯采购合同，核对合同编号。','合同归属冲突，请复核登记与订单依据')
  const cap=seed(defaultRule(m,'cap',c.id),'合同累计付款超额','PAY_CONTRACT','按登记合同汇总已付款结算单，比较累计已付和合同金额。','累计已付超过合同上限')
  const orderCap=seed(defaultRule(m,'cap',o.id),'订单累计付款超额','PAY_ORDER','从发票追溯订单，按订单号独立核对累计已付与订单金额。','累计已付超过订单上限')
  const behavior=m.behaviors.find(b=>b.owner===c.id && b.code==='CHANGE_CONTRACT')
  const change=seed(defaultRule(m,'change',c.id),exampleRule,'CHANGE_AMOUNT','变更金额与累计已付进行对比，仅供只读模拟。','拟变更金额低于已付金额',{behaviors:behavior ? [behavior.id] : []})
  if (change) for (const b of m.behaviors) b.rules=b.rules.map(key=>key===exampleRule ? refKey(change) : key)
  if (!match) return m
  const items=[match,cap,orderCap].filter(Boolean).map(r=>ruleRef(r))
  saveVersion(m,'plans',{...defaultPlan(m),name:'采购付款履约核查',code:'PAY_REVIEW',description:'核对每笔结算的合同归属，分别检查合同和订单累计付款。',items},true)
  saveVersion(m,'plans',{...defaultPlan(m),name:'已付款归属复核',code:'PAID_REVIEW',reportBy:s.id,description:'只看已付款结算，复用同一版本的归属规则。',statuses:['已付款'],items:[ruleRef(match)]},true)
  return m
}
