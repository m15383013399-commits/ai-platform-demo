import test from 'node:test'
import assert from 'node:assert/strict'
import { seed } from '../src/ontologyPoc/sample.js'
import { project, compute } from '../src/ontologyPoc/model.js'
import { availability, balance, upgradeBehaviors, validateBehaviors, isPaidFunction } from '../src/ontologyPoc/behaviors.js'

test('升级保留原模型，移除行为后不重新填入', () => {
  const model = seed()
  model.functions[0].name = '历史口径'
  const previous = JSON.stringify([model.types,model.relations,model.functions])
  upgradeBehaviors(model)
  assert.equal(JSON.stringify([model.types,model.relations,model.functions]),previous)
  assert.equal(model.behaviors[1].actions.length,0)
  assert.equal(model.behaviors[0].actions.length,4)
  validateBehaviors(model)
  model.behaviors = []
  assert.equal(upgradeBehaviors(model).behaviors.length,0)
})
test('动作可用性区分角色、前置状态、绑定和审批阶段', () => {
  const { behaviors:[b], actions } = upgradeBehaviors(seed())
  const context = { role:'采购经办人', state:'履约中', stage:'草稿' }
  assert.deepEqual(actions.map(a => availability(b,a,context).label),['未绑定','可用','前置条件未满足','无权'])
  assert.equal(availability(b,actions[1],{...context,state:'已终止'}).label,'前置条件未满足')
  assert.equal(availability(b,actions[2],{...context,stage:'审批中'}).label,'可用')
  assert.equal(availability(b,actions[3],{...context,role:'合同管理员'}).label,'前置条件未满足')
  assert.equal(availability(b,actions[3],{...context,role:'合同管理员',stage:'已批准'}).label,'可用')
})
test('跨行为引用同一动作，不能删除使用中的定义或计算函数', () => {
  const m = upgradeBehaviors(seed())
  const shared = m.actions[1].id
  m.behaviors[1].actions.push(shared)
  m.behaviors[0].actions = m.behaviors[0].actions.filter(id => id !== shared)
  validateBehaviors(m)
  assert.throws(() => validateBehaviors({...m, actions:[]}),/仍在引用/)
  assert.throws(() => validateBehaviors({...m, functions:[]}),/解除函数/)
  assert.throws(() => validateBehaviors({...m, types:[]}),/业务行为/)
})
test('拒绝重复动作参数、未设置权限及审批条件冲突', () => {
  const m = upgradeBehaviors(seed())
  const a = m.actions[1]
  a.params.push({...a.params[0]})
  assert.throws(() => validateBehaviors(m),/参数编码重复/)
  a.params.pop()
  a.stage = '已批准'
  assert.throws(() => validateBehaviors(m),/不能再次发起审批/)
  a.roles = []
  assert.throws(() => validateBehaviors(m),/角色/)
})
test('假设试算与实例试算均只读，缺失金额不按零处理', () => {
  const m = upgradeBehaviors(seed())
  const data = project(m)
  const before = JSON.stringify([m,data])
  const contract = {amount:100,paid:80}
  assert.equal(balance(70,contract.paid),-10)
  assert.equal(contract.amount,100)
  assert.equal(balance(70,null),null)
  assert.equal(balance(0,0),0)
  const f = m.functions.find(f => m.behaviors[0].functions.includes(f.id))
  assert.ok(isPaidFunction(m,f))
  const { id } = data.rows.find(r => r.name === 'CT-2026-007')
  assert.equal(balance(70,compute(m,data,{...f,until:'2026-04-11'},id).value),20)
  assert.equal(balance(70,compute(m,data,f,id).value),0)
  assert.equal(JSON.stringify([m,data]),before)
})
