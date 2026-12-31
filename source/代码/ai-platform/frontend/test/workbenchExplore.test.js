import test from 'node:test'
import assert from 'node:assert/strict'
import {seed} from '../src/ontologyPoc/sample.js'
import {upgradeBusinessObjects} from '../src/ontologyPoc/businessObjects.js'
import {upgradeRules} from '../src/ontologyPoc/rules.js'
import {upgradeBehaviors} from '../src/ontologyPoc/behaviors.js'
import {project} from '../src/ontologyPoc/model.js'

import { analyze, collect, compare, inquiry, redirect, sectionsFor } from '../src/workbench/explore.js'
import { startJob, advance, adjust, ticket, transition, lastNo } from '../src/workbench/plan.js'

function setup() {
  let m=upgradeBusinessObjects(upgradeRules(upgradeBehaviors(seed()))), data=project(m)
  m.plans = []
  return {m,data,facts:collect(m,data)}
}
test('无方案按三条证据路径去重，独立核对时序与入库',()=>{
  const { facts } = setup()
  const r = analyze(facts,true)
  assert.equal(facts.count,11)
  assert.equal(r.groups.length,8)
  assert.deepEqual(r.matches.map(g=>[g.key,g.limit,g.items[0].amount,g.extra[0].amount,g.days]),
    [['CG-2026-007',50,50,20,2],['CG-2026-008',60,60,12,2]])
  assert.equal(r.matches[0].extra[0].receipts[0].amount,20)
  assert.equal(r.matches[1].extra[0].receipts[0].amount,undefined)
  assert.match(r.notices.join(),/RK-011.*不能/)
  assert.equal(r.conflicts[0].key,'CG-2026-009')
  assert.equal(r.groups.find(g=>g.key.endsWith('005')).state,'尚未付足')
  assert.ok(r.ranking.length)
  assert.equal(sectionsFor(null,facts,r).some(s=>s.title==='方案检查'),false)
})
test('同日不猜顺序，多笔累计付足与第一笔付足区分，金额缺失不转零',()=>{
  const pay=(day,amount)=>({date:'2026-04-0'+day,amount,limit:100,contracts:[]})
  assert.equal(compare([pay(1,100),pay(1,20)]).state,'同日先后待核实')
  assert.equal(compare([pay(1,undefined),pay(2,20)]).state,'金额或日期待核实')
  const group=compare([pay(3,20),pay(2,40),pay(1,60)])
  assert.equal(group.state,'累计付足后追加')
  assert.equal(group.days,1)
})
test('改向、暂停、停止和任务切换后拒绝迟到步骤，保留旧范围',()=>{
  const {facts}=setup()
  const frame={no:2,facts}
  let turn={id:'item',frame,job:startJob(frame,inquiry)}
  const task={id:'task',turns:[turn]}
  const original=ticket(task,turn)
  assert.equal(lastNo(task),2)
  assert.equal(advance({...task,id:'other'},original),undefined)
  for(const status of ['paused','stopped']){
    assert.equal(advance({...task,turns:[transition(turn,status)]},original),undefined)
  }
  task.turns[0]=turn=advance(task,original)
  assert.equal(advance(task,original),undefined)
  const old=ticket(task,turn)
  task.turns[0]=turn=adjust(turn,redirect)
  assert.equal(advance(task,old),undefined)
  while(turn.job.status==='running') task.turns[0]=turn=advance(task,ticket(task,turn))
  assert.equal(turn.doc.layout[0],'timeline')
  assert.ok(!turn.doc.layout.includes('rank'))
  assert.equal(turn.frame,frame)
})
