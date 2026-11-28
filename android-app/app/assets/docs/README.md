# AI 文档中心

> **给 AI 看的操作手册**。所有文档都在这个文件夹，不要和其他文件混。

## 文档索引

| 文件 | 内容 | 什么时候看 |
|---|---|---|
| **01-localbridge.md** | LocalBridge 24 个端点（含 proot-run） | 要操作文件、跑命令、调 API 时 |
| **02-phone-tools.md** | 14 个手机能力命令 | 要看屏幕、听声音、点屏幕时 |
| **03-liveshare.md** | 会话共享 | 要开分享或排障时 |
| **04-adb.md** | OTG ADB 控制另一台手机 | 要调试另一台设备时 |
| **05-troubleshooting.md** | 故障排查 + 日志位置 | 出问题时 |

## 三个最重要的入口

```bash
# 1. 在 proot 里执行命令（操作 /root/.dsh 的唯一方式）
curl -s "http://127.0.0.1:38620/proot-run?token=$TOKEN&cmd=<URL编码的命令>"

# 2. 手机能力（截屏/点击/录音）
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh <命令>

# 3. OTG ADB（控制另一台手机）
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh <命令>
```

## TOKEN 从哪来

```bash
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token)
```

## 常见坑（新手 AI 必看）

1. **`adb shell` 看不到 `/root/.dsh`** → 那是 proot 内部，必须用 `/proot-run`
2. **读 `.zstd` 会话文件必须用 `zstd -dc`** → Node 的 `zstdDecompressSync` 只解第一帧
3. **模式不是 header 字段** → 是 `agent-preset/selected` 事件
4. **改完插件必须清 WebView 缓存** → 否则前端跑旧代码
5. **`build.sh` 用 `app/assets/`** → 不是 `src/main/assets/`
6. **`PRIVATE=1` 时用 `AndroidManifest-private.xml`** → 不是 `AndroidManifest.xml`

## 相关文件

| 文件 | 说明 |
|---|---|
| `/storage/emulated/0/DEH/AGENTS.md` | 工作区指令（指向本文件夹） |
| `/storage/emulated/0/DEH/PHONE-MANUAL.md` | 手机能力原始手册（较旧版） |
| `/storage/emulated/0/DEH/LIVESHARE.md` | LiveShare 说明（原始版） |
