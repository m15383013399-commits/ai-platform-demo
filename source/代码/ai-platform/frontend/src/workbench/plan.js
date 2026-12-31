import { analyze, sectionsFor } from './explore.js'

export const live = job => ['running','paused'].includes(job?.status)
export const stepName = {
  group:'按订单归集已付款记录', compare:'核对首次付足和后续付款', receipt:'核实入库依据和归属冲突',
  rank:'比较供应商累计付款', finish:'整理结论与证据',
}
export const lastNo = task => Math.max(0, ...task.turns.map(t => t.frame?.no || t.batch?.no || 0))

export function direction(text) {
  const focus = /首(?:笔|次)|付足|足额|追加|多付|又付|重复付|时间轴|时序/.test(text)
  const skip = /(?:不|跳过|取消|略过|别).*供应商|供应商.*(?:不|取消|跳过)/.test(text)
  const common = /共同|规律|供应商.*(?:排行|排名|分析)|分析.*供应商/.test(text)
  const subject = /采购|付|结算|供应商|订单|入库|自主探索/.test(text)
  const explore = subject && (focus || common || /自主探索|无方案|探索.*付/.test(text))
  const combined = !/不用方案|不做检查|只探索|无方案|不检查/.test(text) && /检查|核查|排查|核对已付/.test(text)
  return { explore, combined, focus, skip, suppliers:common && !skip && (!focus || /供应商/.test(text)) }
}

export function startJob(frame, text, previous) {
  const { suppliers, focus } = direction(text)
  const steps = ['group','compare','receipt', ...(suppliers ? ['rank'] : []),'finish']
  const done = previous?.steps.slice(0,previous.index) || []
  const index = steps.findIndex(key => !done.includes(key))
  return { status:previous?.status === 'paused' ? 'paused' : 'running',
    version:(previous?.version || 0) + 1, steps, index: index < 0 ? steps.length-1 : index,
    suppliers, focus, goal:text, no:frame.no }
}
export function ticket(task, turn) {
  return { taskId:task.id, turnId:turn.id, version:turn.job.version, index:turn.job.index }
}
export function currentStep(task, token) {
  if (!task || task.id !== token.taskId) return
  const turn = task.turns.find(t => t.id === token.turnId)
  const job = turn?.job
  if (job?.status === 'running' && job.version === token.version && job.index === token.index) return turn
}
export function transition(turn, status) {
  if (!live(turn.job)) return turn
  return { ...turn, job:{ ...turn.job, status, version:turn.job.version+1 } }
}
export function adjust(turn, text) {
  return { ...turn, changes:[...(turn.changes || []), text], job:startJob(turn.frame,text,turn.job) }
}

export function advance(task, token) {
  const turn = currentStep(task, token)
  if (!turn) return
  const { frame, job, batch } = turn
  const step = job.steps[job.index]
  const next = { ...job, index:job.index+1 }
  const result = analyze(frame.facts,job.suppliers && ['rank','finish'].includes(step))
  const info = {
    group:result.groups.length + ' 份订单',
    compare:result.matches.length + ' 份首次付足后追加',
    receipt:result.notices.length + ' 项提示，' + result.conflicts.length + ' 份归属冲突',
    rank:result.ranking.length + ' 家供应商',
  }
  if (step !== 'finish') return { ...turn,job:{ ...next, log:{ ...job.log,[step]:info[step] } } }
  let layout = (frame.first === '付款时间轴' || frame.first !== '订单对比' && job.focus) ? ['timeline','compare'] : ['compare','timeline']
  if (job.suppliers) layout.push('rank')
  layout.push('graph','report')
  if (frame.layout) layout = [...new Set([...frame.layout.filter(k => layout.includes(k)), ...layout])]
  return { ...turn, job:{...next,status:'done'}, doc:{layout, sections:sectionsFor(batch,frame.facts,result), revision:1} }
}
