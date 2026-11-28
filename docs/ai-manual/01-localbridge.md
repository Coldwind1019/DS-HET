# 01 · LocalBridge 端点手册

> **给 AI 的完整接口文档**。LocalBridge 是 App 内置的本地 HTTP 服务，默认监听 `127.0.0.1:38620`，所有请求需带 `?token=<TOKEN>`。
>
> **TOKEN 来源**：`/storage/emulated/0/DEH/.shizuku-token`，或 `phone-tools.sh` 里读的那个文件。
>
> **前提**：App 必须在前台运行（`LocalBridge` 随 App 启动）。

---

## 目录

| 分类 | 端点 |
|---|---|
| 基础 | `/token` · `/status` · `/current` · `/weburl` · `/ls` · `/open` |
| proot | **`/proot-run`** |
| 系统 shell | `/run` · `/dhizuku` · `/dhizuku-run` |
| 诊断 | `/diag/cookie` |
| 屏幕 | `/screen.jpg` · `/phone/image` |
| 输入 | `/input` |
| DOM | `/dom` |
| ADB | `/adb/list` · `/adb/connect` · `/adb/tcpip` · `/adb/shell` · `/adb/install` · `/adb/push` · `/adb/pull` |

---

## 基础端点

### `GET /token`

**作用**：返回当前 DSH 的访问 token。

**参数**：无（除 `?token=` 鉴权）

**返回**：
```json
{ "token": "rrrAVwUbZzlsD637kOtXps8zB0XvpnJhHow2aZ6Fwi0" }
```

**示例**：
```bash
curl -s "http://127.0.0.1:38620/token?token=$TOKEN"
```

**注意**：这个 token 每次 DSH 重启都会变，别缓存。

---

### `GET /status`

**作用**：查询 DSH 运行状态。

**返回**：
```json
{ "running": true, "url": "http://127.0.0.1:38600/?token=..." }
```

---

### `GET /current`

**作用**：返回当前 WebView 正在显示的 URL。

**返回**：
```json
{ "url": "http://127.0.0.1:38600/?token=..." }
```

---

### `GET /weburl`

**作用**：从 DSH 的 HTML 里解析出带 token 的完整访问地址（比 `/token` 更直接）。

**返回**：
```json
{ "url": "http://127.0.0.1:38600/?token=..." }
```

**示例**：
```bash
URL=$(curl -s "http://127.0.0.1:38620/weburl?token=$TOKEN" | python3 -c "import sys,json;print(json.load(sys.stdin)['url'])")
```

---

### `GET /ls?path=<路径>`

**作用**：列出目录内容。

**参数**：`path` — 绝对路径

**返回**：
```json
{ "entries": [{ "name": "a.txt", "dir": false, "size": 123 }, ...] }
```

---

### `GET /open?path=<路径>`

**作用**：用系统默认程序打开文件。

**参数**：`path` — 绝对路径

---

## proot 端点（最重要）

### `GET /proot-run?cmd=<命令>`

**作用**：在 **proot（Android 内的 Linux 容器）里**执行命令，返回 stdout+stderr。

**这是操作 `/root/.dsh/` 的唯一入口**——普通 `adb shell` 看不到 proot 里的 `/root`。

**参数**：
| 参数 | 说明 |
|---|---|
| `cmd` | 要执行的 shell 命令（**必须 URL 编码**） |

**返回**：
```json
{ "output": "命令的完整输出（合并 stdout 和 stderr）" }
```

**超时**：120 秒

**示例 1 — 列会话目录**：
```bash
python3 -c "
import urllib.parse, subprocess
cmd = 'ls /root/.dsh/sessions/'
url = 'http://127.0.0.1:38620/proot-run?token=TOKEN&cmd=' + urllib.parse.quote(cmd)
print(subprocess.run(['curl','-s','--max-time','30',url],capture_output=True,text=True).stdout)
"
```

**示例 2 — 读会话 header**：
```bash
# 注意：必须用 zstd -dc（多帧），不能用 node 的 zstdDecompressSync
cmd='zstd -dc /root/.dsh/sessions/<slug>/<sessionId>/session.v4.jsonl.zstd | head -1'
```

**示例 3 — 检查插件文件**：
```bash
cmd='grep -c "search" /usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-deepseek-chat-import/lib/client.js'
```

**坑**：
- **命令里不能有未转义的双引号**（会被 shell 吞掉）→ 用单引号包整个参数
- **输出超过约 1 MB 会被截断** → 大文件用 `head`/`tail`/`grep`
- **`$` 变量在 Java 侧会展开** → 用 `\$` 转义，或者直接写死路径

---

## 系统 shell 端点

### `GET /run?cmd=<命令>`

**作用**：通过 **Shizuku** 在 Android 系统 shell 里执行命令（**不是 proot**）。

**参数**：`cmd` — 命令（URL 编码）

**返回**：
```json
{ "output": "命令输出" }
```

**超时**：60 秒

**和 `/proot-run` 的区别**：
| | `/run` | `/proot-run` |
|---|---|---|
| 执行环境 | Android 系统 shell | proot 里的 Ubuntu |
| 能看 `/root/.dsh` | ❌ | ✅ |
| 能看 `/sdcard` | ✅ | ✅ |
| 能跑 node | ❌ | ✅ |
| 需要 | Shizuku | App 运行 |

**示例**：
```bash
# 看 App 是否在前台
cmd='dumpsys activity activities | grep -i topActivity'
```

---

### `GET /dhizuku?cmd=<命令>` / `GET /dhizuku-run?cmd=<命令>`

**作用**：通过 **Dhizuku**（设备所有者权限）执行命令，权限比 Shizuku 更高。

**参数**：`cmd`

**返回**：同 `/run`

**注意**：需要先授予 Dhizuku 权限，否则报错。

---

## 诊断端点

### `GET /diag/cookie`

**作用**：读取 WebView 的 cookie（**调试用**）。拿到后可以用 curl 直接测 DSH 的 API（绕过 401）。

**返回**：
```json
{ "cookie": "dsh-auth-xxx=v1.eyJ2ZXJzaW9uIjox..." }
```

**典型用法**：复现浏览器行为
```bash
COOKIE=$(curl -s "http://127.0.0.1:38620/diag/cookie?token=$TOKEN" | python3 -c "import sys,json;print(json.load(sys.stdin)['cookie'])")
curl -s -H "cookie: $COOKIE" "http://127.0.0.1:38600/api/..."
```

---

## 屏幕端点

### `GET /screen.jpg`

**作用**：返回当前屏幕的 JPEG 截图（二进制流）。

**返回**：`Content-Type: image/jpeg` 的**原始图片数据**（不是 JSON）

**示例**：
```bash
curl -s "http://127.0.0.1:38620/screen.jpg?token=$TOKEN" -o /tmp/shot.jpg
# 然后用 read_image 看 /tmp/shot.jpg
```

**注意**：需要用 `read_image` 工具查看，不是 `read`。

---

### `GET /phone/image?path=<路径>`

**作用**：返回 `/storage/emulated/0/DEH/.phone/` 目录下的图片（安全限制，只允许这个目录）。

**参数**：`path` — 必须以 `/storage/emulated/0/DEH/.phone/` 开头

**返回**：`image/jpeg` 或 `image/png`

---

## 输入端点

### `POST /input`

**作用**：向当前界面注入输入事件（点击、滑动、文本）。

**参数**（JSON body）：
```json
{ "type": "tap", "x": 360, "y": 800 }
{ "type": "swipe", "x1": 100, "y1": 500, "x2": 100, "y2": 1200, "ms": 300 }
{ "type": "text", "text": "hello" }
```

**返回**：
```json
{ "ok": true }
```

**注意**：`text` 只能输入 ASCII；中文要用 `/phone/ui/type`（见 02 文档）或 `ime` 命令。

---

## DOM 端点

### `GET /dom`

**作用**：读取当前 WebView 的 DOM 结构（**调试用**，能看 React 组件树）。

**返回**：
```json
{ "html": "<div>...</div>" }
```

**注意**：返回可能很大（几百 KB），建议只看 `grep` 结果。

---

## ADB 端点（OTG 调试另一台手机）

> 这套端点让**本机去控制另一台手机**（通过 USB OTG 线）。
> 前提：另一台手机开了 USB 调试，且本机 OTG 授权成功。

### `GET /adb/list`

**作用**：列出已连接的 USB 设备。

**返回**：
```json
{ "devices": [{ "path": "/dev/bus/usb/001/002", "adb": true }] }
```

---

### `GET /adb/connect?dev=<设备路径>`

**作用**：连接指定 USB 设备。

**参数**：`dev` — 如 `/dev/bus/usb/001/002`

**返回**：
```json
{ "ok": true, "output": "connected" }
```

---

### `GET /adb/tcpip?dev=<设备路径>`

**作用**：把另一台手机切到无线 ADB 模式。

---

### `GET /adb/shell?dev=<设备路径>&cmd=<命令>`

**作用**：在另一台手机上执行 shell 命令。

**参数**：
| 参数 | 说明 |
|---|---|
| `dev` | 设备路径 |
| `cmd` | 要执行的命令（URL 编码） |

**返回**：
```json
{ "ok": true, "output": "..." }
```

**示例**：
```bash
cmd='getprop ro.product.model'
curl -s "http://127.0.0.1:38620/adb/shell?token=$TOKEN&dev=/dev/bus/usb/001/002&cmd=$(python3 -c 'import urllib.parse,sys;print(urllib.parse.quote(sys.argv[1]))' "$cmd")"
```

---

### `GET /adb/install?dev=<设备路径>&apk=<APK 路径>`

**作用**：把 APK 安装到另一台手机。

**参数**：
| 参数 | 说明 |
|---|---|
| `dev` | 设备路径 |
| `apk` | 本机上的 APK 绝对路径 |

---

### `GET /adb/push?dev=<设备路径>&local=<本地路径>&remote=<远端路径>`

**作用**：把文件推到另一台手机。

---

### `GET /adb/pull?dev=<设备路径>&remote=<远端路径>&local=<本地路径>`

**作用**：从另一台手机拉文件。

---

## 快速排错

| 现象 | 原因 | 解决 |
|---|---|---|
| `unauthorized` | token 错 | 重新从 `.shizuku-token` 读 |
| 连接被拒绝 | App 不在前台 | 打开 App |
| `{}` 空返回 | 端点不存在 | 对照本文档 |
| `/proot-run` 超时 | 命令跑太久 | 用 `timeout 30` 前缀 |
| `/run` 报 not authorized | Shizuku 掉了 | 重开 Shizuku → App 里点「Shizuku 权限」 |
| 中文乱码 | URL 编码没做 | 用 `urllib.parse.quote()` |
