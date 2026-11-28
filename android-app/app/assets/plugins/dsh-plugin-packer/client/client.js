/**
 * dsh-plugin-packer —— 浏览器设置页。
 *
 * 在「设置 → 插件 → 插件打包器」里提供图形化：
 *  - 勾选插件（或全选）→ 导出 ZIP → 下载
 *  - 选择本地 ZIP 上传 → 预演/正式导入，自动备份
 * 数据来自宿主本地路由 /plugin-packer/*（见 lib/serve.js）。
 */
window.__ModuleLoader__.load({
  id: '@local/dsh-plugin-packer',
  factory: (require) => {
    var module = { exports: {} }
    var exports = module.exports
    Object.defineProperty(exports, Symbol.toStringTag, { value: 'Module' })

    const react = require('react')
    const h = react.createElement
    const { useState, useEffect } = react

    const LIST_ROUTE = '/plugin-packer/list'
    const EXPORT_ROUTE = '/plugin-packer/export'
    const IMPORT_ROUTE = '/plugin-packer/import'
    const UPLOAD_ROUTE = '/plugin-packer/upload'
    const DOWNLOAD_ROUTE = '/plugin-packer/download'
    const ARCHIVE_ROUTE = '/plugin-packer/archive'
    const REMOVE_ROUTE = '/plugin-packer/remove'
    const BUNDLE = '@local/dsh-plugin-packer'

    function fmtBytes (n) {
      n = Number(n) || 0
      if (n < 1024) return n + ' B'
      if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB'
      return (n / 1024 / 1024).toFixed(2) + ' MB'
    }

    async function copyText (text) {
      try {
        await navigator.clipboard.writeText(text)
      } catch (e) {
        const ta = document.createElement('textarea')
        ta.value = text
        ta.style.position = 'fixed'
        ta.style.opacity = '0'
        document.body.appendChild(ta)
        ta.select()
        try { document.execCommand('copy') } catch (e2) { /* ignore */ }
        ta.remove()
      }
    }

    async function api (url, opts) {
      const r = await fetch(url, { cache: 'no-store', ...opts })
      const text = await r.text()
      let data
      try { data = JSON.parse(text) } catch { data = { error: text } }
      if (!r.ok) throw new Error(data.error || ('HTTP ' + r.status))
      return data
    }

    function installStyles () {
      if (document.getElementById('pp-style')) return
      const el = document.createElement('style')
      el.id = 'pp-style'
      el.textContent = `
.pp { display: flex; flex-direction: column; gap: 14px; padding: 12px 2px 18px; font-size: 13px; }
.pp-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.pp-title { font-weight: 600; font-size: 14px; }
.pp-sub { color: var(--dsw-alias-label-tertiary, #888); font-size: 12px; line-height: 1.5; }
.pp-box { border: 1px solid var(--dsw-alias-border-l2, rgba(127,127,127,.2)); border-radius: 10px; padding: 10px 12px; }
.pp-list { max-height: 260px; overflow: auto; margin: 6px 0; }
.pp-row { display: flex; align-items: center; gap: 8px; padding: 5px 4px; border-radius: 6px; }
.pp-row:hover { background: var(--dsw-alias-interactive-bg-hover, rgba(127,127,127,.1)); }
.pp-name { flex: 1 1 auto; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.pp-meta { color: var(--dsw-alias-label-tertiary, #888); font-size: 11px; flex: 0 0 auto; }
.pp-btn { appearance: none; border: 1px solid var(--dsw-alias-border-l2, rgba(127,127,127,.25)); border-radius: 8px; padding: 6px 12px; font: inherit; font-size: 12px; cursor: pointer; background: var(--dsw-alias-interactive-bg-hover, rgba(127,127,127,.12)); color: inherit; }
.pp-btn:hover:not(:disabled) { background: var(--dsw-alias-interactive-bg-active, rgba(127,127,127,.22)); }
.pp-btn[data-primary="1"] { background: var(--dsw-alias-brand-primary, #4a7cff); border-color: transparent; color: #fff; }
.pp-btn:disabled { opacity: .5; cursor: default; }
.pp-row2 { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.pp-input { flex: 1 1 200px; min-width: 0; background: var(--dsw-alias-bg-layer-2, rgba(127,127,127,.08)); border: 1px solid var(--dsw-alias-border-l2, rgba(127,127,127,.25)); border-radius: 8px; padding: 6px 9px; color: inherit; font: inherit; font-size: 12px; }
.pp-status { margin-top: 4px; font-size: 12px; line-height: 1.6; white-space: pre-wrap; word-break: break-word; }
.pp-ok { color: var(--dsw-alias-state-success-primary, #2f9e63); }
.pp-err { color: var(--dsw-alias-state-error-primary, #d15353); }
.pp-tag { display: inline-block; padding: 0 6px; border-radius: 999px; font-size: 10px; border: 1px solid var(--dsw-alias-border-l2, rgba(127,127,127,.3)); color: var(--dsw-alias-label-tertiary, #888); }
.pp-link { color: var(--dsw-alias-brand-primary, #4a7cff); text-decoration: none; }
`
      document.head.appendChild(el)
    }

    function Card () {
      const [state, setState] = useState({ loading: true, plugins: [], exports: [], error: '' })
      const [selected, setSelected] = useState(() => new Set())
      const [busy, setBusy] = useState('')
      const [result, setResult] = useState(null)
      const [status, setStatus] = useState('')
      const [archives, setArchives] = useState([])
      const [archivePath, setArchivePath] = useState('')
      const [exportDir, setExportDir] = useState('')
      const [mode, setMode] = useState('merge')
      const [dryRun, setDryRun] = useState(true)
      const [allowExternal, setAllowExternal] = useState(false)
      const [archivePlugins, setArchivePlugins] = useState([])
      const [archiveSel, setArchiveSel] = useState(() => new Set())
      const [manageSel, setManageSel] = useState(() => new Set())

      async function load () {
        setState((s) => ({ ...s, loading: true, error: '' }))
        try {
          const data = await api(LIST_ROUTE)
          setState({ loading: false, plugins: data.plugins || [], exports: data.exports || [], error: '' })
          setArchives(data.archives || [])
          setArchivePath((old) => old || (data.archives && data.archives[0] && data.archives[0].path) || '')
          setExportDir((old) => old || data.defaultExportDir || '')
        } catch (e) {
          setState({ loading: false, plugins: [], exports: [], error: String(e.message || e) })
        }
      }
      useEffect(() => { load() }, [])

      function toggle (name) {
        setSelected((old) => {
          const next = new Set(old)
          if (next.has(name)) next.delete(name)
          else next.add(name)
          return next
        })
      }
      function selectAll (on) {
        setSelected(on ? new Set(state.plugins.map((p) => p.name)) : new Set())
      }

      async function doExport (all) {
        setBusy(all ? '导出全部' : '导出选中')
        setStatus('')
        setResult(null)
        try {
          const body = all ? { all: true, outputDir: exportDir } : { all: false, plugins: [...selected], outputDir: exportDir }
          const r = await api(EXPORT_ROUTE, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) })
          setResult(r)
          if (!r.dir) {
            setStatus(`已导出 ${r.count} 个插件，但后端仍是旧版本（未重启），文件写到了：${r.output}\n请重启 dsh web 后重新导出到：${exportDir}`)
          } else {
            setStatus(`已导出 ${r.count} 个插件到：${r.dir}\n${r.plugins.join('、')}`)
          }
          load()
        } catch (e) {
          setStatus('导出失败：' + String(e.message || e))
        } finally { setBusy('') }
      }

      async function loadArchive () {
        if (!archivePath) { setStatus('请选择压缩包'); return }
        setBusy('预览')
        try {
          const r = await api(ARCHIVE_ROUTE + '?path=' + encodeURIComponent(archivePath))
          const list = Array.isArray(r.plugins) ? r.plugins : []
          setArchivePlugins(list)
          setArchiveSel(new Set(list.map((p) => p.name)))
          setStatus(`压缩包内有 ${list.length} 个插件，已全选`)
        } catch (e) {
          setStatus('预览失败：' + String(e.message || e))
        } finally { setBusy('') }
      }

      function toggleArchive (name) {
        setArchiveSel((old) => {
          const next = new Set(old)
          if (next.has(name)) next.delete(name)
          else next.add(name)
          return next
        })
      }

      function toggleManage (name) {
        setManageSel((old) => {
          const next = new Set(old)
          if (next.has(name)) next.delete(name)
          else next.add(name)
          return next
        })
      }

      async function doRemove () {
        if (manageSel.size === 0) { setStatus('先勾选要移除的插件'); return }
        const names = [...manageSel]
        if (!window.confirm(`确认移除 ${names.length} 个插件？\n\n` + names.join('\n') + '\n\n会先备份 profile 配置。')) return
        setBusy('移除')
        setStatus('')
        try {
          const r = await api(REMOVE_ROUTE, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ plugins: names }) })
          setStatus(`已移除 ${r.actions.length} 个插件` + (r.backup ? `\n备份：${r.backup}` : '') +
            '\n' + r.actions.map((a) => `${a.plugin}${a.inPatch ? '（cordis.patch.yml 仍引用，需手工清理）' : ''}`).join('\n'))
          setManageSel(new Set())
          load()
        } catch (e) {
          setStatus('移除失败：' + String(e.message || e))
        } finally { setBusy('') }
      }

      async function doImport () {
        if (!archivePath) { setStatus('请选择或填写压缩包路径'); return }
        setBusy(dryRun ? '预演' : '导入')
        setStatus('')
        setResult(null)
        try {
          const r = await api(IMPORT_ROUTE, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ archive: archivePath, mode, dryRun, allowExternal, plugins: [...archiveSel] }) })
          setResult(r)
          setStatus((dryRun ? '预演完成' : '导入完成') + (r.backup ? '\n备份：' + r.backup : '') + '\n' + r.actions.map((a) => `${a.action}：${a.plugin}`).join('\n'))
          if (!dryRun) load()
        } catch (e) {
          setStatus('导入失败：' + String(e.message || e))
        } finally { setBusy('') }
      }

      const total = state.plugins.length
      const selCount = selected.size

      return h('div', { className: 'pp' },
        h('div', { className: 'pp-head' },
          h('div', null,
            h('div', { className: 'pp-title' }, '插件打包器'),
            h('div', { className: 'pp-sub' }, '导出全部或选中的插件为 ZIP；也可以从 ZIP 导入（自动备份）。数据来自本机 DSH profile。')
          ),
          h('button', { className: 'pp-btn', onClick: load, disabled: !!busy }, '刷新')
        ),
        state.error ? h('div', { className: 'pp-status pp-err' }, '读取失败：' + state.error) : null,
        h('div', { className: 'pp-box' },
          h('div', { className: 'pp-row2' },
            h('span', { className: 'pp-sub' }, `共 ${total} 个插件，已选 ${selCount} 个`),
            h('button', { className: 'pp-btn', onClick: () => selectAll(true) }, '全选'),
            h('button', { className: 'pp-btn', onClick: () => selectAll(false) }, '清空'),
            h('button', { className: 'pp-btn', 'data-primary': '1', onClick: () => doExport(true), disabled: !!busy || state.loading }, busy === '导出全部' ? '导出中…' : '导出全部'),
            h('button', { className: 'pp-btn', onClick: () => doExport(false), disabled: !!busy || selCount === 0 }, busy === '导出选中' ? '导出中…' : `导出选中 (${selCount})`)
          ),
          h('div', { className: 'pp-list' },
            state.loading ? h('div', { className: 'pp-sub' }, '加载中…')
              : state.plugins.length === 0 ? h('div', { className: 'pp-sub' }, '没有可导出的插件')
                : state.plugins.map((p) => h('label', { className: 'pp-row', key: p.name },
                  h('input', { type: 'checkbox', checked: selected.has(p.name), onChange: () => toggle(p.name) }),
                  h('span', { className: 'pp-name' }, p.name),
                  h('span', { className: 'pp-tag' }, p.kind === 'linked' ? '本地链接' : 'profile 包'),
                  h('span', { className: 'pp-tag' }, p.wasBundle ? 'bundle' : '依赖'),
                  h('span', { className: 'pp-meta' }, p.version ? 'v' + p.version + ' · ' : ''),
                  h('span', { className: 'pp-meta' }, fmtBytes(p.size))
                ))
          ),
          h('div', { className: 'pp-row2', style: { marginTop: 8 } },
            h('span', { className: 'pp-sub' }, '导出目录'),
            h('input', {
              className: 'pp-input',
              value: exportDir,
              placeholder: '/storage/emulated/0/DEH/插件备份',
              onChange: (e) => setExportDir(e.target.value)
            })
          ),
          state.exports.length ? h('div', { className: 'pp-sub' }, '最近导出：' + state.exports.slice(0, 5).map((x) => x.name).join('、')) : null
        ),
        result && result.output ? h('div', { className: 'pp-box' },
          h('div', { className: 'pp-row2' },
            h('span', { className: 'pp-sub' }, `已导出至文件夹：${result.output}（${fmtBytes(result.size)}）`),
            h('button', { className: 'pp-btn', onClick: () => copyText(result.output) }, '复制路径')
          )
        ) : null,
        h('div', { className: 'pp-box' },
          h('div', { className: 'pp-title', style: { marginBottom: 8 } }, '从压缩包导入'),
          h('div', { className: 'pp-sub' }, '从下面选择已有 ZIP，或手动填写绝对路径（不调用系统文件选择器，避免部分设备 WebView 上传失效）'),
          h('div', { className: 'pp-row2' },
            h('select', { className: 'pp-input', value: archivePath, onChange: (e) => setArchivePath(e.target.value) },
              h('option', { value: '' }, '（选择压缩包）'),
              (archives || []).map((a) => h('option', { value: a.path, key: a.path }, `${a.name}（${fmtBytes(a.size)}）`))
            ),
            h('button', { className: 'pp-btn', onClick: load }, '刷新列表')
          ),
          h('div', { className: 'pp-row2' },
            h('input', {
              className: 'pp-input',
              value: archivePath,
              placeholder: '或填写 ZIP 绝对路径，如 /storage/emulated/0/Download/x.zip',
              onChange: (e) => setArchivePath(e.target.value)
            })
          ),
          h('div', { className: 'pp-row2' },
            h('select', { className: 'pp-input', value: mode, onChange: (e) => setMode(e.target.value) },
              h('option', { value: 'merge' }, 'merge（合并覆盖）'),
              h('option', { value: 'replace' }, 'replace（先删同名插件）')
            )
          ),
          h('div', { className: 'pp-row2' },
            h('button', { className: 'pp-btn', onClick: loadArchive, disabled: !!busy || !archivePath }, busy === '预览' ? '读取中…' : '预览内容（可多选）'),
            h('span', { className: 'pp-sub' }, archivePlugins.length ? `已加载 ${archivePlugins.length} 个，已选 ${archiveSel.size}` : '')
          ),
          archivePlugins.length ? h('div', { className: 'pp-list', style: { maxHeight: '180px' } },
            archivePlugins.map((p) => h('label', { className: 'pp-row', key: 'a-' + p.name },
              h('input', { type: 'checkbox', checked: archiveSel.has(p.name), onChange: () => toggleArchive(p.name) }),
              h('span', { className: 'pp-name' }, p.name),
              h('span', { className: 'pp-tag' }, p.wasBundle ? 'bundle' : '依赖'),
              h('span', { className: 'pp-meta' }, (p.version ? 'v' + p.version + ' · ' : '') + fmtBytes(p.size))
            ))
          ) : null,
          h('div', { className: 'pp-row2', style: { marginTop: 8 } },
            h('label', { className: 'pp-sub' }, h('input', { type: 'checkbox', checked: dryRun, onChange: (e) => setDryRun(e.target.checked) }), ' 预演（不写入）'),
            h('label', { className: 'pp-sub' }, h('input', { type: 'checkbox', checked: allowExternal, onChange: (e) => setAllowExternal(e.target.checked) }), ' 恢复本地 link 插件到原路径'),
            h('button', { className: 'pp-btn', 'data-primary': '1', onClick: doImport, disabled: !!busy || !archivePath }, busy === '预演' ? '预演中…' : busy === '导入' ? '导入中…' : (dryRun ? '预演导入' : '正式导入'))
          )
        ),
        h('div', { className: 'pp-box' },
          h('div', { className: 'pp-title', style: { marginBottom: 8 } }, '管理已安装插件'),
          h('div', { className: 'pp-sub' }, '勾选后移除：先备份 profile 配置，再删 node_modules 目录与 package.json 的依赖/bundles 条目'),
          h('div', { className: 'pp-list' },
            state.plugins.length === 0 ? h('div', { className: 'pp-sub' }, '没有已安装插件')
              : state.plugins.map((p) => h('label', { className: 'pp-row', key: 'm-' + p.name },
                h('input', { type: 'checkbox', checked: manageSel.has(p.name), onChange: () => toggleManage(p.name) }),
                h('span', { className: 'pp-name' }, p.name),
                h('span', { className: 'pp-tag' }, p.kind === 'linked' ? '本地链接' : 'profile 包')
              ))
          ),
          h('div', { className: 'pp-row2', style: { marginTop: 8 } },
            h('button', { className: 'pp-btn', onClick: () => setManageSel(new Set(state.plugins.map((p) => p.name))) }, '全选'),
            h('button', { className: 'pp-btn', onClick: () => setManageSel(new Set()) }, '清空'),
            h('button', { className: 'pp-btn', 'data-primary': '1', onClick: doRemove, disabled: !!busy || manageSel.size === 0 }, busy === '移除' ? '移除中…' : `移除选中 (${manageSel.size})`)
          )
        ),
        status ? h('div', { className: 'pp-status ' + (status.indexOf('失败') >= 0 ? 'pp-err' : 'pp-ok') }, status) : null
      )
    }

    function apply (ctx) {
      try { installStyles() } catch (e) { /* 样式失败不影响注册 */ }

      // 顶层设置页：用 slots.inject 等待槽位就绪后再注册（与官方插件一致）。
      // 直接 register 未声明的槽位会在 web boot 时抛错，导致整个客户端启动失败。
      try {
        ctx.effect(() => ctx.slots.inject('settings.section', () => ctx.slots.register({
          name: 'settings.section',
          id: 'plugin-packer',
          order: 60,
          label: () => '插件打包',
          inject: () => ({})
        }, Card)), 'dsh-plugin-packer: settings section')
      } catch (e) {
        console.warn('[dsh-plugin-packer] settings.section 注册失败', e)
      }

      // 若部署里有「插件」分区，也把同一张卡片挂到本插件的 bundle 配置页。
      try {
        ctx.effect(() => ctx.slots.inject('plugins.bundle.config', () => ctx.slots.register({
          name: 'plugins.bundle.config',
          key: BUNDLE
        }, Card)), 'dsh-plugin-packer: settings card')
      } catch (e) {
        console.warn('[dsh-plugin-packer] plugins.bundle.config 注册失败', e)
      }
    }

    exports.apply = apply
    exports.inject = ['slots']
    exports.Card = Card
    return module.exports
  }
})
