import http from 'node:http';
import { env, pipeline, AutoTokenizer, AutoModelForSequenceClassification } from '@xenova/transformers';

// 本地免费向量化 + 重排服务：
//   POST /v1/embeddings（OpenAI 兼容）      默认 bge-small-zh-v1.5（512 维，量化 ONNX 约 24MB）
//   POST /v1/rerank（Cohere / Jina 兼容）   默认 bge-reranker-base（量化 ONNX 约 279MB，cross-encoder 精排）
// 模型首次启动时从 hf-mirror.com 下载并缓存到 MODEL_DIR（容器挂卷持久化）。
const PORT = Number(process.env.PORT || 8090);
const MODEL_ID = process.env.MODEL_ID || 'Xenova/bge-small-zh-v1.5';
const MODEL_NAME = process.env.MODEL_NAME || 'bge-small-zh-v1.5';
const MODEL_DIR = process.env.MODEL_DIR || '/app/models';
const HF_ENDPOINT = process.env.HF_ENDPOINT || 'https://hf-mirror.com';
const MAX_BODY = 2 * 1024 * 1024;
const MAX_INPUTS = 64;

const RERANK_ENABLED = String(process.env.RERANK_ENABLED ?? 'true').toLowerCase() !== 'false';
const RERANK_MODEL_ID = process.env.RERANK_MODEL_ID || 'Xenova/bge-reranker-base';
const RERANK_MODEL_NAME = process.env.RERANK_MODEL_NAME || 'bge-reranker-base';
const RERANK_MAX_LENGTH = Number(process.env.RERANK_MAX_LENGTH || 512);
const RERANK_BATCH = Math.max(1, Math.min(16, Number(process.env.RERANK_BATCH_SIZE || 8)));
const RERANK_PRELOAD = String(process.env.RERANK_PRELOAD ?? 'true').toLowerCase() !== 'false';
const MAX_RERANK_DOCS = 64;
const MAX_DOC_CHARS = 4000;
const MAX_QUERY_CHARS = 2000;

env.remoteHost = HF_ENDPOINT;
env.remotePathTemplate = '{model}/resolve/{revision}/';
env.cacheDir = MODEL_DIR;
env.allowLocalModels = true;
env.useFSCache = true;

let extractor = null;
let dim = 0;
let loadError = null;
let loading = null;

let reranker = null;
let rerankLoadError = null;
let rerankLoading = null;

function ensureModel() {
  if (extractor) return Promise.resolve(extractor);
  if (!loading) {
    loading = (async () => {
      console.log(`[embedding] loading ${MODEL_ID} ...`);
      const started = Date.now();
      const pipe = await pipeline('feature-extraction', MODEL_ID, { quantized: true });
      extractor = pipe;
      dim = pipe.model?.config?.hidden_size || 0;
      console.log(`[embedding] model ready (${Date.now() - started} ms, dim=${dim})`);
      return extractor;
    })().catch((e) => {
      loadError = String(e?.message || e);
      loading = null;
      console.error('[embedding] model load failed:', e);
      throw e;
    });
  }
  return loading;
}

function ensureReranker() {
  if (!RERANK_ENABLED) return Promise.reject(new Error('rerank disabled'));
  if (reranker) return Promise.resolve(reranker);
  if (!rerankLoading) {
    rerankLoading = (async () => {
      console.log(`[rerank] loading ${RERANK_MODEL_ID} ...`);
      const started = Date.now();
      const tokenizer = await AutoTokenizer.from_pretrained(RERANK_MODEL_ID);
      const model = await AutoModelForSequenceClassification.from_pretrained(RERANK_MODEL_ID, { quantized: true });
      reranker = { tokenizer, model };
      console.log(`[rerank] model ready (${Date.now() - started} ms)`);
      return reranker;
    })().catch((e) => {
      rerankLoadError = String(e?.message || e);
      rerankLoading = null;
      console.error('[rerank] model load failed:', e);
      throw e;
    });
  }
  return rerankLoading;
}

function sendJson(res, status, data) {
  const body = JSON.stringify(data);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(body),
    'Cache-Control': 'no-store',
  });
  res.end(body);
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on('data', (c) => {
      size += c.length;
      if (size > MAX_BODY) {
        reject(new Error('request body too large'));
        req.destroy();
        return;
      }
      chunks.push(c);
    });
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    req.on('error', reject);
  });
}

async function readJson(req, res) {
  const raw = await readBody(req);
  let body;
  try {
    body = raw ? JSON.parse(raw) : {};
  } catch {
    return { error: sendJson(res, 400, { error: { message: 'invalid JSON body', type: 'invalid_request_error' } }) };
  }
  return { body };
}

async function embedTexts(texts) {
  const pipe = await ensureModel();
  const output = await pipe(texts, { pooling: 'cls', normalize: true });
  const list = output.tolist();
  return Array.isArray(list[0]) ? list : [list];
}

function sigmoid(x) {
  return 1 / (1 + Math.exp(-x));
}

/**
 * 交叉编码打分：query 与每个文档成对送入 cross-encoder，取 logits 经 sigmoid 得到 0~1 相关度。
 * bge-reranker-base 为单标签模型（num_labels=1），logit 越大越相关。
 */
async function scorePairs(query, docs) {
  const { tokenizer, model } = await ensureReranker();
  const scores = [];
  for (let i = 0; i < docs.length; i += RERANK_BATCH) {
    const part = docs.slice(i, i + RERANK_BATCH);
    const inputs = tokenizer(part.map(() => query), {
      text_pair: part,
      padding: true,
      truncation: true,
      max_length: RERANK_MAX_LENGTH,
    });
    const out = await model(inputs);
    const logits = out.logits;
    const cols = logits.dims && logits.dims.length >= 2 ? logits.dims[logits.dims.length - 1] : 1;
    const data = logits.data;
    for (let k = 0; k < part.length; k++) {
      if (cols <= 1) {
        scores.push(sigmoid(Number(data[k])));
      } else {
        // 多标签（如 0/1 二分类）取正类 softmax 概率
        const base = k * cols;
        let max = -Infinity;
        for (let c = 0; c < cols; c++) max = Math.max(max, Number(data[base + c]));
        let sum = 0;
        for (let c = 0; c < cols; c++) sum += Math.exp(Number(data[base + c]) - max);
        scores.push(Math.exp(Number(data[base + 1]) - max) / sum);
      }
    }
  }
  return scores;
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url || '/', 'http://localhost');

  if (req.method === 'GET' && url.pathname === '/health') {
    return sendJson(res, 200, {
      status: extractor ? 'ready' : 'loading',
      ready: !!extractor,
      model: MODEL_NAME,
      modelId: MODEL_ID,
      dim,
      error: loadError || undefined,
      rerank: {
        enabled: RERANK_ENABLED,
        ready: !!reranker,
        loading: !!rerankLoading && !reranker,
        model: RERANK_MODEL_NAME,
        modelId: RERANK_MODEL_ID,
        error: rerankLoadError || undefined,
      },
    });
  }

  // ---- 重排：POST /v1/rerank（兼容 Cohere / Jina 请求与响应结构） ----
  if (req.method === 'POST' && (url.pathname === '/v1/rerank' || url.pathname === '/api/rerank' || url.pathname === '/rerank')) {
    if (!RERANK_ENABLED) {
      return sendJson(res, 503, { error: { message: 'rerank disabled (RERANK_ENABLED=false)', type: 'service_unavailable' } });
    }
    try {
      const parsed = await readJson(req, res);
      if (parsed.error) return;
      const body = parsed.body || {};
      const query = String(body.query ?? body.query_text ?? '').trim();
      if (!query) {
        return sendJson(res, 400, { error: { message: 'query is required and must be non-empty', type: 'invalid_request_error' } });
      }
      const rawDocs = body.documents ?? body.docs ?? body.texts;
      if (!Array.isArray(rawDocs) || !rawDocs.length) {
        return sendJson(res, 400, { error: { message: 'documents is required and must be non-empty array', type: 'invalid_request_error' } });
      }
      if (rawDocs.length > MAX_RERANK_DOCS) {
        return sendJson(res, 400, { error: { message: `too many documents (max ${MAX_RERANK_DOCS})`, type: 'invalid_request_error' } });
      }
      const docs = rawDocs.map((d) => {
        const t = typeof d === 'string' ? d : d && (d.text ?? d.content ?? d.page_content) != null ? String(d.text ?? d.content ?? d.page_content) : '';
        return t.length > MAX_DOC_CHARS ? t.slice(0, MAX_DOC_CHARS) : t;
      });
      const topN = Number(body.top_n ?? body.topN ?? 0) || 0;
      const started = Date.now();
      const scores = await scorePairs(query.slice(0, MAX_QUERY_CHARS), docs);
      const results = scores.map((score, index) => ({ index, relevance_score: Number(score.toFixed(6)) }));
      results.sort((a, b) => b.relevance_score - a.relevance_score || a.index - b.index);
      const out = topN > 0 ? results.slice(0, topN) : results;
      const tokens = docs.reduce((s, t) => s + Math.max(1, Math.ceil(t.length / 2)), 0);
      return sendJson(res, 200, {
        model: RERANK_MODEL_NAME,
        results: out,
        usage: { total_tokens: tokens },
        duration_ms: Date.now() - started,
      });
    } catch (e) {
      console.error('[rerank] request failed:', e);
      return sendJson(res, 500, { error: { message: String(e?.message || e), type: 'server_error' } });
    }
  }

  if (req.method !== 'POST' || (url.pathname !== '/v1/embeddings' && url.pathname !== '/api/embed')) {
    return sendJson(res, 404, { error: { message: 'not found', type: 'not_found_error' } });
  }

  try {
    const parsed = await readJson(req, res);
    if (parsed.error) return;
    const body = parsed.body || {};
    const input = body.input ?? body.inputs;
    const texts = Array.isArray(input) ? input.map((t) => String(t ?? '')) : String(input ?? '').split('').length ? [String(input)] : [];
    if (!texts.length || texts.some((t) => !t.trim())) {
      return sendJson(res, 400, { error: { message: 'input is required and must be non-empty string or string[]', type: 'invalid_request_error' } });
    }
    if (texts.length > MAX_INPUTS) {
      return sendJson(res, 400, { error: { message: `too many inputs (max ${MAX_INPUTS})`, type: 'invalid_request_error' } });
    }
    const started = Date.now();
    const vectors = await embedTexts(texts);
    const tokens = texts.reduce((s, t) => s + Math.max(1, Math.ceil(t.length / 2)), 0);
    if (url.pathname === '/api/embed') {
      return sendJson(res, 200, { model: MODEL_NAME, embeddings: vectors, total_duration: (Date.now() - started) * 1e6 });
    }
    return sendJson(res, 200, {
      object: 'list',
      data: vectors.map((embedding, index) => ({ object: 'embedding', index, embedding })),
      model: MODEL_NAME,
      usage: { prompt_tokens: tokens, total_tokens: tokens },
    });
  } catch (e) {
    console.error('[embedding] request failed:', e);
    return sendJson(res, 500, { error: { message: String(e?.message || e), type: 'server_error' } });
  }
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`[embedding] listening on :${PORT} (model=${MODEL_NAME}, modelId=${MODEL_ID}, cache=${MODEL_DIR}, mirror=${HF_ENDPOINT})`);
  console.log(`[rerank] enabled=${RERANK_ENABLED} model=${RERANK_MODEL_NAME} modelId=${RERANK_MODEL_ID} preload=${RERANK_PRELOAD} maxLength=${RERANK_MAX_LENGTH} batch=${RERANK_BATCH}`);
  // 后台预热模型，避免首个请求等待下载：先向量模型，再重排模型（避免同时占 CPU / 内存峰值）
  (async () => {
    ensureModel().catch(() => {});
    if (!RERANK_ENABLED || !RERANK_PRELOAD) return;
    try {
      await ensureModel();
    } catch {
      return;
    }
    ensureReranker().catch(() => {});
  })();
});
