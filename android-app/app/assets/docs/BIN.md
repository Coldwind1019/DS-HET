# docs/bin —— AI 能直接调的脚本（全部内置在 APK 里）

| 脚本 | 管什么 | 典型调用 |
|---|---|---|
| `phone-tools.sh` | 手机看/听/动/输入 | `phone-tools.sh shot`、`observe 5 2`、`click "发送"` |
| `browse.sh` | AI 浏览器（隐藏 WebView） | `browse.sh open <url>` → `observe` → `click e5` |
| `bridge.sh` | LocalBridge 全部端点 | `proot "ls /root/.dsh"`、`current`、`dom`、`input tap` |
| `shizuku.sh` | Shizuku（shell 权限） | `shizuku.sh status`、`shizuku.sh "am start -n ..."` |
| `dhizuku.sh` | Dhizuku（DeviceOwner） | `dhizuku.sh status`、`dhizuku.sh "settings get ..."` |
| `otg-adb.sh` | OTG 控制另一台手机 | `otg-adb.sh list`、`connect`、`shell` |
| `liveshare-remote.sh` | 会话分享远控开关 | `on 30`、`off`、`status` |

全部脚本：`bash /storage/emulated/0/DEH/docs/bin/<名字> help` 看详细用法。

## 选择建议

- 要"看屏幕/点屏幕/输入中文" → `phone-tools.sh`
- 要"开网页/点网页元素/抓包" → `browse.sh`
- 要"在容器里操作 DSH/装插件/读日志" → `bridge.sh proot`
- 要"改系统设置/装系统应用" → `dhizuku.sh`；一般 shell 命令 → `shizuku.sh`
- 要"控制另一台手机" → `otg-adb.sh`
- 要"给共享会话开完全权限" → `liveshare-remote.sh on 30`

## 前提

- App 前台运行（LocalBridge 在 127.0.0.1:38620）
- Shizuku 已授权（Dhizuku 需 DeviceOwner）
- 内录/转写需在设置里开「内录授权」
