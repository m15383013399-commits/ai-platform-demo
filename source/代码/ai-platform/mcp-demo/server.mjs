// ai-platform 演示 MCP 服务：Streamable HTTP（JSON-RPC 2.0），零依赖 Node 20+
// 端点：POST /mcp（initialize → notifications/initialized → tools/list → tools/call）
// 健康检查：GET /health
// 提供 3 个确定性工具：risk_matrix_level（风险矩阵定级）/ calc_expression（四则运算）/ date_diff（日期天数差）
// 部署：node server.mjs（默认端口 18090，可用 PORT 覆盖）

import http from 'node:http';
import { randomUUID } from 'node:crypto';

const PORT = Number(process.env.PORT || 18090);
const SERVER_NAME = 'ai-platform-demo-mcp';
const SERVER_VERSION = '1.0.0';
const DEFAULT_PROTOCOL = '2025-03-26';
const MAX_BODY_BYTES = 1024 * 1024;

const TOOLS = [
  {
    name: 'risk_matrix_level',
    title: '风险矩阵定级',
    description:
      '按风险矩阵（发生可能性 × 影响程度，各 1~5 分）计算风险分值并给出风险等级：≥20 重大、≥12 较大、≥6 一般、<6 低。适用于风险识别与评估环节的快速定级。',
    inputSchema: {
      type: 'object',
      properties: {
        probability: {
          type: 'integer',
          minimum: 1,
          maximum: 5,
          description: '风险发生可能性，1（极低）~ 5（极高）',
        },
        impact: {
          type: 'integer',
          minimum: 1,
          maximum: 5,
          description: '风险影响程度，1（轻微）~ 5（严重）',
        },
      },
      required: ['probability', 'impact'],
      additionalProperties: false,
    },
  },
  {
    name: 'calc_expression',
    title: '四则运算计算器',
    description:
      '计算四则运算表达式（支持 + - * / 与括号、小数），返回数值结果。适用于合同违约金、比例、金额等快速计算。',
    inputSchema: {
      type: 'object',
      properties: {
        expression: {
          type: 'string',
          description: '算术表达式，例如 (1000000 * 0.05 / 100) * 30',
        },
      },
      required: ['expression'],
      additionalProperties: false,
    },
  },
  {
    name: 'date_diff',
    title: '日期天数差',
    description: '计算两个日期（YYYY-MM-DD）之间相差的天数（end_date - start_date），适用于质保期、履约期限、逾期天数计算。',
    inputSchema: {
      type: 'object',
      properties: {
        start_date: { type: 'string', description: '开始日期，格式 YYYY-MM-DD' },
        end_date: { type: 'string', description: '结束日期，格式 YYYY-MM-DD' },
      },
      required: ['start_date', 'end_date'],
      additionalProperties: false,
    },
  },
];

// ---------------- 工具实现 ----------------

function toIntInRange(v, name, min, max) {
  const n = typeof v === 'number' ? v : Number(String(v ?? '').trim());
  if (!Number.isInteger(n) || n < min || n > max) {
    throw new Error(`参数 ${name} 需为 ${min}~${max} 的整数`);
  }
  return n;
}

function riskMatrixLevel(args) {
  const p = toIntInRange(args.probability, 'probability', 1, 5);
  const i = toIntInRange(args.impact, 'impact', 1, 5);
  const score = p * i;
  let level;
  let advice;
  if (score >= 20) {
    level = '重大';
    advice = '立即上报并制定专项应对方案，优先采取风险规避 / 风险降低措施，持续跟踪。';
  } else if (score >= 12) {
    level = '较大';
    advice = '重点关注，落实控制措施并定期监控，必要时制定专项应对方案。';
  } else if (score >= 6) {
    level = '一般';
    advice = '纳入常规管理，明确责任部门并保持监控。';
  } else {
    level = '低';
    advice = '风险可接受，保持日常关注即可。';
  }
  return `风险分值：${score}（可能性 ${p} × 影响程度 ${i}），风险等级：${level}。建议：${advice}`;
}

function calcExpression(args) {
  const raw = args.expression == null ? '' : String(args.expression);
  const s = raw.replace(/\s+/g, '');
  if (!s) {
    throw new Error('表达式不能为空');
  }
  if (!/^[0-9+\-*/().]+$/.test(s)) {
    throw new Error('表达式仅支持数字、小数点、+ - * / 和括号');
  }
  let pos = 0;
  const peek = () => s[pos];
  const parseExpr = () => {
    let v = parseTerm();
    while (peek() === '+' || peek() === '-') {
      const op = s[pos++];
      const r = parseTerm();
      v = op === '+' ? v + r : v - r;
    }
    return v;
  };
  const parseTerm = () => {
    let v = parseFactor();
    while (peek() === '*' || peek() === '/') {
      const op = s[pos++];
      const r = parseFactor();
      if (op === '/') {
        if (r === 0) {
          throw new Error('除数不能为 0');
        }
        v = v / r;
      } else {
        v = v * r;
      }
    }
    return v;
  };
  const parseFactor = () => {
    if (peek() === '+') {
      pos++;
      return parseFactor();
    }
    if (peek() === '-') {
      pos++;
      return -parseFactor();
    }
    if (peek() === '(') {
      pos++;
      const v = parseExpr();
      if (s[pos] !== ')') {
        throw new Error('括号不匹配');
      }
      pos++;
      return v;
    }
    const start = pos;
    while (pos < s.length && /[0-9.]/.test(s[pos])) {
      pos++;
    }
    if (start === pos) {
      throw new Error('表达式不合法');
    }
    const num = Number(s.slice(start, pos));
    if (!Number.isFinite(num)) {
      throw new Error('表达式不合法');
    }
    return num;
  };
  const value = parseExpr();
  if (pos !== s.length) {
    throw new Error('表达式不合法');
  }
  if (!Number.isFinite(value)) {
    throw new Error('计算结果无效');
  }
  const out = Number.isInteger(value) ? value : Number(value.toFixed(10));
  return `表达式 ${raw.trim()} 的计算结果为：${out}`;
}

function parseYmd(v, name) {
  const s = String(v ?? '').trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(s)) {
    throw new Error(`参数 ${name} 需为 YYYY-MM-DD 格式`);
  }
  const ms = Date.parse(s + 'T00:00:00Z');
  if (!Number.isFinite(ms) || new Date(ms).toISOString().slice(0, 10) !== s) {
    throw new Error(`参数 ${name} 不是有效日期：${s}`);
  }
  return ms;
}

function dateDiff(args) {
  const start = parseYmd(args.start_date, 'start_date');
  const end = parseYmd(args.end_date, 'end_date');
  const days = Math.round((end - start) / 86400000);
  const dir = days > 0 ? '晚于' : days < 0 ? '早于' : '等于';
  return `${args.start_date.trim()} 至 ${args.end_date.trim()} 相差 ${Math.abs(days)} 天（结束日期${dir}开始日期，带符号差值为 ${days} 天）`;
}

const HANDLERS = {
  risk_matrix_level: riskMatrixLevel,
  calc_expression: calcExpression,
  date_diff: dateDiff,
};

// ---------------- JSON-RPC 处理 ----------------

function rpcError(id, code, message) {
  return { jsonrpc: '2.0', id: id === undefined ? null : id, error: { code, message } };
}

function handleMessage(msg) {
  if (!msg || typeof msg !== 'object' || msg.jsonrpc !== '2.0' || typeof msg.method !== 'string') {
    return { status: 400, body: rpcError(msg && msg.id, -32600, 'Invalid Request') };
  }
  const { id, method, params } = msg;
  if (id === undefined || id === null) {
    // 通知（如 notifications/initialized）：202 Accepted，无响应体
    return { status: 202, body: null };
  }
  if (method === 'initialize') {
    const requested = params && typeof params.protocolVersion === 'string' ? params.protocolVersion : '';
    const protocolVersion = requested || DEFAULT_PROTOCOL;
    return {
      status: 200,
      extraHeaders: { 'Mcp-Session-Id': randomUUID() },
      body: {
        jsonrpc: '2.0',
        id,
        result: {
          protocolVersion,
          capabilities: { tools: { listChanged: false } },
          serverInfo: { name: SERVER_NAME, version: SERVER_VERSION },
          instructions:
            '平台演示 MCP 服务，提供风险矩阵定级（risk_matrix_level）、四则运算计算器（calc_expression）、日期天数差（date_diff）三个确定性工具，可用于智能体工具调用演示。',
        },
      },
    };
  }
  if (method === 'ping') {
    return { status: 200, body: { jsonrpc: '2.0', id, result: {} } };
  }
  if (method === 'tools/list') {
    return {
      status: 200,
      body: { jsonrpc: '2.0', id, result: { tools: TOOLS } },
    };
  }
  if (method === 'tools/call') {
    const name = params && params.name;
    const args = (params && params.arguments && typeof params.arguments === 'object') ? params.arguments : {};
    const fn = HANDLERS[name];
    if (!fn) {
      return { status: 200, body: rpcError(id, -32602, `未知工具：${name}`) };
    }
    try {
      const text = fn(args);
      return {
        status: 200,
        body: {
          jsonrpc: '2.0',
          id,
          result: { content: [{ type: 'text', text }], isError: false },
        },
      };
    } catch (e) {
      return {
        status: 200,
        body: {
          jsonrpc: '2.0',
          id,
          result: { content: [{ type: 'text', text: e.message || String(e) }], isError: true },
        },
      };
    }
  }
  return { status: 200, body: rpcError(id, -32601, `Method not found: ${method}`) };
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on('data', (c) => {
      size += c.length;
      if (size > MAX_BODY_BYTES) {
        reject(new Error('请求体过大'));
        req.destroy();
        return;
      }
      chunks.push(c);
    });
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    req.on('error', reject);
  });
}

function sendJson(res, status, body, extraHeaders) {
  if (body === null || body === undefined) {
    res.writeHead(status, extraHeaders || {});
    res.end();
    return;
  }
  const text = JSON.stringify(body);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(text),
    ...(extraHeaders || {}),
  });
  res.end(text);
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
  if (req.method === 'GET' && url.pathname === '/health') {
    sendJson(res, 200, {
      status: 'ok',
      server: SERVER_NAME,
      version: SERVER_VERSION,
      tools: TOOLS.map((t) => t.name),
    });
    return;
  }
  if (url.pathname !== '/mcp' && url.pathname !== '/') {
    sendJson(res, 404, { error: 'not found' });
    return;
  }
  if (req.method === 'GET') {
    res.writeHead(405, { Allow: 'POST' });
    res.end();
    return;
  }
  if (req.method !== 'POST') {
    res.writeHead(405, { Allow: 'POST' });
    res.end();
    return;
  }
  let raw;
  try {
    raw = await readBody(req);
  } catch (e) {
    sendJson(res, 413, rpcError(null, -32600, e.message || '请求体读取失败'));
    return;
  }
  let payload;
  try {
    payload = JSON.parse(raw);
  } catch {
    sendJson(res, 400, rpcError(null, -32700, 'Parse error'));
    return;
  }
  if (Array.isArray(payload)) {
    const results = payload.map((m) => handleMessage(m).body).filter((x) => x !== null);
    sendJson(res, 200, results);
    return;
  }
  const out = handleMessage(payload);
  sendJson(res, out.status, out.body, out.extraHeaders);
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`[mcp-demo] listening on :${PORT}, tools=${TOOLS.map((t) => t.name).join(',')}`);
});
