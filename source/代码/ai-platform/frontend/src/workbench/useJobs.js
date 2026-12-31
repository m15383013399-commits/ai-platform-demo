import { computed, watch, onBeforeUnmount, onDeactivated, onActivated, ref } from 'vue'
import { advance, currentStep, live, ticket, transition } from './plan.js'
import { reviewSkill } from './storage.js'

export function useJobs(active, replace, refresh, source, scroll) {
  const enabled = ref(true)
  const current = computed(() => active.value?.turns.findLast(t => live(t.job)))
  const latest = computed(() => active.value?.turns.findLast(t => t.job))
  const status = computed(() => current.value?.job.status)
  function control(state) {
    if (current.value) replace(transition(current.value,state))
  }
  onDeactivated(() => { enabled.value = false })
  onActivated(() => { enabled.value = true })
  onBeforeUnmount(() => { enabled.value = false })
  watch([current, enabled], ([turn,on],_,cleanup) => {
    if (!on || turn?.job.status !== 'running') return
    const token = ticket(active.value,turn)
    const timer = setTimeout(() => {
      if (!enabled.value || !currentStep(active.value,token)) return
      try {
        refresh()
        if (!source.value) throw Error('请检查技能绑定。')
        const skill = reviewSkill(source.value,'exploratory-analysis')
        if (skill.version !== turn.frame.skill.version) throw Error('探索技能版本已变更，请恢复原绑定或新建分析。')
        const updated = advance(active.value,token)
        if (updated && replace({ ...updated, error:'' }) && updated.doc) scroll()
      } catch (e) {
        replace({ ...transition(turn,'paused'), error:e.message })
      }
    }, turn.job.version === 1 && turn.job.suppliers ? 1900 : 650)
    cleanup(() => clearTimeout(timer))
  }, { immediate:true })
  return { current, latest, status, control }
}
