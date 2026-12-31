// 行为和动作分别保存。一项动作可由多个行为按 ID 引用，绑定只描述本地预览能力。
export const roles = ['采购经办人', '合同管理员', '审批人', '财务人员', '供应商', '审计人员']
export const stages = ['未创建', '草稿', '审批中', '已批准', '已撤回']
export const bindings = ['申请草稿预览', '审批提交预览', '申请撤回预览', '变更执行预览', '通用回执预览']
export const approvals = ['无需审批', '发起审批', '须已批准']
export const exampleRule = '变更后金额不得低于累计已付款金额'
export const emptyBehavior = (owner, id) => ({
  owner, id, code: '', name: '', description: '', actors: [], before: '', after: '', condition: '', outcome: '',
  participants: [], functions: [], rules: [], actions: [],
})
export const emptyAction = id => ({
  id, name: '', code: '', roles: [], stage: '', approval: approvals[0], binding: '', condition: '',
  effect: '', receipt: '', params: [],
})

export function upgradeBehaviors(model) {
  // 兼容第二批已保存的模型。只在首次升级时添加示例，不重置已改过的定义。
  if (model.behaviors) return model
  model.behaviors = []
  model.actions = []
  const contract = model.types.find(t => t.code === 'PURCHASE_CONTRACT')
  if (!contract) return model
  const paid = model.functions.find(f => f.owner === contract.id && f.code === 'paid_total')
  const param = (name, code, type = '文本') => ({ name, code, type, required: true })
  const request = () => param('申请编号', 'request_no')
  function add(name, code, role, stage, approval, binding, params, condition, effect, receipt) {
    const id = model.next++
    model.actions.push({ id, name, code, roles: [role], stage, approval, binding, params, condition, effect, receipt })
    return id
  }
  const actions = [
    add('创建变更申请', 'DRAFT_CHANGE', roles[0], '未创建', approvals[0], '',
      [param('合同编号','contract_no'), param('拟变更金额','proposed_amount','金额'), param('变更原因','reason')],
      '已明确变更原因和拟变更金额', '生成变更申请草稿，保留原合同。', '申请编号、草稿状态'),
    add('提交审批', 'SUBMIT_CHANGE', roles[0], '草稿', approvals[1], bindings[1],
      [request(), param('提交说明','note')], '申请信息已填写完整', '发起审批并锁定申请内容。', '审批单号、提交时间'),
    add('撤回申请', 'WITHDRAW_CHANGE', roles[0], '审批中', approvals[0], bindings[2],
      [request(), param('撤回原因','reason')], '审批尚未结束', '终止本次审批，保留撤回记录。', '撤回时间、申请状态'),
    add('执行已批准变更', 'APPLY_CHANGE', roles[1], '已批准', approvals[2], bindings[3],
      [request(), param('批准文号','approval_no')], '批准内容与申请一致', '更新合同版本及生效金额，保留原版本。', '新版本号、生效时间'),
  ]
  model.behaviors = [
    { ...emptyBehavior(contract.id,model.next++), code:'CHANGE_CONTRACT', name:'合同变更',
      description:'调整履约中的合同金额或条款，经批准后按新版本继续履行。',
      actors:[roles[0], roles[1], roles[2]], before:'履约中', after:'履约中',
      condition:'合同有效，变更原因及依据齐备。', outcome:'变更生效，形成新的合同版本。',
      functions:paid ? [paid.id] : [], rules:[exampleRule], actions },
    { ...emptyBehavior(contract.id,model.next++), code:'SIGN_CONTRACT', name:'合同签订',
      description:'采购方与供应商在平台外完成签署，记录签署的业务含义。',
      actors:[roles[1],roles[4]], before:'待签订', after:'已签订',
      condition:'双方已确认合同文本。', outcome:'形成双方签署的合同文本。' },
  ]
  return model
}

export function availability(behavior, action, context) {
  const blocked = reason => ({ label:'前置条件未满足', tone:'warning', reason })
  if (!action.binding) return { label:'未绑定', tone:'info', reason:'尚未选择执行能力' }
  if (!action.roles.includes(context.role)) return { label:'无权', tone:'danger', reason:'限' + action.roles.join('、') }
  if (behavior.before && context.state !== behavior.before) return blocked('对象须处于“' + behavior.before + '”')
  if (action.stage && context.stage !== action.stage) return blocked('申请须处于“' + action.stage + '”')
  if (action.approval === '须已批准' && context.stage !== '已批准') return blocked('须先取得批准')
  if (action.approval === '发起审批' && ['审批中','已批准'].includes(context.stage)) return blocked('申请已提交')
  return { label:'可用', tone:'success', reason:action.binding }
}

export function validateBehaviors(model) {
  function check(list, kind) {
    const seen = new Set()
    for (const entry of list) {
      if (!entry.name.trim()) throw Error('请填写' + kind + '名称')
      if (!/^[\p{Script=Han}A-Za-z0-9_-]{1,64}$/u.test(entry.code)) throw Error('请填写有效的' + kind + '编码')
      const key = [entry.owner, entry.code].join('/')
      if (seen.has(key)) throw Error(kind + '编码重复，' + entry.code)
      seen.add(key)
    }
  }
  check(model.behaviors, '行为')
  check(model.actions, '动作')
  for (const b of model.behaviors) {
    if (!model.types.some(t => t.id === b.owner)) throw Error('请先删除关联的业务行为「' + b.name + '」')
    if (b.participants?.some(id => id === b.owner || !model.types.some(t => t.id === id))) {
      throw Error('请先在「' + b.name + '」中调整参与对象')
    }
    if (b.functions.some(id => !model.functions.some(f => f.id === id && f.owner === b.owner))) {
      throw Error('请先在「' + b.name + '」中解除函数引用')
    }
    if (b.actions.some(id => !model.actions.some(a => a.id === id))) throw Error('「' + b.name + '」仍在引用该动作')
    if (new Set(b.actions).size !== b.actions.length) throw Error('同一行为不可重复引用动作')
  }
  for (const a of model.actions) {
    if (!a.roles.length) throw Error('请为「' + a.name + '」指定可操作角色')
    if (a.approval === '须已批准' && a.stage && a.stage !== '已批准') throw Error('审批要求与申请状态冲突')
    if (a.approval === '发起审批' && ['审批中','已批准'].includes(a.stage)) throw Error('申请已提交，不能再次发起审批')
    check(a.params,'参数')
  }
}

export function balance(proposed, paid) {
  if (![proposed,paid].every(Number.isFinite)) return null
  return Number((proposed - paid).toFixed(8))
}

export function isPaidFunction(model, f) {
  return model.types.some(t => t.id === f.owner && t.code === 'PURCHASE_CONTRACT') &&
    model.types.some(t => t.id === f.target && t.code === 'SETTLEMENT' &&
      t.properties.some(p => p.code === f.value && p.unit === '万元')) &&
    f.operation === 'SUM' && f.value === 'amount' && f.filter === 'status' && f.equals === '已付款'
}
