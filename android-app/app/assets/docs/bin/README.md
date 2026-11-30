# docs/bin —— AI 能直接调的脚本（全部内置在 APK 里）

| 脚本 | 管什么 | 典型调用 |
|---|---|---|
| `phone-tools.sh` | 手机看/听/动/输入 | `phone-tools.sh shot`、`observe 5 2`、`click "发送"` |
| `browse.sh` | AI 浏览器（隐藏 WebView） | `browse.sh open <url>` → `observe` → `click e5`；`ua desktop` 切桌面 UA；`ui` 调前台展示 |
| `bridge.sh` | LocalBridge 全部端点 | `proot "ls /root/.dsh"`、`current`、`dom`、`input tap` |
| `shizuku.sh` | Shizuku（shell 权限） | `shizuku.sh status`、`shizuku.sh "am start -n ..."` |
| `dhizuku.sh` | Dhizuku（DeviceOwner） | `dhizuku.sh status`、`dhizuku.sh "settings get ..."` |
| `otg-adb.sh` | OTG 控制另一台手机 | `otg-adb.sh list`、`connect`、`shell` |
| `liveshare-remote.sh` | 会话分享远控开关 | `on 30`、`off`、`status` |

全部脚本：`bash /storage/emulated/0/DEH/docs/bin/<名字> help` 看详细用法。

## AI 浏览器：UA 切换与前台展示（v3.0 新增）

```bash
browse.sh ua desktop                    # 切桌面 UA（微信网页版、部分只认电脑端的站）
browse.sh open "https://wx.qq.com" desktop   # 打开时顺带切
browse.sh ua mobile                     # 切回手机 UA（默认）
browse.sh ui                            # 把浏览器调到前台，让用户看到 AI 在浏览什么
```

- UA 会持久化（重启 App 后保持上次选择）
- `ui` 展示页与 API 操作的是**同一个 WebView**：看的同时 `observe`/`click` 照样生效
- 只认桌面端的站点（如微信网页版）必须 `ua desktop` 后才不会提示"请用电脑浏览器打开"

## 选择建议

- 要"看屏幕/点屏幕/输入中文" → `phone-tools.sh`
- 要"开网页/点网页元素/抓包" → `browse.sh`
- 要"在容器里操作 DSH/装插件/读日志" → `bridge.sh proot`
- 要"改系统设置/装系统应用" → `dhizuku.sh`；一般 shell 命令 → `shizuku.sh`
- 要"控制另一台手机" → `otg-adb.sh`
- 要"给共享会话开完全权限" → `liveshare-remote.sh on`

## 前提

- App 前台运行（LocalBridge 在 127.0.0.1:38620）
- Shizuku 已授权（Dhizuku 需 DeviceOwner）
- 内录/转写需在设置里开「内录授权」
