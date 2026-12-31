import { clone, compute, format, getType } from './model.js'
import { changeCheck, contract, settlement, label, pathOptions, relation, statuses, unit, version } from './rules.js'

const within = (d, from, until) => (!from || d >= from) && (!until || d <= until)
const unique = array => [...new Set(array)]
const round = v => Number(v.toFixed(8))
export function reconcile(expected, actual) {
  const a=new Set(expected),b=new Set(actual)
  const missing=[...a].filter(k=>!b.has(k)),extra=[...b].filter(k=>!a.has(k))
  const duplicates=unique(actual.filter((k,i)=>actual.indexOf(k)!==i))
  return {expected:[...a],actual,missing,extra,duplicates,ok:!missing.length && !extra.length && !duplicates.length && a.size>0}
}
export function nodeInfo(m,row) {
  const t=getType(m,row.typeId)
  return { id:row.id,name:row.name,typeId:t.id,type:t.name,color:t.color,
    supplier:row.raw.supplier_code,amount:row.values.amount,unit:t.properties.find(p=>p.code==='amount')?.unit,
    status:row.values.status,payment:row.raw.payment_type,date:row.values.paid_on,source:t.mapping.table }
}

// 从结算单按有向关系反向回溯，保留每个到达点和中断位置，不以第一个邻居代替完整路径。
export function trace(m,data,entry,path) {
  let traces=[{nodes:[nodeInfo(m,entry)],edges:[],row:entry}]
  for (const id of [...path].reverse()) {
    const rel=relation(m,id)
    if (!rel) throw Error('关系已移除，请核对模型版本')
    traces=traces.flatMap(t=>{
      if (t.missing) return [t]
      const links=data.links.filter(e=>e.relationTypeId===id && e.target===t.row.id)
      if (!links.length) return [{...t,missing:t.row.name+' 缺少'+label(m,rel.srcTypeId)+'关联',stop:label(m,rel.srcTypeId)}]
      return links.map(e=>{
        const row=data.rows.find(r=>r.id===e.source)
        return {row,nodes:[...t.nodes,nodeInfo(m,row)],edges:[...t.edges,{...e}]}
      })
    })
  }
  return traces
}
const proof = ({row,...t})=>t
const reason = e=>e instanceof Error ? e.message : String(e)
function matchOne(m,data,r,row) {
  const paths=r.paths.flatMap(path=>trace(m,data,row,path))
  const evidence=paths.map(proof)
  const values=paths.filter(t=>!t.missing).map(t=>t.row.values[r.field])
  const gaps=unique(paths.map(t=>t.missing).filter(Boolean))
  const ends=unique(values.filter(v=>v!==undefined && v!==null && v!==''))
  const conflict=ends.length>1
  if (values.some(x=>x==null || x==='')) gaps.push('合同核对字段为空')
  const state=gaps.length?r.missing:conflict?'命中':'一致'
  const suppliers=unique(evidence.flatMap(p=>p.nodes.map(n=>n.supplier)).filter(Boolean))
  const summary=conflict ? ends.join(' ≠ ') : ends.length ? (gaps.length?'候选 ':'')+ends[0] : '未找到合同'
  const info=[...gaps,conflict?r.hit:!gaps.length?'所选路径指向同一合同':'',suppliers.length>1?'供应商不同 · '+suppliers.join(' / '):''].filter(Boolean)
  return {state,summary,reason:info.join('。'),evidence}
}

function compareNumber(m,r,row) {
  const value=row.values[r.field]
  const node=nodeInfo(m,row)
  const type=getType(m,r.owner)
  const property=type.properties.find(p=>p.code===r.field)
  if (node.source?.startsWith('poc_')) {
    node.metric={ name:row.values.display_name, field:property.name, unit:property.unit,
      column:type.mapping.columns[r.field]?.field, value, op:r.op, threshold:r.threshold }
  }
  const evidence=[{nodes:[node],edges:[]}]
  if (!Number.isFinite(value)) return {state:r.missing,summary:'缺少有效数值',reason:'请核对属性映射',evidence}
  const hit={ '>':value>r.threshold, '<':value<r.threshold, '=':value===r.threshold }[r.op]
  if (node.metric) {
    const u=property.unit || ''
    const comparison=({'>':'高于','<':'低于','=':'等于'})[r.op]
    return {state:hit?'命中':'一致',summary:property.name+' '+format(value)+u+'，'+(hit?'':'不')+comparison+format(r.threshold)+u,
      reason:hit?r.hit:'未触发阈值',evidence}
  }
  return {state:hit?'命中':'一致',summary:format(value)+' '+(hit?'满足':'不满足')+' '+r.op+' '+format(r.threshold),reason:hit?r.hit:'未触发阈值',evidence}
}
function cumulative(m,data,r,group,allowed,until) {
  const {row:owner, entries}=group
  const evidence=entries.map(x=>proof(x.path))
  const prop=getType(m,r.owner).properties.find(p=>p.code===r.field)
  const amount=owner.values[r.field]
  const limit=round(amount*r.threshold/100)
  if (prop?.unit!=='万元' || !Number.isFinite(amount)) return {state:r.missing,summary:'上限金额缺失',reason:'请核对上限字段与万元单位',evidence}
  if (entries.some(x=>!Number.isFinite(x.entry.values.amount))) return {state:r.missing,summary:'结算金额缺失',reason:'请核对来源和金额映射',evidence}
  const distinct=new Map(entries.map(x=>[x.entry.values.settlement_no,x.entry.values.amount]))
  if (distinct.has(undefined) || distinct.has(null)) return {state:r.missing,summary:'结算单号缺失',reason:'无法按业务键去重',evidence}
  let total=round([...distinct.values()].reduce((a,b)=>a+b,0))
  if (r.fn) {
    // 引用已冻结的聚合定义。归集路径与时间由本规则指定，先限制可读的结算集合。
    const fn={...r.fn,bind:'',paths:r.paths,from:r.from,until}
    const scoped={...data,links:data.links.filter(e=>e.relationTypeId!==r.paths[0].at(-1) || allowed.has(e.target))}
    const run=compute(m,scoped,fn,owner.id)
    if (run.value==null) return {state:run.state==='缺证'?r.missing:'报错',summary:run.state,reason:run.reason,evidence}
    if (!reconcile([...distinct.keys()],run.details.map(d=>d.key)).ok) return {state:'报错',summary:'函数取数与应查结算不一致',reason:'请核对去重键、时间和过滤条件',evidence}
    total=run.value
  }
  const difference=round(total-limit)
  const metrics={total,limit,difference,ratio:amount?round(total/amount*100):null}
  return {state:difference>0?'命中':'一致',metrics,evidence,
    summary:difference>0?'超出 '+format(difference)+' 万元':'已付 '+format(total)+' 万元',
    reason:(difference>0?r.hit:'未超过上限')+'。累计 '+format(total)+' 万元，上限 '+format(limit)+' 万元。'}
}

function inspect(m,data,r,scope,required) {
  const checks=[], expected=[]
  const field=getType(m,r.owner)?.properties.find(p=>p.code===r.field)
  const title=label(m,unit(m,r)), target=settlement(m)
  const entries=scope.entries
  const result=(key,keys,detail)=>checks.push({key,keys,...detail})
  const error=(key,message)=>result(key,[key],{state:'报错',summary:'无法计算',reason:message,evidence:[]})
  const groups=new Map()
  const until=[scope.until,r.until].filter(Boolean).sort()[0] || ''
  const allowed=new Set()
  const fail=message=>{
    for (const row of entries) { expected.push(row.name); error(row.name,message) }
  }
  if (!field || (r.kind!=='number' && !target)) fail('对象或属性缺失，请核对规则版本')
  else if (r.kind==='cap' && !target.properties.some(p=>p.code==='amount' && p.unit==='万元')) fail('结算金额的单位应为万元')
  else for (const row of entries) {
    const v=row.values
    if (row.typeId===target?.id && (!statuses.includes(v.status) || !v.paid_on)) {
      expected.push(row.name); error(row.name,'结算状态或付款日期缺失'); continue
    }
    if (row.typeId===target?.id && (!r.statuses.includes(v.status) || !within(v.paid_on,r.from,until))) {
      expected.push(row.name)
      result(row.name,[row.name],{state:'不适用',summary:v.status+' · '+v.paid_on,reason:'不满足本规则的状态或时间条件',evidence:[{nodes:[nodeInfo(m,row)],edges:[]}]})
      continue
    }
    if (r.kind==='cap') {
      try {
        const traces=trace(m,data,row,r.paths[0])
        if (traces.length!==1 || traces[0].missing) {
          expected.push(row.name)
          result(row.name,[row.name],{state:r.missing,summary:'无法唯一归集',reason:traces[0]?.missing || '出现多个归属对象',evidence:traces.map(proof)})
          continue
        }
        const owner=traces[0].row
        if (!groups.has(owner.name)) groups.set(owner.name,{row:owner,entries:[]})
        groups.get(owner.name).entries.push({entry:row,path:traces[0]})
        allowed.add(row.id)
      } catch(e) { expected.push(row.name); error(row.name,reason(e)) }
    } else {
      expected.push(row.name)
      try { result(row.name,[row.name],r.kind==='match'?matchOne(m,data,r,row):compareNumber(m,r,row)) }
      catch(e) { error(row.name,reason(e)) }
    }
  }
  expected.push(...groups.keys())
  for (const [key,group] of groups) {
    const keys=group.entries.map(x=>x.entry.name)
    try { result(key,keys,cumulative(m,data,r,group,allowed,until)) }
    catch(e) { result(key,keys,{state:'报错',summary:'无法计算',reason:reason(e),evidence:[]}) }
  }
  const coverage=reconcile(expected,checks.map(x=>x.key))
  const sources=reconcile(entries.map(x=>x.name),checks.flatMap(x=>x.keys))
  return {name:r.name,id:r.id,v:r.v,title,required,checks,coverage,sources,basis:r.basis,field:field?.name,description:r.description,
    ok:coverage.ok && sources.ok && !checks.some(x=>x.state==='报错')}
}

function anchor(m,id) {
  const paths=pathOptions(m,id)
  const expected=id===contract(m)?.id ? 1 : 2
  const path=paths.find(p=>p.length===expected)
  if (!path) throw Error('缺少从结算单追溯到'+label(m,id)+'的归集路径')
  return path
}
function scopedEntries(m,data,plan,options) {
  const s=settlement(m)
  const restricted=plan.statuses.filter(status=>statuses.includes(status) && (!options.statuses || options.statuses.includes(status)))
  if (!restricted.length) throw Error('当前筛选与方案允许的结算状态没有交集')
  const until=[options.until,plan.until].filter(Boolean).sort()[0] || ''
  if (until && plan.from && plan.from>until) throw Error('截止日期早于方案起始日期')
  const rows=data.rows.filter(row=>row.typeId===s?.id)
  if (!rows.length) throw Error('结算单来源或身份键不可用，无法核对覆盖范围')
  const entries=rows.filter(({values:v})=>restricted.includes(v.status) && v.paid_on && within(v.paid_on,plan.from,until))
  if (rows.some(({values:v})=>!statuses.includes(v.status) || !v.paid_on)) throw Error('结算状态或付款日期不完整，无法确定检查范围')
  const entryType=getType(m,plan.entry)
  if (!entryType) throw Error('检查入口已移除')
  if (plan.entry!==s.id) {
    const paths=anchor(m,plan.entry)
    const reached=entries.filter(row=>trace(m,data,row,paths).some(t=>!t.missing))
    return {entries:reached,unresolved:entries.filter(e=>!reached.includes(e)).map(e=>e.name),until,statuses:restricted}
  }
  return {entries,until,statuses:restricted,unresolved:[]}
}

function summaryGroups(m,data,plan,scope,groups) {
  const s=settlement(m)
  const byKey=new Map()
  for (const row of scope.entries) {
    let key=row.name
    if (plan.reportBy!==s.id) {
      const path=anchor(m,plan.reportBy)
      const links=trace(m,data,row,path)
      key=links.length===1 && !links[0].missing?links[0].row.name:'待核实 · '+row.name
    }
    if (!byKey.has(key)) byKey.set(key,{key,keys:[],items:[]})
    const group=byKey.get(key)
    group.keys.push(row.name)
    for (const g of groups) for (const x of g.checks) {
      if (!x.keys.includes(row.name)) continue
      const tag=[g.id,x.key,plan.dedup==='结算单'?row.name:''].join('/')
      if (!group.items.some(i=>i.tag===tag)) group.items.push({tag,state:x.state,rule:g.id,key:x.key})
    }
  }
  return [...byKey.values()]
}
export function runPlan(m,data,selection,options={}) {
  // 发布版本和草稿均从本地库解析，调用方传入的筛选只允许缩小范围。
  const plan=selection.v ? version(m.plans,selection.id,selection.v) : m.plans.find(p=>p.id===selection.id)?.draft
  if (!plan) throw Error('未找到检查方案版本')
  const scope=scopedEntries(m,data,plan,options)
  const items=plan.items.filter(item=>item.required || !options.optional || options.optional.includes(item.id))
  if (!items.length) throw Error('请选取至少一条规则')
  const groups=items.map(item=>{
    const r=version(m.rules,item.id,item.v)
    if (!r) throw Error('未找到方案指定的规则版本')
    return inspect(m,data,r,scope,item.required)
  })
  return {name:plan.name,v:plan.v,planId:plan.id,created:new Date().toISOString(),
    scope:{...scope,entries:scope.entries.map(e=>e.name),entry:label(m,plan.entry),from:plan.from,subject:label(m,plan.reportBy),dedup:plan.dedup},
    groups,summary:summaryGroups(m,data,plan,scope,groups)}
}
export function runRule(m,data,rule,options={}) {
  const r=clone(rule)
  if (!r.v) r.fn=clone(m.functions.find(f=>f.id===r.fnId)||null)
  if (r.kind==='change') {
    const decision=changeCheck(r,options.proposed,options.paid)
    const keys=['变更假设']
    const coverage=reconcile(keys,keys)
    const checks=[{key:keys[0],keys,...decision,summary:'拟变更 '+format(options.proposed)+' 万元 · 已付 '+format(options.paid)+' 万元',evidence:[]}]
    return {name:r.name,v:r.v,groups:[{...r,title:'合同变更',checks,coverage,sources:coverage,ok:true,required:true}]}
  }
  const scope=r.kind==='number' && r.owner!==settlement(m)?.id ?
    {entries:data.rows.filter(e=>e.typeId===r.owner)} :
    scopedEntries(m,data,{entry:settlement(m)?.id,statuses,from:'',until:''},options)
  const group=inspect(m,data,r,scope,true)
  return {name:r.name,v:r.v,groups:[group],scope:{...scope,entries:scope.entries.map(e=>e.name),entry:group.title}}
}
