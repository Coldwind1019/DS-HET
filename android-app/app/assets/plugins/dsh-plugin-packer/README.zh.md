# dsh-plugin-packer —— DSH 插件导入/导出插件

把当前 DSH profile 里的插件打包成 **ZIP**（支持全量或单独选择），也可以从 ZIP 导入，导入前自动备份。


## 图形界面（设置 → 插件打包）
插件会注册一个**顶层设置页**（不依赖「插件」分区是否存在）：

- 打开「设置」，左侧导航最后出现「插件打包」：
  - 勾选插件 / 全选 / 清空；「导出全部」或「导出选中 N 个」
  - 生成后直接写入「导出目录」（默认 `/storage/emulated/0/DEH/插件备份`，可在页面里改），不再走浏览器下载
  - 结果区显示完整路径，可一键「复制路径」
  - 「从压缩包导入」：选本地 ZIP → 选 merge/replace → 可勾选「预演」→ 导入（自动备份）
  - 最近导出列表、失败原因都会显示在页面上
- 后端接口（本地，同源）：
  `GET /plugin-packer/list`、`POST /plugin-packer/export`、`POST /plugin-packer/import`、`POST /plugin-packer/upload`、`GET /plugin-packer/download`
- 客户端插件在 `dsh web` 启动时组合：**改完或新装后需重启 `dsh web`**，再刷新页面；浏览器有强缓存时用强制刷新。



## 单独安装（分发包）
```sh
unzip dsh-plugin-packer-1.0.0.zip
cd dsh-plugin-packer
sh install.sh web      # 默认 profile 是 web
# 重启 dsh web
```
卸载：
```sh
cd dsh-plugin-packer && sh uninstall.sh web
```
安装脚本会：备份 profile 的 package.json → 写入 `link:` 依赖 → 追加 bundles → 建立 `node_modules/@local/dsh-plugin-packer` 软链。
手动安装也可按上面三步自行编辑 JSON。

## 上传失效的恢复
若在某台设备上点过旧版插件的「选择文件」后，会话里的附件上传按钮也没反应：
关闭 DSH 页面并重启 DSH App（或重启 WebView）即可恢复。旧版插件触发了 Android WebView 的文件选择器缺陷，
1.0.1 起插件不再使用 `<input type=file>`，不会再影响上传。

## 故障恢复（重要）
若安装后 `dsh web` 启动报 `web boot: ... entry did not activate @local/dsh-plugin-packer`，
说明浏览器端插件在启动阶段抛错。处理：

```sh
# 1) 立即恢复：把插件从 profile bundles 移除
python3 - <<'EOF'
import json
p='/root/.dsh/profiles/web/package.json'
d=json.load(open(p))
b=d['dsh']['profile']['bundles']
b[:] = [x for x in b if x != '@local/dsh-plugin-packer']
json.dump(d, open(p,'w'), ensure_ascii=False, indent=2)
EOF
# 2) 重启 dsh web
```

当前版本已把 `settings.section` 的注册改为 `ctx.slots.inject(...)`（等待槽位声明后再注册），
并给注册加了 try/catch 兜底：即使注册失败也不会再拖垮整个 web boot。

## 工具
- `plugin_list`：列出可打包插件（名称/版本/来源/大小/是否 bundle）
- `plugin_export`：
  - `all: true`（默认）导出全部插件
  - `plugins: ["dsh-media-gen", ...]` 单独选择
  - `output`：输出路径；默认 `~/.dsh/plugin-packer/exports/dsh-plugins-<profile>-<时间>.zip`
  - 包内容：`manifest.json`、`profile/package.json`、`cordis.yml`、`cordis.patch.yml`、插件目录、`$DSH_HOME/*.config.json`
- `plugin_import`：
  - `archive`：ZIP 路径
  - `mode: merge|replace`（默认 merge）
  - `dryRun: true` 可预演
  - 导入前备份到 `~/.dsh/plugin-packer/backups/<时间>-<profile>/`

## 安全约定
- 只处理非 `@deepseek-ai/*` 的第三方/本地插件
- ZIP 解压做路径穿越校验（拒绝 `..`、绝对路径）
- 导入默认装进 profile 的 `node_modules`，不会写 profile 之外；除非显式 `allowExternal` 且压缩包记录的是本地 link 插件
- 所有写操作前有备份；`replace` 才会先删同名插件目录

## 使用示例
```text
导出全部插件
plugin_export(all=true)
只导出两个插件
plugin_export(all=false, plugins=["dsh-media-gen","dsh-disk-doctor"])
导入（先预演）
plugin_import(archive="/root/.dsh/plugin-packer/exports/dsh-plugins-web-20261030-120000.zip", dryRun=true)
导入（正式）
plugin_import(archive="...zip", mode="merge")
```
