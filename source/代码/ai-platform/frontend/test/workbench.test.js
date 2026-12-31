import test from 'node:test'
import assert from 'node:assert/strict'
import { seed } from '../src/ontologyPoc/sample.js'
import { upgradeBusinessObjects } from '../src/ontologyPoc/businessObjects.js'
import { upgradeBehaviors } from '../src/ontologyPoc/behaviors.js'
import { upgradeRules, saveVersion, latest } from '../src/ontologyPoc/rules.js'
import { project } from '../src/ontologyPoc/model.js'
import { bindingStorageKey, loadBindingCounts, storageKey, legacyStorageKey, loadLibrary } from '../src/skillsPoc/model.js'
import { taskKey, readTasks, persist, reviewSkill, readProfile, saveProfile } from '../src/workbench/storage.js'
import { example, inspectPayments, interpret, selectPlan, summarize } from '../src/workbench/review.js'

const origin = 'http://test.invalid'
const user = 'a'
const storage = () => {
  const map = new Map()
  return { getItem: k => map.get(k) ?? null, setItem: (k,v) => map.set(k,v) }
}
const read = store => readProfile(store, user, origin)
function setup() {
  const m = upgradeBusinessObjects(upgradeRules(upgradeBehaviors(seed())))
  const data = project(m)
  const skill = reviewSkill(read(storage()))
  const run = (opts = {}) => inspectPayments(m, data, selectPlan(m, opts), opts.include, skill)
  return { m, data, run }
}

test('只分派采购检查，口径问答、其他主题与写入请求不运行方案', () => {
  for (const text of ['你好', '什么是归属', '为什么已核销不一定代表已付款？', '天气如何', '审批采购付款', '查看未付款采购款']) {
    assert.ok(interpret(text).reply)
  }
  assert.deepEqual(interpret(example), { only:false, include:false, paidOnly:false })
  assert.equal(interpret('只查已付款，不纳入已核销').include,false)
  assert.equal(interpret('只检查已付款结算单的合同归属').only, true)
  assert.equal(interpret('把已核销也纳入', true).include, true)
})

test('按规则覆盖选取方案，核实来源、归集键、累计交叉和三条证据', () => {
  const { m, run } = setup()
  m.plans.reverse()
  const batch = run(interpret(example))
  const { hits, involved, conflicts, issues } = summarize(batch)
  assert.equal(batch.plan.code, 'PAY_REVIEW')
  assert.equal(batch.scope.entries.length, 11)
  assert.deepEqual(batch.scope.excluded.map(x => [x.status, x.keys.length]), [['已核销',1],['已申请',3]])
  assert.deepEqual(batch.groups.map(g => [g.sources.ok,g.coverage.ok,g.coverage.actual.length]), [[true,true,11],[true,true,8],[true,true,8]])
  assert.equal(issues.length, 0)
  assert.equal(involved.size, 5)
  assert.equal(hits.length, 4)
  assert.equal(conflicts[0].check.key, 'JS-2026-014')
  assert.deepEqual(conflicts[0].check.evidence.map(p => p.nodes.at(-1).name), ['CT-2026-009','CT-2026-010','CT-2026-010'])
  assert.deepEqual(hits.slice(1).map(r => r.check.metrics.difference), [30,20,12])
  assert.deepEqual(hits[1].check.keys,hits[2].check.keys)
  assert.equal(batch.skill.version,1)
})

test('仅查归属与扩大入口互不越界，未发布和版本漂移给出提示', () => {
  const { m, run } = setup()
  const base = run()
  const single = run({ only:true })
  assert.equal(single.scope.entries.length,11)
  assert.equal(single.groups.length,1)
  assert.equal(summarize(single).hits.length,1)
  assert.deepEqual(summarize(single).missing,['合同上限','订单上限'])
  assert.throws(() => run({ selection:single.plan,include:true }), /适用状态/)
  const wide = run({ include:true })
  assert.equal(wide.scope.entries.length,12)
  assert.deepEqual(wide.groups.map(g => g.checks.find(c => c.key === 'JS-2026-006').state), ['一致','不适用','不适用'])
  assert.equal(base.scope.entries.length,11)
  const plan = latest(m.plans[0])
  saveVersion(m,'plans',{ ...plan,name:'新版',items:plan.items.slice(0,2) },true)
  assert.equal(run().plan.v,2)
  assert.throws(() => run({ selection:base.plan }), /方案版本/)
  assert.equal(base.plan.v,1)
  assert.equal(base.rules.length,3)
  m.plans = []
  assert.throws(() => run(), /已发布/)
})

test('移除关联后重新计算并单列缺证，不污染旧快照', () => {
  const { data, run } = setup()
  const first = run()
  const id = data.rows.find(row => row.name === 'JS-2026-014').id
  data.links = data.links.filter(link => link.target !== id)
  const next = summarize(run())
  assert.equal(next.hits.length,3)
  assert.ok(next.issues.some(s => s.includes('JS-014') && s.includes('缺证')))
  assert.equal(summarize(first).conflicts[0].check.evidence.length,3)
})

test('复用旧技能库和绑定计数，不覆盖其他智能体，拒绝停用和缺版本', () => {
  const store = storage()
  const rows = loadLibrary(null)
  const key = bindingStorageKey(user,origin)
  store.setItem(legacyStorageKey(user),JSON.stringify({ schema:1,rows }))
  store.setItem(key, JSON.stringify({ other:['regulatory-review'] }))
  const original = read(store)
  saveProfile(store,original,{ ...original.profile, name:'测试' })
  assert.equal(read(store).profile.name,'测试')
  assert.deepEqual(JSON.parse(store.getItem(key)).agents.other,['regulatory-review'])
  assert.equal(loadBindingCounts(store,user,origin)['regulatory-review'],2)
  assert.throws(() => saveProfile(store,original,original.profile), /其他窗口/)
  rows[0].disabled = true
  store.setItem(storageKey(user,origin),JSON.stringify({ schema:1,rows }))
  assert.throws(() => reviewSkill(read(store)),/停用/)
  rows[0].disabled = false
  rows[0].versions[0].version = 2
  store.setItem(storageKey(user,origin),JSON.stringify({ schema:1,rows }))
  assert.throws(() => reviewSkill(read(store)),/版本缺失/)
  const current = read(store)
  saveProfile(store,current,{ ...current.profile,skills:[] })
  assert.throws(() => reviewSkill(read(store)),/请先绑定/)
  assert.equal(loadBindingCounts(store,user,origin)['regulatory-review'],1)
})

test('任务按站点和账号隔离，刷新可读，失败与旧窗口均不覆盖已有任务', () => {
  const store = storage()
  const key = taskKey(user,origin)
  const { run } = setup()
  const data = { schema:1, active:'1', tasks:[{ id:'1', turns:[{ question:example,batch:run() }] }] }
  persist(store,key,null,data)
  const saved = readTasks(store,key)
  assert.deepEqual(saved.data,data)
  assert.equal(readTasks(store,taskKey('b',origin)).data.tasks.length,0)
  assert.equal(readTasks(store,taskKey(user,'https://test.invalid')).data.tasks.length,0)
  assert.throws(() => persist(store,key,null,{}),/其他窗口/)
  store.setItem = () => { throw Error('quota') }
  assert.throws(() => persist(store,key,saved.raw,{}),/保存失败/)
  assert.equal(readTasks(store,key).raw,saved.raw)
  assert.throws(() => readTasks({getItem:()=>'{}'},key),/无法识别/)
})
