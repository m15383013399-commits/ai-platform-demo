import test from 'node:test'
import assert from 'node:assert/strict'
import { seed } from '../src/ontologyPoc/sample.js'
import { compute, project, pathsTo, validate } from '../src/ontologyPoc/model.js'

function trial(m, options = {}, name = 'CT-2026-007') {
  const p = project(m)
  return compute(m, p, { ...m.functions[0], ...options }, p.rows.find(r => r.name === name)?.id)
}
test('两笔结算每笔三条路径，按结算单号去重，含截止日', () => {
  const m = seed()
  const before = JSON.stringify(m)
  assert.equal(pathsTo(m,1,5).length,3)
  assert.equal(trial(m,{until:'2026-04-11'}).value,50)
  const result = trial(m)
  assert.deepEqual([result.hits,result.details.length,result.value,result.unit],[6,2,70,'万元'])
  assert.deepEqual(result.details.map(r => r.key),['JS-2026-010','JS-2026-011'])
  assert.equal(trial(m,{from:'2026-04-12'}).value,20)
  assert.equal(JSON.stringify(m),before)
})
test('日期、条件与计数均按本次配置计算', () => {
  const m = seed()
  assert.equal(trial(m, { operation:'COUNT', bind:'' }).value,2)
  assert.equal(trial(m, { operation:'MAX' }).value,50)
  assert.equal(trial(m, { operation:'MIN' }).value,20)
  assert.equal(trial(m, { until:'' },'CT-2026-008').value,72)
  assert.equal(trial(m, { equals:'已申请', paths:[[15]] }, 'CT-2026-002').value,20)
  assert.equal(trial(m, { from:'2026-04-14' }).state,'配置错误')
})
test('归属冲突和缺少发票时不把部分结果当作全量', () => {
  const m = seed()
  for (const name of ['CT-2026-009','CT-2026-010']) {
    const r = trial(m, { until:'' },name)
    assert.equal(r.state,'缺证')
    assert.equal(r.value,null)
    assert.match(r.reason,/JS-2026-014/)
  }
  assert.equal(trial(m, { equals:'已申请' },'CT-2026-002').state,'缺证')
})
test('可区分零值、无数据、断开映射和错误输入', () => {
  const m = seed(), p = project(m)
  const origin = p.rows.find(r => r.name === 'CT-2026-007')
  for (const r of p.rows.filter(r => r.typeId===5)) r.values.amount = 0
  assert.equal(compute(m,p,m.functions[0],origin.id).value,0)
  assert.equal(trial(m,{until:'2026-04-10'}).state,'无数据')
  m.types[4].mapping.columns.amount.field = 'settlement_code'
  assert.equal(trial(m).state,'计算错误')
  m.types[4].mapping.columns.amount.field = ''
  assert.equal(trial(m).state,'缺证')
})
test('修改身份键、关联字段和单位换算后重新投影', () => {
  const m = seed()
  assert.equal(project(m).rows.length,69)
  m.types[4].mapping.columns.amount.factor = 1
  assert.equal(trial(m).value,700000)
  m.relations[0].mapping.left = ''
  assert.equal(trial(m).state,'缺证')
  m.types[4].mapping.key = 'settlement_status'
  assert.equal(project(m).rows.filter(r => r.typeId===5).length,0)
})
test('拒绝循环依赖、失效路径和不匹配的返回单位', () => {
  const m = seed(), f = m.functions[0]
  assert.ok(validate(m,{...f,target:1,paths:[[]],date:'',filter:'',value:'paid',key:'contract_no'}))
  assert.ok(validate(m,{...f,paths:[[11,14]]}))
  m.types[4].properties[1].unit = '元'
  assert.ok(validate(m,f))
})
