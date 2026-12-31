import { bindingStorageKey, latest, readStoredLibrary } from '../skillsPoc/model.js'

const expert = 'workbench-procurement'
const reviewCode = 'regulatory-review'
const isObject = value => value && typeof value === 'object' && !Array.isArray(value)
const unavailable = '记录格式无法识别，未覆盖原数据。'

export function taskKey(username, origin = location.origin, agentId = '') {
  if (agentId) return 'agent.workbench.custom.v1.' + encodeURIComponent(origin) + '.' + encodeURIComponent(username) + '.' + encodeURIComponent(agentId)
  return 'agent.workbench.v1.' + encodeURIComponent(origin) + '.' + encodeURIComponent(username)
}

// 比较读取时的原文，防止后台标签页把新版本覆盖成旧版本。
export function persist(storage, key, raw, value) {
  const next = JSON.stringify(value)
  if (storage.getItem(key) !== raw) throw Error('其他窗口已更新记录，请刷新后再试。')
  try {
    storage.setItem(key, next)
  } catch {
    throw Error('保存失败，请检查浏览器的可用空间和存储权限。')
  }
  return next
}

export function readTasks(storage, key) {
  const raw = storage.getItem(key)
  const data = raw === null ? { schema: 1, tasks: [], active: '' } : JSON.parse(raw)
  if (data?.schema !== 1 || !Array.isArray(data.tasks) || data.tasks.some(t =>
    !t?.id || !Array.isArray(t.turns) || t.turns.some(turn => !turn?.question ||
      (turn.batch && (!turn.batch.plan || !turn.batch.scope || !Array.isArray(turn.batch.groups)))))) {
    throw Error(unavailable)
  }
  return { raw, data }
}

export function readProfile(storage, username, origin = location.origin, agentId = '') {
  const key = bindingStorageKey(username, origin)
  const raw = storage.getItem(key)
  const saved = raw === null ? {} : JSON.parse(raw)
  if (!isObject(saved) || ('agents' in saved && !isObject(saved.agents))) throw Error(unavailable)
  const agents = saved.agents ?? saved
  const profiles = saved.agents ? saved.workbenchAgents ?? {} : {}
  if (!isObject(profiles)) throw Error(unavailable)
  if (agentId && !Object.hasOwn(profiles, agentId)) throw Error('该智能体已不存在，请返回智能体列表。')
  const rows = readStoredLibrary(storage, username, origin).rows
  const find = code => rows.find(row => row.code === code)
  const refs = agentId ? agents[agentId] : agents[expert] ?? (saved.workbenchProfile ? [] :
    rows.filter(row => [reviewCode, 'exploratory-analysis'].includes(row.code) && !row.disabled && latest(row)).map(row => row.code))
  if (!Array.isArray(refs)) throw Error(unavailable)
  const profile = agentId ? profiles[agentId] : saved.workbenchProfile ?? {
    name: '采购监管专家', role: '核对采购款的合同归属，检查合同与订单累计付款是否超出上限。', domain: 'procurement',
  }
  if (typeof profile.name !== 'string' || typeof profile.role !== 'string') throw Error(unavailable)
  const skills = refs.map(ref => {
    const code = typeof ref === 'string' ? ref : ref?.code
    if (!code) throw Error(unavailable)
    return { code, version: ref.version ?? latest(find(code))?.version }
  })
  return { key, raw, saved, agents, rows, profiles, agentId, profile: { ...profile, skills } }
}

export function bindingInfo(rows, ref) {
  const row = rows.find(r => r.code === ref.code)
  const data = row?.versions.find(item => item.version === ref.version)?.data
  const issue = !row ? '技能缺失' : row.disabled ? '已停用' : !data ? '版本缺失' : ''
  return { ...ref, name: data?.name || latest(row)?.data.name || ref.code, issue }
}

export function reviewSkill({ profile, rows }, code = reviewCode) {
  if (profile.domain !== 'procurement') throw Error('请先绑定采购管理域。')
  const ref = profile.skills.find(item => item.code === code)
  if (!ref) throw Error('请先绑定已发布的「' + (code === reviewCode ? '穿透式监管检查' : '自主探索分析') + '」技能。')
  const skill = bindingInfo(rows, ref)
  if (skill.issue) throw Error(skill.name + ' ' + skill.issue + '，请重新选择可用版本。')
  return skill
}

export function saveProfile(storage, source, input) {
  const { key, raw, saved, agents, rows, profiles, agentId } = source
  const { skills, ...profile } = input
  profile.name = profile.name.trim()
  profile.role = profile.role.trim()
  if (!profile.name || !profile.role) throw Error('请填写智能体名称和角色。')
  if (skills.some(ref => bindingInfo(rows, ref).issue)) throw Error('请移除失效的技能或重新选择可用版本。')
  if (agentId && !/^skill-[a-z0-9-]+$/.test(agentId)) throw Error(unavailable)
  const value = {
    ...(saved.agents ? saved : {}),
    ...(agentId ? { workbenchAgents: { ...profiles, [agentId]: profile } } : { workbenchProfile: profile }),
    agents: { ...agents, [agentId || expert]: skills.map(({ code, version }) => ({ code, version })) },
  }
  return persist(storage, key, raw, value)
}

export function removeProfile(storage, source) {
  const { key, raw, saved, agents, profiles, agentId } = source
  if (!agentId || !Object.hasOwn(profiles, agentId)) throw Error(unavailable)
  const value = { ...saved, agents: { ...agents }, workbenchAgents: { ...profiles } }
  delete value.agents[agentId]
  delete value.workbenchAgents[agentId]
  return persist(storage, key, raw, value)
}
