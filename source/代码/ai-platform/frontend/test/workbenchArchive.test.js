import test from 'node:test'
import assert from 'node:assert/strict'
import { seed } from '../src/ontologyPoc/sample.js'
import { upgradeBusinessObjects } from '../src/ontologyPoc/businessObjects.js'
import { upgradeRules } from '../src/ontologyPoc/rules.js'
import { upgradeBehaviors } from '../src/ontologyPoc/behaviors.js'
import { project } from '../src/ontologyPoc/model.js'
import { parseSkill,serializeSkill } from '../src/skillsPoc/markdown.js'
import { skillDraft,methodText } from '../src/workbench/governance.js'
import { collect, analyze, sectionsFor } from '../src/workbench/explore.js'
import { selectPlan, inspectPayments } from '../src/workbench/review.js'
import { reviewOptions, requestFor, evaluate, preview, confirmRequest, newTemplate, freezeResult,
  extract, sharedView, exportText } from '../src/workbench/governance.js'

function setup() {
  const m=upgradeBusinessObjects(upgradeRules(upgradeBehaviors(seed())))
  const data=project(m)
  const options=reviewOptions(m,data,'SUPPLIER')
  const form={type:'SUPPLIER',object:'S001',role:'采购经办人',state:'待复核',values:{note:'履约核对'}}
  return {m,data,options,form}
}
test('复核只用本体定义区分未定义、未绑定、无权、前置条件和审批',()=>{
  const {m,data,options,form}=setup()
  assert.equal(evaluate(reviewOptions(m,data,'SETTLEMENT'),form,true).label,'未定义')
  assert.equal(evaluate(options,form,true).label,'需审批')
  assert.equal(evaluate(options,form,false).label,'无权')
  assert.equal(evaluate(options,{...form,role:'审计人员'},true).label,'无权')
  assert.equal(evaluate(options,{...form,state:'已复核'},true).label,'前置条件未满足')
  options.action.binding=''
  assert.equal(evaluate(options,form,true).label,'未绑定')
})
test('申请预览不写入，修改后原确认失效，拒绝重复申请',()=>{
  const {options,form}=setup(),records=[]
  const original=preview(options,form,true,records)
  assert.equal(records.length,0)
  form.values.note='修改'
  assert.throws(()=>confirmRequest(options,form,true,records,original),/变更/)
  const next=preview(options,form,true,records)
  records.push(confirmRequest(options,form,true,records,next))
  assert.equal(records[0].status,'待审批')
  assert.throws(()=>confirmRequest(options,form,true,records,next),/已有/)
  assert.throws(()=>preview(options,{...form,values:{}},true,[]),/复核原因/)
})
test('快照保留旧证据，模板按当前范围重新取数，报告保留出处',()=>{
  const {m,data}=setup()
  const run=until=>inspectPayments(m,data,selectPlan(m,{}),false,{name:'检查',version:1},until)
  const batch=run('')
  batch.no=1
  const facts=collect(m,data,batch.scope)
  const turn={id:'original',question:'私有问题',batch,frame:{facts,no:1,skill:{name:'探索',version:1}},
    job:{suppliers:false},doc:{revision:1,layout:['timeline'],sections:sectionsFor(batch,facts,analyze(facts))}}
  const snap=freezeResult({id:'task'},turn,'snap')
  const template=newTemplate({id:'task'},turn,'template')
  assert.deepEqual(requestFor('给这两笔付款发起复核',turn).keys,['JS-2026-011','JS-2026-013'])
  assert.equal(requestFor('发起供应商复核',turn,'CG-2026-008').keys.length,1)
  assert.ok(!JSON.stringify(template).includes('JS-'))
  assert.ok(!JSON.stringify(snap).includes('私有问题'))
  turn.doc.sections[0].text='已修订'
  assert.doesNotMatch(exportText(snap.turn),/已修订/)
  assert.match(exportText(snap.turn),/JS-2026-013/)
  assert.equal(run('2026-04-13').scope.entries.length,8)
  assert.equal(snap.turn.batch.scope.entries.length,11)
})
test('经验只共享经过审核的通用步骤，隔离单号、链接和任务来源，支持撤回',()=>{
  const entry=extract({doc:{sections:[{text:'JS-2026-008 http://example.com'}]}},'业务经验','审批人')
  assert.equal(sharedView(entry,'审批人'),null)
  entry.status='已共享'
  assert.equal(sharedView(entry,'采购经办人'),null)
  assert.doesNotMatch(JSON.stringify(sharedView(entry,'审批人')), /JS-|http|turnId/)
  assert.match(sharedView(entry,'审批人').text,/付款/)
  entry.status='已撤回'
  assert.equal(sharedView(entry,'审批人'),null)
})
test('规则草稿含判定口径，技能草稿可被原技能库解析且不带私有数据',()=>{
  const source={doc:{sections:[{text:'私有修订 JS-2026-013'}]},batch:{groups:[{area:'归属'}]}}
  const skill=extract(source,'技能草稿','审计人员')
  const parsed=parseSkill(serializeSkill(skillDraft(skill)))
  assert.equal(parsed.mode,'只读')
  assert.match(parsed.body,/首次付款/)
  assert.doesNotMatch(parsed.body,/JS-|私有修订/)
  assert.match(methodText(extract(source,'规则草稿','审计人员')),/指向不同的合同编号/)
})
