import { computed, shallowRef } from 'vue'
import { ElMessage } from 'element-plus'
import { authState, hasPerm } from '../store/auth'
import { upgradeRules } from './rules.js'
import { upgradeBusinessObjects } from './businessObjects.js'
import { seed } from './sample.js'
import { upgradeBehaviors, validateBehaviors } from './behaviors.js'
import { clone, getType, project, validate } from './model.js'

// 独立本地模型。没有 SQL、发布、同步、实例写入和智能体接口，也不回落到正式 API。
export function createPoc() {
  const key = 'ontology.procurement.poc.v2.' + authState.user.username
  const prepare = data => upgradeBusinessObjects(upgradeRules(upgradeBehaviors(data || seed())))
  const model = shallowRef(prepare(JSON.parse(localStorage.getItem(key) || 'null')))
  const display = row => row.values.display_name ? row.name + ' · ' + row.values.display_name : row.name
  const projection = computed(() => project(model.value))
  const editable = computed(() => hasPerm('ontology:edit'))
  const domain = { id: 1, name: '采购管理', code: 'procurement', namespaceType: 'DOMAIN', description: '供应商、物料、采购组织与采购付款核查' }
  const binding = (id, code) => model.value.functions.find(f => f.owner === id && f.bind === code)
  function commit(change) {
    try {
      if (!editable.value) throw Error('当前账号只读')
      const next = clone(model.value)
      const result = change(next)
      for (const f of next.functions) {
        const problem = validate(next, f)
        if (problem) throw Error('「' + f.name + '」引用了该定义。' + problem)
      }
      validateBehaviors(next)
      localStorage.setItem(key, JSON.stringify(next))
      model.value = next
      return result
    } catch (e) {
      ElMessage.warning(e.message)
      throw e
    }
  }
  function insert(list, data) {
    if (list.some(x => x.code === data.code)) throw Error('编码已存在')
    list.push(data)
    return data
  }
  function saveProperty(t, data, editing) {
    if (Object.hasOwn(Object.prototype, data.code)) throw Error('请换用其他属性编码')
    if (data.identity && (data.source === 'DERIVED' || t.properties.some(p => p.identity && p.code !== data.code))) throw Error('身份标识须为唯一的原生属性')
    if (!editing) return insert(t.properties, data)
    const property = t.properties.find(p => p.code === data.code)
    if (data.source !== property.source && t.mapping?.columns?.[data.code]) throw Error('请先移除字段映射')
    Object.assign(property, data)
  }
  const api = {
    getDomains: () => [domain], getVersions: () => [], getOntChanges: () => [], getOntChangePreview: () => null,
    getObjectTypes: () => model.value.types,
    getRelationTypes: () => model.value.relations,
    getInstances: () => projection.value.rows.map(r => ({ id: r.id, name: display(r), objectTypeId: r.typeId, propsJson: JSON.stringify(r.values) })),
    getEdges: () => projection.value.links.map(e => ({ ...e, srcInstanceId: e.source, dstInstanceId: e.target })),
    getGraph: () => ({
      nodes: projection.value.rows.map(r => {
        const t = getType(model.value, r.typeId)
        return { id: r.id, name: display(r), typeId: t.id, typeName: t.name, color: t.color, props: JSON.stringify(r.values) }
      }),
      edges: projection.value.links,
    }),
    createObjectType: data => commit(m => insert(m.types, { ...data, id: m.next++, properties: [] })),
    updateObjectType: (id, data) => commit(m => Object.assign(getType(m,id), data)),
    deleteObjectType: id => commit(m => {
      if (m.relations.some(r => [r.srcTypeId,r.dstTypeId].includes(id))) throw Error('请先移除关联关系')
      m.types = m.types.filter(t => t.id !== id)
    }),
    createRelationType: data => commit(m => insert(m.relations, { ...data, id: m.next++ })),
    updateRelationType: (id, data) => commit(m => {
      const r = m.relations.find(r => r.id === id)
      if (r.srcTypeId !== data.srcTypeId || r.dstTypeId !== data.dstTypeId) r.mapping = {}
      Object.assign(r, data)
    }),
    deleteRelationType: id => commit(m => { m.relations = m.relations.filter(r => r.id !== id) }),
    createProperty: (_, id, data) => commit(m => saveProperty(getType(m,id), data, false)),
    updateProperty: (_, id, data) => commit(m => saveProperty(getType(m,id), data, true)),
    deleteProperty: (_, id, code) => commit(m => {
      const t = getType(m,id)
      t.properties = t.properties.filter(p => p.code !== code)
      if (t.mapping) delete t.mapping.columns[code]
    }),
  }
  return { api, prepare, editable, model, projection, binding, commit }
}
