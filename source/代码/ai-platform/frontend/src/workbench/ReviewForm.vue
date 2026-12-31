<script setup>
import { computed, nextTick, reactive, ref, shallowRef, watch } from 'vue'
import { createPoc } from '../ontologyPoc/service.js'
import { hasPerm } from '../store/auth'
import { evaluate, reviewOptions, roleChoices, preview, confirmRequest } from './governance.js'
import { shortKey } from './review.js'
const props = defineProps({ turn:Object, records:Array, role:String })
const emit = defineEmits(['record','cancel'])
const request = props.turn.request
const supplier = request.type === 'SUPPLIER'
const options = shallowRef({})
const seen = shallowRef(null)
const container = ref(null)
const error = ref('')
const receipt = computed(() => props.records.find(r => r.turnId === props.turn.id))
const form = reactive({type:request.type, object:'', role:props.role || roleChoices[0], state:'待复核', values:{} })
const permitted = computed(() => hasPerm('agent:edit'))
const state = computed(() => evaluate(options.value,form,permitted.value,props.records))
const info = computed(() => options.value.objects?.find(item => item.key===form.object))
function refresh() {
  const { model,projection } = createPoc()
  options.value = reviewOptions(model.value,projection.value,request.type)
}
if (!receipt.value && !props.turn.cancelled) {
  try {
    refresh()
    const matches = options.value.objects.filter(o => request.keys.some(k => shortKey(k)===shortKey(o.key)))
    if (matches.length===1) form.object=matches[0].key
  } catch { error.value='无法读取当前动作及业务对象。' }
}
watch(form,()=>{ seen.value=null; error.value='' },{flush:'sync'})
function act() {
  try {
    refresh()
    if (!seen.value) {
      seen.value=preview(options.value,form,permitted.value,props.records)
      nextTick(()=>container.value?.scrollIntoView({block:'nearest'}))
    }
    else {
      const receipt = confirmRequest(options.value,form,permitted.value,props.records,seen.value)
      emit('record', { ...receipt, turnId:props.turn.id })
    }
  } catch (e) {
    seen.value=null
    error.value=e.message
  }
}
</script>

<template>
  <div ref="container" class="request">
    <b>{{ supplier ? '供应商资质复核' : '付款复核' }}</b>
    <small v-if="request.no">第 {{ request.no }} 批 {{ request.order }}</small>
    <p v-if="request.keys.length">涉及 {{ request.keys.join('、') }}</p>
    <p v-if="turn.cancelled">已取消，未生成申请。</p>
    <p v-else-if="receipt">{{ receipt.name }} · {{ receipt.object }} · {{ receipt.status }}。仅记录申请状态，业务对象未变更。</p>
    <template v-else>
      <template v-if="options.action">
        <p>{{ options.behavior.description }}</p>
        <div class="fields">
          <label>复核对象
            <el-select v-model="form.object" aria-label="复核对象" placeholder="选择对象">
              <el-option v-for="o in options.objects" :key="o.key" :label="o.key+' '+o.name" :value="o.key" />
            </el-select>
          </label>
          <label>申请角色
            <el-select v-model="form.role" aria-label="申请角色">
              <el-option v-for="r in roleChoices" :key="r" :label="r" :value="r" />
            </el-select>
          </label>
          <label v-if="!info?.state">对象状态
            <el-select v-model="form.state" aria-label="对象状态">
              <el-option v-for="s in ['待复核','已复核']" :key="s" :label="s" :value="s" />
            </el-select>
          </label>
        </div>
        <label v-for="p in options.action.params" :key="p.code">{{ p.name }}{{ p.required ? ' *' : '' }}
          <el-input v-model="form.values[p.code]" :aria-label="p.name" maxlength="300" placeholder="填写申请依据" />
        </label>
      </template>
      <p class="reason">{{ state.label }} · {{ state.reason }}</p>
      <div class="preview" v-if="seen">
        <b>确认申请内容</b>
        <p>{{ seen.name }} · {{ form.object }} {{ info?.name }} · {{ form.role }} · {{ info?.state || form.state }}</p>
        <p v-for="p in seen.params" :key="p.code">{{ p.name }}　{{ seen.values[p.code] }}</p>
        <p v-if="seen.condition">{{ seen.condition }}</p>
        <p>{{ seen.approval }}。确认后只登记申请，不变更业务对象。</p>
      </div>
      <p class="reason" v-if="error">{{ error }}</p>
      <el-button v-if="options.action" :disabled="!state.ready" type="primary" @click="act">{{ seen ? '确认申请' : '预览影响' }}</el-button>
      <el-button v-if="options.action" @click="emit('cancel')">取消申请</el-button>
    </template>
  </div>
</template>
<style scoped>
.request { margin:12px 0; font-size:14px; }
small { color:var(--ink-500); margin-left:10px; }
.fields { display:flex; flex-wrap:wrap; gap:8px; }
label { font-size:13px; display:block; line-height:2; margin-bottom:6px; }
.fields label { flex:1; min-width:128px; }
.fields label:first-child { flex:1.6; }
.reason { color:#97510b; }
.preview { background:#f3f7ff; padding:12px; margin:10px 0; border-radius:8px; }
p { margin:6px 0 12px; }
</style>
