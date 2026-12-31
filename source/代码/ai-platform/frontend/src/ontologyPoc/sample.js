// 采购验收样例的必要列。日期按日/月/年转为 ISO，金额原始单位为元。
export const tables = {
  poc_supplier: [
    { supplier_code: 'S001', display_name: '北辰机电', score: 92 },
    { supplier_code: 'S002', display_name: '华远物资', score: 72 },
    { supplier_code: 'S003', display_name: '恒泰工业', score: 85 },
  ],
  poc_material: [
    { material_code: 'M001', display_name: '高压阀门', stock: 36 },
    { material_code: 'M002', display_name: '电机轴承', stock: 8 },
    { material_code: 'M003', display_name: '密封组件', stock: 25 },
  ],
  poc_org: [
    { poc_org_code: 'P01', display_name: '总部采购中心', budget_rate: 94 },
    { poc_org_code: 'P02', display_name: '华北采购部', budget_rate: 68 },
  ],
  pts_contract: [
    ["CT-2026-001", 1200000.0, "2026-03-01", "S001"],
    ["CT-2026-002", 900000.0, "2026-03-02", "S002"],
    ["CT-2026-003", 600000.0, "2026-03-03", "S003"],
    ["CT-2026-004", 700000.0, "2026-03-04", "S001"],
    ["CT-2026-005", 500000.0, "2026-03-05", "S002"],
    ["CT-2026-006", 800000.0, "2026-03-06", "S001"],
    ["CT-2026-007", 400000.0, "2026-03-07", "S003"],
    ["CT-2026-008", 750000.0, "2026-03-08", "S001"],
    ["CT-2026-009", 650000.0, "2026-03-09", "S002"],
    ["CT-2026-010", 550000.0, "2026-03-10", "S003"],
    ["CT-2026-011", 300000.0, "2026-03-11", "S003"],
    ["CT-2026-012", 6000000.0, "2026-01-05", "S001"],
  ].map(row => Object.fromEntries('contract_code tax_included_amount sign_date supplier_code'.split(' ').map((key, i) => [key, row[i]]))),
  pts_order: [
    ["CG-2026-001", "CT-2026-001", 600000.0, "S001", "M001"],
    ["CG-2026-002", "CT-2026-002", 600000.0, "S002", "M002"],
    ["CG-2026-003", "CT-2026-003", 600000.0, "S003", "M003"],
    ["CG-2026-004", "CT-2026-004", 300000.0, "S001", "M001"],
    ["CG-2026-005", "CT-2026-005", 400000.0, "S002", "M003"],
    ["CG-2026-006", "CT-2026-006", 600000.0, "S001", "M001"],
    ["CG-2026-007", "CT-2026-007", 500000.0, "S003", "M002"],
    ["CG-2026-008", "CT-2026-008", 600000.0, "S001", "M001"],
    ["CG-2026-009", "CT-2026-010", 400000.0, "S003", "M003"],
    ["CG-2026-011", "CT-2026-011", 300000.0, "S003", "M003"],
    ["CG-2026-012", "CT-2026-012", 6000000.0, "S001", "M001"],
  ].map(row => Object.fromEntries('order_code contract_code order_amount supplier_code material_code'.split(' ').map((key, i) => [key, row[i]]))),
  pts_inbound: [
    ["RK-2026-001", "CG-2026-001", 600000.0, "M001"],
    ["RK-2026-002", "CG-2026-002", 600000.0, "M002"],
    ["RK-2026-003", "CG-2026-003", 600000.0, "M003"],
    ["RK-2026-004", "CG-2026-004", 300000.0, "M001"],
    ["RK-2026-005", "CG-2026-005", 400000.0, "M003"],
    ["RK-2026-006", "CG-2026-006", 360000.0, "M001"],
    ["RK-2026-007", "CG-2026-006", 330000.0, "M001"],
    ["RK-2026-008", "CG-2026-007", 500000.0, "M002"],
    ["RK-2026-009", "CG-2026-007", 200000.0, "M002"],
    ["RK-2026-010", "CG-2026-008", 600000.0, "M001"],
    ["RK-2026-011", "CG-2026-008", null, "M001"],
    ["RK-2026-012", "CG-2026-009", 400000.0, "M003"],
    ["RK-2026-013", "CG-2026-011", 300000.0, "M003"],
    ["RK-2026-014", "CG-2026-012", 600000.0, "M001"],
    ["RK-2026-015", "CG-2026-012", 480000.0, "M001"],
    ["RK-2026-016", "CG-2026-012", 60000.0, "M001"],
    ["RK-2026-017", "CG-2026-012", 30000.0, "M001"],
  ].map(row => Object.fromEntries('inbound_code order_code inbound_amount material_code'.split(' ').map((key, i) => [key, row[i]]))),
  pts_invoice: [
    ["FP-2026-001", "CG-2026-001", "RK-2026-001", 600000.0],
    ["FP-2026-002", "CG-2026-002", "RK-2026-002", 600000.0],
    ["FP-2026-003", "CG-2026-003", null, 600000.0],
    ["FP-2026-004", "CG-2026-003", "RK-2026-003", 600000.0],
    ["FP-2026-005", "CG-2026-004", "RK-2026-004", 300000.0],
    ["FP-2026-006", "CG-2026-005", "RK-2026-005", 200000.0],
    ["FP-2026-007", "CG-2026-005", "RK-2026-005", 150000.0],
    ["FP-2026-008", "CG-2026-005", "RK-2026-005", 100000.0],
    ["FP-2026-009", "CG-2026-007", "RK-2026-008", 500000.0],
    ["FP-2026-010", "CG-2026-007", "RK-2026-009", 200000.0],
    ["FP-2026-011", "CG-2026-008", "RK-2026-010", 600000.0],
    ["FP-2026-012", "CG-2026-008", "RK-2026-011", 120000.0],
    ["FP-2026-013", "CG-2026-009", "RK-2026-012", 400000.0],
    ["FP-2026-014", "CG-2026-011", "RK-2026-013", 300000.0],
  ].map(row => Object.fromEntries('invoice_code order_code inbound_code invoice_amount'.split(' ').map((key, i) => [key, row[i]]))),
  pts_settlement: [
    ["JS-2026-001", "CT-2026-001", "FP-2026-001", "2026-03-25", 600000.0, "已付款", "尾款"],
    ["JS-2026-002", "CT-2026-002", null, "2026-03-26", 200000.0, "已申请", "预付"],
    ["JS-2026-003", null, "FP-2026-003", "2026-03-28", 180000.0, "已申请", "预付"],
    ["JS-2026-004", "CT-2026-003", "FP-2026-004", "2026-03-30", 540000.0, "已付款", "进度"],
    ["JS-2026-005", "CT-2026-004", "FP-2026-005", "2026-04-03", 150000.0, "已付款", "进度"],
    ["JS-2026-006", "CT-2026-004", "FP-2026-005", "2026-04-04", 150000.0, "已核销", "尾款"],
    ["JS-2026-007", "CT-2026-005", "FP-2026-006", "2026-04-06", 200000.0, "已付款", "进度"],
    ["JS-2026-008", "CT-2026-005", "FP-2026-007", "2026-04-07", 150000.0, "已付款", "进度"],
    ["JS-2026-009", "CT-2026-005", "FP-2026-008", "2026-04-08", 100000.0, "已申请", "预付"],
    ["JS-2026-010", "CT-2026-007", "FP-2026-009", "2026-04-11", 500000.0, "已付款", "进度"],
    ["JS-2026-011", "CT-2026-007", "FP-2026-010", "2026-04-13", 200000.0, "已付款", "进度"],
    ["JS-2026-012", "CT-2026-008", "FP-2026-011", "2026-04-13", 600000.0, "已付款", "尾款"],
    ["JS-2026-013", "CT-2026-008", "FP-2026-012", "2026-04-15", 120000.0, "已付款", "尾款"],
    ["JS-2026-014", "CT-2026-009", "FP-2026-013", "2026-04-16", 400000.0, "已付款", "尾款"],
    ["JS-2026-015", "CT-2026-011", "FP-2026-014", "2026-04-19", 300000.0, "已付款", "尾款"],
  ].map(row => Object.fromEntries('settlement_code contract_code invoice_code payment_date settlement_amount settlement_status payment_type'.split(' ').map((key, i) => [key, row[i]]))),
}

// 编码取自采购样例。主数据名称、分值、库存、预算和组织归属为演示假设。
const orgA = new Set(['CT-2026-001','CT-2026-004','CT-2026-005','CT-2026-007','CT-2026-009','CT-2026-012'])
for (const row of [...tables.pts_contract, ...tables.pts_order]) {
  row.poc_org_code = orgA.has(row.contract_code) ? 'P01' : 'P02'
}

export function object(id, name, code, color, description, table, fields) {
  const properties = fields.map(([code, name, field, dataType = 'TEXT', unit = ''], i) => ({
    code, name, dataType, unit, identity: i === 0, required: i === 0, source: field ? 'NATIVE' : 'DERIVED',
  }))
  const columns = Object.fromEntries(fields.filter(f => f[2]).map(([code, , field, , unit]) =>
    [code, { field, factor: unit === '万元' ? 0.0001 : 1 }]))
  return { id, name, code, color, description, properties, mapping: { source: 'TABLE', table, key: fields[0][2], columns } }
}
export function relation(id, name, srcTypeId, dstTypeId, key) {
  return { id, code: 'LINK_' + id, name, srcTypeId, dstTypeId, mapping: { left: key, right: key } }
}
export function seed() {
  return {
    types: [
      object(1, '采购合同', 'PURCHASE_CONTRACT', '#4e7fff', '约定采购金额与履约条件，是核对订单和付款的依据。', 'pts_contract', [
        ['contract_no', '合同编号', 'contract_code'], ['amount', '合同金额', 'tax_included_amount', 'DECIMAL', '万元'],
        ['signed_on', '签订日期', 'sign_date', 'DATE'], ['paid', '累计已付款金额', null, 'DECIMAL', '万元'],
      ]),
      object(2, '采购订单', 'PURCHASE_ORDER', '#14b8a6', '按采购合同下达的订单。', 'pts_order', [
        ['order_no', '订单编号', 'order_code'], ['amount', '订单金额', 'order_amount', 'DECIMAL', '万元'],
      ]),
      object(3, '入库单', 'INBOUND', '#e89836', '记录采购物资的入库事实。', 'pts_inbound', [
        ['inbound_no', '入库单号', 'inbound_code'], ['amount', '入库金额', 'inbound_amount', 'DECIMAL', '万元'],
      ]),
      object(4, '发票', 'INVOICE', '#956dea', '按订单和入库单核对开票信息。', 'pts_invoice', [
        ['invoice_no', '发票编号', 'invoice_code'], ['amount', '发票金额', 'invoice_amount', 'DECIMAL', '万元'],
      ]),
      object(5, '结算单', 'SETTLEMENT', '#e66c80', '记录结算金额、付款日期和当前付款状态。', 'pts_settlement', [
        ['settlement_no', '结算单号', 'settlement_code'], ['amount', '结算金额', 'settlement_amount', 'DECIMAL', '万元'],
        ['paid_on', '付款日期', 'payment_date', 'DATE'], ['status', '付款状态', 'settlement_status'],
      ]),
    ],
    relations: [
      relation(11, '关联订单', 1, 2, 'contract_code'), relation(12, '订单入库', 2, 3, 'order_code'),
      relation(13, '入库开票', 3, 4, 'inbound_code'), relation(14, '发票结算', 4, 5, 'invoice_code'),
      relation(15, '登记结算', 1, 5, 'contract_code'), relation(16, '订单开票', 2, 4, 'order_code'),
    ],
    functions: [{
      id: 1, name: '累计已付款金额', code: 'paid_total', owner: 1, target: 5, paths: [[15], [11,16,14], [11,12,13,14]],
      operation: 'SUM', value: 'amount', date: 'paid_on', filter: 'status', equals: '已付款',
      key: 'settlement_no', bind: 'paid', from: '', until: '2026-04-13',
    }],
    next: 100,
  }
}
