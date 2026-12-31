import test from 'node:test'
import assert from 'node:assert/strict'
import { seed } from '../src/ontologyPoc/sample.js'
import { clone, compute, project } from '../src/ontologyPoc/model.js'
import { upgradeBehaviors, validateBehaviors } from '../src/ontologyPoc/behaviors.js'
import { byCode, latest, saveVersion, upgradeRules, refKey } from '../src/ontologyPoc/rules.js'
import { runRule, runPlan } from '../src/ontologyPoc/checks.js'
import { upgradeBusinessObjects } from '../src/ontologyPoc/businessObjects.js'
import { associations, visibleGraph } from '../src/ontologyPoc/associationGraph.js'

const previous = () => upgradeRules(upgradeBehaviors(seed()))
const sample = () => upgradeBusinessObjects(previous())

test('本地旧模型只扩充一次，保留定义、记录与后续编辑',()=>{
  const m = previous()
  m.types[0].description = '保留合同备注'
  m.behaviors[0].description = '保留变更说明'
  m.reports.push({id:888,name:'历史报告'})
  const plans = clone(m.plans)
  upgradeBusinessObjects(m)
  assert.equal(m.types[0].description,'保留合同备注')
  assert.equal(m.behaviors[0].description,'保留变更说明')
  assert.equal(m.reports[0].name,'历史报告')
  assert.deepEqual(m.plans,plans)
  m.behaviors[0].participants = []
  const saved = clone(m)
  assert.deepEqual(upgradeBusinessObjects(m),saved)
  validateBehaviors(m)
})

test('非单据主数据沿业务编码汇总，原采购核对范围不变',()=>{
  const m = sample(), data = project(m)
  assert.deepEqual([m.types.length,m.relations.length,data.rows.length,data.links.length],[8,12,77,157])
  assert.deepEqual(Object.values(data.problems).flat(),[])
  for (const [code,values,hit] of [['SUPPLIER',[945,205,185],'S002'],['MATERIAL',[10,3,4],'M002'],['PROCUREMENT_ORG',[780,310],'P01']]) {
    const owner = byCode(m,code).id
    const f = m.functions.find(f=>f.owner===owner)
    const rows = data.rows.filter(row=>row.typeId===owner)
    assert.deepEqual(rows.map(row=>compute(m,data,f,row.id).value),values)
    const r = m.rules.map(latest).find(r=>r.owner===owner)
    const result = runRule(m,data,r).groups[0]
    assert.equal(result.ok,true)
    const metric = result.checks[0].evidence[0].nodes[0].metric
    assert.equal(metric.name,rows[0].values.display_name)
    assert.equal(metric.value,rows[0].values[r.field])
    assert.deepEqual(result.checks.filter(c=>c.state==='命中').map(c=>c.key),[hit])
  }
  const report = runPlan(m,data,latest(m.plans[0]),{})
  assert.equal(report.scope.entries.length,15)
  assert.deepEqual(['一致','缺证','命中'].map(s=>report.groups[0].checks.filter(c=>c.state===s).length),[12,2,1])
})

test('主体、参与、规则、属性、函数与动作来自模型引用，变更后无残留',()=>{
  const m = sample(), supplier = byCode(m,'SUPPLIER')
  const graph = associations(m,supplier.id)
  const names = graph.edges.map(e=>e.relationName)
  for (const name of ['参与','主体','定义','检查','取值','计算','引用','约束','包含']) assert.ok(names.includes(name),name)
  const change = m.behaviors.find(b=>b.code==='CHANGE_CONTRACT')
  assert.ok(graph.nodes.some(n=>n.data===change))
  const b = m.behaviors.find(b=>b.owner===supplier.id)
  const fn = m.functions.find(f=>f.owner===supplier.id)
  assert.ok(graph.edges.some(e=>e.source==='behavior/'+b.id && e.target==='fn/'+fn.id))
  const limited = visibleGraph(graph,['fn','rule'])
  assert.deepEqual(limited.nodes.map(n=>n.kind),['object','fn','rule'])
  assert.ok(limited.nodes.every(n=>n.layout && n.layout.y>0 && n.layout.y<1))
  assert.ok(limited.edges.every(e=>[e.source,e.target].every(id=>limited.nodes.some(n=>n.id===id))))
  change.participants = []
  b.actions = []
  const updated = associations(m,supplier.id)
  assert.ok(!updated.nodes.some(n=>n.data===change || n.kind==='action'))
  b.participants = [99999]
  assert.throws(()=>validateBehaviors(m),/参与对象/)
})

test('行为固定旧版，关联图保留旧引用和最新版本，只读用户看不到草稿',()=>{
  const m = sample()
  const old = m.rules.map(latest).find(r=>r.kind==='change')
  const next = saveVersion(m,'rules',{...old,name:'新上限'},true)
  saveVersion(m,'rules',{...next,name:'尚未发布'},false)
  const own = associations(m,old.owner,true), viewer = associations(m,old.owner,false)
  assert.ok(own.nodes.some(n=>n.name==='尚未发布'))
  assert.ok(!viewer.nodes.some(n=>n.name==='尚未发布'))
  for (const r of [old,next]) {
    assert.ok(viewer.edges.some(e=>e.source===refKey(r) && e.target==='fn/'+r.fnId && e.relationName==='引用快照'))
  }
})

