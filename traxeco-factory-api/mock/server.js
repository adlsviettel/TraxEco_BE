/* eslint-disable */
/**
 * Mock server cho adidas Factory API (dựa trên swagger.yaml v1.1.1).
 * Không cần cài thư viện: chạy bằng  node mock/server.js   (mặc định port 4010)
 *
 * - GET /tech-specs            : lọc poNumber / recipeId / createdAtStart / createdAtEnd + limit/offset, trả HAL
 * - GET /tech-docs/{poNumber}  : trả file ZIP thật (techspec.json + PDF P8N + README)
 * - GET /p8n-docs/{recipeId}   : trả file PDF thật
 * - GET /mock-images/...       : ảnh SVG giả cho các góc Front/Back/Hero/Left/Right
 *
 * Dữ liệu CỐ TÌNH trộn 2 dạng đang lệch nhau trong swagger (dạng "example" và dạng "schema")
 * để kiểm tra backend chuẩn hoá đúng.
 *
 * Tuỳ chọn:
 *   MOCK_PORT=4010
 *   MOCK_API_KEY=abc     -> bắt buộc header x-api-key: abc (giả lập xác thực)
 *   MOCK_DELAY_MS=300    -> giả lập độ trễ mạng
 */
const http = require('http');
const { URL } = require('url');
const { buildDataset } = require('./data');
const { makePdf } = require('./pdf');
const { makeZip } = require('./zip');

const PORT = Number(process.env.MOCK_PORT || 4010);
const API_KEY = process.env.MOCK_API_KEY || '';
const OAUTH_CLIENT_ID = process.env.MOCK_CLIENT_ID || '';
const OAUTH_CLIENT_SECRET = process.env.MOCK_CLIENT_SECRET || '';
const OAUTH_SCOPE = process.env.MOCK_SCOPE || '';
const EXTRA_HEADER_NAME = (process.env.MOCK_EXTRA_HEADER_NAME || '').toLowerCase();
const EXTRA_HEADER_VALUE = process.env.MOCK_EXTRA_HEADER_VALUE || '';
const DELAY = Number(process.env.MOCK_DELAY_MS || 250);
const SELF = `http://localhost:${PORT}`;
let issuedToken = '';

const DATA = buildDataset(SELF);

// ---------------------------------------------------------------- helpers
function send(res, status, body, headers = {}) {
  const isBuf = Buffer.isBuffer(body);
  const payload = isBuf ? body : Buffer.from(typeof body === 'string' ? body : JSON.stringify(body, null, 2));
  res.writeHead(status, {
    'Content-Version': 'V1',
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Expose-Headers': 'Content-Disposition, Content-Version',
    'Content-Length': payload.length,
    ...headers,
  });
  res.end(payload);
}

function problem(res, status, title, detail, extra = {}) {
  send(res, status, { type: 'about:blank', title, status, detail, ...extra }, {
    'Content-Type': 'application/problem+json',
  });
}

function getArray(sp, name) {
  // chấp nhận cả ?poNumber=a&poNumber=b và ?poNumber[]=a và ?poNumber=a,b
  const vals = [...sp.getAll(name), ...sp.getAll(name + '[]')];
  return vals.flatMap((v) => v.split(',')).map((v) => v.trim()).filter(Boolean);
}

function link(path, sp, overrides) {
  const q = new URLSearchParams(sp);
  for (const [k, v] of Object.entries(overrides)) q.set(k, String(v));
  return { href: `${path}?${q.toString()}` };
}

function techSpecPublic(rec) {
  // bỏ trường nội bộ (bắt đầu bằng __)
  const out = {};
  for (const [k, v] of Object.entries(rec)) if (!k.startsWith('__')) out[k] = v;
  return out;
}

// --------------------------------------------------------------- handlers
function handleTechSpecs(req, res, url) {
  const sp = url.searchParams;
  const pos = getArray(sp, 'poNumber');
  const recipes = getArray(sp, 'recipeId');
  const start = sp.get('createdAtStart');
  const end = sp.get('createdAtEnd');
  const limit = sp.has('limit') ? Number(sp.get('limit')) : 20;
  const offset = sp.has('offset') ? Number(sp.get('offset')) : 0;

  const errors = [];
  if (!Number.isInteger(limit) || limit < 1 || limit > 1000) errors.push({ instance: 'limit', detail: 'limit phải từ 1 đến 1000' });
  if (!Number.isInteger(offset) || offset < 0) errors.push({ instance: 'offset', detail: 'offset phải >= 0' });
  const startMs = start ? Date.parse(start) : null;
  const endMs = end ? Date.parse(end) : null;
  if (start && Number.isNaN(startMs)) errors.push({ instance: 'createdAtStart', detail: 'Sai định dạng ISO 8601' });
  if (end && Number.isNaN(endMs)) errors.push({ instance: 'createdAtEnd', detail: 'Sai định dạng ISO 8601' });
  if (errors.length) return problem(res, 400, 'Bad Request', 'One or more parameters are missing or invalid', { code: 40000, errors });

  let list = DATA;
  if (pos.length) list = list.filter((r) => pos.includes(String(r.poNumber)));
  if (recipes.length) list = list.filter((r) => recipes.includes(String(r.recipeId)));
  if (startMs != null) list = list.filter((r) => Date.parse(r.__createdAt) >= startMs);
  if (endMs != null) list = list.filter((r) => Date.parse(r.__createdAt) <= endMs);

  const total = list.length;
  const page = list.slice(offset, offset + limit);
  const lastOffset = total === 0 ? 0 : Math.floor((total - 1) / limit) * limit;

  const _links = {
    self: link('/tech-specs', sp, { limit, offset }),
    first: link('/tech-specs', sp, { limit, offset: 0 }),
    last: link('/tech-specs', sp, { limit, offset: lastOffset }),
  };
  if (offset > 0) _links.prev = link('/tech-specs', sp, { limit, offset: Math.max(0, offset - limit) });
  if (offset + limit < total) _links.next = link('/tech-specs', sp, { limit, offset: offset + limit });

  send(res, 200, {
    totalCount: total,
    _links,
    _embedded: {
      techSpecs: page.map((r) => ({ _links: { self: { href: `/tech-specs?poNumber[]=${r.poNumber}` } }, ...techSpecPublic(r) })),
    },
  }, { 'Content-Type': 'application/hal+json' });
}

function p8nPdfFor(rec) {
  const lines = [
    'PERSONALIZATION SPECS (MOCK)',
    '',
    `Recipe ID: ${rec.recipeId}    PO: ${rec.poNumber}`,
    `Article: ${rec.articleNumber}    Working No: ${rec.workingNumber}`,
    `Customer: ${rec.customerName}    Factory: ${rec.factoryCode}`,
    `Total quantity: ${rec.totalQuantity}`,
    '',
    'ROSTER',
  ];
  for (const li of rec.lineItems || []) {
    const size = (li.size && li.size.label) || li.label || '';
    lines.push(`  Size ${size}  x${li.quantity}`);
    for (const r of li.rosters || []) lines.push(`     - #${r.playerNumber}  ${r.playerName}  (${r.playerInitials})`);
  }
  lines.push('', 'PARTS');
  for (const p of rec.parts || []) {
    lines.push(`  ${p.name}  @ ${p.location || ''}  [${p.application || ''}]`);
  }
  lines.push('', 'This is a MOCK document generated locally - not real adidas data.');
  return makePdf(`P8N ${rec.recipeId}`, lines);
}

function handleTechDocs(req, res, url, poNumber) {
  const rec = DATA.find((r) => String(r.poNumber) === poNumber);
  if (!rec) return problem(res, 404, 'Resource not found', `poNumber ${poNumber} không tồn tại`, { code: 40400 });
  if (rec.__conflict) return problem(res, 409, 'Conflict', 'Tech doc đang được tạo lại, thử lại sau', { code: 40900 });

  const onlyP8N = url.searchParams.get('onlyP8N') === 'true';
  const dispatch = url.searchParams.get('dispatch') === 'true';
  const pdf = p8nPdfFor(rec);
  const files = [{ name: `P8N_${rec.recipeId}.pdf`, data: pdf }];
  if (!onlyP8N) {
    files.push({ name: `TechSpec_${rec.poNumber}.json`, data: Buffer.from(JSON.stringify(techSpecPublic(rec), null, 2)) });
    files.push({
      name: 'README.txt',
      data: Buffer.from(
        `MOCK Tech Doc package\r\nPO: ${rec.poNumber}\r\nRecipe: ${rec.recipeId}\r\nTech doc no: ${rec.techDocNumber}\r\n` +
          `Generated: ${new Date().toISOString()}\r\nDispatch requested: ${dispatch}\r\n`
      ),
    });
  }
  const zip = makeZip(files);
  send(res, 200, zip, {
    'Content-Type': 'application/zip',
    'Content-Disposition': `attachment; filename="TechDoc_${rec.poNumber}${onlyP8N ? '_P8N' : ''}.zip"`,
    'X-Mock-Dispatch': String(dispatch),
  });
}

function handleP8n(req, res, recipeId) {
  const rec = DATA.find((r) => String(r.recipeId) === recipeId);
  if (!rec) return problem(res, 404, 'Resource not found', `recipeId ${recipeId} không tồn tại`, { code: 40400 });
  send(res, 200, p8nPdfFor(rec), {
    'Content-Type': 'application/pdf',
    'Content-Disposition': `attachment; filename="P8N_${rec.recipeId}.pdf"`,
  });
}

const VIEW_COLORS = { Front: '#7a1f2b', Back: '#5b1720', Hero: '#8e2a38', Left: '#6b1c27', Right: '#6b1c27' };
function handleImage(res, recipe, view) {
  const color = VIEW_COLORS[view] || '#444';
  const rec = DATA.find((r) => String(r.recipeId) === recipe);
  const num = rec && rec.lineItems && rec.lineItems[0] && rec.lineItems[0].rosters && rec.lineItems[0].rosters[0]
    ? rec.lineItems[0].rosters[0].playerNumber : '';
  const svg = `<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="400" height="440" viewBox="0 0 400 440">
  <rect width="400" height="440" fill="#f3f4f6"/>
  <path d="M120 40 L160 25 Q200 55 240 25 L280 40 L360 95 L320 165 L290 145 L290 410 L110 410 L110 145 L80 165 L40 95 Z"
        fill="${color}" stroke="#222" stroke-width="3"/>
  ${view === 'Back' || view === 'Hero' ? `<text x="200" y="260" font-family="Arial Black,Arial" font-size="110" fill="#fff" text-anchor="middle">${num}</text>` : ''}
  ${view === 'Front' ? `<circle cx="250" cy="120" r="22" fill="#fff"/><text x="250" y="128" font-family="Arial" font-size="18" text-anchor="middle" fill="${color}">TC</text>` : ''}
  <text x="200" y="432" font-family="Arial" font-size="16" fill="#555" text-anchor="middle">${view} · recipe ${recipe} · MOCK</text>
</svg>`;
  send(res, 200, svg, { 'Content-Type': 'image/svg+xml', 'Cache-Control': 'public, max-age=3600' });
}

// ------------------------------------------------------------------ server
const server = http.createServer((req, res) => {
  const url = new URL(req.url, SELF);
  const path = url.pathname.replace(/\/+$/, '') || '/';
  const started = Date.now();
  res.on('finish', () => console.log(`${new Date().toISOString()}  ${req.method} ${req.url} -> ${res.statusCode} (${Date.now() - started}ms)`));

  if (req.method === 'OPTIONS') {
    return send(res, 204, '', {
      'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
      'Access-Control-Allow-Headers': 'Accept-Version, Authorization, x-api-key, Ocp-Apim-Subscription-Key, Content-Type',
    });
  }

  // Mock OAuth2 Token endpoint (dùng để test luồng OAUTH2_CLIENT_CREDENTIALS giống Azure AD)
  if (req.method === 'POST' && path === '/oauth2/token') {
    const chunks = [];
    req.on('data', (c) => chunks.push(c));
    req.on('end', () => {
      const form = new URLSearchParams(Buffer.concat(chunks).toString('utf8'));
      let cid = form.get('client_id') || '';
      let csec = form.get('client_secret') || '';
      const authHdr = req.headers['authorization'] || '';
      if (!cid && authHdr.startsWith('Basic ')) {
        const dec = Buffer.from(authHdr.slice(6), 'base64').toString('utf8');
        const idx = dec.indexOf(':');
        if (idx >= 0) { cid = dec.slice(0, idx); csec = dec.slice(idx + 1); }
      }
      if (form.get('grant_type') !== 'client_credentials') {
        return send(res, 400, { error: 'unsupported_grant_type', error_description: 'Only client_credentials is supported' }, { 'Content-Type': 'application/json' });
      }
      if (OAUTH_CLIENT_ID && (cid !== OAUTH_CLIENT_ID || csec !== OAUTH_CLIENT_SECRET)) {
        return send(res, 401, { error: 'invalid_client', error_description: 'Mock AADSTS7000215: Invalid client secret provided.' }, { 'Content-Type': 'application/json' });
      }
      if (OAUTH_SCOPE && form.get('scope') !== OAUTH_SCOPE) {
        return send(res, 400, { error: 'invalid_scope', error_description: `Mock AADSTS500011: Expected scope '${OAUTH_SCOPE}'` }, { 'Content-Type': 'application/json' });
      }
      issuedToken = 'mock-jwt-' + Date.now();
      return send(res, 200, { token_type: 'Bearer', expires_in: 3599, access_token: issuedToken }, { 'Content-Type': 'application/json' });
    });
    return;
  }

  if (req.method !== 'GET') return problem(res, 405, 'Method Not Allowed', 'Chỉ hỗ trợ GET (và POST /oauth2/token)');

  // ảnh giả không cần auth
  let m = path.match(/^\/mock-images\/([^/]+)\/([A-Za-z]+)\.svg$/);
  if (m) return handleImage(res, decodeURIComponent(m[1]), m[2]);

  if (path === '/' || path === '/health') {
    return send(res, 200, { name: 'Factory API MOCK', version: '1.1.1', records: DATA.length, auth: OAUTH_CLIENT_ID ? 'oauth2' : API_KEY ? 'x-api-key' : 'none' });
  }

  const av = req.headers['accept-version'];
  if (av && av !== 'V1') return problem(res, 400, 'Bad Request', `Accept-Version '${av}' không được hỗ trợ (chỉ V1)`, { code: 40000 });

  if (OAUTH_CLIENT_ID) {
    const authHdr = req.headers['authorization'] || '';
    if (!authHdr.startsWith('Bearer ') || authHdr.slice(7) !== issuedToken || !issuedToken) {
      return problem(res, 401, 'Unauthorized', 'Bearer token missing, invalid or expired', { code: 40100 });
    }
  }
  if (EXTRA_HEADER_NAME && req.headers[EXTRA_HEADER_NAME] !== EXTRA_HEADER_VALUE) {
    return problem(res, 401, 'Unauthorized', `Missing or invalid gateway header '${EXTRA_HEADER_NAME}'`, { code: 40100 });
  }
  if (API_KEY) {
    if (!req.headers['x-api-key'] && !req.headers['authorization']) {
      return problem(res, 401, 'Unauthorized', 'Client is not authenticated', { code: 40100 });
    }
    if (req.headers['x-api-key'] && req.headers['x-api-key'] !== API_KEY) {
      return problem(res, 403, 'Forbidden', 'Client does not have access to this resource', { code: 40300 });
    }
  }

  setTimeout(() => {
    try {
      if (path === '/tech-specs') return handleTechSpecs(req, res, url);
      if ((m = path.match(/^\/tech-docs\/([^/]+)$/))) return handleTechDocs(req, res, url, decodeURIComponent(m[1]));
      if ((m = path.match(/^\/p8n-docs\/([^/]+)$/))) return handleP8n(req, res, decodeURIComponent(m[1]));
      if (path === '/simulate-500') return problem(res, 500, 'Internal Server Error', 'An unknown error has occurred', { code: 50000 });
      problem(res, 404, 'Resource not found', `Không có endpoint ${path}`, { code: 40400 });
    } catch (e) {
      console.error(e);
      problem(res, 500, 'Internal Server Error', String(e && e.message), { code: 50000 });
    }
  }, DELAY);
});

server.listen(PORT, () => {
  console.log(`\n  Factory API MOCK đang chạy tại ${SELF}`);
  console.log(`  ${DATA.length} tech specs mẫu  |  auth: ${API_KEY ? 'x-api-key bắt buộc' : 'không yêu cầu'}  |  delay ${DELAY}ms`);
  console.log(`  Thử: ${SELF}/tech-specs?limit=5\n`);
});
