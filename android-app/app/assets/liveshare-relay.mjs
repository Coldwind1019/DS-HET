// Liveshare Relay（Node 版，跑在被控端 proot）
import http from 'node:http';
import { createRequire } from 'node:module';
const require = createRequire('/usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/');
let WebSocketServer, WebSocketImpl, proto;
try {
  const ws = require('ws');
  WebSocketServer = ws.WebSocketServer;
  WebSocketImpl = ws.WebSocket;
} catch (e) {
  console.error('ws not found:', e);
  process.exit(1);
}
try {
  proto = require('@deepseek-ai/dsh-experimental-liveshare-protocol');
} catch (e) {
  console.error('protocol not found:', e.message);
}

const PORT = Number(process.env.PORT || 38700);
const DSH = 'http://127.0.0.1:38600';
let dshCookie = '';
const shares = new Map();   // shareId -> {gw, pending:Map<id,{resolve}>, gatewayToken}
let nextId = 1;

const json = (res, code, obj) => {
  const s = JSON.stringify(obj);
  res.writeHead(code, { 'content-type': 'application/json', 'access-control-allow-origin': '*', 'content-length': Buffer.byteLength(s) });
  res.end(s);
};
const readBody = (req) => new Promise((r) => { let b = ''; req.on('data', (d) => (b += d)); req.on('end', () => r(b)); });


/** 从 LocalBridge 取被控端 DSH 的带 token URL。 */
async function dshUrl() {
  try {
    const fs = await import('node:fs/promises');
    const tok = (await fs.readFile('/storage/emulated/0/DEH/.shizuku-token', 'utf8')).trim();
    // 1) /token 直接给 token
    try {
      const r = await fetch('http://127.0.0.1:38620/token?token=' + encodeURIComponent(tok), { signal: AbortSignal.timeout(4000) });
      const j = await r.json();
      if (j && typeof j.token === 'string' && j.token) {
        return 'http://127.0.0.1:38600/?token=' + encodeURIComponent(j.token);
      }
    } catch (e) { console.log('[viewer] token failed', e.message); }
    // 2) /current 兜底
    try {
      const r2 = await fetch('http://127.0.0.1:38620/current?token=' + encodeURIComponent(tok), { signal: AbortSignal.timeout(4000) });
      const j2 = await r2.json();
      if (j2 && typeof j2.url === 'string' && j2.url.includes('token=')) return j2.url;
    } catch {}
  } catch (e) {
    console.log('[viewer] dshUrl failed', e.message);
  }
  return 'http://127.0.0.1:38600/';
}


/** 带 token 取 DSH 页面（处理 303 + Set-Cookie）。 */
async function fetchDshHtml() {
  const u = await dshUrl();
  let cookie = '';
  try {
    const r1 = await fetch(u, { redirect: 'manual', signal: AbortSignal.timeout(8000) });
    const list = typeof r1.headers.getSetCookie === 'function' ? r1.headers.getSetCookie() : [];
    if (list.length) {
      cookie = list.map((c) => c.split(';')[0]).join('; ');
      dshCookie = cookie;
    } else {
      const raw = r1.headers.get('set-cookie');
      if (raw) { cookie = raw.split(',').map((c) => c.split(';')[0].trim()).join('; '); dshCookie = cookie; }
    }
    if (r1.status === 200) return await r1.text();
  } catch (e) {
    console.log('[viewer] token fetch failed', e.message);
  }
  const r2 = await fetch('http://127.0.0.1:38600/', { headers: cookie ? { cookie } : {}, signal: AbortSignal.timeout(8000) });
  return await r2.text();
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://relay');
  const p = url.pathname;
  res.setHeader('access-control-allow-origin', '*');
  res.setHeader('access-control-allow-headers', '*');
  res.setHeader('access-control-allow-methods', 'GET,POST,DELETE,OPTIONS');
  if (req.method === 'OPTIONS') { res.writeHead(204); return res.end(); }
  const shareId = url.searchParams.get('shareId') || '';
  console.log(new Date().toISOString(), req.method, p, 'share=' + shareId);

  // ---- owner 认证 ----
  if (p === '/__liveshare/owner-credential') {
    if (req.method === 'GET') return json(res, 200, { supported: true, ownerCredentialExpiresAt: Date.now() + 86400000 });
    return json(res, 200, { credential: 'local-owner' });
  }
  if (p === '/__liveshare/owner-authorize') {
    const st = url.searchParams.get('state') || '';
    const rawOrigin = url.searchParams.get('origin') || '';
    const target = /^https?:\/\/[A-Za-z0-9._:-]+$/.test(rawOrigin) ? rawOrigin : '*';
    res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
    return res.end(`<!doctype html><meta charset=utf-8><body>ok<script>try{opener.postMessage({type:'liveshare-auth-code',state:${JSON.stringify(st)},code:'local'},${JSON.stringify(target)})}catch(e){};setTimeout(()=>window.close(),300)</script>`);
  }
  if (p === '/__diag') {
    try { const b = await readBody(req); console.log('[diag] ' + b.slice(0, 800)); } catch {}
    return json(res, 200, { ok: true });
  }
  if (p === '/__liveshare/requests') {
    // owner 靠这个响应读 share 的访问状态（parseShareAccessState）
    const st = shares.get(shareId);
    return json(res, 200, {
      version: 1,
      accessMode: st ? st.accessMode : 'open',
      allowedSubjectIds: [],
      sessionMode: st ? st.sessionMode : 'view',
      allowsFork: st ? st.allowsFork !== 'false' : true,
      requests: [],
    });
  }
  if (p === '/__liveshare/share/claim') return json(res, 200, { ok: true, shareId });
  if (p === '/__liveshare/share') return json(res, 200, { ok: true });
  if (p === '/__liveshare/context') {
    return json(res, 200, { accessMode: 'view', capabilities: { mode: 'view' }, subject: { id: 'local-viewer' } });
  }

  // ---- 通用 share-rpc 转发（供 SSE 复用）----
  async function shareRpcOnce(sh, body, waitMs) {
    const st = shares.get(sh);
    if (!st || !st.gw || st.gw.readyState !== 1) return null;
    const id = nextId++;
    const waiter = new Promise((resolve) => st.pending.set(id, { resolve }));
    try {
      st.gw.send(JSON.stringify({ id, type: 'share-rpc', body,
        actor: { providerId: 'local', tenantId: 'local', subjectId: 'local-viewer', displayName: 'viewer' } }));
    } catch (e) { st.pending.delete(id); return null; }
    const out = await Promise.race([waiter, new Promise((r) => setTimeout(() => r(null), waitMs || 8000))]);
    st.pending.delete(id);
    return out;
  }

  // ---- SSE：会话变化推送 ----
  if (p === '/__share/events') {
    const sid = url.searchParams.get('sessionId') || '';
    res.writeHead(200, {
      'content-type': 'text/event-stream',
      'cache-control': 'no-cache',
      'connection': 'keep-alive',
      'x-accel-buffering': 'no',
      'access-control-allow-origin': '*'
    });
    res.write('retry: 3000\n\n');
    let lastCursor = -1;
    let closed = false;
    let busy = false;
    const tick = async () => {
      if (closed || busy) return;
      busy = true;
      try {
        const out = await shareRpcOnce(shareId, {
          op: 'call', path: '/api/session/page',
          body: { type: 'client-request', rpcId: 'sse', method: 'session/page',
            payload: { args: { request: { address: { kind: 'session', sessionId: sid } } } } }
        }, 6000);
        if (out && out.status === 200) {
          const v = out.body && out.body.result && out.body.result.value;
          const cur = v && typeof v.cursor === 'number' ? v.cursor : -2;
          if (cur !== lastCursor) {
            lastCursor = cur;
            res.write('data: {"changed":true,"cursor":' + cur + '}\n\n');
          } else {
            res.write(': ping\n\n');
          }
        }
      } catch (e) {
        /* 忽略单次失败，下一轮重试 */
      } finally {
        busy = false;
      }
    };
    tick();
    const timer = setInterval(tick, 900);
    req.on('close', () => { closed = true; clearInterval(timer); });
    return;
  }

  // ---- viewer RPC：转给 owner gateway ----
  if (p === '/__share/rpc') {
    const st = shares.get(shareId);
    if (!st || !st.gw || st.gw.readyState !== 1) return json(res, 503, { error: 'owner-offline' });
    let body;
    try { body = JSON.parse((await readBody(req)) || '{}'); } catch { return json(res, 400, { error: 'bad-body' }); }
    console.log('[rpc] op=' + String(body && body.op) + ' endpoint=' + String(body && body.endpoint || '') + ' path=' + String(body && body.path || '') + ' id=' + String(body && body.id || ''));
    const id = nextId++;
    const waiter = new Promise((resolve) => st.pending.set(id, { resolve }));
    try {
      st.gw.send(JSON.stringify({ id, type: 'share-rpc', body, actor: { providerId: 'local', tenantId: 'local', subjectId: 'local-viewer', displayName: 'viewer' } }));
    } catch (e) {
      st.pending.delete(id);
      return json(res, 502, { error: 'gateway-send-failed' });
    }
    // stream-next 是长轮询：最多等 3s，超时返回 pending 让 carrier 继续轮询（不能拖到它 15s abort）
    const isNext = body && body.op === 'stream-next';
    const waitMs = isNext ? 3000 : 30000;
    const timer = setTimeout(() => { st.pending.delete(id); waiter.then(() => {}); }, waitMs);
    const out = await Promise.race([waiter, new Promise((r) => setTimeout(() => r(null), waitMs))]);
    clearTimeout(timer);
    st.pending.delete(id);
    if (!out) {
      if (isNext) return json(res, 200, { pending: true });
      console.log('[rpc] timeout');
      return json(res, 504, { error: 'gateway-timeout' });
    }
    // 裁剪 session/page：只保留最后 60 条，降低老设备的 JSON 解析负担
    try {
      const isPage = body && body.path === '/api/session/page';
      if (isPage && out && out.body && out.body.result && out.body.result.value) {
        const v = out.body.result.value;
        if (Array.isArray(v.records) && v.records.length > 60) {
          v.records = v.records.slice(-60);
          v.truncated = true;
        }
      }
    } catch (e) {}
    console.log('[rpc] res status=' + out.status + ' body=' + JSON.stringify(out.body).slice(0, 160));
    res.writeHead(out.status || 200, { 'content-type': 'application/json', 'access-control-allow-origin': '*' });
    return res.end(typeof out.body === 'string' ? out.body : JSON.stringify(out.body ?? null));
  }

  // ---- 极简 viewer（供老 WebView 使用）----
  if (p === '/viewer') {
    try {
      const fs = await import('node:fs/promises');
      const html = await fs.readFile('/storage/emulated/0/DEH/liveshare/viewer.html', 'utf8');
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
      return res.end(html);
    } catch (e) {
      res.writeHead(500, { 'content-type': 'text/plain' });
      return res.end('viewer.html missing: ' + e.message);
    }
  }

  // ---- viewer 页面 ----
  if (p === '/' && shareId) {
    try {
      let html = await fetchDshHtml();
      // 完全权限（远控）档：保留 carrier（认证与传输），但把 viewer 模式标记删掉 -> 前端按 owner 视角渲染
      const __mode = (shares.get(shareId) || {}).sessionMode || 'view';
      const __remote = __mode === 'remote';
      if (__remote) console.log('[viewer] remote tier: owner-view share=' + shareId);
      const token = url.searchParams.get('token') || '';
      const base = `http://${req.headers.host}`;
      let carrier = '/* carrier missing */';
      try {
        carrier = proto.viewerCarrierScript({ basePath: '', shareId, readTimeoutMs: 20000, readBudgetMs: 20000 });
      } catch (e) {
        console.log('[viewer] carrier failed', e.message);
      }
      const legacyGuard = `<script>(function(){try{var m=/Chrome\\/(\\d+)/.exec(navigator.userAgent||"");
if(!m||Number(m[1])<119){location.replace("/viewer?shareId="+encodeURIComponent(${JSON.stringify(String(shareId))}));}}catch(e){}})()</script>`;
      const poly = `<script>(function(){
        if (!window.AbortSignal) window.AbortSignal = function(){};
        try {
          AbortSignal.timeout = function(ms){
            var c = new AbortController();
            setTimeout(function(){ try{ c.abort(new DOMException('TimeoutError','TimeoutError')); }catch(e){ c.abort(); } }, ms);
            return c.signal;
          };
        } catch(e) {}
        try {
          AbortSignal.any = function(list){
            var c = new AbortController();
            for (var i=0;i<list.length;i++){
              var sg = list[i];
              if (!sg) continue;
              if (sg.aborted) { try{c.abort(sg.reason);}catch(e){c.abort();} break; }
              sg.addEventListener('abort', function(){ try{c.abort(this.reason);}catch(e){c.abort();} });
            }
            return c.signal;
          };
        } catch(e) {}
        if (!window.structuredClone) window.structuredClone = function(v){ return JSON.parse(JSON.stringify(v)); };
        if (!window.crypto) window.crypto = {};
        if (!window.crypto.randomUUID) window.crypto.randomUUID = function(){
          var b = new Uint8Array(16); (window.crypto.getRandomValues||function(a){for(var i=0;i<a.length;i++)a[i]=Math.random()*256|0;})(b);
          b[6] = (b[6]&15)|64; b[8] = (b[8]&63)|128;
          var h = Array.prototype.map.call(b, function(x){ return ('0'+x.toString(16)).slice(-2); }).join('');
          return h.slice(0,8)+'-'+h.slice(8,12)+'-'+h.slice(12,16)+'-'+h.slice(16,20)+'-'+h.slice(20);
        };
      })();</script>`;
      const lock = `<script>(function(){var t=globalThis.__DSH_TRANSPORT__;if(!t)return;` +
        `try{Object.defineProperty(globalThis,'__DSH_TRANSPORT__',{value:t,writable:false,configurable:false,enumerable:true});}catch(e){}` +
        `setInterval(function(){if(globalThis.__DSH_TRANSPORT__!==t){try{globalThis.__DSH_TRANSPORT__=t;}catch(e){}}},250);})();</script>`;
      const diag = `<script>(function(){
        function R(k,d){try{var x=JSON.stringify(d);navigator.sendBeacon('/__diag?k='+encodeURIComponent(k),x);}catch(e){}}
        window.addEventListener('error',function(e){R('error',{m:String(e.message),s:String(e.filename),l:e.lineno,stack:e.error&&e.error.stack?String(e.error.stack).slice(0,500):''})});
        window.addEventListener('unhandledrejection',function(e){R('reject',{r:String(e.reason&&e.reason.stack||e.reason).slice(0,500)})});
        var OWS=window.WebSocket;
        function WS(u,p){R('ws-attempt',{u:String(u)});var w=new OWS(u,p);
          w.addEventListener('open',function(){R('ws-open',{u:String(u)})});
          w.addEventListener('error',function(){R('ws-error',{u:String(u)})});
          w.addEventListener('close',function(e){R('ws-close',{u:String(u),c:e.code,r:String(e.reason).slice(0,120)})});
          return w;}
        WS.prototype=OWS.prototype; window.WebSocket=WS;
        var OF=window.fetch;
        window.fetch=function(i,init){var u=typeof i==='string'?i:(i&&i.url)||'';
          return OF.apply(this,arguments).then(function(r){R('fetch',{u:String(u),s:r.status});return r;},
            function(e){R('fetch-err',{u:String(u),m:String(e).slice(0,200)});throw e;});};
        R('diag-installed',{href:location.href});
      })();</script>`;
      html = html.replace(/<head([^>]*)>/i, "<head$1>" + legacyGuard);
      html = html.replace(/<head([^>]*)>/i, `<head$1>${poly}<script>${carrier}</script>${lock}${diag}`);
      if (__remote) {
        // 在 carrier 之后、前端 entry 之前删掉 viewer 标记
        html = html.replace('</head>', '<script>try{delete window.__DSH_LIVESHARE_VIEWER__;}catch(e){window.__DSH_LIVESHARE_VIEWER__=undefined;}</script></head>');
      }
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
      return res.end(html);
    } catch (e) {
      res.writeHead(502, { 'content-type': 'text/plain' });
      return res.end('viewer page failed: ' + e);
    }
  }

  // 其余请求（静态资源、plugins、API）代理到被控端 DSH
  try {
    // 转发 method + body（POST/PUT 必须带上，否则 DSH 收到的是 GET）
    let body;
    if (req.method !== 'GET' && req.method !== 'HEAD') {
      const chunks = [];
      for await (const c of req) chunks.push(c);
      body = Buffer.concat(chunks);
    }
    const fwdHeaders = {};
    if (dshCookie) fwdHeaders.cookie = dshCookie;
    if (req.headers['content-type']) fwdHeaders['content-type'] = req.headers['content-type'];
    if (req.headers['accept']) fwdHeaders.accept = req.headers['accept'];
    const r = await fetch('http://127.0.0.1:38600' + req.url, {
      method: req.method,
      headers: fwdHeaders,
      body,
      signal: AbortSignal.timeout(120000),
    });
    const buf = Buffer.from(await r.arrayBuffer());
    const h = {};
    for (const [k, v] of r.headers) {
      if (['content-length', 'transfer-encoding', 'content-encoding', 'connection'].includes(k.toLowerCase())) continue;
      h[k] = v;
    }
    h['access-control-allow-origin'] = '*';
    res.writeHead(r.status, h);
    return res.end(buf);
  } catch (e) {
    json(res, 502, { error: 'proxy-failed', detail: String(e.message) });
  }
});

// ---- WebSocket 升级分发 ----
server.on('upgrade', (req, socket, head) => {
  const url = new URL(req.url, 'http://relay');
  if (url.pathname === '/__tunnel_gateway__') {
    wss.handleUpgrade(req, socket, head, (ws) => wss.emit('connection', ws, req));
    return;
  }
  if (url.pathname === '/api/remote.mux') {
    // 桥接到被控端 DSH 的实时通道
    const browser = new WebSocketServer({ noServer: true });
    browser.handleUpgrade(req, socket, head, (client) => {
      console.log('[mux] bridge open ' + req.url);
      const upstream = new WebSocketImpl('ws://127.0.0.1:38600' + req.url, {
        headers: dshCookie ? { cookie: dshCookie } : {},
        perMessageDeflate: false,
      });
      const pending = [];
      client.on('message', (d) => {
        if (upstream.readyState === 1) upstream.send(d);
        else if (upstream.readyState === 0) pending.push(d);
      });
      upstream.on('open', () => {
        console.log('[mux] upstream open');
        for (const d of pending.splice(0)) { try { upstream.send(d); } catch {} }
      });
      upstream.on('message', (d) => { if (client.readyState === 1) { try { client.send(d); } catch {} } });
      upstream.on('close', (c, r) => { console.log('[mux] upstream close ' + c); try { client.close(c === 1000 ? 1000 : 1011, r); } catch {} });
      upstream.on('error', (e) => { console.log('[mux] upstream error ' + e.message); try { client.close(1011, 'upstream'); } catch {} });
      client.on('close', () => { try { upstream.close(); } catch {} });
      client.on('error', () => { try { upstream.close(); } catch {} });
    });
    return;
  }
  socket.destroy();
});

// ---- WebSocket：owner gateway 注册 ----
const wss = new WebSocketServer({ noServer: true });
wss.on('connection', (ws, req) => {
  const url = new URL(req.url, 'http://relay');
  const shareId = url.searchParams.get('shareId') || '';
  console.log('[ws] gateway connected share=' + shareId);
  const pending = new Map();
  const accessMode = url.searchParams.get('accessMode') || 'open';
  const sessionMode = url.searchParams.get('sessionMode') || 'view';
  const allowsFork = url.searchParams.get('allowsFork');
  console.log('[ws] full query: ' + req.url);
  console.log('[ws] accessMode=' + accessMode + ' sessionMode=' + sessionMode + ' allowsFork=' + allowsFork + ' sessionId=' + (url.searchParams.get('sessionId') || ''));
  shares.set(shareId, { gw: ws, pending, accessMode, sessionMode, allowsFork });
  // 下发访问状态（owner 的 viewerRead 依赖它）
  try {
    ws.send(JSON.stringify({
      type: 'share-access-state',
      version: 1,
      accessMode: accessMode,
      allowedSubjectIds: [],
      sessionMode: sessionMode,
      allowsFork: allowsFork !== 'false',
    }));
    console.log('[ws] sent share-access-state share=' + shareId);
  } catch (e) {
    console.log('[ws] access-state failed', e.message);
  }
  ws.on('message', (data) => {
    let v;
    try { v = JSON.parse(data.toString()); } catch { return; }
    if (v && v.type === 'share-rpc-res' && Number.isSafeInteger(v.id)) {
      const w = pending.get(Number(v.id));
      if (w) { pending.delete(Number(v.id)); w.resolve({ status: v.status, body: v.body }); }
    }
  });
  ws.on('close', () => { console.log('[ws] gateway closed share=' + shareId); if (shares.get(shareId)?.gw === ws) shares.delete(shareId); });
  ws.on('error', (e) => console.log('[ws] err', e.message));
});

server.listen(PORT, '0.0.0.0', () => console.log('liveshare relay(node) listening ' + PORT));
