import test from 'node:test'
import assert from 'node:assert/strict'
import { seed } from '../src/ontologyPoc/sample.js'
import { clone,project } from '../src/ontologyPoc/model.js'
import { upgradeBehaviors } from '../src/ontologyPoc/behaviors.js'
import { latest, upgradeRules, saveVersion, defaultRule, refKey, changeCheck, version } from '../src/ontologyPoc/rules.js'
import { runPlan, runRule, reconcile } from '../src/ontologyPoc/checks.js'

function ready() {
  const m=upgradeRules(upgradeBehaviors(seed()))
  const data=project(m)
  const report=(options={},i=0)=>runPlan(m,data,latest(m.plans[i]),options)
  return {m,data,report}
}
const find=(g,key)=>g.checks.find(row=>row.key===key)
const counts=g=>g.checks.reduce((out,x)=>{out[x.state]=(out[x.state]||0)+1;return out},{})
test('15 笔结算逐单核对，11 笔已付款、3 笔已申请、1 笔已核销',()=>{
  const {report}=ready()
  const all=report()
  assert.deepEqual(counts(all.groups[0]),{一致:12,缺证:2,命中:1})
  assert.deepEqual(counts(report({},1).groups[0]),{一致:10,命中:1})
  assert.equal(report({statuses:['已付款','已申请']}).scope.entries.length,14)
  assert.equal(report({statuses:['已申请']}).scope.entries.length,3)
  assert.equal(report({statuses:['已核销']}).scope.entries.length,1)
  for (const g of all.groups) {
    assert.equal(g.ok,true)
    assert.deepEqual(new Set(g.sources.actual),new Set(all.scope.entries))
  }
})
test('同金额也识别归属冲突，保留证据、供应商与缺失位置',()=>{
  const {report}=ready()
  const g=report().groups[0], conflict=find(g,'JS-2026-014')
  assert.deepEqual(conflict.evidence.map(p=>p.nodes.at(-1).name),['CT-2026-009','CT-2026-010','CT-2026-010'])
  assert.deepEqual(conflict.evidence[2].nodes.slice(0,4).map(n=>n.amount),[40,40,40,40])
  assert.match(conflict.reason,/S002.*S003/)
  assert.match(find(g,'JS-2026-002').reason,/发票/)
  const incomplete=find(g,'JS-2026-003')
  assert.match(incomplete.reason,/采购合同.*入库单/)
  assert.match(incomplete.summary,/候选 CT-2026-003/)
})
test('按合同和订单独立归集，截止日参与试算，非付款不适用',()=>{
  const {report}=ready()
  const [,c,o]=report().groups
  assert.deepEqual(find(c,'CT-2026-007').metrics,{total:70,limit:40,ratio:175,difference:30})
  assert.equal(find(o,'CG-2026-007').metrics.difference,20)
  assert.equal(find(o,'CG-2026-008').metrics.difference,12)
  assert.equal(find(c,'CT-2026-008').state,'一致')
  assert.equal(find(c,'JS-2026-002').state,'不适用')
  assert.equal(find(report({until:'2026-04-11'}).groups[1],'CT-2026-007').metrics.total,50)
  assert.equal(find(report({until:'2026-04-13'}).groups[1],'CT-2026-007').metrics.total,70)
})
test('两份方案复用 V1，改草稿及发布新版均不改变旧方案或旧快照',()=>{
  const {m,data,report}=ready()
  const old=clone(report())
  const r=latest(m.rules[0])
  const v1=JSON.stringify(r)
  const draft=saveVersion(m,'rules',{...r,name:'另一个口径',missing:'报错'},false)
  assert.equal(counts(runRule(m,data,draft).groups[0]).报错,2)
  const v2=saveVersion(m,'rules',draft,true)
  assert.equal(v2.v,2)
  assert.equal(JSON.stringify(version(m.rules,r.id,1)),v1)
  assert.equal(report().groups[0].name,r.name)
  assert.equal(report({},1).groups[0].name,r.name)
  const plan=clone(latest(m.plans[0]))
  plan.items[0].v=2
  saveVersion(m,'plans',plan,true)
  assert.equal(report().groups[0].name,v2.name)
  assert.equal(report().groups[0].ok,false)
  assert.equal(counts(old.groups[0]).缺证,2)
  assert.equal(counts(runPlan(m,data,plan).groups[0]).缺证,2)
})
test('固定范围和必查规则无法用临时选项、替换对象或扩大日期绕开',()=>{
  const {m,data,report}=ready()
  const forged=clone(latest(m.plans[1]))
  forged.statuses.push('已申请')
  forged.items=[]
  assert.equal(runPlan(m,data,forged,{statuses:['已申请','已付款'],optional:[]}).scope.entries.length,11)
  assert.throws(()=>report({statuses:['已核销']},1),/交集/)
  const plan=clone(latest(m.plans[0]))
  plan.items[1].required=false
  plan.until='2026-04-11'
  saveVersion(m,'plans',plan,true)
  const out=report({optional:[],until:'2027-12-31'})
  assert.equal(out.scope.until,plan.until)
  assert.equal(out.groups.length,2)
  assert.equal(out.groups[1].name,'订单累计付款超额')
})
test('同数换键、重复、空集都不能标为对账通过',()=>{
  const diff=reconcile(['001','002'],['002','003'])
  assert.deepEqual(diff.missing,['001'])
  assert.deepEqual(diff.extra,['003'])
  assert.equal(diff.ok,false)
  assert.equal(reconcile(['001'],['001','001']).ok,false)
  assert.equal(reconcile([],[]).ok,false)
})
test('数值规则可发布，行为引用固定版本，变更试算不写业务数据',()=>{
  const {m,data}=ready()
  const rule=saveVersion(m,'rules',{...defaultRule(m,'number',5),name:'结算单阈值',code:'BIG_PAY',threshold:50},true)
  const before=JSON.stringify([m,data])
  assert.equal(find(runRule(m,data,rule).groups[0],'JS-2026-001').state,'命中')
  const change=latest(m.rules[3])
  assert.ok(m.behaviors[0].rules.includes(refKey(change)))
  assert.equal(changeCheck(change,70,80).state,'命中')
  assert.equal(changeCheck(change,80,80).state,'一致')
  assert.equal(JSON.stringify([m,data]),before)
})
test('旧模型升级保留自定义名称与已绑定函数，规则内保存发布时的函数口径',()=>{
  const m=upgradeBehaviors(seed())
  m.behaviors[0].rules.push('待核对的旧名称')
  upgradeRules(m)
  assert.ok(m.behaviors[0].rules.includes('待核对的旧名称'))
  m.functions[0].operation='MAX'
  const result=runPlan(m,project(m),latest(m.plans[0]))
  assert.equal(find(result.groups[1],'CT-2026-007').metrics.total,70)
  assert.equal(upgradeRules(m).rules.length,4)
})
