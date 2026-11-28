/* ==DeepSeek Chat \u2192 Markdown==
 * \u5728 chat.deepseek.com \u9875\u9762\u8FD0\u884C\uFF1A\u5BFC\u51FA\u5F53\u524D\u4F1A\u8BDD\u4E3A Markdown\u3002
 *
 * \u7528\u6CD5\uFF1A\u6574\u6BB5\u7C98\u8D34\u8FDB DevTools \u63A7\u5236\u53F0\uFF0C\u6216\u5728 DevTools \u2192 Sources \u2192 Snippets \u91CC\u5B58\u4E3A\u7247\u6BB5\u540E\u8FD0\u884C\u3002
 * \u53EA\u8BFB\uFF1A\u4E0D\u53D1\u6D88\u606F\u3001\u4E0D\u6539\u6570\u636E\u3001\u4E0D\u5220\u9664\u3001\u4E0D\u8C03\u7528 completion\uFF08\u56E0\u6B64\u65E0\u9700\u5904\u7406 PoW \u53CD\u722C\uFF09\u3002
 * \u53EA\u5411 chat.deepseek.com \u53D1\u8D77\u53EA\u8BFB\u8BF7\u6C42\uFF1B\u4E0D\u53D1\u9001\u4F1A\u8BDD\u5185\u5BB9\uFF0C\u4E5F\u4E0D\u7ECF\u8FC7\u4EFB\u4F55\u7B2C\u4E09\u65B9\u3002
 *
 * \u672C\u6587\u4EF6\u7531 build.mjs \u4ECE src/ \u751F\u6210\uFF0C\u8BF7\u52FF\u76F4\u63A5\u7F16\u8F91\u3002
 * ============================ */
(function () {
'use strict';

/**
 * DeepSeek \u5BF9\u8BDD \u2192 \u9AD8\u8D28\u91CF Markdown\uFF08\u7EAF\u903B\u8F91\u6838\u5FC3\uFF0C\u65E0\u4EFB\u4F55 IO / Node API\uFF09
 *
 * \u8F93\u5165\uFF1A/api/v0/chat/history_messages \u54CD\u5E94
 *       data.biz_data.chat_messages[] + chat_session.current_message_id
 *
 * \u8BBE\u8BA1\u8981\u70B9\uFF08\u4F9D\u636E\u89C1 docs/\u4E3A\u4EC0\u4E48\u8FD9\u4E48\u89E3\u6790.md\uFF09\uFF1A
 *   - fragment.content \u672C\u8EAB\u5C31\u662F Markdown \u6E90\u7801\uFF0C\u539F\u6837\u8F93\u51FA\uFF0C\u4E0D\u505A HTML \u53CD\u63A8\u3002
 *   - \u6D88\u606F\u662F\u6811\uFF1Acurrent_message_id \u6CBF parent_id \u56DE\u6EAF\u5373\u6D3B\u8DC3\u5206\u652F\uFF1B\u5176\u4F59\u5206\u652F\u88C1\u6389\u3002
 *   - \u7528\u6237\u6D88\u606F\u53EF\u80FD\u53EA\u6709 FILE \u7247\u6BB5\uFF1B\u52A9\u624B\u6D88\u606F\u53EF\u80FD\u53EA\u6709 THINK \u7247\u6BB5\u3002\u4E8C\u8005\u90FD\u5FC5\u987B\u4FDD\u7559\u3002
 *   - \u5F15\u7528\u6709\u4E24\u5957\u673A\u5236\uFF1A\u65B0\u683C\u5F0F\u9760 references[] \u6307\u9488\uFF080 \u57FA\uFF09\uFF0C\u65E7\u683C\u5F0F\u9760 cite_index\uFF081 \u57FA\uFF09\u3002
 *
 * \u6D4F\u89C8\u5668\u4E0E\u6D4B\u8BD5\u5171\u7528\u672C\u6587\u4EF6\uFF1A\u6D4F\u89C8\u5668\u7AEF\u7531 build.mjs \u53BB\u6389 import/export \u540E\u5185\u8054\u3002
 */

const DEFAULT_OPTIONS = {
  refs: 'footnote',      // footnote | inline | keep | strip
  think: 'blockquote',   // blockquote | details | full | skip
  // plain \u662F\u9ED8\u8BA4\uFF1A\u4EA7\u7269\u96F6 HTML\uFF0C\u4E0D\u4F9D\u8D56\u4EFB\u4F55\u7F16\u8F91\u5668\u7684 HTML \u4EA4\u4E92\u652F\u6301\uFF0C\u5185\u5BB9\u5B8C\u6574\u5448\u73B0\u3002
  // summary/details \u4F1A\u751F\u6210 <details>\uFF0C\u53EA\u5728\u4F60\u786E\u5B9E\u60F3\u8981\u6298\u53E0\u957F\u5217\u8868\u65F6\u624D\u7528\u3002
  tools: 'plain',        // plain | summary | full | none
  sep: 'hr',             // hr | none\uFF1A\u601D\u7EF4\u94FE/\u6750\u6599 \u2194 \u56DE\u7B54
  turnSep: 'hr',         // hr | none\uFF1A\u4E0A\u4E00\u56DE\u5408 \u2194 \u65B0\u63D0\u95EE
  emoji: false,          // \u662F\u5426\u7ED9\u89D2\u8272/\u5DE5\u5177\u6807\u7B7E\u52A0\u8868\u60C5\u7B26\u53F7
  tips: false,           // \u662F\u5426\u4FDD\u7559 TIP \u514D\u8D23\u58F0\u660E
  // DeepSeek \u539F\u6587\u7528 \(...\) / \[...\]\u3002\u591A\u6570 Markdown \u67E5\u770B\u5668\uFF08Typora/Obsidian/VS Code\uFF09
  // \u53EA\u8BA4 $...$ / $$...$$\uFF1B\u9ED8\u8BA4\u505A\u4FDD\u5B88\u8F6C\u6362\uFF0C'keep' \u5219\u4FDD\u7559\u539F\u6587\u3002
  math: 'dollar',        // keep | dollar
  fileBase: 'https://chat.deepseek.com',
  // \u6587\u4EF6\u540D\u524D\u7F00\u7528\u54EA\u4E2A\u65E5\u671F\uFF1A
  //   created  \u4F1A\u8BDD\u521B\u5EFA\u65E5\uFF08\u7A33\u5B9A\uFF1A\u91CD\u65B0\u5BFC\u51FA\u540C\u540D\uFF0C\u4E0D\u4F1A\u4EA7\u751F\u91CD\u590D\u6587\u4EF6\uFF09
  //   updated  \u6700\u540E\u6D3B\u52A8\u65E5\uFF08\u4F1A\u6F02\u79FB\uFF1A\u56DE\u5934\u804A\u8FC7\u4E00\u6B21\u6587\u4EF6\u540D\u5C31\u53D8\uFF09
  //   exported \u5BFC\u51FA\u5F53\u5929\uFF08\u6279\u91CF\u5BFC\u51FA\u65F6 400 \u4E2A\u6587\u4EF6\u5168\u540C\u524D\u7F00\uFF0C\u5931\u53BB\u533A\u5206\u4F5C\u7528\uFF09
  //   none     \u4E0D\u52A0\u524D\u7F00
  datePrefix: 'created',
};

/** \u5F53\u524D\u6E32\u67D3\u6240\u7528\u7684\u9009\u9879\u3002\u6E32\u67D3\u662F\u540C\u6B65\u7684\uFF0C\u56E0\u6B64\u7528\u6A21\u5757\u7EA7\u53D8\u91CF\u5373\u53EF\uFF0C\u65E0\u9700\u5C42\u5C42\u4F20\u53C2\u3002 */
let CFG = { ...DEFAULT_OPTIONS };

/** \u8BBE\u7F6E\u672C\u6B21\u6E32\u67D3\u7684\u9009\u9879\uFF08\u672A\u63D0\u4F9B\u7684\u9879\u7528\u9ED8\u8BA4\u503C\u8865\u9F50\uFF09 */
function configure(opts) {
  CFG = { ...DEFAULT_OPTIONS, ...(opts || {}) };
}

/** \u8868\u60C5\u7B26\u53F7\u5F00\u5173\uFF1Aic('\uD83D\uDD0D','\u8054\u7F51\u641C\u7D22') \u2192 \u9ED8\u8BA4\u8FD4\u56DE '\u8054\u7F51\u641C\u7D22' */
const ic = (e, t) => (CFG.emoji ? `${e} ${t}` : t);
/** \u8B66\u544A\u6807\u8BB0\uFF1A\u9ED8\u8BA4\u7528\u6587\u672C\u5F62\u5F0F\uFF0Cemoji \u5F00\u542F\u65F6\u624D\u7528 \u26A0\uFE0F */
const warn = (t) => (CFG.emoji ? `\u26A0\uFE0F ${t}` : `\uFF3B${t}\uFF3D`);

// ==================== \u901A\u7528\u5DE5\u5177 ====================
const PUA_CITE = /\uE200cite(?:\uE202[^\uE200\uE201]*)+\uE201/gu;
const PUA_ANY = /[\uE000-\uF8FF]/gu;
// \u53EA\u5F52\u4E00\u4E0D\u53EF\u89C1\u5B57\u7B26\u3002\u4E0D\u8981\u628A \u2010-\u2015 \u7834\u6298\u53F7\u66FF\u6362\u6210 '-'\uFF1A\u4E2D\u6587\u6B63\u6587\u91CC\u300C\u2014\u2014\u300D\u662F\u5408\u6CD5\u6807\u70B9
// \uFF08\u5B98\u65B9\u5BFC\u51FA\u5B9E\u6D4B 629 \u5904\uFF09\uFF0C\u793E\u533A\u6709\u5B9E\u73B0\u4E00\u5F8B\u66FF\u6362\uFF0C\u90A3\u5728\u4E2D\u6587\u573A\u666F\u662F\u4FDD\u771F\u5EA6\u5012\u9000\u3002
const INVISIBLE = /[\u00A0\u202F\u2007\u2060]/gu;
const cleanText = (s) => String(s ?? '').replace(PUA_CITE, '').replace(PUA_ANY, '').replace(INVISIBLE, ' ');

const CITE_TAG = /\[(?:reference|citation):(\d+)\]/g;

const toSec = (v) => {
  if (typeof v === 'number') return v;
  if (typeof v === 'string') { const t = Date.parse(v); return Number.isNaN(t) ? null : t / 1000; }
  return null;
};
const fmtTime = (sec) => {
  if (typeof sec !== 'number' || !Number.isFinite(sec)) return '';
  const d = new Date(sec * 1000);
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`;
};
const fmtSize = (b) => (typeof b !== 'number' ? '' : b < 1024 ? `${b} B` : b < 1048576 ? `${(b / 1024).toFixed(1)} KB` : `${(b / 1048576).toFixed(1)} MB`);
const details = (summary, body) => `<details>\n<summary>${summary}</summary>\n\n${body.trim()}\n\n</details>`;
const esc = (s) => String(s ?? '').replace(/[\[\]]/g, '');
const safeName = (s, fallback) => {
  const cleaned = String(s ?? '').replace(/[\\/:*?"<>|\u0000-\u001f]/g, '_').replace(/\s+/g, ' ').trim().slice(0, 80);
  return cleaned || fallback;
};

// ==================== \u9002\u914D\u5668 ====================
// \u7EDF\u4E00\u5185\u90E8\u6A21\u578B\uFF08normalized model\uFF09:
//   { title, sessionId, modelType, source,
//     nodes: Map<id, {id, parentId, role, status, insertedAt, model, fragments[]}>,
//     children: Map<parentId, id[]>, roots: id[],
//     activePath: id[]|null }

/** \u628A history_messages \u54CD\u5E94\u8F6C\u6210\u7EDF\u4E00\u6A21\u578B */
function adaptApi(raw) {
  const biz = raw?.data?.biz_data;
  if (!biz) throw new Error('\u672A\u627E\u5230 data.biz_data');
  if (!Array.isArray(biz.chat_messages)) {
    throw new Error('\u6D4F\u89C8\u5668\u7AEF\u53EA\u652F\u6301 history_messages \u54CD\u5E94\uFF08\u672A\u627E\u5230 chat_messages\uFF09');
  }
  const msgs = biz.chat_messages;
  const session = biz.chat_session ?? {};

  const nodes = new Map();
  const children = new Map();
  for (const m of msgs) {
    nodes.set(m.message_id, {
      id: m.message_id,
      parentId: m.parent_id ?? null,
      role: m.role === 'USER' ? 'USER' : 'ASSISTANT',
      status: m.status ?? 'FINISHED',
      insertedAt: toSec(m.inserted_at),
      model: m.model ?? null,
      fragments: (m.fragments ?? []).map((f) => ({
        type: f.type,
        content: f.content ?? '',
        results: f.results ?? null,
        result: f.result ?? null, // TOOL_OPEN \u7684\u5355\u6761\u7ED3\u679C\uFF08\u7F51\u9875 URL\uFF09
        files: f.files ?? null,
        elapsedSecs: f.elapsed_secs ?? null,
        references: f.references ?? null,
        id: f.id ?? null,
      })),
    });
  }
  for (const node of nodes.values()) {
    if (node.parentId === null) continue;
    if (!children.has(node.parentId)) children.set(node.parentId, []);
    children.get(node.parentId).push(node.id);
  }
  const roots = [...nodes.values()].filter((n) => n.parentId === null).map((n) => n.id);
  const lastId = msgs.at(-1)?.message_id ?? null;

  // \u6D3B\u8DC3\u5206\u652F\uFF1Acurrent_message_id \u6CBF parent_id \u56DE\u6EAF\uFF08\u524D\u7AEF rv() \u7684\u903B\u8F91\uFF09\u3002
  // \u82E5\u6307\u9488\u7F3A\u5931\u6216\u5931\u6548\uFF0C\u9000\u56DE\u5230\u6700\u540E\u4E00\u6761\u6D88\u606F\uFF0C\u907F\u514D\u6574\u6BB5\u5185\u5BB9\u88AB\u6253\u6210\u201C\u65E0\u6D3B\u8DC3\u5206\u652F\u201D\u3002
  let activePath = null;
  for (const leaf of [session?.current_message_id, lastId]) {
    if (leaf == null || !nodes.has(leaf)) continue;
    const path = [];
    const guard = new Set();
    for (let id = leaf; id != null && nodes.has(id); ) {
      if (guard.has(id)) break;
      guard.add(id);
      path.push(id);
      id = nodes.get(id).parentId;
    }
    activePath = path.reverse();
    break;
  }
  // \u4F1A\u8BDD\u7EA7\u65F6\u95F4\uFF1A\u63A5\u53E3\u8FD4\u56DE chat_session.inserted_at / updated_at\uFF1B
  // \u90E8\u5206\u54CD\u5E94\u6CA1\u6709\uFF0C\u5219\u9000\u56DE\u9996/\u672B\u6761\u6D88\u606F\u7684\u65F6\u95F4\uFF08\u4ECD\u80FD\u7ED9\u51FA\u6709\u610F\u4E49\u7684\u65E5\u671F\uFF09\u3002
  const nodeTimes = [...nodes.values()].map((n) => n.insertedAt).filter((t) => typeof t === 'number' && t > 0);
  const fallbackCreated = nodeTimes.length ? Math.min(...nodeTimes) : null;
  const fallbackUpdated = nodeTimes.length ? Math.max(...nodeTimes) : null;

  return {
    title: session?.title ?? '(\u65E0\u6807\u9898)',
    sessionId: session?.id ?? null,
    modelType: session?.model_type ?? null,
    source: 'history_messages',
    insertedAt: toSec(session?.inserted_at) ?? fallbackCreated,
    updatedAt: toSec(session?.updated_at) ?? fallbackUpdated,
    nodes, children, roots, activePath,
  };
}

// ==================== \u5206\u652F\u8DEF\u5F84\u8BA1\u7B97 ====================
/** \u679A\u4E3E\u4ECE root \u5230\u53F6\u7684\u6240\u6709\u8DEF\u5F84 */
function allPaths(model) {
  const paths = [];
  const roots = model.roots.length ? model.roots : [...model.nodes.keys()];
  const walk = (id, acc) => {
    const kids = model.children.get(id) ?? [];
    if (!kids.length) { paths.push([...acc, id]); return; }
    for (const k of kids) walk(k, [...acc, id]);
  };
  for (const r of roots) walk(r, []);
  return paths;
}
/** \u53D6\u6700\u957F\u8DEF\u5F84\uFF08\u4F5C\u4E3A"\u6700\u53EF\u80FD\u662F\u6D3B\u8DC3\u5206\u652F"\u7684\u542F\u53D1\u5F0F\uFF09 */
function longestPath(model) {
  const paths = allPaths(model);
  if (!paths.length) return [];
  return paths.reduce((a, b) => (b.length > a.length ? b : a));
}
/** \u5206\u652F\u70B9\uFF1A\u5B50\u8282\u70B9\u6570 > 1 */
function branchPoints(model) {
  return [...model.children.entries()].filter(([, kids]) => kids.length > 1);
}
/** \u5206\u652F\u603B\u6570\uFF1A\u771F\u5B9E\u8282\u70B9\u7EA7\u5206\u53C9 + \u6839\u8282\u70B9\u7EA7\u5206\u53C9\uFF08\u4E00\u4E2A\u4F1A\u8BDD\u6709\u591A\u4E2A\u4E00\u7EA7\u6D88\u606F\uFF09 */
function branchTotal(model) {
  return branchPoints(model).length + (model.roots.length > 1 ? 1 : 0);
}

// ==================== \u5F15\u7528\u89E3\u6790 ====================
/**
 * \u8FD4\u56DE\u89E3\u6790\u5668 (n) => {label,url,title,group} | null
 *
 * \u5B9E\u6D4B\uFF08\u771F\u5B9E\u8D26\u53F7\u6570\u636E\uFF09\u786E\u8BA4\u4E86\u4E24\u79CD\u4E92\u65A5\u7684\u5F15\u7528\u673A\u5236\uFF0C\u4F18\u5148\u7EA7\u5982\u4E0B\uFF1A
 *   1. \u65B0\u683C\u5F0F\uFF1A\u672C fragment \u7684 references[] \u662F\u7CBE\u786E\u6307\u9488\uFF0C\u6807\u8BB0\u4E3A 0 \u57FA
 *      \uFF08\u5B9E\u6D4B markers 0..53\u30010..22\uFF0C\u5747\u542B 0 \u4E14 cite_index \u5168\u4E3A null\uFF09
 *   2. \u65E7\u683C\u5F0F\uFF1ASEARCH.results[].cite_index \u6709\u503C\uFF0C\u6807\u8BB0\u4E3A 1 \u57FA\uFF0C\u7B49\u5F0F cite_index == N
 *      \uFF08\u5B9E\u6D4B markers 1..10\u3001cite_index 1..10\uFF0C\u4E24\u4FA7\u5747\u4E0D\u542B 0\uFF09
 *   3. \u515C\u5E95\uFF1A\u6309 results \u62FC\u63A5\u987A\u5E8F\u53D6\u4E0B\u6807\uFF08\u4EC5\u5728\u4EE5\u4E0A\u90FD\u4E0D\u6210\u7ACB\u65F6\u4F7F\u7528\uFF09
 *
 * \u6CE8\u610F\uFF1A\u7EDD\u4E0D\u80FD\u7528\u4F4D\u7F6E\u7D22\u5F15\u53BB\u9876\u66FF\u65E7\u683C\u5F0F\u2014\u2014\u90A3\u4F1A\u6574\u4F53\u9519\u4F4D\u4E00\u683C\uFF0C\u628A\u5F15\u7528\u6307\u5230\u9519\u8BEF\u7684\u7F51\u9875\u3002
 */
function makeResolver(model, node, frag) {
  const frags = node.fragments;
  const refs = Array.isArray(frag.references) ? frag.references : [];
  const allResults = frags
    .filter((f) => f.type === 'SEARCH' || f.type === 'TOOL_SEARCH')
    .flatMap((f) => f.results ?? []);
  const withCiteIndex = allResults.filter((r) => r.cite_index !== null && r.cite_index !== undefined);

  // references[] \u7684\u57FA\u5740\u63A2\u6D4B\uFF08\u5B9E\u6D4B\u4E3A 0 \u57FA\uFF0C\u4FDD\u7559 1 \u57FA\u56DE\u9000\u4EE5\u9632\u683C\u5F0F\u53D8\u5316\uFF09
  const fragMarkers = [...cleanText(frag.content ?? '').matchAll(CITE_TAG)].map((m) => Number(m[1]));
  const refBase = refs.length && fragMarkers.length && fragMarkers.every((n) => n < refs.length) ? 0
    : refs.length && fragMarkers.length && fragMarkers.every((n) => n - 1 >= 0 && n - 1 < refs.length) ? 1
    : 0;

  // \u4F4D\u7F6E\u515C\u5E95\u7684\u57FA\u5740\u63A2\u6D4B\u3002\u6CE8\u610F\u5FC5\u987B\u7528\u3010\u6D88\u606F\u7EA7\u3011\u6807\u8BB0\u96C6\uFF0C\u56E0\u4E3A markers \u7684\u7D22\u5F15\u7A7A\u95F4\u662F
  // \u672C\u6D88\u606F\u5185\u6240\u6709 SEARCH/TOOL_SEARCH \u7684 results \u62FC\u63A5\uFF08\u5B98\u65B9\u5BFC\u51FA\u5373\u5982\u6B64\uFF0C\u5B9E\u6D4B
  // 538 \u6761\u6D88\u606F 0 \u57FA\u3001281 \u6761\u6D88\u606F\u6070\u597D 1 \u57FA\uFF09\uFF0C\u7528 fragment \u7EA7\u4F1A\u5224\u9519\u3002
  const nodeMarkers = [];
  for (const f of frags) {
    if (typeof f.content !== 'string') continue;
    for (const m of cleanText(f.content).matchAll(CITE_TAG)) nodeMarkers.push(Number(m[1]));
  }
  const posBase = allResults.length && nodeMarkers.length && nodeMarkers.every((n) => n < allResults.length) ? 0
    : allResults.length && nodeMarkers.length && nodeMarkers.every((n) => n - 1 >= 0 && n - 1 < allResults.length) ? 1
    : 0;

  const asSearch = (list) => ({
    label: `\u8054\u7F51\u641C\u7D22\uFF08${list.length} \u6761\u7ED3\u679C\uFF09`,
    url: list[0]?.url ?? null,
    title: list[0]?.title ?? '',
    group: list,
  });

  return (n) => {
    // 1) references[] \u7CBE\u786E\u6307\u9488\uFF08\u65B0\u683C\u5F0F\uFF09
    if (refs.length) {
      const ref = refs[n - refBase];
      if (ref) {
        const target = frags.find((x) => x.id === ref.id && x.type === ref.type);
        if (target) {
          if (ref.type === 'TOOL_OPEN' || ref.type === 'TOOL_FIND') {
            // \u7F51\u9875\u7248 API \u7ED9\u5355\u6761 result\uFF1B\u5B98\u65B9\u5BFC\u51FA\u7ED9 results[]\uFF08\u82E5\u6709\uFF09
            const r = target.result ?? target.results?.[0] ?? null;
            if (r?.url) return { label: r.title || r.url, url: r.url, title: r.title ?? '' };
            return { label: `${ref.type}#${ref.id}\uFF08\u672A\u53D6\u5230\u5185\u5BB9\uFF09`, url: null, title: null };
          }
          if (ref.type === 'TOOL_SEARCH' || ref.type === 'SEARCH') return asSearch(target.results ?? []);
        }
      }
    }
    // 2) cite_index \u7CBE\u786E\u5339\u914D\uFF08\u65E7\u683C\u5F0F\uFF0C1 \u57FA\uFF09
    if (withCiteIndex.length) {
      const r = withCiteIndex.find((x) => x.cite_index === n);
      if (r?.url) return { label: r.title || r.url, url: r.url, title: r.title ?? '' };
    }
    // 3) \u515C\u5E95\uFF1A\u4F4D\u7F6E\u7D22\u5F15\u3002\u5B98\u65B9\u5BFC\u51FA\u8D70\u8FD9\u91CC\uFF0C\u4E14\u8FD9\u91CC\u7684\u53EF\u9760\u6027\u662F\u6709\u6761\u4EF6\u7684\uFF1A
    //    \u5B9E\u6D4B 103 \u6761\u6D88\u606F\u7684\u89D2\u6807\u7D22\u5F15\u7A7A\u95F4\u8D85\u51FA\u4E86\u641C\u7D22\u7ED3\u679C\u672C\u8EAB \u2014\u2014 \u56E0\u4E3A references[] \u7684
    //    \u7D22\u5F15\u7A7A\u95F4\u8FD8\u5305\u542B TOOL_OPEN\uFF08\u6253\u5F00\u8FC7\u7684\u7F51\u9875\uFF09\uFF0C\u800C\u5BFC\u51FA\u5305\u628A\u5B83\u7684 URL \u5265\u6389\u4E86\u3002
    //    \u56E0\u6B64\u542B TOOL_OPEN \u7247\u6BB5\u7684\u6D88\u606F\uFF0C\u4F4D\u7F6E\u63A8\u65AD\u7ED3\u679C\u5B58\u7591\uFF0C\u9700\u5728\u6B63\u6587\u91CC\u6807\u51FA\u6765\u3002
    if (allResults.length) {
      const r = allResults[n - posBase];
      if (r?.url) {
        positionalCitations++;
        const hasOpen = frags.some((f) => f.type === 'TOOL_OPEN' || f.type === 'TOOL_FIND');
        const label = (hasOpen ? warn('\u4F4D\u7F6E\u63A8\u65AD\u00B7\u5B58\u7591') + ' ' : '') + (r.title || r.url);
        return { label, url: r.url, title: r.title ?? '' };
      }
    }
    return null;
  };
}

// ---------------- \u6E32\u67D3 ----------------
let globalRefSeq = 0;
let unresolvedCitations = 0;
let positionalCitations = 0;
let mathConversions = 0;

// ==================== \u6570\u5B66\u516C\u5F0F\u517C\u5BB9 ====================
// DeepSeek \u539F\u6587\u7528 \(...\) / \[...\]\uFF1BTypora\u3001Obsidian\u3001VS Code \u7B49\u53EA\u8BA4 $...$ / $$...$$\u3002
// math: 'dollar' \u505A\u4FDD\u5B88\u8F6C\u6362\uFF1A\u53EA\u5904\u7406\u9AD8\u7F6E\u4FE1\u5EA6\u7684\u516C\u5F0F\uFF0C\u5B81\u53EF\u6F0F\u8F6C\uFF0C\u4E5F\u4E0D\u8BEF\u4F24\u6B63\u6587\u4E0E\u4EE3\u7801\u3002
// \u89C4\u5219\uFF1A
//   1. \u5148\u6807\u8BB0\u4EE3\u7801\u533A\u57DF\uFF08\u56F4\u680F\u3001\u7F29\u8FDB\u4EE3\u7801\u3001HTML code/pre\u3001\u884C\u5185\u4EE3\u7801\u3001\u94FE\u63A5\u76EE\u6807\uFF09\uFF0C\u6C38\u4E0D\u8F6C\u6362\uFF1B
//   2. \u5757\u7EA7\u53EA\u8BA4\u201C\u72EC\u5360\u4E00\u884C\u201D\u7684 \[ / \]\uFF1B
//   3. \u884C\u5185\u53EA\u8BA4\u540C\u7EBF\u3001\u6210\u5BF9\u3001\u4E14\u516C\u5F0F\u4F53\u542B\u6570\u5B66\u7279\u5F81\u7684 \(...\)\uFF1B
//   4. \u53EA\u66FF\u6362\u5206\u9694\u7B26\uFF0C\u516C\u5F0F\u4F53\u539F\u6837\u4FDD\u7559\uFF08\u884C\u5185\u4EC5\u53BB\u6389\u9996\u5C3E\u7A7A\u767D\uFF0C\u907F\u514D Typora \u7684 $ \u6B67\u4E49\uFF09\u3002
const BS = String.fromCharCode(92);
const MATH_SIGNALS = [BS, '^', '_', '{', '}', '=', '<', '>'];

/** \u516C\u5F0F\u4F53\u662F\u5426\u8DB3\u591F\u50CF\u6570\u5B66\uFF0C\u907F\u514D\u628A\u6563\u6587\u91CC\u7684\u8F6C\u4E49\u62EC\u53F7\u5F53\u6210\u516C\u5F0F */
function looksLikeMath(body) {
  const s = String(body ?? '').trim();
  if (!s) return false;
  return MATH_SIGNALS.some((c) => s.includes(c));
}

function isSpaceChar(c) {
  return c === ' ' || c === '\t' || c === '\r' || c === '\n';
}

/** \u56F4\u680F\u4EE3\u7801\uFF08\u5141\u8BB8\u4EFB\u610F\u7F29\u8FDB / > \u5F15\u7528\u524D\u7F00\uFF1B\u5B81\u53EF\u591A\u5C4F\u853D\uFF0C\u4E5F\u4E0D\u8BEF\u8F6C\u4EE3\u7801\uFF09 */
function fenceToken(line) {
  const m = line.match(/^[ \t]*(?:>[ \t]*)*(`{3,}|~{3,})/);
  return m ? { ch: m[1][0], len: m[1].length } : null;
}

/** \u884C\u9996\u53EA\u6709\u7A7A\u767D / > \u6807\u8BB0\u65F6\uFF0C\u8FD4\u56DE\u72EC\u5360\u4E00\u884C\u7684\u5206\u9694\u7B26\u4FE1\u606F */
function displayDelim(line, ch) {
  let end = line.length;
  while (end > 0 && (line[end - 1] === ' ' || line[end - 1] === '\t' || line[end - 1] === '\r')) end--;
  const token = BS + ch;
  if (!line.slice(0, end).endsWith(token)) return null;
  const at = end - token.length;
  const prefix = line.slice(0, at);
  for (let i = 0; i < prefix.length; i++) {
    if (prefix[i] !== ' ' && prefix[i] !== '\t' && prefix[i] !== '>') return null;
  }
  return { prefix, suffix: line.slice(end) };
}

/** \u6807\u8BB0\u6240\u6709\u201C\u4E0D\u80FD\u8F6C\u6362\u201D\u7684\u5B57\u7B26\u4F4D\u7F6E */
function codeMask(src, lines) {
  const mask = new Array(src.length).fill(false);
  const mark = (from, to) => { for (let i = from; i < to; i++) mask[i] = true; };

  // 1) \u56F4\u680F\u4EE3\u7801
  let fence = null;
  for (const ln of lines) {
    const tok = fenceToken(ln.text);
    if (fence) {
      mark(ln.start, ln.end);
      if (tok && tok.ch === fence.ch && tok.len >= fence.len) fence = null;
      continue;
    }
    if (tok) { fence = tok; mark(ln.start, ln.end); }
  }

  // 2) \u56DB\u7A7A\u683C / Tab \u7F29\u8FDB\u4EE3\u7801\uFF08\u7B80\u5355\u72B6\u6001\u673A\uFF1B\u5217\u8868\u91CC\u7684\u7F29\u8FDB\u516C\u5F0F\u53EF\u80FD\u88AB\u4FDD\u5B88\u8DF3\u8FC7\uFF09
  let indented = false;
  let prevBlank = true;
  for (const ln of lines) {
    const blank = ln.text.trim() === '';
    const starts = ln.text.startsWith('    ') || ln.text.startsWith('\t');
    if (starts && (indented || prevBlank)) {
      mark(ln.start, ln.end);
      indented = true;
    } else if (!blank && !starts) {
      indented = false;
    }
    prevBlank = blank;
  }

  // 3) HTML <code>/<pre>/<script>/<style>\uFF08\u5927\u5C0F\u5199\u4E0D\u654F\u611F\uFF09
  const lower = src.toLowerCase();
  for (const tag of ['code', 'pre', 'script', 'style']) {
    let from = 0;
    for (;;) {
      const open = lower.indexOf('<' + tag, from);
      if (open === -1) break;
      const after = lower[open + 1 + tag.length];
      if (after !== '>' && !isSpaceChar(after)) { from = open + 1; continue; }
      const close = lower.indexOf('</' + tag, open + 1 + tag.length);
      if (close === -1) { mark(open, src.length); break; }
      const end = src.indexOf('>', close);
      const stop = end === -1 ? src.length : end + 1;
      mark(open, stop);
      from = stop;
    }
  }

  // 4) \u884C\u5185\u4EE3\u7801\uFF08\u5355\u53CD\u5F15\u53F7 / \u591A\u91CD\u53CD\u5F15\u53F7\uFF09
  for (const ln of lines) {
    if (ln.end > ln.start && mask.slice(ln.start, ln.end).every(Boolean)) continue;
    let i = ln.start;
    while (i < ln.end) {
      if (src[i] !== '`') { i++; continue; }
      let n = 0;
      while (i + n < ln.end && src[i + n] === '`') n++;
      const close = src.indexOf('`'.repeat(n), i + n);
      if (close === -1 || close >= ln.end) { i += n; continue; }
      mark(i, close + n);
      i = close + n;
    }
  }

  // 5) Markdown \u94FE\u63A5\u76EE\u6807 / \u81EA\u52A8\u94FE\u63A5\uFF08\u907F\u514D\u6539\u5230 URL\uFF09
  for (let i = 0; i < src.length - 1; i++) {
    if (mask[i]) continue;
    if (src[i] === ']' && src[i + 1] === '(') {
      let depth = 1;
      let j = i + 2;
      for (; j < src.length; j++) {
        if (mask[j]) continue;
        if (src[j] === '(') depth++;
        else if (src[j] === ')') { depth--; if (depth === 0) break; }
      }
      if (depth === 0) mark(i, j + 1);
    }
    if (src[i] === '<') {
      const rest = src.slice(i + 1, i + 9).toLowerCase();
      if (rest.startsWith('http://') || rest.startsWith('https://')) {
        const end = src.indexOf('>', i + 1);
        if (end !== -1) mark(i, end + 1);
      }
    }
  }

  return mask;
}

/**
 * \u628A\u9AD8\u7F6E\u4FE1\u5EA6\u7684 \(...\) / \[...\] \u8F6C\u6210 $...$ / $$...$$\u3002
 * @returns {{ text: string, count: number }} count \u4F9B\u6D4B\u8BD5/\u65E5\u5FD7\u6838\u5BF9
 */
function convertMath(src) {
  if (typeof src !== 'string' || !src) return { text: src ?? '', count: 0 };

  const lines = [];
  let pos = 0;
  for (const text of src.split('\n')) {
    lines.push({ start: pos, end: pos + text.length, text });
    pos += text.length + 1;
  }
  const mask = codeMask(src, lines);
  const maskedLine = (ln) => ln.end > ln.start && mask.slice(ln.start, ln.end).every(Boolean);
  const displayBody = new Array(lines.length).fill(false);
  let count = 0;

  // \u5757\u7EA7\uFF1A\u53EA\u8BA4\u72EC\u5360\u4E00\u884C\u7684 \[ / \]
  for (let i = 0; i < lines.length; i++) {
    if (maskedLine(lines[i])) continue;
    const open = displayDelim(lines[i].text, '[');
    if (!open) continue;
    let j = i + 1;
    for (; j < lines.length; j++) {
      if (maskedLine(lines[j])) continue;
      if (displayDelim(lines[j].text, ']')) break;
    }
    if (j >= lines.length) continue;
    const close = displayDelim(lines[j].text, ']');
    lines[i].text = open.prefix + '$$' + open.suffix;
    lines[j].text = close.prefix + '$$' + close.suffix;
    for (let k = i + 1; k < j; k++) displayBody[k] = true;
    count++;
    i = j;
  }

  // \u884C\u5185\uFF1A\u540C\u4E00\u884C\u3001\u6210\u5BF9\u3001\u542B\u6570\u5B66\u7279\u5F81
  for (let i = 0; i < lines.length; i++) {
    if (displayBody[i] || maskedLine(lines[i])) continue;
    const line = lines[i].text;
    const lineMask = mask.slice(lines[i].start, lines[i].end);
    const escaped = (at) => {
      let n = 0;
      for (let k = at - 1; k >= 0 && line[k] === BS; k--) n++;
      return n % 2 === 1;
    };
    let out = '';
    let cursor = 0;
    let from = 0;
    for (;;) {
      const open = line.indexOf(BS + '(', from);
      if (open === -1) break;
      if (lineMask[open] || escaped(open)) { from = open + 2; continue; }
      let close = line.indexOf(BS + ')', open + 2);
      while (close !== -1 && (lineMask[close] || escaped(close))) {
        close = line.indexOf(BS + ')', close + 2);
      }
      if (close === -1) break;
      const body = line.slice(open + 2, close);
      if (looksLikeMath(body)) {
        out += line.slice(cursor, open);
        out += '$' + body.trim() + '$';
        cursor = close + 2;
        count++;
      }
      from = close + 2;
    }
    if (cursor) {
      out += line.slice(cursor);
      lines[i].text = out;
    }
  }

  return { text: lines.map((l) => l.text).join('\n'), count };
}

/** \u6E05\u7406\u6587\u672C\uFF0C\u5E76\u6309\u9009\u9879\u8F6C\u6362\u6570\u5B66\u516C\u5F0F */
function prepareContent(raw) {
  const cleaned = cleanText(raw);
  if (CFG.math !== 'dollar') return cleaned;
  const r = convertMath(cleaned);
  mathConversions += r.count;
  return r.text;
}

function transformContent(model, node, frag) {
  const prepared = prepareContent(frag.content ?? '');
  if (CFG.refs === 'keep') return { text: prepared, refsDefs: [] };
  const resolve = makeResolver(model, node, frag);

  const map = new Map();
  const text = prepared.replace(CITE_TAG, (whole, d) => {
    const n = Number(d);
    if (CFG.refs === 'strip') return '';
    if (!map.has(n)) {
      const hit = resolve(n);
      if (!hit) unresolvedCitations++;
      map.set(n, { ...(hit ?? { label: warn(`\u672A\u89E3\u6790\u7684\u5F15\u7528 reference:${n}`), url: null }), order: ++globalRefSeq });
    }
    const hit = map.get(n);
    return CFG.refs === 'inline'
      ? `[[${hit.order}]](${hit.url ?? ''}${hit.title ? ` "${String(hit.title).replace(/"/g, "'").slice(0, 120)}"` : ''})`
      : `[^${hit.order}]`;
  });

  const defs = [];
  if (CFG.refs === 'footnote' && map.size) {
    for (const hit of [...map.values()].sort((a, b) => a.order - b.order)) {
      if (hit.url) defs.push(`[^${hit.order}]: [${esc(hit.label)}](${hit.url})`);
      else if (hit.group?.length) {
        defs.push(`[^${hit.order}]: ${hit.label}\n` + hit.group.slice(0, 10).map((r) => `    - [${esc(r.title || r.url)}](${r.url})`).join('\n'));
      } else defs.push(`[^${hit.order}]: ${hit.label}`);
    }
  }
  return { text, refsDefs: defs };
}

function renderFragment(model, node, frag, out, ctx) {
  switch (frag.type) {
    case 'REQUEST':
    case 'RESPONSE':
    case 'TEMPLATE_RESPONSE': {
      const { text, refsDefs } = transformContent(model, node, frag);
      // \u5206\u9694\u7EBF\u653E\u5728"\u56DE\u7B54"\u4E4B\u524D\uFF1A\u601D\u7EF4\u94FE\u4E0E\u641C\u7D22\u5DE5\u5177\u5C5E\u4E8E\u524D\u7F6E\u6750\u6599\uFF0C\u56DE\u7B54\u624D\u662F\u6B63\u6587
      if (frag.type !== 'REQUEST' && ctx?.preamble && CFG.sep === 'hr') out.push('---', '');
      if (ctx) ctx.preamble = false;
      out.push(text.trim());
      if (refsDefs?.length) out.push('', refsDefs.join('\n'));
      break;
    }
    case 'THINK': {
      if (CFG.think === 'skip') break;
      const secs = frag.elapsedSecs ? `\u601D\u8003\u8FC7\u7A0B \u00B7 ${Number(frag.elapsedSecs).toFixed(1)}s` : '\u601D\u8003\u8FC7\u7A0B';
      const { text, refsDefs } = transformContent(model, node, frag);
      const body = (text ?? '').trim();
      if (!body) break;
      if (CFG.think === 'details') {
        out.push(details(ic('\uD83D\uDCAD', secs), body));
      } else if (CFG.think === 'blockquote') {
        // \u5F15\u7528\u5757\uFF1A\u7EAF Markdown\uFF0C\u4EFB\u4F55\u7F16\u8F91\u5668\u90FD\u80FD\u6B63\u5E38\u6E32\u67D3\uFF1B\u7AD6\u7EBF\u7ED3\u675F\u5904\u5373\u5929\u7136\u5206\u754C
        const quoted = body.split('\n').map((l) => (l.trim() === '' ? '>' : `> ${l}`)).join('\n');
        out.push(`> **${ic('\uD83D\uDCAD', secs)}**\n>\n${quoted}`);
      } else {
        out.push(`**${ic('\uD83D\uDCAD', secs)}**`, '', body);
      }
      if (refsDefs?.length) out.push('', refsDefs.join('\n'));
      if (ctx) ctx.preamble = true;
      break;
    }
    case 'SEARCH':
    case 'TOOL_SEARCH': {
      if (CFG.tools === 'none') break;
      const results = frag.results ?? [];
      if (!results.length && !frag.content) break;
      const list = (rs, withSnippet) => rs.map((r, i) =>
        `${i + 1}. [${esc(r.title || r.url)}](${r.url})${r.site_name ? ` \u2014 ${r.site_name}` : ''}` +
        (withSnippet && r.snippet ? `\n   > ${String(r.snippet).replace(/\n/g, ' ').slice(0, 200)}` : '')
      ).join('\n');
      // \u6CE8\u610F\uFF1A\u4E0D\u518D\u622A\u65AD\u5230\u524D 10 \u6761\u3002
      // \u65E9\u671F\u5168\u91CF\u6570\u636E\u5B9E\u6D4B\uFF1A952 \u4E2A\u641C\u7D22\u7247\u6BB5\u91CC 66% \u7684\u7ED3\u679C\u6570\u8D85\u8FC7 10\uFF08\u4E2D\u4F4D\u6570 23\u3001\u6700\u5927 99\uFF09\uFF0C
      // \u622A\u65AD\u7B49\u4E8E\u9759\u9ED8\u4E22\u6389\u5927\u90E8\u5206\u6765\u6E90\u2014\u2014\u4E0E"\u4E0D\u9759\u9ED8\u4E22\u5185\u5BB9"\u7684\u539F\u5219\u76F8\u6096\u3002
      // \u73B0\u5728 summary \u4E0E plain \u53EA\u5DEE\u5728\u662F\u5426\u7528 <details> \u5305\u88F9\uFF0C\u53D6\u820D\u53D8\u6210\u7EAF\u7CB9\u7684"\u7F16\u8F91\u5668\u517C\u4E0D\u517C\u5BB9 HTML"\u3002
      if (CFG.tools === 'plain') {
        // \u7EAF Markdown\uFF0C\u4E0D\u4F7F\u7528 <details>\uFF0C\u4FDD\u8BC1\u5728\u4EFB\u4F55\u7F16\u8F91\u5668\u91CC\u90FD\u53EF\u8BFB\u53EF\u70B9
        out.push(`**${ic('\uD83D\uDD0D', `\u8054\u7F51\u641C\u7D22\uFF08${results.length} \u6761\u7ED3\u679C\uFF09`)}**`, '', list(results, false) || '(\u65E0\u7ED3\u679C)');
      } else if (CFG.tools === 'summary') {
        out.push(details(ic('\uD83D\uDD0D', `\u8054\u7F51\u641C\u7D22\uFF08${results.length} \u6761\u7ED3\u679C\uFF09`), list(results, false) || '(\u65E0\u7ED3\u679C)'));
      } else {
        const lines = [];
        if (frag.content) lines.push(cleanText(frag.content), '');
        lines.push(list(results, true));
        out.push(details(ic('\uD83D\uDD0D', `\u8054\u7F51\u641C\u7D22\u8BE6\u60C5\uFF08${results.length} \u6761\u7ED3\u679C\uFF09`), lines.join('\n') || '(\u65E0\u7ED3\u679C)'));
      }
      break;
    }
    case 'TOOL_OPEN':
    case 'TOOL_FIND': {
      if (CFG.tools === 'none') break;
      const r = frag.results?.[0] ?? null;
      if (!r?.url) break; // \u5B98\u65B9\u5BFC\u51FA\u5DF2\u5265\u79BB url\uFF0C\u9759\u9ED8\u8DF3\u8FC7
      const link = `[${esc(r.title || r.url)}](${r.url})` + (r.snippet ? `\n\n> ${String(r.snippet).replace(/\n/g, ' ').slice(0, 300)}` : '');
      if (CFG.tools === 'plain') out.push(`**${ic('\uD83D\uDCC4', `\u6253\u5F00\u7F51\u9875\uFF1A${String(r.title || r.url).slice(0, 80)}`)}**`, '', link);
      else out.push(details(ic('\uD83D\uDCC4', `\u6253\u5F00\u7F51\u9875\uFF1A${String(r.title || r.url).slice(0, 80)}`), link));
      break;
    }
    case 'FILE': {
      const files = frag.files ?? [];
      if (!files.length) break;
      out.push(files.map((f) => {
        const kind = f.is_image ? ic('\uD83D\uDDBC\uFE0F', '\u56FE\u7247') : ic('\uD83D\uDCCE', '\u6587\u4EF6');
        const name = String(f.file_name ?? '\u672A\u547D\u540D');
        let url = null;
        if (f.signed_path) url = `${CFG.fileBase}${f.signed_path.startsWith('/') ? '' : '/'}${f.signed_path}`;
        else if (f.file_id) url = `https://chat.deepseek.com/file?file_id=${f.file_id}`; // \u5B98\u65B9\u5BFC\u51FA\u53EA\u6709 id\uFF0C\u9700\u767B\u5F55
        const meta = [fmtSize(f.file_size), f.model_kind, f.status && f.status !== 'SUCCESS' ? f.status : null].filter(Boolean).join(' \u00B7 ');
        return `- ${kind}\uFF1A${url ? `[${name}](${url})` : name}${meta ? `\u3000\`${meta}\`` : ''}`;
      }).join('\n'));
      break;
    }
    case 'TIP': {
      if (CFG.tips && frag.content) out.push(`> ${ic('\u2139\uFE0F', '')}${prepareContent(frag.content)}`);
      break;
    }
    default: {
      if (frag.content) out.push(prepareContent(frag.content).trim());
    }
  }
}

/** \u8FD9\u4E9B\u7247\u6BB5\u5C5E\u4E8E"\u524D\u7F6E\u6750\u6599"\uFF1A\u5B83\u4EEC\u51FA\u73B0\u5728\u56DE\u7B54\u4E4B\u524D\u65F6\uFF0C\u56DE\u7B54\u524D\u4F1A\u63D2\u4E00\u6761\u5206\u9694\u7EBF */
const PREAMBLE_TYPES = new Set(['THINK', 'SEARCH', 'TOOL_SEARCH', 'TOOL_OPEN', 'TOOL_FIND', 'TIP']);

/** \u6E32\u67D3\u4E00\u6761\u6D88\u606F\u4E3A markdown \u5757\uFF1B\u65E0\u5185\u5BB9\u8FD4\u56DE null */
function renderMessage(model, node) {
  const body = [];
  const ctx = { preamble: false };
  for (const frag of node.fragments) {
    const before = body.length;
    renderFragment(model, node, frag, body, ctx);
    // \u53EA\u6709\u5F53\u8BE5\u7247\u6BB5\u786E\u5B9E\u4EA7\u51FA\u4E86\u5185\u5BB9\uFF0C\u624D\u7B97\u4F5C\u524D\u7F6E\u6750\u6599\uFF08\u907F\u514D CFG.tools=none \u65F6\u8BEF\u63D2\u5206\u9694\u7EBF\uFF09
    if (body.length > before && PREAMBLE_TYPES.has(frag.type)) ctx.preamble = true;
  }
  const text = body.filter((s) => String(s ?? '').trim() !== '').join('\n\n');
  if (!text.trim()) return null;

  const role = node.role === 'USER' ? ic('\uD83E\uDDD1', '\u7528\u6237') : ic('\uD83E\uDD16', '\u52A9\u624B');
  const when = fmtTime(node.insertedAt);
  const isDone = (node.status ?? 'FINISHED').toUpperCase() === 'FINISHED';
  const badge = isDone ? '' : ` ${warn(node.status)}`;
  return `## ${role}${when ? ` \u00B7 ${when}` : ''}${badge}\n\n${text.trim()}`;
}

/** \u6E32\u67D3\u4E00\u4E2A\u4F1A\u8BDD\u4E3A\u5B8C\u6574 markdown */
function renderConversation(model) {
  const lines = [];
  const bps = branchTotal(model);

  lines.push('---');
  lines.push(`title: ${JSON.stringify(model.title)}`);
  if (model.sessionId != null) lines.push(`session_id: ${JSON.stringify(String(model.sessionId))}`);
  if (model.modelType) lines.push(`model_type: ${JSON.stringify(model.modelType)}`);
  lines.push(`source: ${model.source}`);
  lines.push(`exported_at: ${new Date().toISOString()}`);
  if (model.activePath?.length) {
    lines.push(`messages: ${model.activePath.length}`);
    const dropped = model.nodes.size - model.activePath.length;
    if (dropped > 0) lines.push(`dropped_branch_messages: ${dropped}`);
  } else {
    lines.push(`messages: ${model.nodes.size}`);
  }
  if (bps) lines.push(`branch_points: ${bps}`);
  lines.push('---', '');
  lines.push(`# ${model.title}`, '');

  const unfinished = [];
  let emittedAny = false;
  const emit = (ids, indent = '') => {
    for (const id of ids) {
      const node = model.nodes.get(id);
      const block = renderMessage(model, node);
      const isDone = (node.status ?? 'FINISHED').toUpperCase() === 'FINISHED';
      if (!isDone) unfinished.push({ id, status: node.status });
      if (!block) continue;
      // \u56DE\u5408\u8FB9\u754C\uFF1A\u5728\u300C\u7528\u6237\u300D\u63D0\u95EE\u524D\u63D2\u4E00\u6761\u5206\u9694\u7EBF\uFF0C\u907F\u514D\u4E0A\u4E00\u4E2A\u56DE\u7B54\u7684\u7ED3\u5C3E\u4E0E\u4E0B\u4E00\u4E2A\u63D0\u95EE\u6324\u5728\u4E00\u8D77\u3002
      // \u4E0D\u7528"\u591A\u52A0\u7A7A\u884C"\u5B9E\u73B0\uFF1ACommonMark \u89C4\u5B9A\u8FDE\u7EED\u591A\u4E2A\u7A7A\u884C\u7B49\u540C\u4E8E\u4E00\u4E2A\uFF0C
      // \u5728\u6E32\u67D3\u89C6\u56FE\u91CC\u52A0\u4E86\u7B49\u4E8E\u6CA1\u52A0\uFF0C\u5C5E\u4E8E\u65E0\u6548\u624B\u6BB5\u3002
      if (emittedAny && node.role === 'USER' && CFG.turnSep === 'hr') lines.push('---', '');
      lines.push(block.split('\n').map((l) => (indent ? indent + l : l)).join('\n'), '');
      emittedAny = true;
    }
  };

  if (model.activePath?.length) {
    // \u7CBE\u786E\u6D3B\u8DC3\u5206\u652F\uFF1Acurrent_message_id \u6CBF parent_id \u56DE\u6EAF\u7684\u7ED3\u679C
    emit(model.activePath);
    const dropped = model.nodes.size - model.activePath.length;
    if (dropped > 0) lines.push(`<!-- \u5DF2\u88C1\u526A ${dropped} \u6761\u975E\u6D3B\u8DC3\u5206\u652F\u6D88\u606F -->`, '');
  } else if (model.nodes.size) {
    // \u9632\u5FA1\u6027\u515C\u5E95\uFF1Ahistory_messages \u7406\u8BBA\u4E0A\u603B\u6709 current_message_id \u6216\u6700\u540E\u4E00\u6761\u6D88\u606F\u3002
    // \u4E07\u4E00\u6307\u9488\u5168\u90E8\u5931\u6548\uFF0C\u9000\u56DE\u6700\u957F\u8DEF\u5F84\uFF0C\u907F\u514D\u5BFC\u51FA\u7A7A\u6587\u4EF6\u3002
    emit(longestPath(model));
  }

  return { md: lines.join('\n').replace(/\n{4,}/g, '\n\n\n'), unfinished, branchPoints: bps };
}


// ==================== \u5BF9\u5916\u63A5\u53E3 ====================

/** \u89E3\u6790 history_messages \u54CD\u5E94\uFF0C\u8FD4\u56DE { models } */
function parseInput(json) {
  if (Array.isArray(json)) {
    throw new Error('\u6D4F\u89C8\u5668\u7AEF\u4E0D\u652F\u6301\u5B98\u65B9\u5BFC\u51FA\u5305\uFF1A\u8BF7\u5728 chat.deepseek.com \u7684\u5BF9\u8BDD\u9875\u8FD0\u884C');
  }
  return { models: [adaptApi(json)] };
}

/**
 * \u6E32\u67D3\u4E00\u4E2A\u4F1A\u8BDD\u3002
 * \u6CE8\u610F\uFF1A\u8BA1\u6570\u5668\u662F\u6A21\u5757\u7EA7\u7684\uFF0C\u5FC5\u987B\u5728\u6BCF\u6B21\u6E32\u67D3\u524D\u91CD\u7F6E\uFF0C\u5426\u5219\u8DE8\u4F1A\u8BDD\u4F1A\u7D2F\u52A0\u3002
 * @returns {{ md: string, unfinished: Array, branchPoints: number,
 *             unresolvedCitations: number, positionalCitations: number,
 *             mathConversions: number }}
 */
function renderOne(model, opts) {
  configure(opts);
  globalRefSeq = 0;
  unresolvedCitations = 0;
  positionalCitations = 0;
  mathConversions = 0;
  const r = renderConversation(model);
  return { ...r, unresolvedCitations, positionalCitations, mathConversions };
}

const fmtDate = (sec) => {
  if (typeof sec !== 'number' || !Number.isFinite(sec)) return null;
  const d = new Date(sec * 1000);
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
};

/**
 * \u751F\u6210\u5BFC\u51FA\u6587\u4EF6\u540D\uFF08\u4E0D\u542B\u6269\u5C55\u540D\uFF09\u3002
 * \u65E5\u671F\u4E0D\u53EF\u5F97\u65F6\u81EA\u52A8\u9000\u5316\u4E3A\u300C\u4E0D\u52A0\u524D\u7F00\u300D\uFF0C\u4E0D\u4F1A\u4EA7\u51FA undefined-\u6807\u9898.md \u8FD9\u79CD\u540D\u5B57\u3002
 */
function fileLabel(model, opts) {
  const o = { ...DEFAULT_OPTIONS, ...(opts || {}) };
  const base = safeName(model?.title, 'deepseek-chat');
  if (o.datePrefix === 'none') return base;
  const sec = o.datePrefix === 'exported' ? Date.now() / 1000
    : o.datePrefix === 'updated' ? model?.updatedAt
    : model?.insertedAt;
  const d = fmtDate(sec);
  return d ? `${d}-${base}` : base;
}



// ==================== \u6D4F\u89C8\u5668\u5165\u53E3 ====================
// \u6D4F\u89C8\u5668\u5165\u53E3\uFF1A\u5728 chat.deepseek.com \u9875\u9762\u91CC\u53D6\u5F53\u524D\u4F1A\u8BDD\u5E76\u5BFC\u51FA Markdown\u3002
// \u672C\u6587\u4EF6\u7531 build.mjs \u4E0E src/core.js \u4E00\u8D77\u5185\u8054\u8FDB dist/deepseek-md.snippet.js\uFF0C
// \u56E0\u6B64\u53EF\u4EE5\u81EA\u7531\u4F7F\u7528 core.js \u91CC\u7684\u51FD\u6570\uFF0C\u65E0\u9700 import\uFF08\u6784\u5EFA\u65F6\u4F1A\u53BB\u6389\u6B64\u884C\uFF09\u3002

// ==================== \u6D4F\u89C8\u5668\u4FA7\u5DE5\u5177 ====================
const LOG = '[DeepSeek\u2192MD]';

// \u4E66\u7B7E/\u7247\u6BB5\u573A\u666F\u4E0B\u6CA1\u6709 Console \u53EF\u770B\uFF0C\u5FC5\u987B\u7ED9\u51FA\u9875\u9762\u5185\u53EF\u89C1\u7684\u53CD\u9988\u3002
// \u7528\u5185\u8054\u6837\u5F0F\u7684\u56FA\u5B9A\u6D6E\u5C42\uFF0C\u96F6\u4F9D\u8D56\u3001\u4E0D\u4F9D\u8D56\u7AD9\u70B9 CSS\uFF0C\u4E5F\u4E0D\u4F1A\u88AB Trusted Types \u9650\u5236\u3002
let toastEl = null;
let toastTimer = null;
function toast(message, kind) {
  try {
    if (!document.body) return;
    if (!toastEl) {
      toastEl = document.createElement('div');
      Object.assign(toastEl.style, {
        position: 'fixed', right: '24px', bottom: '24px', zIndex: '2147483647',
        maxWidth: '360px', padding: '10px 14px', borderRadius: '8px',
        background: '#166534', color: '#fff',
        font: '13px/1.5 system-ui, -apple-system, "Segoe UI", sans-serif',
        boxShadow: '0 6px 24px rgba(0,0,0,.28)',
        opacity: '0', transform: 'translateY(8px)',
        transition: 'opacity .2s ease, transform .2s ease',
        pointerEvents: 'none', whiteSpace: 'pre-wrap', wordBreak: 'break-word',
      });
      document.body.appendChild(toastEl);
    }
    toastEl.textContent = message;
    toastEl.style.background = kind === 'error' ? '#b91c1c' : kind === 'warn' ? '#b45309' : '#166534';
    toastEl.style.opacity = '1';
    toastEl.style.transform = 'translateY(0)';
    if (typeof clearTimeout === 'function') clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
      if (!toastEl) return;
      toastEl.style.opacity = '0';
      toastEl.style.transform = 'translateY(8px)';
    }, kind === 'error' ? 6000 : 3500);
  } catch { /* \u63D0\u793A\u5931\u8D25\u4E0D\u5E94\u5F71\u54CD\u5BFC\u51FA\u672C\u8EAB */ }
}

function friendlyError(e) {
  const m = String((e && e.message) || e || '\u672A\u77E5\u9519\u8BEF');
  if (/HTTP (401|403)/.test(m)) return '\u767B\u5F55\u6001\u5931\u6548\uFF0C\u8BF7\u5237\u65B0\u9875\u9762\u540E\u91CD\u8BD5';
  if (/HTTP 429/.test(m)) return '\u8BF7\u6C42\u8FC7\u4E8E\u9891\u7E41\uFF0C\u8BF7\u7A0D\u540E\u518D\u8BD5';
  return m;
}

/** \u8BFB\u53D6\u767B\u5F55 token\uFF08\u9875\u9762\u81EA\u8EAB\u7684\u5B58\u50A8\uFF0C\u6570\u636E\u4E0D\u5916\u53D1\uFF09 */
function getToken() {
  try {
    for (const store of [localStorage, sessionStorage]) {
      let v = store.getItem('userToken');
      if (!v) continue;
      try { v = JSON.parse(v); } catch { /* \u53EF\u80FD\u662F\u88F8\u5B57\u7B26\u4E32 */ }
      // \u517C\u5BB9\uFF1A\u7EAF\u5B57\u7B26\u4E32 / "json-token" / {value:"\u2026"} / {value:{token:"\u2026"}}
      for (let i = 0; i < 6 && v && typeof v === 'object'; i++) v = v.value ?? v.token ?? v.access_token ?? null;
      if (typeof v === 'string' && v.length > 8) return v;
    }
  } catch { /* \u5B58\u50A8\u4E0D\u53EF\u7528\u5219\u9000\u56DE Cookie */ }
  return null;
}

/** \u5E26 429 \u9000\u907F\u7684\u53EA\u8BFB\u8BF7\u6C42 */
async function api(path, params) {
  const url = new URL(path, location.origin);
  for (const [k, v] of Object.entries(params || {})) {
    if (v !== null && v !== undefined) url.searchParams.set(k, v);
  }
  const token = getToken();
  const headers = { accept: 'application/json' };
  if (token) headers.authorization = 'Bearer ' + token;

  for (let attempt = 0; ; attempt++) {
    const res = await fetch(url.toString(), { credentials: 'include', headers });
    if (res.status === 429 && attempt < 4) {
      const wait = (Number(res.headers.get('retry-after')) || 2 ** attempt) * 1000;
      console.warn(`${LOG} \u89E6\u53D1\u9650\u6D41\uFF0C${wait / 1000}s \u540E\u91CD\u8BD5\u2026`);
      await new Promise((r) => setTimeout(r, wait));
      continue;
    }
    if (!res.ok) throw new Error(`HTTP ${res.status} @ ${path}`);
    const json = await res.json();
    const code = json?.code, biz = json?.data?.biz_code;
    if (code !== 0 || (biz !== undefined && biz !== 0)) {
      throw new Error(`\u63A5\u53E3\u8FD4\u56DE\u9519\u8BEF code=${code} biz_code=${biz} msg=${json?.msg || json?.data?.biz_msg || ''}`);
    }
    return json;
  }
}

/** \u4ECE URL \u731C\u5F53\u524D\u4F1A\u8BDD id\uFF08\u53EA\u8BA4\u767B\u5F55\u6001\u4E0B\u7684\u4F1A\u8BDD\u8DEF\u7531\uFF1B/share/ \u662F\u516C\u5F00\u5206\u4EAB\u9875\uFF0C\u4E0D\u662F\u4F1A\u8BDD id\uFF09 */
function sessionIdFromUrl() {
  const p = location.pathname;
  const m = p.match(/\/s\/([A-Za-z0-9_-]{6,})/);
  if (m) return m[1];
  const q = new URLSearchParams(location.search).get('chat_session_id');
  return q || null;
}

/** \u4E0B\u8F7D\u6587\u672C\u4E3A\u6587\u4EF6 */
function download(text, filename, mime) {
  /* WebView 版：不弹浏览器下载，把内容交给 Activity 读 */
  try {
    window.__DSMD_MD = text;
    window.__DSMD_NAME = filename;
    window.__DSMD_READY = Date.now();
    if (window.DSH && window.DSH.notify) window.DSH.notify('md');
  } catch (e) {}
}

/** \u62C9\u53D6\u5168\u90E8\u4F1A\u8BDD\u5217\u8868\uFF08\u7528\u4E8E\u515C\u5E95\u9009\u62E9\uFF09 */
async function listSessions(maxPages) {
  const out = [];
  const seen = new Set();
  let cursor = null;
  for (let page = 0; page < (maxPages || 20); page++) {
    const q = { count: 50, 'lte_cursor.pinned': cursor ? cursor.pinned : 0 };
    if (cursor) q['lte_cursor.updated_at'] = cursor.updated_at;
    const json = await api('/api/v0/chat_session/fetch_page', q);
    const biz = json.data.biz_data;
    const sessions = biz.chat_sessions || [];
    for (const s of sessions) {
      if (seen.has(s.id)) continue; // \u6E38\u6807\u662F\u95ED\u533A\u95F4\uFF0C\u4E24\u7AEF\u4F1A\u91CD\u590D
      seen.add(s.id);
      out.push(s);
    }
    if (!biz.has_more || !sessions.length) break;
    const last = sessions[sessions.length - 1];
    cursor = { pinned: last.pinned ? 1 : 0, updated_at: last.updated_at };
  }
  return out;
}

// ==================== \u5BF9\u5916 API ====================
let running = false;

const DSMD = {
  /** \u672C\u6B21\u5BFC\u51FA\u4F7F\u7528\u7684\u9009\u9879\uFF08\u53EF\u5148\u6539\u518D\u8C03\u7528 run\uFF0C\u4F8B\u5982 DSMD.options.think = 'details'\uFF09 */
  options: { ...DEFAULT_OPTIONS },

  /** \u53D6\u4E00\u4E2A\u4F1A\u8BDD\u7684\u539F\u59CB\u54CD\u5E94 */
  fetchRaw: (sessionId) => api('/api/v0/chat/history_messages', { chat_session_id: sessionId }),

  /** \u5217\u51FA\u5168\u90E8\u4F1A\u8BDD */
  list: listSessions,

  /** \u628A\u539F\u59CB\u54CD\u5E94\u6E32\u67D3\u6210 Markdown \u6587\u672C */
  toMarkdown(raw, opts) {
    const { models } = parseInput(raw);
    if (!models.length) throw new Error('\u672A\u89E3\u6790\u51FA\u4F1A\u8BDD');
    const r = renderOne(models[0], { ...DSMD.options, ...(opts || {}) });
    return { ...r, model: models[0] };
  },

  /** \u5BFC\u51FA\u6307\u5B9A\u4F1A\u8BDD\uFF08\u7701\u7565 id \u5219\u7528 URL \u91CC\u7684\u5F53\u524D\u4F1A\u8BDD\uFF09 */
  async run(sessionId, opts) {
    if (running) {
      toast('\u5BFC\u51FA\u6B63\u5728\u8FDB\u884C\u4E2D\uFF0C\u8BF7\u7A0D\u5019\u2026', 'warn');
      return null;
    }
    running = true;
    try {
      const id = sessionId || sessionIdFromUrl();
      if (!id) {
        const msg = '\u672A\u8BC6\u522B\u5230\u4F1A\u8BDD\uFF1A\u8BF7\u5148\u6253\u5F00\u4E00\u4E2A\u5177\u4F53\u5BF9\u8BDD\uFF0C\u518D\u70B9\u51FB\u5BFC\u51FA\u3002';
        console.warn(`${LOG} ${msg}\u53EF\u6267\u884C DSMD.list() \u67E5\u770B\u4F1A\u8BDD\uFF0C\u518D\u7528 DSMD.run('<id>') \u5BFC\u51FA\u3002`);
        toast(msg, 'warn');
        return null;
      }
      const raw = await this.fetchRaw(id);
      const r = this.toMarkdown(raw, opts);
      const name = fileLabel(r.model, { ...DSMD.options, ...(opts || {}) }) + '.md';
      download(r.md, name);
      toast(`\u5DF2\u5BFC\u51FA\u300C${r.model.title}\u300D\n${name}`, 'ok');
      console.log(`${LOG} \u5DF2\u5BFC\u51FA\u300C${r.model.title}\u300D \u2192 ${name}  \uFF08${r.md.split('\n').length} \u884C / ${(new Blob([r.md]).size / 1024).toFixed(1)} KB\uFF09`);
      if (r.branchPoints) console.log(`${LOG}   \u5206\u53C9 ${r.branchPoints} \u5904\uFF0C\u5DF2\u6309 current_message_id \u7CBE\u786E\u5B9A\u4F4D\u6D3B\u8DC3\u5206\u652F`);
      if (r.mathConversions) console.log(`${LOG}   \u5DF2\u8F6C\u6362 ${r.mathConversions} \u5904\u6570\u5B66\u516C\u5F0F\u4E3A $ / $$ \u5206\u9694\u7B26`);
      if (r.positionalCitations) console.log(`${LOG}   \u26A0\uFE0F ${r.positionalCitations} \u4E2A\u5F15\u7528\u4E3A\u4F4D\u7F6E\u63A8\u65AD`);
      if (r.unresolvedCitations) console.log(`${LOG}   \u274C ${r.unresolvedCitations} \u4E2A\u5F15\u7528\u89D2\u6807\u65E0\u6CD5\u89E3\u6790`);
      return r;
    } catch (e) {
      toast(`\u5BFC\u51FA\u5931\u8D25\uFF1A${friendlyError(e)}`, 'error');
      throw e;
    } finally {
      running = false;
    }
  },

  help() {
    console.log(`%c${LOG} \u7528\u6CD5`, 'font-weight:bold');
    console.log(`  DSMD.run()              \u5BFC\u51FA\u5F53\u524D\u4F1A\u8BDD\uFF08URL \u672A\u8BC6\u522B\u5230 id \u65F6\u9700\u5148 DSMD.list()\uFF09`);
    console.log(`  DSMD.run('<\u4F1A\u8BDDid>')     \u5BFC\u51FA\u6307\u5B9A\u4F1A\u8BDD`);
    console.log(`  DSMD.list()             \u5217\u51FA\u5168\u90E8\u4F1A\u8BDD\uFF08\u8FD4\u56DE\u6570\u7EC4\uFF0C\u542B id / title\uFF09`);
    console.log(`  DSMD.options            \u67E5\u770B\u6216\u4FEE\u6539\u5BFC\u51FA\u9009\u9879\uFF0C\u4F8B\u5982\uFF1A`);
    console.log(`                            DSMD.options.think = 'details'   // \u601D\u7EF4\u94FE\u6539\u4E3A\u6298\u53E0\u5757`);
    console.log(`                            DSMD.options.tools = 'plain'     // \u641C\u7D22\u5757\u4E0D\u7528 <details>`);
    console.log(`  DSMD.toMarkdown(raw)    \u53EA\u6E32\u67D3\u4E0D\u4E0B\u8F7D\uFF08\u8FD4\u56DE { md, model, ... }\uFF09`);
    console.log(`  DSMD.fetchRaw('<id>')   \u53D6\u539F\u59CB\u54CD\u5E94`);
    console.log(`\u53EA\u8BFB\uFF1A\u4E0D\u53D1\u6D88\u606F\u3001\u4E0D\u6539\u6570\u636E\u3001\u4E0D\u5220\u9664\u3001\u4E0D\u8C03\u7528 completion\uFF08\u56E0\u6B64\u65E0\u9700 PoW\uFF09\u3002`);
  },
};

// \u6302\u5230\u5168\u5C40\uFF0C\u65B9\u4FBF\u63A7\u5236\u53F0\u53CD\u590D\u8C03\u7528
window.DSMD = DSMD;

// ==================== \u81EA\u52A8\u6267\u884C ====================
(async () => {
  const id = sessionIdFromUrl();
  if (!id) {
    console.log(`%c${LOG} \u5DF2\u5C31\u7EEA`, 'color:#4ade80;font-weight:bold');
    console.log(`\u672A\u80FD\u4ECE\u5F53\u524D URL \u8BC6\u522B\u4F1A\u8BDD id\uFF08\u53EF\u80FD\u4E0D\u5728\u5177\u4F53\u4F1A\u8BDD\u9875\uFF09\u3002\u6267\u884C DSMD.help() \u67E5\u770B\u7528\u6CD5\uFF0C`);
    console.log(`\u6216\u5148 DSMD.list() \u518D DSMD.run('<id>')\u3002`);
    return;
  }
  try {
    await DSMD.run(id);
  } catch (e) {
    // toast \u5DF2\u5728 run() \u91CC\u7ED9\u51FA\uFF1B\u8FD9\u91CC\u53EA\u7559 Console \u7EBF\u7D22
    console.error(`${LOG} \u5BFC\u51FA\u5931\u8D25\uFF1A${e.message}`);
    console.log('\u53EF\u6267\u884C DSMD.help() \u67E5\u770B\u7528\u6CD5\uFF1B\u82E5\u63D0\u793A 401/403\uFF0C\u591A\u534A\u662F\u767B\u5F55\u6001\u5931\u6548\uFF0C\u8BF7\u5237\u65B0\u9875\u9762\u3002');
  }
})();



/* ===== ZIP 打包（store 模式，无依赖）=====
 * 生成合法的 ZIP：local file header + data + central directory + EOCD
 * 不压缩（compression method = 0），浏览器里最快、最稳
 */
function crc32(bytes) {
  var table = crc32.table;
  if (!table) {
    table = crc32.table = new Int32Array(256);
    for (var i = 0; i < 256; i++) {
      var c = i;
      for (var k = 0; k < 8; k++) c = (c & 1) ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
      table[i] = c;
    }
  }
  var crc = -1;
  for (var j = 0; j < bytes.length; j++) {
    crc = (crc >>> 8) ^ table[(crc ^ bytes[j]) & 0xFF];
  }
  return (crc ^ -1) >>> 0;
}

function utf8(str) {
  if (typeof TextEncoder !== 'undefined') return new TextEncoder().encode(str);
  /* 兜底：手写 UTF-8 编码（老浏览器） */
  var out = [], i, c;
  for (i = 0; i < str.length; i++) {
    c = str.charCodeAt(i);
    if (c < 0x80) out.push(c);
    else if (c < 0x800) { out.push(0xC0 | (c >> 6), 0x80 | (c & 63)); }
    else if (c >= 0xD800 && c <= 0xDBFF) {
      var c2 = str.charCodeAt(i + 1);
      var cp = 0x10000 + ((c - 0xD800) << 10) + (c2 - 0xDC00);
      out.push(0xF0 | (cp >> 18), 0x80 | ((cp >> 12) & 63), 0x80 | ((cp >> 6) & 63), 0x80 | (cp & 63));
      i++;
    } else { out.push(0xE0 | (c >> 12), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63)); }
  }
  return new Uint8Array(out);
}

/* files: [{name: 'a.md', text: '...'}], 返回 Blob */
function makeZip(files) {
  var parts = [];       /* Uint8Array 片段 */
  var central = [];     /* central directory 记录 */
  var offset = 0;
  var now = new Date();
  var dosTime = ((now.getHours() << 11) | (now.getMinutes() << 5) | (now.getSeconds() >> 1)) & 0xFFFF;
  var dosDate = (((now.getFullYear() - 1980) << 9) | ((now.getMonth() + 1) << 5) | now.getDate()) & 0xFFFF;

  function u16(v) { return new Uint8Array([v & 0xFF, (v >>> 8) & 0xFF]); }
  function u32(v) { return new Uint8Array([v & 0xFF, (v >>> 8) & 0xFF, (v >>> 16) & 0xFF, (v >>> 24) & 0xFF]); }
  function concat(arrs) {
    var total = 0, i;
    for (i = 0; i < arrs.length; i++) total += arrs[i].length;
    var out = new Uint8Array(total), pos = 0;
    for (i = 0; i < arrs.length; i++) { out.set(arrs[i], pos); pos += arrs[i].length; }
    return out;
  }

  for (var n = 0; n < files.length; n++) {
    var f = files[n];
    var nameBytes = utf8(f.name);
    var dataBytes = utf8(f.text);
    var crc = crc32(dataBytes);

    var local = concat([
      u32(0x04034b50),      /* signature */
      u16(20),              /* version needed */
      u16(0x0800),          /* flags: UTF-8 */
      u16(0),               /* method: store */
      u16(dosTime), u16(dosDate),
      u32(crc), u32(dataBytes.length), u32(dataBytes.length),
      u16(nameBytes.length), u16(0),
      nameBytes, dataBytes
    ]);

    central.push({
      name: nameBytes,
      crc: crc,
      size: dataBytes.length,
      offset: offset
    });
    parts.push(local);
    offset += local.length;
  }

  var cdParts = [];
  var cdStart = offset;
  for (var c = 0; c < central.length; c++) {
    var e = central[c];
    var rec = concat([
      u32(0x02014b50),
      u16(20), u16(20),
      u16(0x0800), u16(0),
      u16(dosTime), u16(dosDate),
      u32(e.crc), u32(e.size), u32(e.size),
      u16(e.name.length), u16(0), u16(0),
      u16(0), u16(0), u32(0),
      u32(e.offset),
      e.name
    ]);
    cdParts.push(rec);
    offset += rec.length;
  }

  var cdSize = offset - cdStart;
  var eocd = concat([
    u32(0x06054b50),
    u16(0), u16(0),
    u16(central.length), u16(central.length),
    u32(cdSize), u32(cdStart),
    u16(0)
  ]);

  return new Blob(parts.concat(cdParts).concat([eocd]), { type: 'application/zip' });
}

(function () {
/* ===== 多选导出面板（v2.0 新增）=====
 * 依赖同作用域里的 DSMD（list / fetchRaw / toMarkdown）与 makeZip
 */
console.log('[多选] 面板脚本已加载');
window.__DSMD_MULTI__ = true;

function safeName(s, used) {
  var base = (s.title || ('会话-' + String(s.id).slice(0, 8)))
    .replace(/[\\/:*?"<>|\r\n\t]/g, '_')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 80) || 'session';
  var d = s.updated_at ? new Date(s.updated_at * 1000) : null;
  var p = function (n) { return ('0' + n).slice(-2); };
  var prefix = d ? (d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) + ' ') : '';
  var name = prefix + base;
  var n = 2;
  while (used[name]) { name = prefix + base + ' (' + n + ')'; n++; }
  used[name] = 1;
  return name + '.md';
}

function h(tag, attrs, style) {
  var el = document.createElement(tag);
  if (attrs) for (var k in attrs) el.setAttribute(k, attrs[k]);
  if (style) el.style.cssText = style;
  return el;
}

/* DOM 兜底：从侧栏链接里抓会话 id + 标题（API 400 时用） */
function domSessions() {
  var out = [], seen = {};
  var as = document.querySelectorAll('a[href*="/s/"], a[href*="chat_session_id="]');
  for (var i = 0; i < as.length; i++) {
    var href = as[i].getAttribute('href') || '';
    var mm = /\/s\/([A-Za-z0-9_-]{6,})/.exec(href) || /chat_session_id=([A-Za-z0-9_-]{6,})/.exec(href);
    if (!mm) continue;
    var id = mm[1];
    if (seen[id]) continue;
    seen[id] = 1;
    var title = (as[i].innerText || as[i].textContent || '').replace(/\s+/g, ' ').trim().slice(0, 80) || id;
    out.push({ id: id, title: title });
  }
  return out;
}

async function openPanel() {
  if (document.getElementById('__dsmd_panel')) return;

  var sessions = [];
  try {
    sessions = await DSMD.list(20);
    console.log('[多选] API 列表成功: ' + sessions.length);
  } catch (e) {
    console.error('[多选] list 失败: ' + e.message + '，改用页面 DOM');
    sessions = domSessions();
    console.log('[多选] DOM 兜底拿到: ' + sessions.length);
  }
  if (!sessions || !sessions.length) {
    alert('没有可导出的会话。\n请先在左侧展开会话列表，或直接打开一个会话再点导出。');
    return;
  }

  /* 遮罩 */
  var mask = h('div', { id: '__dsmd_panel' },
    'position:fixed;inset:0;background:rgba(0,0,0,.45);z-index:2147483647;' +
    'display:flex;align-items:flex-end;justify-content:center;font:14px/1.5 system-ui,sans-serif');

  /* 面板 */
  var panel = h('div', null,
    'background:#fff;color:#111;width:100%;max-width:640px;max-height:85vh;border-radius:16px 16px 0 0;' +
    'display:flex;flex-direction:column;overflow:hidden;box-shadow:0 -4px 24px rgba(0,0,0,.2)');

  var head = h('div', null, 'padding:14px 16px 10px;border-bottom:1px solid #eee;display:flex;align-items:center;gap:8px');
  var title = h('div', null, 'flex:1;font-weight:600;font-size:16px');
  title.textContent = '导出会话（' + sessions.length + ' 个）';
  var btnClose = h('button', null, 'border:0;background:#f1f3f5;border-radius:999px;width:30px;height:30px;font-size:16px;cursor:pointer');
  btnClose.textContent = '×';
  head.appendChild(title); head.appendChild(btnClose);

  /* 工具行 */
  var tools = h('div', null, 'padding:8px 16px;display:flex;gap:8px;align-items:center;border-bottom:1px solid #f1f3f5');
  var btnAll = h('button', null, 'border:1px solid #e0e0e0;background:#fff;border-radius:8px;padding:5px 10px;font-size:12px;cursor:pointer');
  btnAll.textContent = '全选';
  var btnNone = h('button', null, 'border:1px solid #e0e0e0;background:#fff;border-radius:8px;padding:5px 10px;font-size:12px;cursor:pointer');
  btnNone.textContent = '清空';
  var count = h('span', null, 'margin-left:auto;color:#666;font-size:12px');
  count.textContent = '已选 0';
  tools.appendChild(btnAll); tools.appendChild(btnNone); tools.appendChild(count);

  /* 列表 */
  var list = h('div', null, 'flex:1;overflow-y:auto;padding:4px 8px 8px;-webkit-overflow-scrolling:touch');
  var selected = {};

  sessions.forEach(function (s, i) {
    var row = h('label', null, 'display:flex;align-items:flex-start;gap:10px;padding:10px 8px;' +
      'border-radius:10px;cursor:pointer');
    row.onmouseenter = function () { row.style.background = '#f8f9fa'; };
    row.onmouseleave = function () { row.style.background = ''; };
    var cb = h('input', { type: 'checkbox' }, 'margin-top:3px;width:18px;height:18px;flex:none');
    cb.onchange = function () {
      if (cb.checked) selected[s.id] = s; else delete selected[s.id];
      count.textContent = '已选 ' + Object.keys(selected).length;
    };
    var txt = h('div', null, 'flex:1;min-width:0');
    var t = h('div', null, 'font-size:14px;color:#111;word-break:break-all');
    t.textContent = s.title || ('会话 ' + String(s.id).slice(0, 8));
    var meta = h('div', null, 'font-size:12px;color:#888;margin-top:2px');
    var d = s.updated_at ? new Date(s.updated_at * 1000) : null;
    meta.textContent = (d ? d.toLocaleString() : '') + (s.id ? '  ' + s.id : '');
    txt.appendChild(t); txt.appendChild(meta);
    row.appendChild(cb); row.appendChild(txt);
    list.appendChild(row);
  });

  /* 底部操作 */
  var foot = h('div', null, 'padding:10px 16px 16px;border-top:1px solid #eee;display:flex;gap:10px');
  var btnZip = h('button', null, 'flex:1;border:0;background:#0f1115;color:#fff;border-radius:10px;' +
    'padding:12px;font-size:15px;font-weight:600;cursor:pointer');
  btnZip.textContent = '导出选中为 ZIP';
  var btnOne = h('button', null, 'border:1px solid #e0e0e0;background:#fff;color:#333;border-radius:10px;' +
    'padding:12px 14px;font-size:14px;cursor:pointer');
  btnOne.textContent = '当前会话';
  foot.appendChild(btnZip); foot.appendChild(btnOne);

  panel.appendChild(head);
  panel.appendChild(tools);
  panel.appendChild(list);
  panel.appendChild(foot);
  mask.appendChild(panel);
  document.body.appendChild(mask);

  function close() { if (mask.parentNode) mask.parentNode.removeChild(mask); }
  btnClose.onclick = close;
  btnAll.onclick = function () {
    var cbs = list.getElementsByTagName('input');
    for (var i = 0; i < cbs.length; i++) { cbs[i].checked = true; selected[sessions[i].id] = sessions[i]; }
    count.textContent = '已选 ' + Object.keys(selected).length;
  };
  btnNone.onclick = function () {
    var cbs = list.getElementsByTagName('input');
    for (var i = 0; i < cbs.length; i++) cbs[i].checked = false;
    selected = {};
    count.textContent = '已选 0';
  };

  btnZip.onclick = async function () {
    var ids = Object.keys(selected);
    if (!ids.length) { alert('先勾选要导出的会话'); return; }
    btnZip.disabled = true;
    var files = [];
    var used = {};
    var fail = 0;
    for (var i = 0; i < ids.length; i++) {
      var s = selected[ids[i]];
      btnZip.textContent = '导出 ' + (i + 1) + '/' + ids.length + '…';
      try {
        var raw = await DSMD.fetchRaw(s.id);
        var r = DSMD.toMarkdown(raw);
        files.push({ name: safeName(s, used), text: r.md });
      } catch (e) {
        console.warn('跳过 ' + s.id + ': ' + e.message);
        fail++;
      }
    }
    btnZip.textContent = '打包中…';
    if (!files.length) { alert('全部导出失败'); btnZip.disabled = false; btnZip.textContent = '导出选中为 ZIP'; return; }
    var blob = makeZip(files);
    var d = new Date();
    var p = function (n) { return ('0' + n).slice(-2); };
    var name = 'DeepSeek-' + d.getFullYear() + p(d.getMonth() + 1) + p(d.getDate()) + '-' + p(d.getHours()) + p(d.getMinutes()) + '.zip';
    var reader = new FileReader();
    reader.onload = function () {
      var b64 = String(reader.result).split(',')[1] || '';
      window.__DSMD_ZIP = b64;
      window.__DSMD_ZIPNAME = name;
      window.__DSMD_ZIPREADY = Date.now();
      if (window.DSH && window.DSH.notify) window.DSH.notify('zip');
      alert('已生成 ' + files.length + ' 个会话的 ZIP：' + name);
    };
    reader.readAsDataURL(blob);
    btnZip.disabled = false;
    btnZip.textContent = '导出选中为 ZIP';
    close();
    alert('已导出 ' + files.length + ' 个会话' + (fail ? '（' + fail + ' 个失败）' : '') + '\n文件名：' + name);
  };

  btnOne.onclick = async function () {
    close();
    try {
      var id = await DSMD.sessionIdFromUrl ? DSMD.sessionIdFromUrl() : null;
      if (!id) { alert('当前页面不是具体会话'); return; }
      await DSMD.run(id);
    } catch (e) { alert('导出失败：' + e.message); }
  };
}

/* 启动：有 sessionId 时给用户选“当前 or 多选”，没有则直接开面板 */
(async function () {
  try {
    console.log('[多选] 启动，URL=' + location.href);
    var cur = null;
    try { cur = DSMD.sessionIdFromUrl ? DSMD.sessionIdFromUrl() : null; } catch (e) { console.error('[多选] sessionIdFromUrl 异常: ' + e.message); }
    console.log('[多选] 当前会话 id=' + cur);

    if (!cur) {
      console.log('[多选] 无会话 id，打开面板');
      await openPanel();
      return;
    }

  /* 小选择条：避免每次都要开面板 */
  var bar = h('div', { id: '__dsmd_choice' },
    'position:fixed;left:50%;top:16px;transform:translateX(-50%);z-index:2147483647;' +
    'background:#0f1115;color:#fff;border-radius:999px;padding:6px;display:flex;gap:6px;' +
    'box-shadow:0 6px 20px rgba(0,0,0,.3);font:13px system-ui,sans-serif');
  var b1 = h('button', null, 'border:0;background:rgba(255,255,255,.15);color:#fff;border-radius:999px;padding:7px 14px;cursor:pointer');
  b1.textContent = '导出当前';
  var b2 = h('button', null, 'border:0;background:rgba(255,255,255,.15);color:#fff;border-radius:999px;padding:7px 14px;cursor:pointer');
  b2.textContent = '多选导出';
  var b3 = h('button', null, 'border:0;background:transparent;color:#aaa;padding:7px 10px;cursor:pointer');
  b3.textContent = '×';
  bar.appendChild(b1); bar.appendChild(b2); bar.appendChild(b3);
  document.body.appendChild(bar);
  var kill = function () { if (bar.parentNode) bar.parentNode.removeChild(bar); };
  b3.onclick = kill;
  b1.onclick = async function () {
    kill();
    try { await DSMD.run(cur); } catch (e) { alert('导出失败：' + e.message); }
  };
  b2.onclick = function () { kill(); openPanel(); };
  } catch (e) {
    console.error('[多选] 启动失败: ' + (e && e.stack || e));
    alert('多选面板启动失败：' + (e && e.message || e));
  }
})();

})();


})();
