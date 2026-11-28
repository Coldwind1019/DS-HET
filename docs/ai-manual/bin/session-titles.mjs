// 扫描 DSH 会话目录，导出会话标题/工作区/大小给 App 的「会话清理」用
// 输出: /storage/emulated/0/DEH/session-titles.json
import { readdirSync, statSync, existsSync, writeFileSync } from 'node:fs';
import { execSync } from 'node:child_process';

const SESSIONS = '/root/.dsh/sessions';
const OUT = '/storage/emulated/0/DEH/session-titles.json';

function readHead(file) {
  try {
    return execSync(`zstd -d -c "${file}" 2>/dev/null | head -1`, { shell: '/bin/sh', maxBuffer: 4 * 1024 * 1024 }).toString();
  } catch {
    return '';
  }
}

// 标题不在会话头，而在后续的 session/title 事件里；取最后一个
function readTitle(file) {
  try {
    const line = execSync(`zstd -d -c "${file}" 2>/dev/null | grep '"session/title"' | tail -1`, {
      shell: '/bin/sh', maxBuffer: 8 * 1024 * 1024,
    }).toString().trim();
    if (!line) return '';
    const obj = JSON.parse(line);
    const t = obj && obj.data && obj.data.title;
    return typeof t === 'string' ? t : '';
  } catch {
    return '';
  }
}

const rows = [];
try {
  for (const wsDir of readdirSync(SESSIONS)) {
    const wsPath = `${SESSIONS}/${wsDir}`;
    let entries = [];
    try { entries = readdirSync(wsPath); } catch { continue; }
    for (const name of entries) {
      if (!name.startsWith('session-') && !name.StartsWith) { /* keep loose dirs */ }
      const dir = `${wsPath}/${name}`;
      let isDir = false;
      try { isDir = statSync(dir).isDirectory(); } catch { continue; }
      if (!isDir) continue;
      const file = `${dir}/session.v4.jsonl.zstd`;
      if (!existsSync(file)) continue;
      let meta = {};
      const head = readHead(file);
      if (head) { try { meta = JSON.parse(head); } catch {} }
      const title = readTitle(file) || (meta.title && String(meta.title)) || name;
      rows.push({
        id: name,
        ws: wsDir,
        title,
        createdAt: Number(meta.createdAt) || 0,
        size: statSync(file).size,
      });
    }
  }
} catch (error) {
  console.error('[session-titles] ' + error);
}
rows.sort((a, b) => b.createdAt - a.createdAt);
writeFileSync(OUT, JSON.stringify(rows, null, 2));
console.log(`[session-titles] ${rows.length} sessions -> ${OUT}`);
