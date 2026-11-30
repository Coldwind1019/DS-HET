## 📚 AI 文档中心（**先看这个**）

全部手册在 `/storage/emulated/0/DEH/docs/`：

| 文件 | 内容 |
|---|---|
| `README.md` | 索引 + 常见坑 |
| `01-localbridge.md` | **28 个 HTTP 端点**（含 `/proot-run`、`/browse/*`、`/diag/*`） |
| `02-phone-tools.md` | **14 个手机命令**（看/听/动/输入/数据） |
| `03-liveshare.md` | 会话分享：两档权限 + login/viewer/relay 排障 |
| `04-adb.md` | OTG ADB 控制另一台手机 |
| `05-troubleshooting.md` | 故障排查 + 日志位置 |
| `AI-BROWSER.md` | AI 浏览器语义句柄与端点 |
| `KERNEL-DEPLOY.md` | 内核按需部署与自愈 |
| `PHONE-MANUAL.md` | 手机能力超详细手册 |
| `PHONE-TOOLS.md` | phone-tools 命令速查 |
| `LIVESHARE.md` | 分享端到端说明（含「完全权限（远控）」档） |

**四个最重要的入口**：
1. `/proot-run` — 操作 `/root/.dsh` 的唯一方式（容器内命令）
2. `phone-tools.sh` — 手机能力（看/听/动）
3. `otg-adb.sh` — OTG 控制另一台手机
4. `/browse/*` — AI 浏览器（打开网页 + 语义句柄 + 抓包）

---

# 工作区说明（DeepSeek Harness）

## 手机能力（phone-tools.sh）—— AI 可以直接看/听/动这台手机

前提：DSH App 前台运行（LocalBridge 127.0.0.1:38620）+ Shizuku 已授权；内录/转写需先在设置里「开启内录授权」。

**超详细手册：`/storage/emulated/0/DEH/docs/PHONE-MANUAL.md`，遇到不会的先去查它。**

所有命令（返回 JSON）：
```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh <命令> [参数]
```

### 看
- `shot` → 截屏 PNG 路径（随后用 read_image 读图）
- `see N [fps]` → 屏幕捕获连续 N 秒 → see-on-phone 算法拼图（每张独立 JPEG，用 read_image 逐张看）
- `see-node N [fps]` → 备选链路：App 只采集帧 → 容器 Node 跑 see-now 原版
- `ui` → 读当前界面 UI 树（文本/坐标/clickable）

### 听（召唤式，时长自己定）
- `asr N` → 内录 N 秒系统声音并离线中文转写 → `{"text":"..."}`
- `asrlive N` → 实时增量：逐段 `{"segs":[{"t":毫秒,"text":"..."}]}`
- `listen N` → 仅内录 WAV 路径（不转写）

### 组合（推荐）
- `observe N [fps]` → 一次拿到「音频转写 + 画面拼图 + UI 树」，并行采集、时间对齐

### 动
- `click "文本"` / `click X Y` → 点击（文本找无障碍节点，坐标直接点）
- `type "文本"` → 输入（仅 ASCII；中文用 ime）
- `swipe x1 y1 x2 y2 [ms]` → 滑动
- 微信/银行等防无障碍 App：`shot` 看图 → `click X Y` 坐标操作

### 中文输入（内置 ADBKeyboard）
- `ime on` → 切到内置输入法
- `ime text "要输入的中文"` → 广播输入到当前焦点输入框
- `ime off` → 切回搜狗输入法

### 数据
- `usage [小时]` → 最近 N 小时 App 使用时长排行（需「使用情况访问」权限）

### 底层
- `shell "任意命令"` → Shizuku shell（am start / pm install / settings put 等）
- `help` → 完整用法

## AI 浏览器（browse.sh）—— AI 可以真的开网页、点、抓包

```bash
bash /storage/emulated/0/DEH/docs/bin/browse.sh open "https://example.com"
bash /storage/emulated/0/DEH/docs/bin/browse.sh observe   # 拿 [e1..eN] 句柄 + 文本
bash /storage/emulated/0/DEH/docs/bin/browse.sh click e5
bash /storage/emulated/0/DEH/docs/bin/browse.sh fill e3 "文本"
bash /storage/emulated/0/DEH/docs/bin/browse.sh eval "document.title"
bash /storage/emulated/0/DEH/docs/bin/browse.sh net
```

> **UA 切换与前台展示（v3.0 新增）**
> ```bash
> bash /storage/emulated/0/DEH/docs/bin/browse.sh ua desktop        # 切桌面 UA（微信网页版等只认电脑端的站）
> bash /storage/emulated/0/DEH/docs/bin/browse.sh open "https://wx.qq.com" desktop   # 打开时顺带切 UA
> bash /storage/emulated/0/DEH/docs/bin/browse.sh ua mobile         # 切回手机 UA（默认）
> bash /storage/emulated/0/DEH/docs/bin/browse.sh ui                # 把浏览器调到前台，让用户看到 AI 在浏览什么
> ```
> UA 会记住（重启后保持）。`ui` 展示页可以边看边操作，`observe` 拿到的句柄对同一个 WebView 生效。

流程：`open` → `observe` 拿句柄 → `click`/`fill` 操作 → 再 `observe` 确认。细节见 `docs/AI-BROWSER.md`。

## LocalBridge 端点（bridge.sh）

```bash
bash /storage/emulated/0/DEH/docs/bin/bridge.sh proot "ls /root/.dsh"   # 容器内命令（操作 DSH 的唯一方式）
bash /storage/emulated/0/DEH/docs/bin/bridge.sh run "getprop ro.product.model"
bash /storage/emulated/0/DEH/docs/bin/bridge.sh status|cookie|diag|dsh-token
bash /storage/emulated/0/DEH/docs/bin/bridge.sh current|weburl          # 当前 WebView URL / 远程可用地址
bash /storage/emulated/0/DEH/docs/bin/bridge.sh dom [since]             # DOM 变化长轮询
bash /storage/emulated/0/DEH/docs/bin/bridge.sh ls                      # 读 WebView localStorage
bash /storage/emulated/0/DEH/docs/bin/bridge.sh input tap 540 1200      # input tap|swipe|text|key
bash /storage/emulated/0/DEH/docs/bin/bridge.sh open /sdcard/a.txt
```

28 个端点全表见 `docs/01-localbridge.md`；脚本清单见 `docs/bin/README.md`。

## 会话分享（LiveShare）

- 三档：`仅可查看` / `工作区内修改` / **`完全权限（远控）`**
- 前两档：观众只能读 + 发消息；第三档：观众可执行全部工具（shell/文件/ADB/手机控制）
- **第三档等于交出设备控制权**：只发给可信设备，用完在「管理分享」里停止，或调用 `remote_disable`
- 分享面板在会话页顶部「分享」；relay 默认 `http://本机IP:38700`
- 命令行开关（等价于面板切档）：`bash /storage/emulated/0/DEH/docs/bin/liveshare-remote.sh on 30 | off | status`
- 排障见 `docs/03-liveshare.md`、`docs/LIVESHARE.md`

## 系统权限（shizuku.sh / dhizuku.sh）

两级：**Shizuku = shell 权限**（点击/启动/装包/系统信息），**Dhizuku = DeviceOwner/系统级**（改系统设置、禁用系统应用、Shizuku 被拒的操作）。

```bash
bash /storage/emulated/0/DEH/docs/bin/shizuku.sh status
bash /storage/emulated/0/DEH/docs/bin/shizuku.sh "am start -n com.tencent.mm/.ui.LauncherUI"
bash /storage/emulated/0/DEH/docs/bin/dhizuku.sh status
bash /storage/emulated/0/DEH/docs/bin/dhizuku.sh "settings get global airplane_mode_on"
```

选型与排障见 `docs/06-shizuku-dhizuku.md`；`phone-tools.sh` 的 shell/click/type/swipe 内部走 Shizuku。

## OTG ADB（通过 USB 调试其他手机）

```bash
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh list                          # 列出 USB 设备（含 adb 标记）
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh connect /dev/bus/usb/001/002  # 连接指定 ADB 设备
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh shell "getprop ro.product.model"
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh install /sdcard/app.apk
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh push /sdcard/a.txt /sdcard/a.txt
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh pull /sdcard/shot.png /sdcard/shot.png
```

返回 JSON：`{"ok":true,"output":"...","exit":0}` 或 `{"error":"..."}`；需 App 前台运行（LocalBridge 在 127.0.0.1:38620）。
