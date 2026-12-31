import { getType } from './model.js'
import { involved, latest, refKey, appliesTo } from './rules.js'

export const categories = {
  object: ['主体对象','#5798ff'], rule: ['规则','#f6b452'], behavior: ['行为','#33c9bd'],
  action: ['动作','#c097ff'], fn: ['函数','#55c2fa'], participant: ['相关对象','#f18ca8'],
  property: ['属性','#a4bfd9'],
}

// 以一个对象为范围。参与其他主体的行为只展示参与关系，切换主体后可展开其全部定义。
export function associations(m, owner, editable = false) {
  const index = new Map(), edges = []
  function vertex(kind, data, key = data.id) {
    const id = kind==='rule' ? key : kind+'/'+key
    if (!index.has(id)) {
      const [typeName,color] = categories[kind]
      index.set(id,{id,kind,data,typeId:kind,typeName,color,name:data.name})
    }
    return index.get(id)
  }
  function link(a, relationName, b) {
    if (!a || !b) return
    const id = [a.id,relationName,b.id].join('|')
    if (!edges.some(e=>e.id===id)) edges.push({id,source:a.id,target:b.id,relationName})
  }
  const t = getType(m,owner)
  if (!t) return {nodes:[],edges:[]}
  const root = vertex('object',t)
  const related = id => {
    const type = getType(m,id)
    return type && (id===owner ? root : vertex('participant',type))
  }
  const property = code => {
    const p = t.properties.find(p=>p.code===code)
    return p && vertex('property',p,p.code)
  }
  const owned = m.behaviors.filter(b=>b.owner===owner)
  for (const b of m.behaviors) {
    if (b.owner!==owner && !b.participants?.includes(owner)) continue
    const node = vertex('behavior',b)
    link(related(b.owner),'主体',node)
    for (const id of b.participants || []) link(related(id),'参与',node)
    if (b.owner!==owner) continue
    for (const a of m.actions.filter(a=>b.actions.includes(a.id))) link(node,'包含',vertex('action',a))
  }
  for (const f of m.functions.filter(f=>f.owner===owner)) {
    const fn = vertex('fn',f)
    link(root,'定义',fn)
    if (f.bind) link(fn,'计算',property(f.bind))
    for (const b of owned.filter(b=>b.functions.includes(f.id))) link(vertex('behavior',b),'引用',fn)
  }
  for (const record of m.rules) {
    const versions = record.versions.filter(r=>r===latest(record) || owned.some(b=>b.rules.includes(refKey(r))))
    if (editable && record.draft) versions.push(record.draft)
    for (const r of versions) {
      const behaviors = owned.filter(b=>appliesTo(r,b))
      if (!behaviors.length && !involved(m,r).has(owner)) continue
      const rule = vertex('rule',r,refKey(r))
      rule.typeName = r.v ? '规则 · V'+r.v : '规则 · 草稿'
      if (r.owner===owner) {
        link(rule,'检查',root)
        link(rule,'取值',property(r.field))
      } else if (involved(m,r).has(owner)) link(rule,'取证',root)
      for (const b of behaviors) link(rule,'约束',vertex('behavior',b))
      if (r.fnId) link(rule,r.v?'引用快照':'引用',index.get('fn/'+r.fnId))
    }
  }
  return {nodes:[...index.values()],edges}
}

export function visibleGraph(graph, shown) {
  const enabled = graph.nodes.filter(n=>n.kind==='object' || shown.includes(n.kind))
  const ids = new Set(enabled.map(n=>n.id))
  const edges = graph.edges.filter(e=>ids.has(e.source) && ids.has(e.target))
  const attached = new Set(edges.flatMap(e=>[e.source,e.target]))
  const nodes = enabled.filter(n=>n.kind==='object' || attached.has(n.id)).map(n=>({...n}))
  // 预留顶部给参与方，右侧给动作，按各列的节点数均分高度。
  function place(kind,x,start,end,z) {
    const group = nodes.filter(n=>n.kind===kind)
    group.forEach((n,i)=>{
      const p = group.length===1 ? .5 : i/(group.length-1)
      n.layout = { x, y:start+(end-start)*p, z }
    })
  }
  const extra = nodes.some(n=>n.kind==='participant')
  const fields = nodes.some(n=>n.kind==='property')
  const single = nodes.filter(n=>n.kind==='rule').length===1
  const base = single && !extra ? .215 : fields ? .31 : .35
  if (nodes.length===1) {
    place('object',.50,.43,.43,38)
    return {nodes,edges}
  }
  place('object',.38,base,base,38)
  if (single) place('rule',.135,.48,.48,-18)
  else place('rule',.135,.13,fields ? .52 : .67,-18)
  place('behavior',.615,extra ? .32 : .16,fields ? .61 : .72,12)
  place('action',.835,.14,.75,-16)
  place('fn',.38,fields ? .5 : .58,fields ? .61 : .78,0)
  function row(kind,from,to,y) {
    const group = nodes.filter(n=>n.kind===kind)
    group.forEach((n,i)=>{
      const p = group.length===1 ? .5 : i/(group.length-1)
      n.layout={x:from+(to-from)*p,y,z:-14}
    })
  }
  row('participant',.30,.66,.09)
  row('property',.13,.56,.795)
  return {nodes,edges}
}
