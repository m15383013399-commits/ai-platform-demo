<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import {
  Refresh, ZoomIn, ZoomOut, VideoPlay, VideoPause, PriceTag, Aim,
} from '@element-plus/icons-vue'

/**
 * 3D 知识图谱画布：Canvas 透视投影 + 3D 力导向布局
 * - 拖拽旋转 / 滚轮缩放 / 自动旋转 / 悬停高亮 / 点击选中 / 类型图例筛选
 * - 不依赖第三方 3D 库，纯 Canvas 2D 绘制（球体节点、深度雾化、轨道环、边箭头）
 */
const props = defineProps({
  schema: Boolean,
  association: Boolean,
  keepContext: Boolean,
  pathIds: Array,
  pickingPath: Boolean,
  evidence: Boolean,
  inspection: Boolean,
  graph: { type: Object, default: () => ({ nodes: [], edges: [] }) },
  selectedNodeId: { type: [String, Number], default: null },
  selectedEdgeId: { type: [String, Number], default: null },
})

const emit = defineEmits(['select-node', 'select-edge', 'clear'])

// ==================== DOM / 基础 ====================

const wrapRef = ref(null)
const canvasRef = ref(null)
let ctx = null
let dpr = 1
let W = 0
let H = 0
let raf = 0
let lastT = 0
let ro = null

// 相机
const FOV = 860
const cam = { yaw: 0.55, pitch: 0.3, dist: 1000, targetDist: null, vYaw: 0, vPitch: 0 }
let fitted = false
let dragging = false
let dragMoved = false
let lastPoint = { x: 0, y: 0 }

const autoRotate = ref(!props.schema && !window.matchMedia('(prefers-reduced-motion: reduce)').matches)
const legendOpen = ref(true)
const showLabels = ref(true)
const activeTypes = ref([])

// 悬停 / 提示
let hoverNodeId = null
let hoverEdgeId = null
const tip = reactive({
  visible: false, x: 0, y: 0, name: '', typeName: '', color: '#60a5fa', meta: '',
})

// 图数据（非响应式，逐帧计算）
let simNodes = []
let simEdges = []
let edgeById = new Map()
let alpha = 0

// 背景星点与轨道环（只生成一次）
const stars = []
for (let i = 0; i < 80; i++) {
  stars.push({
    x: Math.random(), y: Math.random(),
    r: 0.5 + Math.random() * 1.1,
    a: 0.16 + Math.random() * 0.42,
    p: Math.random() * Math.PI * 2,
  })
}
const rings = [
  { scale: 330, color: 'rgba(56, 189, 248, 0.12)', tiltX: 0, tiltZ: 0, pts: circlePts(0, 0) },
  { scale: 300, color: 'rgba(139, 92, 246, 0.14)', tiltX: 1.02, tiltZ: 0.35, pts: circlePts(1.02, 0.35) },
  { scale: 380, color: 'rgba(99, 102, 241, 0.07)', tiltX: -0.55, tiltZ: 0.15, pts: circlePts(-0.55, 0.15) },
]
function circlePts(tiltX, tiltZ) {
  const pts = []
  const SEG = 96
  for (let i = 0; i < SEG; i++) {
    const a = (i / SEG) * Math.PI * 2
    let x = Math.cos(a), y = 0, z = Math.sin(a)
    // 绕 X 轴倾斜
    const cyx = Math.cos(tiltX), syx = Math.sin(tiltX)
    const y1 = y * cyx - z * syx
    const z1 = y * syx + z * cyx
    // 绕 Z 轴倾斜
    const cz = Math.cos(tiltZ), sz = Math.sin(tiltZ)
    const x2 = x * cz - y1 * sz
    const y2 = x * sz + y1 * cz
    pts.push([x2, y2, z1])
  }
  return pts
}

// ==================== 颜色工具 ====================

function parseHex(color) {
  if (typeof color !== 'string') return [96, 165, 250]
  let h = color.replace('#', '').trim()
  if (h.length === 3) h = h.split('').map((c) => c + c).join('')
  if (!/^[0-9a-fA-F]{6}$/.test(h)) return [96, 165, 250]
  return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16)]
}
function rgba(c, a) {
  const [r, g, b] = parseHex(c)
  return `rgba(${r},${g},${b},${a})`
}
function mixColor(c, target, ratio) {
  const [r, g, b] = parseHex(c)
  const nr = Math.round(r + (target[0] - r) * ratio)
  const ng = Math.round(g + (target[1] - g) * ratio)
  const nb = Math.round(b + (target[2] - b) * ratio)
  return `rgb(${nr},${ng},${nb})`
}
function lighten(c, ratio) {
  return mixColor(c, [255, 255, 255], ratio)
}
function darken(c, ratio) {
  return mixColor(c, [6, 12, 28], ratio)
}
function clamp(v, min, max) {
  return v < min ? min : v > max ? max : v
}
function countProps(propsStr) {
  if (!propsStr) return 0
  try {
    const o = typeof propsStr === 'string' ? JSON.parse(propsStr) : propsStr
    return o && typeof o === 'object' ? Object.keys(o).length : 0
  } catch (e) {
    return 0
  }
}

// ==================== 构建图与布局 ====================

function rebuild() {
  const prev = new Map(simNodes.map((n) => [String(n.id), n]))
  const rawNodes = props.graph?.nodes || []
  const rawEdges = props.graph?.edges || []
  const degree = new Map()
  for (const e of rawEdges) {
    const s = String(e.source), t = String(e.target)
    degree.set(s, (degree.get(s) || 0) + 1)
    degree.set(t, (degree.get(t) || 0) + 1)
  }

  const N = rawNodes.length
  const R0 = 240
  const next = rawNodes.map((n, i) => {
    const key = String(n.id)
    const old = prev.get(key)
    // 斐波那契球面初始分布：均匀铺在 3D 空间
    const k = i + 0.5
    const phi = Math.acos(1 - (2 * k) / Math.max(N, 1))
    const theta = Math.PI * (1 + Math.sqrt(5)) * k
    const deg = degree.get(key) || 0
    const propsCount = n.propertyCount ?? countProps(n.props)
    return {
      id: n.id,
      raw: n,
      name: n.name || '#' + n.id,
      typeId: n.typeId,
      typeKey: String(n.typeId),
      typeName: n.typeName || '未分类',
      color: n.color || '#60a5fa',
      propsCount,
      deg,
      r: props.schema ? 14 : 7.5 + Math.min(deg, 8) * 1.35 + Math.min(propsCount, 4) * 0.55,
      x: old ? old.x : R0 * Math.cos(theta) * Math.sin(phi),
      y: old ? old.y : R0 * Math.cos(phi) * 0.78,
      z: old ? old.z : R0 * Math.sin(theta) * Math.sin(phi),
      vx: 0, vy: 0, vz: 0,
      sx: 0, sy: 0, depth: 0, scale: 1,
    }
  })
  // 小型模型从正面开始，节点间预留关系名称的空间，拖动时仍按原相机投影。
  if (props.association) {
    for (const n of next) {
      const { x, y, z } = n.raw.layout
      n.x = (x - .5) * W
      n.y = (.5 - y) * H
      n.z = z
      n.r = n.raw.kind === 'object' ? 21 : 13
      if (n.name.length > 10) n.name = n.name.slice(0,9) + '…'
    }
  } else if (props.schema && N <= 10) {
    const radius = N === 1 ? 0 : N === 2 ? 108 : 155 + N * 5
    next.forEach((node, i) => {
      const angle = Math.PI - 2 * Math.PI * i / N
      node.x = radius * Math.cos(angle)
      if (props.inspection) node.x *= clamp(W / Math.max(1, H), 1, 2.55)
      node.y = radius * Math.sin(angle)
      node.z = radius * 0.15 * Math.sin(2 * angle)
    })
  }
  const byId = new Map(next.map((n) => [String(n.id), n]))
  const nextEdges = []
  for (const e of rawEdges) {
    const s = byId.get(String(e.source))
    const t = byId.get(String(e.target))
    if (!s || !t) continue
    nextEdges.push({ id: e.id, raw: e, source: s, target: t, relationName: e.relationName || '关系' })
  }
  if (props.schema) {
    // 同一对端点允许多种业务语义。双向、平行和自关联边各有可单独点选的轨迹。
    const bundles = new Map()
    for (const e of nextEdges) {
      const key = [e.source.id, e.target.id].sort().join('/')
      if (!bundles.has(key)) bundles.set(key, [])
      bundles.get(key).push(e)
    }
    for (const group of bundles.values()) {
      group.forEach((e, index) => {
        e.bend = (index - (group.length - 1) / 2) * (e.source.id < e.target.id ? 72 : -72)
        e.loop = 60 + index * 42
      })
    }
  }
  simNodes = next
  simEdges = nextEdges
  edgeById = new Map(nextEdges.map((e) => [String(e.id), e]))

  // 图例（按类型聚合）
  const lm = new Map()
  for (const n of next) {
    if (!lm.has(n.typeKey)) {
      lm.set(n.typeKey, { key: n.typeKey, typeName: n.typeName, color: n.color, count: 0 })
    }
    lm.get(n.typeKey).count++
  }
  legend.value = [...lm.values()]
  const keys = new Set(lm.keys())
  const kept = activeTypes.value.filter((k) => keys.has(k))
  if (kept.length !== activeTypes.value.length) activeTypes.value = kept

  // 悬停对象已失效则清理
  if (hoverNodeId && !byId.has(String(hoverNodeId))) {
    hoverNodeId = null
    tip.visible = false
  }
  if (hoverEdgeId && !edgeById.has(String(hoverEdgeId))) hoverEdgeId = null

  const small = props.schema && (props.association || N <= 10)
  alpha = small ? 0 : prev.size ? 0.6 : 1
  fitted = small
  if (small && N !== prev.size) cam.dist = computeFitDist()
}

// 3D 力导向：库仑斥力 + 弹簧 + 中心引力
function stepSim() {
  const n = simNodes.length
  if (!n) return
  const a = alpha
  const REPEL = 10500
  const LINK_LEN = 135
  const SPRING = 0.013
  const GRAVITY = 0.0034
  const MAX_V = 14

  for (let i = 0; i < n; i++) {
    const p = simNodes[i]
    for (let j = i + 1; j < n; j++) {
      const q = simNodes[j]
      let dx = p.x - q.x
      let dy = p.y - q.y
      let dz = p.z - q.z
      let d2 = dx * dx + dy * dy + dz * dz
      if (d2 < 0.01) {
        dx = Math.random() - 0.5
        dy = Math.random() - 0.5
        dz = Math.random() - 0.5
        d2 = 0.01
      }
      if (d2 > 900000) continue
      const d = Math.sqrt(d2)
      const f = (REPEL * a) / d2 / d
      const fx = dx * f, fy = dy * f, fz = dz * f
      p.vx += fx; p.vy += fy; p.vz += fz
      q.vx -= fx; q.vy -= fy; q.vz -= fz
    }
  }
  for (const e of simEdges) {
    const s = e.source, t = e.target
    const dx = t.x - s.x, dy = t.y - s.y, dz = t.z - s.z
    const d = Math.sqrt(dx * dx + dy * dy + dz * dz) || 0.001
    const f = ((d - LINK_LEN) * SPRING * a) / d
    const fx = dx * f, fy = dy * f, fz = dz * f
    s.vx += fx; s.vy += fy; s.vz += fz
    t.vx -= fx; t.vy -= fy; t.vz -= fz
  }
  for (const p of simNodes) {
    p.vx -= p.x * GRAVITY * a
    p.vy -= p.y * GRAVITY * a
    p.vz -= p.z * GRAVITY * a
    p.vx *= 0.84; p.vy *= 0.84; p.vz *= 0.84
    p.vx = clamp(p.vx, -MAX_V, MAX_V)
    p.vy = clamp(p.vy, -MAX_V, MAX_V)
    p.vz = clamp(p.vz, -MAX_V, MAX_V)
    p.x += p.vx; p.y += p.vy; p.z += p.vz
  }
  alpha *= 0.978
  if (alpha < 0.015) alpha = 0
}

// ==================== 投影 ====================

function projectPoint(x0, y0, z0) {
  const cy = Math.cos(cam.yaw), sy = Math.sin(cam.yaw)
  const cp = Math.cos(cam.pitch), sp = Math.sin(cam.pitch)
  const x1 = x0 * cy + z0 * sy
  const z1 = -x0 * sy + z0 * cy
  const y2 = y0 * cp - z1 * sp
  const z2 = y0 * sp + z1 * cp
  const denom = Math.max(cam.dist - z2, 80)
  const s = FOV / denom
  return { x: W / 2 + x1 * s, y: H / 2 - y2 * s, z: z2, s }
}

function projectAll() {
  const cy = Math.cos(cam.yaw), sy = Math.sin(cam.yaw)
  const cp = Math.cos(cam.pitch), sp = Math.sin(cam.pitch)
  for (const p of simNodes) {
    const x1 = p.x * cy + p.z * sy
    const z1 = -p.x * sy + p.z * cy
    const y2 = p.y * cp - z1 * sp
    const z2 = p.y * sp + z1 * cp
    const s = FOV / Math.max(cam.dist - z2, 80)
    p.sx = W / 2 + x1 * s
    p.sy = H / 2 - y2 * s
    p.scale = s
    p.depth = z2
  }
}

// ==================== 绘制 ====================

function drawBackground(now) {
  // 深空渐变底
  const g = ctx.createRadialGradient(W * 0.5, H * 0.44, 30, W * 0.5, H * 0.5, Math.max(W, H) * 0.78)
  g.addColorStop(0, '#152648')
  g.addColorStop(0.45, '#0b1631')
  g.addColorStop(1, '#050a18')
  ctx.fillStyle = g
  ctx.fillRect(0, 0, W, H)

  // 中心柔光
  const glow = ctx.createRadialGradient(W * 0.5, H * 0.5, 10, W * 0.5, H * 0.5, Math.min(W, H) * 0.5)
  glow.addColorStop(0, 'rgba(59, 130, 246, 0.12)')
  glow.addColorStop(0.5, 'rgba(99, 102, 241, 0.05)')
  glow.addColorStop(1, 'rgba(15, 23, 42, 0)')
  ctx.fillStyle = glow
  ctx.fillRect(0, 0, W, H)

  // 星点
  for (const s of stars) {
    ctx.globalAlpha = s.a * (0.55 + 0.45 * Math.sin(now * 0.0012 + s.p))
    ctx.fillStyle = '#cbd5e1'
    ctx.beginPath()
    ctx.arc(s.x * W, s.y * H, s.r, 0, Math.PI * 2)
    ctx.fill()
  }
  ctx.globalAlpha = 1

  // 轨道环（3D 圆环投影，随视角旋转）
  const k = FOV / cam.dist
  for (const ring of rings) {
    ctx.beginPath()
    const segs = ring.pts.length
    for (let i = 0; i <= segs; i++) {
      const pt = ring.pts[i % segs]
      const pr = projectPoint(pt[0] * ring.scale * k, pt[1] * ring.scale * k, pt[2] * ring.scale * k)
      if (i === 0) ctx.moveTo(pr.x, pr.y)
      else ctx.lineTo(pr.x, pr.y)
    }
    ctx.closePath()
    ctx.strokeStyle = ring.color
    ctx.lineWidth = 1
    ctx.stroke()
  }
}

// 使用相同的投影轨迹绘制、命中测试，避免多条关系重叠后只能点第一条。
function schemaPath(e, r1, r2) {
  const a = e.source, b = e.target
  const dx = b.sx - a.sx, dy = b.sy - a.sy
  const len = Math.hypot(dx, dy)
  const points = []
  if (a === b) {
    for (let i = 0; i <= 28; i++) {
      const t = i / 28
      const angle = Math.PI * (0.36 + t * 1.28)
      points.push([a.sx + (r1 + 18) * Math.cos(angle), a.sy - (r1 + 3) - e.loop * Math.sin(Math.PI * t)])
    }
  } else if (len > r1 + r2 + 8) {
    const cx = (a.sx + b.sx) / 2 - dy / len * e.bend
    const cy = (a.sy + b.sy) / 2 + dx / len * e.bend
    const start = (r1 + 2) / Math.hypot(cx - a.sx, cy - a.sy)
    const end = (r2 + 3) / Math.hypot(cx - b.sx, cy - b.sy)
    const x1 = a.sx + (cx - a.sx) * start, y1 = a.sy + (cy - a.sy) * start
    const x2 = b.sx + (cx - b.sx) * end, y2 = b.sy + (cy - b.sy) * end
    const segments = e.bend ? 24 : 2
    for (let i = 0; i <= segments; i++) {
      const t = i / segments, u = 1 - t
      points.push([u*u*x1 + 2*u*t*cx + t*t*x2, u*u*y1 + 2*u*t*cy + t*t*y2])
    }
  }
  return points
}

function drawEdges(now) {
  const selectedN = props.selectedNodeId != null ? String(props.selectedNodeId) : null
  const selectedE = props.selectedEdgeId != null ? String(props.selectedEdgeId) : null
  const focusN = props.schema && (selectedN || selectedE) ? selectedN : hoverNodeId != null ? String(hoverNodeId) : selectedN
  const focusE = props.schema && (selectedN || selectedE) ? selectedE : hoverEdgeId != null ? String(hoverEdgeId) : selectedE
  const sorted = [...simEdges].sort((a, b) => {
    return (a.source.depth + a.target.depth) - (b.source.depth + b.target.depth)
  })

  const labels = []
  for (const e of sorted) {
    const s = e.source, t = e.target
    e.labelBox = null
    const isSel = selectedE === String(e.id) || props.pathIds?.includes(e.id)
    const isHover = hoverEdgeId != null && String(hoverEdgeId) === String(e.id)
    const incidentFocus = focusN != null && (String(s.id) === focusN || String(t.id) === focusN)
    const lit = isSel || isHover || incidentFocus || (focusE != null && String(focusE) === String(e.id))

    const vis = (clamp((s.scale - 0.4) / 0.8, 0, 1) + clamp((t.scale - 0.4) / 0.8, 0, 1)) / 2
    const baseA = props.pathIds?.length ? 0.22 : props.schema ? (selectedN || selectedE ? 0.18 : 0.78) : 0.14 + vis * 0.3
    let stroke
    let width
    if (isSel) {
      stroke = `rgba(251, 191, 36, ${0.55 + vis * 0.4})`
      width = 2.4
    } else if (lit) {
      stroke = `rgba(125, 211, 252, ${0.5 + vis * 0.45})`
      width = 1.7
    } else {
      stroke = `rgba(148, 163, 184, ${baseA})`
      width = 1
    }

    const r1 = Math.max(2, s.r * s.scale)
    const r2 = Math.max(2, t.r * t.scale)
    let x1, y1, x2, y2, ux, uy
    if (props.schema) {
      e.path = schemaPath(e, r1, r2)
      if (!e.path.length) continue
      ;[x1, y1] = e.path[0]
      ;[x2, y2] = e.path.at(-1)
      const [px, py] = e.path.at(-2)
      const len = Math.hypot(x2 - px, y2 - py) || 1
      ux = (x2 - px) / len
      uy = (y2 - py) / len
    } else {
      const dx = t.sx - s.sx, dy = t.sy - s.sy
      const len = Math.hypot(dx, dy)
      if (len < r1 + r2 + 4) continue
      ux = dx / len
      uy = dy / len
      x1 = s.sx + ux * (r1 + 1)
      y1 = s.sy + uy * (r1 + 1)
      x2 = t.sx - ux * (r2 + 2)
      y2 = t.sy - uy * (r2 + 2)
    }

    ctx.save()
    if (isSel || lit) {
      ctx.shadowColor = isSel ? 'rgba(251, 191, 36, 0.65)' : 'rgba(56, 189, 248, 0.55)'
      ctx.shadowBlur = isSel ? 12 : 7
    }
    ctx.strokeStyle = stroke
    ctx.lineWidth = width
    ctx.beginPath()
    ctx.moveTo(x1, y1)
    if (props.schema) {
      for (const [x, y] of e.path) ctx.lineTo(x, y)
    } else ctx.lineTo(x2, y2)
    ctx.stroke()

    // 箭头
    const ah = props.schema ? 10 : isSel ? 8 : isHover ? 7 : 5.5
    ctx.fillStyle = stroke
    ctx.beginPath()
    ctx.moveTo(x2, y2)
    ctx.lineTo(x2 - ux * ah - uy * ah * 0.48, y2 - uy * ah + ux * ah * 0.48)
    ctx.lineTo(x2 - ux * ah + uy * ah * 0.48, y2 - uy * ah - ux * ah * 0.48)
    ctx.closePath()
    ctx.fill()
    ctx.restore()

    // 关系标签：选中边 / 悬停边 / 选中节点的关联边
    const labelWanted = isSel || isHover || (showLabels.value && ((incidentFocus && (selectedN || props.schema)) ||
      (props.schema && !props.pathIds?.length && !selectedN && !selectedE && simEdges.length <= (props.association ? 8 : 10))))
    if (labelWanted) {
      const [mx, my] = props.schema ? e.path[e.path.length >> 1] : [(s.sx + t.sx) / 2, (s.sy + t.sy) / 2]
      const text = e.relationName
      ctx.save()
      ctx.font = '600 11px -apple-system, "PingFang SC", "Microsoft YaHei", sans-serif'
      const tw = ctx.measureText(text).width
      const pw = tw + 14
      const ph = props.schema ? 23 : 19
      if (props.association && !isSel && !isHover && labels.some(b=>Math.abs(b.mx-mx)<(b.pw+pw)/2+3 && Math.abs(b.my-my)<ph+3)) {
        ctx.restore()
        continue
      }
      e.labelBox = { mx, my, pw, ph }
      if (props.association) labels.push(e.labelBox)
      ctx.fillStyle = 'rgba(7, 14, 32, 0.86)'
      ctx.strokeStyle = isSel ? 'rgba(251, 191, 36, 0.65)' : 'rgba(125, 211, 252, 0.45)'
      ctx.lineWidth = 1
      roundRect(mx - pw / 2, my - ph / 2, pw, ph, 9)
      ctx.fill()
      ctx.stroke()
      ctx.fillStyle = isSel ? '#fde68a' : '#e0f2fe'
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.fillText(text, mx, my + 0.5)
      ctx.restore()
    }
  }
}

function roundRect(x, y, w, h, r) {
  ctx.beginPath()
  ctx.moveTo(x + r, y)
  ctx.arcTo(x + w, y, x + w, y + h, r)
  ctx.arcTo(x + w, y + h, x, y + h, r)
  ctx.arcTo(x, y + h, x, y, r)
  ctx.arcTo(x, y, x + w, y, r)
  ctx.closePath()
}

// 避开聚焦范围内的关系标签和相邻节点。密集大图保持线性绘制，不逐对做碰撞检测。
function captionPosition(node, radius, occupied) {
  const ph = props.schema && !(props.association && H < 435) ? 36 : 15
  const pw = Math.max(props.schema ? 65 : 0, ctx.measureText(node.name).width + 6)
  const x = node.sx, y = node.sy
  const candidates = [
    [x, y + radius + 9 + ph / 2], [x, y - radius - 9 - ph / 2],
    [x - radius - 9 - pw / 2, y], [x + radius + 9 + pw / 2, y],
  ]
  if (props.evidence && W>580 && Math.abs(y-H/2)<25) {
    const side=x<W/2?-1:1
    candidates.unshift([x+side*(radius+9+pw/2),y])
  }
  const [mx, my] = candidates.find(([cx, cy]) =>
    cx > pw / 2 && cx < W - pw / 2 && cy > ph / 2 && cy < H - ph / 2 &&
    !occupied.some(box => Math.abs(box.mx - cx) < (box.pw + pw) / 2 + 2 &&
      Math.abs(box.my - cy) < (box.ph + ph) / 2 + 2),
  ) || candidates[0]
  occupied.push({ mx, my, pw, ph })
  return [mx, my - ph / 2]
}

function drawNodes(now) {
  const selectedN = props.selectedNodeId != null ? String(props.selectedNodeId) : null
  const selectedE = props.selectedEdgeId != null ? String(props.selectedEdgeId) : null
  const focusN = props.schema && (selectedN || selectedE) ? selectedN : hoverNodeId != null ? String(hoverNodeId) : selectedN
  const focusE = props.schema && (selectedN || selectedE) ? selectedE : hoverEdgeId != null ? String(hoverEdgeId) : selectedE

  // 聚焦集合（节点 + 邻居）
  const neighborIds = new Set()
  if (focusN != null) {
    neighborIds.add(focusN)
    for (const e of simEdges) {
      if (String(e.source.id) === focusN || String(e.target.id) === focusN) {
        neighborIds.add(String(e.source.id))
        neighborIds.add(String(e.target.id))
      }
    }
  } else if (focusE != null) {
    const e = edgeById.get(String(focusE))
    if (e) {
      neighborIds.add(String(e.source.id))
      neighborIds.add(String(e.target.id))
    }
  }
  if (props.pathIds?.length) {
    for (const e of simEdges) {
      if (props.pathIds.includes(e.id)) {
        neighborIds.add(String(e.source.id))
        neighborIds.add(String(e.target.id))
      }
    }
  }
  const hasFocus = focusN != null || focusE != null || !!props.pathIds?.length
  const occupied = (props.schema || hasFocus) && simNodes.length <= 100
    ? simEdges.map(e => e.labelBox).filter(Boolean) : null
  if (occupied) {
    if (props.association) {
      occupied.push({ mx:W-29,my:H/2,pw:57,ph:230 },{ mx:W-145,my:H-26,pw:280,ph:45 })
    }
    if (props.inspection) {
      occupied.push({ mx:W-29,my:H/2,pw:57,ph:230 },{ mx:65,my:23,pw:130,ph:40 })
    }
    for (const node of simNodes) {
      if (hasFocus && !props.inspection && !props.association && !props.keepContext && !neighborIds.has(String(node.id))) continue
      const size = 2 * Math.max(3, node.r * node.scale) + 6
      occupied.push({ mx: node.sx, my: node.sy, pw: size, ph: size })
    }
  }
  const filter = activeTypes.value
  const filtering = filter.length > 0

  const sorted = [...simNodes].sort((a, b) => a.depth - b.depth)
  for (const p of sorted) {
    const key = String(p.id)
    const typeOk = !filtering || filter.includes(p.typeKey)
    const focusOk = !hasFocus || neighborIds.has(key)
    const lit = typeOk && (focusOk || props.pickingPath || props.association || props.keepContext)
    const isSel = selectedN === key
    const isHover = hoverNodeId != null && String(hoverNodeId) === key
    const isNeighbor = hasFocus && neighborIds.has(key) && !isSel && !isHover

    const x = p.sx, y = p.sy
    const r = Math.max(2.5, p.r * p.scale)
    if (x < -80 || x > W + 80 || y < -80 || y > H + 80) continue

    const vis = clamp((p.scale - 0.4) / 0.9, 0.25, 1)
    const alphaNode = props.inspection || props.association || props.keepContext ? (focusOk ? 1 : .68) : (lit ? (focusOk ? 1 : 0.48) : 0.1) * (0.45 + 0.55 * vis)

    ctx.save()
    ctx.globalAlpha = alphaNode

    // 光晕
    ctx.shadowColor = rgba(p.color, isSel ? 0.95 : lit ? 0.6 : 0.25)
    ctx.shadowBlur = isSel ? 30 : isHover ? 22 : 14

    // 球体渐变
    const g = ctx.createRadialGradient(x - r * 0.36, y - r * 0.36, r * 0.06, x, y, r)
    g.addColorStop(0, lighten(p.color, 0.62))
    g.addColorStop(0.42, p.color)
    g.addColorStop(1, darken(p.color, 0.5))
    ctx.fillStyle = g
    ctx.beginPath()
    ctx.arc(x, y, r, 0, Math.PI * 2)
    ctx.fill()

    // 高光点
    ctx.shadowBlur = 0
    ctx.fillStyle = 'rgba(255, 255, 255, 0.5)'
    ctx.beginPath()
    ctx.arc(x - r * 0.34, y - r * 0.34, Math.max(0.8, r * 0.2), 0, Math.PI * 2)
    ctx.fill()

    // 选中 / 邻居描边
    if (isSel) {
      ctx.strokeStyle = 'rgba(251, 191, 36, 0.95)'
      ctx.lineWidth = 2.4
      ctx.beginPath()
      ctx.arc(x, y, r + 4, 0, Math.PI * 2)
      ctx.stroke()
      // 呼吸光环
      const pulse = (Math.sin(now * 0.004) + 1) / 2
      ctx.strokeStyle = `rgba(251, 191, 36, ${0.42 - pulse * 0.3})`
      ctx.lineWidth = 1.4
      ctx.beginPath()
      ctx.arc(x, y, r + 8 + pulse * 6, 0, Math.PI * 2)
      ctx.stroke()
    } else if (isHover) {
      ctx.strokeStyle = 'rgba(224, 242, 254, 0.95)'
      ctx.lineWidth = 1.8
      ctx.beginPath()
      ctx.arc(x, y, r + 3.5, 0, Math.PI * 2)
      ctx.stroke()
    } else if (isNeighbor) {
      ctx.strokeStyle = 'rgba(125, 211, 252, 0.55)'
      ctx.lineWidth = 1.2
      ctx.beginPath()
      ctx.arc(x, y, r + 2.5, 0, Math.PI * 2)
      ctx.stroke()
    }
    ctx.restore()

    // 标签
    if (props.association) p.caption = null
    const showThis = showLabels.value && (props.schema || p.scale > 0.52 || isSel || isHover)
    if (showThis && lit) {
      ctx.save()
      ctx.font = isSel || isHover
        ? '700 12.5px -apple-system, "PingFang SC", "Microsoft YaHei", sans-serif'
        : '500 12px -apple-system, "PingFang SC", "Microsoft YaHei", sans-serif'
      if (props.schema) ctx.font = '600 14px -apple-system, "PingFang SC", "Microsoft YaHei", sans-serif'
      ctx.textAlign = 'center'
      ctx.textBaseline = 'top'
      const [tx, ty] = occupied ? captionPosition(p, r, occupied) : [x, y + r + 7]
      if (props.association) p.caption = {tx,ty,width:ctx.measureText(p.name).width}
      ctx.lineWidth = 3.2
      ctx.strokeStyle = 'rgba(4, 9, 22, 0.82)'
      ctx.strokeText(p.name, tx, ty)
      ctx.fillStyle = isSel ? '#fde68a' : isHover ? '#ffffff' : `rgba(226, 232, 240, ${0.62 + 0.35 * vis})`
      ctx.fillText(p.name, tx, ty)
      if (props.schema && !(props.association && H < 435)) {
        ctx.font = '12px -apple-system, "PingFang SC", "Microsoft YaHei", sans-serif'
        ctx.fillStyle = '#b7c9e5'
        ctx.fillText(props.evidence || props.association ? p.raw.typeName : p.propsCount + ' 个属性', tx, ty + 21)
      }
      ctx.restore()
    }
  }
}

function render(now) {
  if (!ctx || !W || !H) return
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  drawBackground(now)
  projectAll()
  drawEdges(now)
  drawNodes(now)
}

// ==================== 交互 ====================

function hitTest(mx, my) {
  // 节点优先：按屏幕距离最近命中（考虑透视半径）
  let hitN = null
  let best = Infinity
  for (const p of simNodes) {
    const r = Math.max(5, p.r * p.scale) + 4
    const d = Math.hypot(mx - p.sx, my - p.sy)
    if (d <= r && d - r < best) {
      best = d - r
      hitN = p
    }
  }
  if (hitN) return { node: hitN, edge: null }
  if (props.association) {
    const node = simNodes.find(({caption:c})=>c && Math.abs(mx-c.tx)<=c.width/2+4 && my>=c.ty && my<=c.ty+35)
    if (node) return {node,edge:null}
  }

  // 边：点到线段距离
  let hitE = null
  let bestE = 7
  for (const e of simEdges) {
    const box = e.labelBox
    if (box && Math.abs(mx - box.mx) < box.pw / 2 && Math.abs(my - box.my) < box.ph / 2) {
      return { node: null, edge: e }
    }
    if (props.schema) {
      for (let i = 1; i < (e.path?.length || 0); i++) {
        const [x, y] = e.path[i - 1], [nx, ny] = e.path[i]
        const dx = nx - x, dy = ny - y
        const t = clamp(((mx - x) * dx + (my - y) * dy) / (dx*dx + dy*dy || 1), 0, 1)
        const d = Math.hypot(x + t*dx - mx, y + t*dy - my)
        if (d < bestE) { hitE = e; bestE = d }
      }
      continue
    }
    const s = e.source, t = e.target
    const dx = t.sx - s.sx, dy = t.sy - s.sy
    const len2 = dx * dx + dy * dy
    if (len2 < 1) continue
    const tt = clamp(((mx - s.sx) * dx + (my - s.sy) * dy) / len2, 0, 1)
    const px = s.sx + tt * dx, py = s.sy + tt * dy
    const d = Math.hypot(mx - px, my - py)
    if (d < bestE) {
      bestE = d
      hitE = e
    }
  }
  return { node: null, edge: hitE }
}

function localPoint(e) {
  const rect = canvasRef.value.getBoundingClientRect()
  return { x: e.clientX - rect.left, y: e.clientY - rect.top }
}

function updateHover(mx, my) {
  const hit = hitTest(mx, my)
  const newNodeId = hit.node ? String(hit.node.id) : null
  const newEdgeId = hit.edge ? String(hit.edge.id) : null

  if (newNodeId !== (hoverNodeId != null ? String(hoverNodeId) : null)) {
    hoverNodeId = newNodeId
    if (hit.node) {
      tip.visible = true
      tip.name = hit.node.raw.name || hit.node.name
      tip.typeName = hit.node.typeName
      tip.color = hit.node.color
      tip.meta = props.association ? hit.node.deg + " 条关联" : `关联 ${hit.node.deg} 条 · 属性 ${hit.node.propsCount} 个`
    } else {
      tip.visible = false
    }
  }
  if (newEdgeId !== (hoverEdgeId != null ? String(hoverEdgeId) : null)) {
    hoverEdgeId = newEdgeId
  }
  if (hit.node) {
    tip.x = mx
    tip.y = my - 16
  }
  const canvas = canvasRef.value
  if (canvas) {
    canvas.style.cursor = dragging ? 'grabbing' : (hit.node || hit.edge ? 'pointer' : 'grab')
  }
}

function onPointerDown(e) {
  if (e.button !== 0) return
  dragging = true
  dragMoved = false
  const pt = localPoint(e)
  lastPoint = { x: pt.x, y: pt.y }
  cam.vYaw = 0
  cam.vPitch = 0
  tip.visible = false
  try {
    canvasRef.value.setPointerCapture(e.pointerId)
  } catch (err) {
    // ignore
  }
  canvasRef.value.style.cursor = 'grabbing'
}

function onPointerMove(e) {
  const pt = localPoint(e)
  if (dragging) {
    const dx = pt.x - lastPoint.x
    const dy = pt.y - lastPoint.y
    if (Math.abs(dx) + Math.abs(dy) > 1) {
      if (Math.hypot(pt.x - lastPoint.x, pt.y - lastPoint.y) > 0.5) dragMoved = true
    }
    cam.yaw += dx * 0.0062
    cam.pitch = clamp(cam.pitch + dy * 0.0058, -1.35, 1.35)
    cam.vYaw = dx * 0.0035
    cam.vPitch = dy * 0.0032
    lastPoint = { x: pt.x, y: pt.y }
    return
  }
  updateHover(pt.x, pt.y)
}

function onPointerUp(e) {
  if (!dragging) return
  dragging = false
  try {
    canvasRef.value.releasePointerCapture(e.pointerId)
  } catch (err) {
    // ignore
  }
  const pt = localPoint(e)
  canvasRef.value.style.cursor = 'grab'
  if (!dragMoved) {
    const hit = hitTest(pt.x, pt.y)
    if (hit.node) emit('select-node', String(hit.node.id))
    else if (hit.edge) emit('select-edge', String(hit.edge.id))
    else emit('clear')
    updateHover(pt.x, pt.y)
  }
}

function onPointerLeave() {
  if (dragging) return
  hoverNodeId = null
  hoverEdgeId = null
  tip.visible = false
  if (canvasRef.value) canvasRef.value.style.cursor = 'grab'
}

function onWheel(e) {
  e.preventDefault()
  cam.targetDist = null
  const factor = 1 + clamp(e.deltaY, -160, 160) * 0.0014
  cam.dist = clamp(cam.dist * factor, 300, 2600)
}

// ==================== 外部控制 ====================

const legend = ref([])

function toggleType(key) {
  const arr = activeTypes.value
  if (arr.includes(key)) activeTypes.value = arr.filter((k) => k !== key)
  else activeTypes.value = [...arr, key]
}

function resetView() {
  cam.yaw = props.schema ? 0 : 0.55
  cam.pitch = props.schema ? 0 : 0.3
  cam.targetDist = computeFitDist()
  cam.vYaw = 0
  cam.vPitch = 0
  activeTypes.value = []
}

function zoom(factor) {
  cam.targetDist = null
  cam.dist = clamp(cam.dist * factor, 300, 2600)
}

function levelView() {
  cam.pitch = 0
  cam.vPitch = 0
}

function defaultDist() {
  const n = props.graph?.nodes?.length || 0
  return clamp(720 + Math.sqrt(Math.max(n, 1)) * 46, 780, 1600)
}

/** 根据节点云的实际半径与画布尺寸，计算刚好完整展示全图的相机距离 */
function computeFitDist() {
  if (props.association) return FOV
  if (!simNodes.length || !W || !H) return defaultDist()
  const radii = simNodes.map((p) => Math.sqrt(p.x * p.x + p.y * p.y + p.z * p.z)).sort((a, b) => a - b)
  // 取 90 分位半径，避免个别外围节点把视角拉得过远
  const r90 = radii[Math.min(radii.length - 1, Math.floor(radii.length * 0.92))] || 0
  if (!r90) return defaultDist()
  const minDim = Math.min(W, H)
  if (props.inspection && simNodes.length <= 10) {
    const rx = Math.max(...simNodes.map(n=>Math.abs(n.x)))
    const ry = Math.max(...simNodes.map(n=>Math.abs(n.y)))
    return clamp(FOV*Math.max(rx / (W*.33), ry / (H*.28)),740,2600)
  }
  if (props.schema) return clamp((r90 * FOV) / Math.max(60, Math.min(W * 0.29, H * 0.3)), 570, 2800)
  const dist = (r90 * FOV) / (minDim * 0.4)
  return clamp(dist, 480, 2800)
}

function fitCamera() {
  cam.targetDist = computeFitDist()
}

const legendTotal = computed(() => legend.value.reduce((s, l) => s + l.count, 0))

// ==================== 生命周期 ====================

function resize() {
  const el = wrapRef.value
  const canvas = canvasRef.value
  if (!el || !canvas) return
  const rect = el.getBoundingClientRect()
  if (!rect.width || !rect.height) return
  dpr = Math.min(window.devicePixelRatio || 1, 2)
  W = rect.width
  H = rect.height
  canvas.width = Math.max(1, Math.round(W * dpr))
  canvas.height = Math.max(1, Math.round(H * dpr))
  canvas.style.width = W + 'px'
  canvas.style.height = H + 'px'
  ctx = canvas.getContext('2d')
  if (props.association && simNodes.length) rebuild()
  if (simNodes.length && fitted) fitCamera()
}

function loop(t) {
  raf = requestAnimationFrame(loop)
  const dt = lastT ? clamp((t - lastT) / 16.667, 0.2, 3) : 1
  lastT = t

  if (!dragging) {
    // 悬停在节点/关系上时暂停自动旋转，方便稳定点击
    const hovering = hoverNodeId != null || hoverEdgeId != null
    if (autoRotate.value && !hovering) cam.yaw += 0.0034 * dt
    cam.yaw += cam.vYaw * dt
    cam.pitch = clamp(cam.pitch + cam.vPitch * dt, -1.35, 1.35)
    cam.vYaw *= 0.93
    cam.vPitch *= 0.93
  }
  if (cam.targetDist != null) {
    const diff = cam.targetDist - cam.dist
    if (Math.abs(diff) < 1) {
      cam.dist = cam.targetDist
      cam.targetDist = null
    } else {
      cam.dist += diff * Math.min(1, 0.09 * dt)
    }
  }
  if (alpha > 0) {
    // 每帧迭代，掉帧时补一帧即可避免布局抖动
    stepSim()
    if (dt > 1.6) stepSim()
    // 布局稳定后自动取景，保证整张图完整落在画布内
    if (alpha === 0 && !fitted) {
      fitted = true
      fitCamera()
    }
  }
  render(t)
}

watch(
  () => props.graph,
  () => rebuild()
)

onMounted(() => {
  if (props.schema) { cam.yaw = 0; cam.pitch = 0 }
  cam.dist = defaultDist()
  resize()
  rebuild()
  ro = new ResizeObserver(() => resize())
  ro.observe(wrapRef.value)
  canvasRef.value.addEventListener('wheel', onWheel, { passive: false })
  canvasRef.value.style.cursor = 'grab'
  raf = requestAnimationFrame(loop)
})

onBeforeUnmount(() => {
  cancelAnimationFrame(raf)
  if (ro) ro.disconnect()
  const canvas = canvasRef.value
  if (canvas) canvas.removeEventListener('wheel', onWheel)
  simNodes = []
  simEdges = []
})
</script>

<template>
  <div ref="wrapRef" class="g3d-root">
    <canvas
      ref="canvasRef"
      class="g3d-canvas"
      @pointerdown="onPointerDown"
      @pointermove="onPointerMove"
      @pointerup="onPointerUp"
      @pointercancel="onPointerUp"
      @pointerleave="onPointerLeave"
    ></canvas>

    <!-- 顶部右侧标识 -->
    <div class="g3d-badge">
      <span class="badge-dot"></span>{{ association ? '3D 关联图' : evidence ? '单据证据图' : schema ? '3D 类型图' : '3D 知识图谱' }}
    </div>

    <!-- 左上图例（按对象类型，可点击筛选高亮） -->
    <div v-if="legend.length && !schema" class="g3d-legend" :class="{ folded: !legendOpen }">
      <button type="button" class="lg-title" :aria-expanded="legendOpen" @click="legendOpen = !legendOpen">
        <span>对象类型</span>
        <span class="lg-total">{{ legendTotal }} 个实例 {{ legendOpen ? '▴' : '▾' }}</span>
      </button>
      <template v-if="legendOpen">
      <button
        v-for="l in legend"
        :key="l.key"
        class="lg-item"
        :class="{ active: activeTypes.includes(l.key), dim: activeTypes.length > 0 && !activeTypes.includes(l.key) }"
        @click="toggleType(l.key)"
      >
        <i class="lg-dot" :style="{ background: l.color, boxShadow: '0 0 8px ' + l.color }"></i>
        <span class="lg-name">{{ l.typeName }}</span>
        <span class="lg-count">{{ l.count }}</span>
      </button>
      <div v-if="activeTypes.length" class="lg-tip">仅高亮所选类型，再次点击取消</div>
      </template>
    </div>

    <!-- 右侧控制条 -->
    <div class="g3d-ctrl">
      <el-tooltip content="重置视角" placement="left" :show-after="200">
        <button class="ctrl-btn" @click="resetView"><el-icon><Refresh /></el-icon></button>
      </el-tooltip>
      <el-tooltip :content="autoRotate ? '暂停自动旋转' : '开启自动旋转'" placement="left" :show-after="200">
        <button class="ctrl-btn" :class="{ on: autoRotate }" @click="autoRotate = !autoRotate">
          <el-icon><VideoPause v-if="autoRotate" /><VideoPlay v-else /></el-icon>
        </button>
      </el-tooltip>
      <el-tooltip content="放大" placement="left" :show-after="200">
        <button class="ctrl-btn" @click="zoom(0.84)"><el-icon><ZoomIn /></el-icon></button>
      </el-tooltip>
      <el-tooltip content="缩小" placement="left" :show-after="200">
        <button class="ctrl-btn" @click="zoom(1.18)"><el-icon><ZoomOut /></el-icon></button>
      </el-tooltip>
      <el-tooltip :content="showLabels ? '隐藏节点标签' : '显示节点标签'" placement="left" :show-after="200">
        <button class="ctrl-btn" :class="{ on: showLabels }" @click="showLabels = !showLabels">
          <el-icon><PriceTag /></el-icon>
        </button>
      </el-tooltip>
      <el-tooltip content="视角回正" placement="left" :show-after="200">
        <button class="ctrl-btn" @click="levelView"><el-icon><Aim /></el-icon></button>
      </el-tooltip>
    </div>

    <!-- 悬停提示 -->
    <div v-if="tip.visible" class="g3d-tip" :style="{ left: tip.x + 'px', top: tip.y + 'px' }">
      <div class="tip-head">
        <i :style="{ background: tip.color, boxShadow: '0 0 8px ' + tip.color }"></i>
        <span>{{ tip.name }}</span>
      </div>
      <div class="tip-sub">{{ tip.typeName }} · {{ tip.meta }}</div>
    </div>

    <!-- 底部操作提示 -->
    <div class="g3d-hint">{{ pickingPath ? '拖拽旋转 · 滚轮缩放 · 点连线高亮路径' : '拖拽旋转 · 滚轮缩放 · 点击节点 / 关系查看详情' }}</div>
  </div>
</template>

<style scoped>
.g3d-root {
  container: graph / inline-size;
  position: absolute;
  inset: 0;
  overflow: hidden;
  user-select: none;
  background: #060b1a;
}

.g3d-canvas {
  display: block;
  width: 100%;
  height: 100%;
  touch-action: none;
}

.g3d-badge {
  position: absolute;
  top: 12px;
  right: 14px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 11px;
  border-radius: 999px;
  font-size: 11px;
  letter-spacing: 0.3px;
  color: #c7d2fe;
  background: rgba(15, 23, 42, 0.55);
  border: 1px solid rgba(129, 140, 248, 0.35);
  backdrop-filter: blur(6px);
  pointer-events: none;
}

.badge-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #818cf8;
  box-shadow: 0 0 8px #818cf8;
  animation: g3d-pulse 1.8s ease-in-out infinite;
}

@keyframes g3d-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.35; }
}

.g3d-legend {
  position: absolute;
  top: 12px;
  left: 14px;
  width: 186px;
  padding: 10px 10px 8px;
  border-radius: 12px;
  background: rgba(8, 15, 34, 0.72);
  border: 1px solid rgba(99, 130, 200, 0.22);
  box-shadow: 0 10px 28px rgba(2, 6, 18, 0.45);
  backdrop-filter: blur(8px);
  z-index: 3;
}

.g3d-legend.folded { width: 152px; }
.folded .lg-title { margin-bottom: 0; padding-bottom: 0; border-bottom: 0; }
.lg-title {
  border: none;
  background: none;
  width: 100%;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 4px 7px;
  margin-bottom: 6px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.14);
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.4px;
  color: #cbd5e1;
}

.lg-total {
  font-size: 11px;
  font-weight: 400;
  color: #b5c5dc;
}

.lg-item {
  display: flex;
  align-items: center;
  gap: 7px;
  width: 100%;
  padding: 5px 6px;
  margin: 1px 0;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  color: #cbd5e1;
  font-size: 12px;
  cursor: pointer;
  text-align: left;
  transition: all 0.15s ease;
}

.lg-item:hover {
  background: rgba(148, 163, 184, 0.12);
  color: #f1f5f9;
}

.lg-item.active {
  background: rgba(56, 189, 248, 0.14);
  border-color: rgba(56, 189, 248, 0.45);
  color: #e0f2fe;
}

.lg-item.dim {
  opacity: 0.45;
}

.lg-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex-shrink: 0;
}

.lg-name {
  flex: 1;
  min-width: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.lg-count {
  min-width: 20px;
  padding: 0 5px;
  height: 16px;
  line-height: 16px;
  border-radius: 999px;
  background: rgba(148, 163, 184, 0.16);
  font-size: 10px;
  text-align: center;
  color: #94a3b8;
  flex-shrink: 0;
}

.lg-tip {
  margin-top: 5px;
  padding: 0 4px;
  font-size: 10px;
  color: #64748b;
  line-height: 1.4;
}

.g3d-ctrl {
  position: absolute;
  right: 14px;
  top: 50%;
  transform: translateY(-50%);
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 6px;
  border-radius: 12px;
  background: rgba(8, 15, 34, 0.72);
  border: 1px solid rgba(99, 130, 200, 0.22);
  box-shadow: 0 10px 28px rgba(2, 6, 18, 0.45);
  backdrop-filter: blur(8px);
  z-index: 3;
}

.ctrl-btn {
  width: 30px;
  height: 30px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 8px;
  border: 1px solid transparent;
  background: transparent;
  color: #94a3b8;
  font-size: 15px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.ctrl-btn:hover {
  color: #e0f2fe;
  background: rgba(148, 163, 184, 0.16);
}

.ctrl-btn.on {
  color: #38bdf8;
  background: rgba(56, 189, 248, 0.14);
  border-color: rgba(56, 189, 248, 0.35);
}

.g3d-tip {
  position: absolute;
  transform: translate(-50%, -100%);
  padding: 7px 10px;
  border-radius: 9px;
  background: rgba(7, 14, 32, 0.94);
  border: 1px solid rgba(125, 211, 252, 0.35);
  box-shadow: 0 10px 26px rgba(2, 6, 18, 0.55);
  pointer-events: none;
  z-index: 5;
  white-space: nowrap;
}

.tip-head {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  color: #f1f5f9;
}

.tip-head i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
}

.tip-sub {
  margin-top: 2px;
  font-size: 10.5px;
  color: #94a3b8;
}

.g3d-hint {
  position: absolute;
  right: 14px;
  bottom: 14px;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 11px;
  color: #94a3b8;
  background: rgba(8, 15, 34, 0.66);
  border: 1px solid rgba(99, 130, 200, 0.2);
  backdrop-filter: blur(6px);
  pointer-events: none;
  z-index: 2;
}
@container graph (max-width: 550px) {
  .g3d-hint { display: none; }
  .g3d-legend { max-width: 154px; max-height: 40%; overflow: auto; }
  .g3d-ctrl { right: 6px; }
}
@media (prefers-reduced-motion: reduce) { .badge-dot { animation: none; } }
</style>
