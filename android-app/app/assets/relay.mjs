// 极简 Liveshare Relay（热点内用，免 OAuth）
import http from 'node:http';

const PORT = process.env.PORT ? Number(process.env.PORT) : 38700;
const shares = new Map();      // shareId -> {gatewayToken, row}
const requests = new Map();    // shareId -> [{method,path,headers,body}]
const credentials = new Map(); // instanceKey -> token

function json(res, code, obj) {
  const s = JSON.stringify(obj);
  res.writeHead(code, { 'content-type': 'application/json', 'access-control-allow-origin': '*' });
  res.end(s);
}
function readBody(req) {
  return new Promise((resolve) => {
    let b = '';
    req.on('data', (d) => (b += d));
    req.on('end', () => resolve(b));
  });
}
const auth = (req) => (req.headers['authorization'] || '').replace(/^Bearer\s+/i, '');

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://relay');
  const p = url.pathname;
  res.setHeader('access-control-allow-origin', '*');
  res.setHeader('access-control-allow-headers', '*');
  res.setHeader('access-control-allow-methods', 'GET,POST,DELETE,OPTIONS');
  if (req.method === 'OPTIONS') { res.writeHead(204); return res.end(); }
  console.log(new Date().toISOString(), req.method, p, url.search);

  // 1) owner-credential：热点内直接给个 stable token，不做 OAuth
  if (p === '/__liveshare/owner-credential') {
    if (req.method === 'GET') {
      return json(res, 200, { supported: true, ownerCredentialExpiresAt: Date.now() + 86400000 });
    }
    const body = JSON.parse((await readBody(req)) || '{}');
    const tok = 'local-' + (body.instanceKey || 'unknown');
    credentials.set(body.instanceKey || 'unknown', tok);
    return json(res, 200, { ownerCredential: tok, ownerCredentialExpiresAt: Date.now() + 86400000 });
  }

  // 2) share 注册 / 删除
  if (p === '/__liveshare/share') {
    if (req.method === 'POST') {
      const body = JSON.parse((await readBody(req)) || '{}');
      const shareId = body.shareId || url.searchParams.get('shareId');
      shares.set(shareId, { ...body, gatewayToken: auth(req) || body.gatewayToken });
      console.log('  share registered:', shareId);
      return json(res, 200, { ok: true, shareId });
    }
    if (req.method === 'DELETE') {
      const shareId = url.searchParams.get('shareId');
      shares.delete(shareId);
      return json(res, 200, { ok: true });
    }
  }

  // 3) claim
  if (p === '/__liveshare/share/claim') {
    const shareId = url.searchParams.get('shareId');
    const s = shares.get(shareId);
    if (!s) return json(res, 404, { error: 'unknown share' });
    return json(res, 200, { ok: true, shareId, ownerCredentialExpiresAt: Date.now() + 86400000 });
  }

  // 4) requests：把 pending 请求给 owner
  if (p === '/__liveshare/requests') {
    const shareId = url.searchParams.get('shareId');
    const list = requests.get(shareId) || [];
    requests.set(shareId, []);
    return json(res, 200, { requests: list });
  }

  // 5) viewer 页面
  if (p === '/' && url.searchParams.get('shareId')) {
    res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
    return res.end('<h1>Liveshare Relay</h1><p>shareId=' + url.searchParams.get('shareId') + '</p>');
  }

  json(res, 404, { error: 'not found', path: p });
});

server.listen(PORT, '0.0.0.0', () => {
  console.log('liveshare relay listening on 0.0.0.0:' + PORT);
});
