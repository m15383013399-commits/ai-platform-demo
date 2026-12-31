import test from 'node:test'
import assert from 'node:assert/strict'
import { bindingStorageKey, loadBindingCounts, storageKey } from '../src/skillsPoc/model.js'
import { readProfile, saveProfile, removeProfile, reviewSkill, taskKey } from '../src/workbench/storage.js'

const username = 'tester'
const origin = 'https://example.invalid'
const id = 'skill-example'
function setup() {
  const data = new Map()
  const store = { getItem: key => data.get(key) ?? null, setItem: (key, value) => data.set(key, value) }
  const read = agentId => readProfile(store, username, origin, agentId)
  const create = (name = '核查员') => {
    const source = read()
    saveProfile(store, { ...source, agentId: id }, { ...source.profile, name })
  }
  return { store, read, create }
}

test('新建、编辑、移除技能智能体不改变默认助手和其他绑定', () => {
  const { store, read, create } = setup()
  store.setItem(bindingStorageKey(username, origin), JSON.stringify({ existing: ['regulatory-review'] }))
  saveProfile(store, read(), read().profile)
  const original = read().profile
  create()
  assert.equal(read(id).profile.name, '核查员')
  assert.equal(read(id).profile.skills.length, 2)
  assert.equal(reviewSkill(read(id)).version, 1)
  assert.equal(loadBindingCounts(store, username, origin)['regulatory-review'], 3)
  const edit = read(id)
  saveProfile(store, edit, { ...edit.profile, skills: edit.profile.skills.slice(1) })
  assert.throws(() => reviewSkill(read(id)), /请先绑定/)
  assert.equal(reviewSkill(read(id), 'exploratory-analysis').version, 1)
  assert.throws(() => removeProfile(store, edit), /其他窗口/)
  removeProfile(store, read(id))
  assert.throws(() => read(id), /不存在/)
  assert.deepEqual(read().profile, original)
  assert.deepEqual(read().agents.existing, ['regulatory-review'])
  assert.equal(loadBindingCounts(store, username, origin)['exploratory-analysis'], 1)
})

test('新智能体的配置和工作台任务按账号、站点、智能体分别隔离', () => {
  const { store, read, create } = setup()
  create()
  assert.throws(() => readProfile(store, 'viewer', origin, id), /不存在/)
  assert.throws(() => readProfile(store, username, 'other', id), /不存在/)
  assert.throws(() => read('constructor'), /不存在/)
  assert.equal(new Set([taskKey(username, origin), taskKey(username, origin, id), taskKey(username, origin, 'skill-b'),
    taskKey('other', origin, id), taskKey(username, 'other', id)]).size, 5)
})

test('绑定固定发布版本，停用后不再执行或保存，旧记录仍可读', () => {
  const { store, read, create } = setup()
  create()
  const rows = read().rows
  const update = () => store.setItem(storageKey(username, origin), JSON.stringify({ schema:1, rows }))
  rows[0].versions.push({ ...rows[0].versions[0], version:2 })
  update()
  assert.equal(reviewSkill(read(id)).version, 1)
  rows[0].disabled = true
  update()
  assert.throws(() => reviewSkill(read(id)), /已停用/)
  assert.throws(() => saveProfile(store, read(id), read(id).profile), /失效/)
  assert.equal(read(id).profile.skills[0].version, 1)
})
