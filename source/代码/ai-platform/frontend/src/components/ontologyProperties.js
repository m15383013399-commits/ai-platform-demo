export const propertyTypes = {
  TEXT: '文本', DECIMAL: '小数', INTEGER: '整数', DATE: '日期', DATETIME: '日期时间', BOOLEAN: '是 / 否',
}

// 定义按业务名展示。旧字段没有定义时沿用原键，避免编辑其他值时把数字、空值和嵌套对象转成字符串。
export function displayRows(type, props) {
  const known = new Set()
  const rows = (type?.properties || []).map(p => {
    known.add(p.code)
    const value = props[p.code]
    const missing = value == null || value === ''
    return {
      key: p.code, name: p.name, missing: missing || p.source === 'DERIVED',
      value: p.source === 'DERIVED' ? '待绑定，未计算' : missing ? '未填写'
        : p.dataType === 'BOOLEAN' ? (String(value).toLowerCase() === 'true' ? '是' : '否')
        : p.unit ? value + ' ' + p.unit : value,
    }
  })
  for (const [key, value] of Object.entries(props)) {
    if (!known.has(key)) rows.push({ key, name: key, value })
  }
  return rows
}

export function extraRows(type, props) {
  const known = new Set(type?.properties?.map(p => p.code))
  return Object.entries(props).filter(([key]) => !known.has(key)).map(([key, value]) => {
    const text = typeof value === 'object' ? JSON.stringify(value) : String(value)
    return { key, value: text, initialText: text, original: value }
  })
}

export function instanceValues(type, values, extras) {
  const result = Object.create(null)
  const used = new Set()
  for (const p of type?.properties || []) {
    used.add(p.code)
    const v = values[p.code]
    if (p.source === 'DERIVED') continue
    if (v == null || String(v).trim() === '') {
      if (p.required) throw new Error('请填写「' + p.name + '」')
      continue
    }
    result[p.code] = v
  }
  for (const row of extras) {
    const key = row.key.trim()
    if (!key && !row.value) continue
    if (!key) throw new Error('请填写附加属性名')
    if (used.has(key)) throw new Error('属性「' + key + '」已存在')
    used.add(key)
    result[key] = row.value === row.initialText ? row.original : row.value
  }
  return result
}
