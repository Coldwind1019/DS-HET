# 02 · 手机能力命令手册（14 个）

> **给 AI 的操作手册**。所有命令通过 `/storage/emulated/0/DEH/docs/bin/phone-tools.sh` 调用，底层走 `LocalBridge` → `PhoneRouter`。
>
> **前提**：
> 1. App 在前台
> 2. Shizuku 已授权（设置 → Shizuku 权限）
> 3. 内录类命令需要先「开启内录授权」

---

## 用法总览

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh <命令> [参数]
```

所有命令返回 **JSON**（个别返回文件路径）。

---

## 一、看

### `shot` — 截屏

**作用**：截取当前屏幕。

**参数**：无

**返回**：
```json
{ "ok": true, "path": "/sdcard/DEH/.phone/shot-xxx.png" }
```

**示例**：
```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh shot
# → {"ok":true,"path":"/sdcard/..."}
# 然后用 read_image 工具读那个 path
```

**注意**：返回值里给的是**文件路径**，需要用 `read_image` 工具查看图片内容。

---

### `see N [fps]` — 连续画面捕获

**作用**：连续抓 N 秒屏幕，用变化检测算法**只保留画面有变化的帧**，拼成多张 JPEG。

**参数**：
| 参数 | 说明 | 默认 |
|---|---|---|
| `N` | 捕获秒数 | 必填 |
| `fps` | 每秒抓几帧 | 2 |

**返回**：
```json
{
  "engine": "see-on-phone/Pipeline",
  "capture": "MediaProjection",
  "frames": 20,
  "kept": 5,
  "sheets": 2,
  "files": ["/sdcard/DEH/.phone/see-1.jpg", "/sdcard/DEH/.phone/see-2.jpg"]
}
```

**示例**：
```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh see 10 3
# → 抓 10 秒，每秒 3 帧，返回保留的帧文件
```

**注意**：
- **不会回退到 screencap**（没内录授权会直接报错）
- `files` 里是**独立 JPEG**，用 `read_image` 逐张看

---

### `see-node N [fps]` — 备选链路

**作用**：App 只负责抓帧，容器内 Node 跑 see-now 原版算法。效果可能更好但更慢。

**参数**：同 `see`

---

### `ui` — 读界面 UI 树

**作用**：获取当前界面的无障碍节点树（文本、坐标、是否可点击）。

**参数**：无

**返回**：
```json
{
  "nodes": [
    { "text": "确定", "x": 540, "y": 1200, "clickable": true },
    { "text": "取消", "x": 180, "y": 1200, "clickable": true }
  ]
}
```

**示例**：
```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh ui
# → 找到"确定"按钮的坐标，然后用 click 540 1200
```

**用途**：
- **找按钮坐标**（比截图猜坐标准）
- **判断 App 当前界面**（看有哪些文字）
- **读聊天记录**（微信等）

---

### `enable` — 启用无障碍

**作用**：尝试自动开启无障碍服务。

**参数**：无

**注意**：Android 16 可能需要手动开启。

---

## 二、听

### `listen N` — 录音

**作用**：录制 N 秒系统内录（App 播放的声音，**不是麦克风**）。

**参数**：`N` — 秒数

**返回**：
```json
{ "ok": true, "path": "/sdcard/DEH/.phone/listen-xxx.wav" }
```

**注意**：需要「开启内录授权」。

---

### `asr N` — 录音并转写

**作用**：录 N 秒系统声音，离线转写成中文。

**参数**：`N` — 秒数

**返回**：
```json
{ "text": "转录出来的文字内容" }
```

**示例**：
```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh asr 5
# → {"text":"今天天气不错"}
```

**注意**：
- 首次调用会加载模型（慢，约 3~5 秒）
- 离线识别，不需要网络

---

### `asrlive N` — 实时增量转写

**作用**：一边录一边转，逐段返回结果。

**参数**：`N` — 秒数

**返回**（流式，逐行）：
```json
{ "segs": [{ "t": 0, "text": "第一段" }] }
{ "segs": [{ "t": 1500, "text": "第二段" }] }
```

---

### `observe N [fps]` — 组合观测（推荐）

**作用**：**一次调用**同时拿到：
- 音频转写
- 画面拼图
- UI 树

并且**时间对齐**。

**参数**：
| 参数 | 说明 | 默认 |
|---|---|---|
| `N` | 观测秒数 | 必填 |
| `fps` | 抓帧频率 | 2 |

**返回**：
```json
{
  "asr": { "text": "..." },
  "files": ["/sdcard/..."],
  "ui": { "nodes": [...] }
}
```

**示例**：
```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh observe 10
```

**用途**：**看视频、看直播、分析界面操作**时首选。

---

## 三、动

### `click "文本"` 或 `click X Y`

**作用**：点击。

**两种模式**：
```bash
# 按文本找（通过无障碍节点，最准）
bash phone-tools.sh click "确定"

# 按坐标点（兜底）
bash phone-tools.sh click 540 1200
```

**返回**：
```json
{ "ok": true }
```

**注意**：微信等防无障碍的 App，文本模式可能找不到，用坐标。

---

### `type "文本"` — 输入 ASCII

**作用**：向当前焦点输入框输入文本（**仅 ASCII**）。

**参数**：文本

**返回**：
```json
{ "ok": true }
```

**注意**：**中文用 `ime text`**，`type` 输入不了中文。

---

### `swipe x1 y1 x2 y2 [ms]` — 滑动

**作用**：从 `(x1,y1)` 滑到 `(x2,y2)`。

**参数**：
| 参数 | 说明 | 默认 |
|---|---|---|
| `x1 y1` | 起点 | 必填 |
| `x2 y2` | 终点 | 必填 |
| `ms` | 滑动时长（毫秒） | 300 |

**示例**：
```bash
# 向下滚动
bash phone-tools.sh swipe 360 1200 360 400 300

# 快速上滑
bash phone-tools.sh swipe 360 1200 360 200 100
```

---

## 四、中文输入

### `ime on` / `ime text "中文"` / `ime off`

**作用**：切换内置 ADBKeyboard 输入法，广播输入中文。

**用法**：
```bash
# 1. 切到内置输入法
bash phone-tools.sh ime on

# 2. 输入中文
bash phone-tools.sh ime text "你好世界"

# 3. 切回搜狗
bash phone-tools.sh ime off
```

**返回**：
```json
{ "ok": true }
```

**注意**：
- **必须先 `ime on`**，否则广播收不到
- 输入完记得 `ime off`（否则用户打字会乱）

---

## 五、数据

### `usage [小时]` — App 使用时长

**作用**：查询最近 N 小时的 App 使用时长排行。

**参数**：`小时数`（默认 24）

**返回**：
```json
{
  "apps": [
    { "package": "com.tencent.mm", "name": "微信", "ms": 3600000 },
    { "package": "com.deh.mobile", "name": "DeepSeek Harness", "ms": 1800000 }
  ]
}
```

**注意**：需要「使用情况访问」权限。

---

## 六、底层

### `shell "命令"` — Shizuku shell

**作用**：通过 Shizuku 执行任意 Android shell 命令。

**参数**：命令字符串

**返回**：
```json
{ "output": "命令输出" }
```

**示例**：
```bash
# 看当前前台 App
bash phone-tools.sh shell "dumpsys activity activities | grep topActivity"

# 启动 App
bash phone-tools.sh shell "am start -n com.tencent.mm/.ui.LauncherUI"
```

**注意**：这是 **Android 系统 shell**，**不是 proot**。要进 proot 用 `/proot-run`（见 01 文档）。

---

## 组合用法示例

### 场景 1：看当前在哪个 App，然后截图

```bash
# 1. 看 UI 树
bash phone-tools.sh ui
# 2. 截图
bash phone-tools.sh shot
```

### 场景 2：操作微信发消息

```bash
# 1. 启用中文输入法
bash phone-tools.sh ime on
# 2. 打开微信
bash phone-tools.sh shell "am start -n com.tencent.mm/.ui.LauncherUI"
sleep 3
# 3. 点搜索框（先 ui 找坐标）
bash phone-tools.sh ui
bash phone-tools.sh click 300 200
# 4. 输入联系人名
bash phone-tools.sh ime text "张三"
# 5. 点搜索结果
bash phone-tools.sh ui
bash phone-tools.sh click 360 400
# 6. 输入消息
bash phone-tools.sh click 360 1400
bash phone-tools.sh ime text "你好"
# 7. 发送
bash phone-tools.sh ui  # 找发送按钮
bash phone-tools.sh click 660 1400
# 8. 切回输入法
bash phone-tools.sh ime off
```

### 场景 3：看直播并转写

```bash
bash phone-tools.sh observe 30
# → 一次拿到画面 + 音频转写 + UI 树
```

---

## 快速排错

| 现象 | 原因 | 解决 |
|---|---|---|
| `no projection` | 没开内录授权 | 设置 → 开启内录授权 |
| `ok:false` + 空 | Shizuku 掉了 | 重开 Shizuku → App 点「Shizuku 权限」 |
| `click "文本"` 没反应 | App 防无障碍 | 改用坐标 |
| `type` 输入不了中文 | 只支持 ASCII | 用 `ime text` |
| `asr` 返回空 | 没声音 / 内录没授权 | 先 `listen 3` 测试 |
| `see` 很慢 | 帧率太高 | 降低 fps |
| 截图全黑 | 有些 App 禁止截屏 | 无解（系统限制） |
