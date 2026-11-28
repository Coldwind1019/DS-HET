# 📱 手机能力·超详细使用手册（面向 AI，也面向人）

> 目标：**哪怕是最笨的 AI，照抄命令也能把手机操作起来。**
> 本文档覆盖：全部功能、低阶用法、高阶配方、错误对照、使用守则。

---

## 0. 五秒上手

所有能力只有**一个入口**：

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh <命令> [参数]
```

**记住三件事：**
1. 所有命令返回 **JSON**
2. 拿到文件路径（截图/音频/拼图）后，用 **read_image** 或 bash 去读
3. 不知道用哪个命令 → 跑 `help` 看清单

**最常用的一条（一次拿全）：**

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh observe 4
```

它一次返回：**听到的文字 + 看到的画面拼图 + 界面结构**。

---

## 1. 前置检查（动手前先过一遍）

| 检查项 | 命令 | 期望 |
|---|---|---|
| App 是否在运行（桥是否活着） | `curl -s "http://127.0.0.1:38620/status?token=$(cat /storage/emulated/0/DEH/.shizuku-token)"` | `{"shizuku":"granted"}` |
| 能否执行 shell | `phone-tools.sh shell "echo ok"` | `{"ok":true,"output":"ok"}` |
| 无障碍（读 UI/点击文本） | `phone-tools.sh ui` | `{"ok":true,...}` |
| 内录（听声音） | `phone-tools.sh listen 2` | `{"ok":true,"path":"..."}` |
| 使用数据 | `phone-tools.sh usage 24` | `{"ok":true,...}` |

**任一失败 → 查第 6 节错误对照表。**

---

## 2. 命令字典（每条都写死）

### 2.1 看

#### `shot` — 截屏

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh shot
```

- **作用**：截取当前屏幕为 PNG
- **返回**：`{"ok":true,"path":"/storage/emulated/0/DEH/.phone/shot_xxx.png","size":123456}`
- **下一步**：用 `read_image` 读这个 path（AI 看图）
- **失败**：`{"ok":false,"error":"..."}` → 检查 Shizuku 授权
- **注意**：截屏文件会堆积，用完可以删（`rm /storage/emulated/0/DEH/.phone/shot_*.png`）

#### `see N [fps]` — 连续画面（屏幕捕获 + see-on-phone 原版算法）

> **2026-11-15 起**：`see` 改为 MediaProjection 屏幕捕获 → see-on-phone 的 Cuts/Pipeline/Packer/Tiers/Sheet 原版（与源逐字节一致）。
> 返回：`{"engine":"see-on-phone/Pipeline","capture":"MediaProjection","frames":N,"kept":K,"sheets":S,"files":[多张 JPEG]}`
> 每张 `files` 用 read_image 看；**不再有 `mosaic`/`uiTimeline`**（旧字段已由 Pipeline/Sheet 取代）。
> 没有内录授权 → 直接返回 `no projection`（不回退截图）。
> 备选旧链路：`see-node N [fps]`（App 采集帧 → Node main.mjs）。

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh see 5 2      # 看 5 秒，每秒 2 帧
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh see 10 3     # 看 10 秒，每秒 3 帧
```

- **作用**：连续截图 N 秒 → 按**画面变化**筛选 → 拼成一张图（see-now 算法）
- **参数**：`N` 秒数（1-20 建议）、`fps` 每秒帧数（1-5 建议）
- **返回**：`{"ok":true,"frames":10,"total":10,"mosaic":"/.../see_xxx.png"}`
- **下一步**：**read_image 读 mosaic**（一张图里有多帧，像看连环画）
- **什么时候用**：视频/直播/动画/滚动页面——想看"发生了什么"
- **什么时候不用**：静态页面 → 用 `shot` 就行

#### `ui` — 读界面结构

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh ui
```

- **作用**：通过无障碍读当前界面的 UI 树
- **返回**：`{"ok":true,"count":600,"nodes":[{text,desc,cls,pkg,bounds,clickable,editable,...}]}`
- **字段**：`text` 文字、`bounds` 坐标 "left,top,right,bottom"、`clickable` 能否点
- **适合**：系统 App、普通 App（微信/银行等**防无障碍的 App 会只返回 1 个节点**）
- **失败**：`{"ok":false,"error":"accessibility service not running"}` → 无障碍没开（第 6 节）

### 2.2 听（召唤式——需要时才录，时长自己定）

#### `asr N` — 录 N 秒并转成文字

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh asr 5
```

- **作用**：内录 N 秒系统声音（不是麦克风！）→ 离线中文识别
- **返回**：`{"ok":true,"text":"识别出来的句子","wav":"/.../audio_xxx.wav"}`
- **提示**：
  - 没有声音播放时 `text` 为空（正常，不是坏了）
  - 清晰人声（视频解说/播客/对话）识别好；纯音乐/嘈杂环境差
- **失败**：`capture start failed` + `detail` → 看 detail（section 6）

#### `asrlive N` — 实时逐段转写

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh asrlive 6
```

- **作用**：边录边识别，返回**分段结果 + 时间戳**
- **返回**：`{"ok":true,"sec":6,"segs":[{"t":941,"text":"..."},{"t":1639,"text":"..."}]}`
- **`t`**：毫秒时间戳（这段从第 t 毫秒开始）
- **什么时候用**：需要"谁在什么时候说了什么"——对白/直播/字幕

#### `listen N` — 只录音不识别

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh listen 4
```

- **返回**：`{"ok":true,"path":"/.../audio_xxx.wav","sec":4}`
- **用途**：保存原始音频（自己后续处理）

### 2.3 组合（最推荐）

#### `observe N [fps]` — 一次拿全（听 + 看 + 读）

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh observe 4 2
```

- **作用**：**并行**采集（音频+画面），时间对齐，然后读 UI
- **返回**：
  ```json
  {"ok":true,
   "text":"这一段的语音转写",
   "wav":"/.../audio_xxx.wav",
   "mosaic":"/.../see_xxx.png",
   "ui":"{...60 个节点的 UI 树...}"}
  ```
- **下一步**：
  1. `read_image` 看 `mosaic`
  2. 读 `text`（听到了什么）
  3. 从 `ui` 找可点击的坐标/文字
- **什么时候用**：**任何"看看现在什么情况"的任务，优先用它**

### 2.4 动（点击/输入/滑动）

#### `click "文本"` — 按文字点击

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh click "搜索"
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh click "发送"
```

- **作用**：在 UI 树里找文字（包含匹配）→ 点它的可点击父节点
- **返回**：`{"ok":true,"via":"a11y"}` 或失败（防无障碍 App 找不到）
- **失败后**：用 `shot` 看图 → `click X Y` 坐标点击

#### `click X Y` — 坐标点击

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh click 720 1600
```

- **作用**：直接点屏幕坐标（优先无障碍，失败回退 shell `input tap`）
- **坐标怎么来**：`ui` 的 `bounds`（取中间值）或 `shot` 看图估算
  - `bounds: "100,200,400,300"` → 中心 = (250, 250)
  - 截图 1440×3168 → 预览图 878×1932 要乘 **1.64**
- **返回**：`{"ok":true,"via":"a11y"|"shell"}`

#### `type "文本"` — 输入（仅英文数字）

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh type "hello123"
```

- **限制**：`input text` 只支持 ASCII；**中文请用 `ime text`**
- **返回**：`{"ok":true,"via":"a11y"|"shell"}`

#### `swipe x1 y1 x2 y2 [ms]` — 滑动

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh swipe 720 2200 720 800 400   # 上滑（翻页）
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh swipe 720 800 720 2200 400   # 下滑（回顶）
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh swipe 1200 1600 200 1600 300 # 左滑（翻页）
```

- **参数**：起点 x,y → 终点 x,y，时长毫秒
- **技巧**：长距离滑动用 400-600ms（避免被识别为点击）

### 2.5 中文输入（内置 ADBKeyboard）

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh ime on          # 1) 切到内置输入法
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh ime text "你好，这是中文测试"   # 2) 输入中文
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh ime off         # 3) 切回搜狗
```

- **顺序不能乱**：必须先 `ime on`，输入完再 `ime off`
- **前提**：焦点在输入框（先用 `click` 点输入框）
- **返回**：`{"ok":true}` / 广播结果
- **注意**：`ime on` 后屏幕键盘会变（无 UI 的输入法），别慌

### 2.6 数据

#### `usage [小时]` — App 使用时长

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh usage 24
```

- **返回**：`{"ok":true,"hours":24,"apps":[{"pkg":"com.tencent.mm","ms":123456,"min":23,"last":...}]}`
- **需要**：「使用情况访问」权限（设置 → 应用 → 特殊权限）
- **失败**：`no data (need PACKAGE_USAGE_STATS permission)`

### 2.7 底层

#### `shell "命令"` — 任意 shell

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh shell "am start -n com.tencent.mm/.ui.LauncherUI"
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh shell "pm list packages | grep wechat"
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh shell "settings get secure enabled_accessibility_services"
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh shell "ls /sdcard/Download"
```

- **作用**：用 Shizuku shell 执行**任何**命令（安装/启动/查设置/文件操作）
- **返回**：`{"ok":true,"output":"命令输出"}`
- **常用**：
  - 打开 App：`am start -n <包名>/<Activity>`
  - 列出包：`pm list packages | grep <关键词>`
  - 安装：`pm install -r /data/local/tmp/x.apk`（先 `cp` 到 /data/local/tmp）
  - 查当前 Activity：`dumpsys window | grep mCurrentFocus`

#### `enable` — 尝试开启无障碍

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh enable
```

- **作用**：尝试用 Shizuku 把 DSH 无障碍写入系统设置
- **注意**：**Android 16 会拒绝**（返回 ok 但实际不生效）→ 需要手动开：设置 → 无障碍 → DeepSeek Harness

#### `help` — 命令清单

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh help
```

---

## 3. 低阶用法（单条命令，复制即用）

### 3.1 看现在是什么界面

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh shot
```
→ 复制返回的 path，用 `read_image` 读。

### 3.2 看界面里有什么文字

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh ui | python3 -c "
import sys, json
d = json.load(sys.stdin)
for n in d.get('nodes', []):
    t = (n.get('text') or '').strip()
    if t:
        print(n.get('bounds'), '|', t[:50], '| click:', n.get('clickable'))
"
```

### 3.3 点一个文字按钮

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh click "确认"
```

### 3.4 输入英文

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh click 720 1800   # 先点输入框
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh type "hello world"
```

### 3.5 输入中文

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh click 720 1800   # 点输入框
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh ime on
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh ime text "你好世界"
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh ime off
```

### 3.6 听 5 秒声音

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh asr 5
```

### 3.7 看 5 秒视频

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh see 5 2
```

### 3.8 打开一个 App

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh shell "am start -n com.tencent.mm/.ui.LauncherUI"
```

### 3.9 查看当前前台 App

```bash
bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh shell "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'"
```

---

## 4. 高阶用法（配方，照着抄）

### 配方 A：给微信发一条中文消息

```bash
P=/storage/emulated/0/DEH/docs/bin/phone-tools.sh

# 1) 打开微信
bash $P shell "am start -n com.tencent.mm/.ui.LauncherUI"
sleep 3

# 2) 截图看当前界面
bash $P shot
# → read_image 看返回的 path，找到"输入框"和"发送"按钮的大致位置

# 3) 点输入框（坐标按截图估算，常见位置 y≈3060）
bash $P click 720 3060
sleep 1

# 4) 切输入法 + 输入中文
bash $P ime on
bash $P ime text "你好，这是 AI 发的消息"
bash $P ime off
sleep 1

# 5) 点发送（截图里"发送"按钮位置，常见 x≈1300,y≈3000）
bash $P click 1300 3000
sleep 2

# 6) 截图验证
bash $P shot
# → read_image 确认消息已出现在聊天里
```

**注意**：微信**防无障碍**（`ui` 只返回 1 个节点）→ 必须 `shot` + 坐标。

### 配方 B：刷视频并描述内容（看视频）

```bash
P=/storage/emulated/0/DEH/docs/bin/phone-tools.sh

# 1) 打开 B 站
bash $P shell "am start -n tv.danmaku.bili/.MainActivityV2"
sleep 4

# 2) 点一个视频（看 shot 截图找位置，或点第一屏中间）
bash $P shot      # 看图找视频缩略图坐标
bash $P click 350 2400
sleep 6           # 等视频加载

# 3) 看 6 秒 + 听 6 秒（一次拿全）
bash $P observe 6 2

# 返回：text（解说/对白）+ mosaic（画面拼图）+ ui（界面）
# → read_image 看 mosaic，读 text
```

### 配方 C：看直播/视频并"实时字幕"

```bash
P=/storage/emulated/0/DEH/docs/bin/phone-tools.sh

# 逐段字幕（每轮 6 秒）
for i in 1 2 3; do
  bash $P asrlive 6
  sleep 1
done
# 返回每次的 segs（时间戳+文字），拼起来就是字幕流
```

### 配方 D：搜索并打开结果

```bash
P=/storage/emulated/0/DEH/docs/bin/phone-tools.sh

# 1) 打开浏览器搜索页（或任意 App 的搜索）
bash $P shell "am start -a android.intent.action.VIEW -d 'https://www.baidu.com/s?wd=deepseek'"
sleep 4

# 2) 看界面
bash $P shot
# → read_image 看结果

# 3) 点第 N 条结果（坐标从截图估算）
bash $P click 400 900
sleep 3

# 4) 再看
bash $P shot
```

### 配方 E：读网页全文（UI 抓取，不截图）

```bash
P=/storage/emulated/0/DEH/docs/bin/phone-tools.sh

# 1) 打开网页
bash $P shell "am start -a android.intent.action.VIEW -d 'https://example.com/article'"
sleep 5

# 2) 抓当前屏文本（只保留长文本，过滤 UI）
bash $P ui | python3 -c "
import sys, json
d = json.load(sys.stdin)
for n in d.get('nodes', []):
    t = (n.get('text') or '').strip()
    if len(t) > 20:
        print(t)
"

# 3) 滚动加载更多（重复 5-10 次）
for i in 1 2 3 4 5; do
  bash $P shell "input swipe 720 2200 720 700 400"
  sleep 1
  bash $P ui | python3 -c "
import sys, json
d = json.load(sys.stdin)
for n in d.get('nodes', []):
    t = (n.get('text') or '').strip()
    if len(t) > 20:
        print(t)
"
done
```

### 配方 F：多步操作循环（AI 自己决策）

```
循环直到完成：
  1. observe 4            # 看+听+读
  2. 判断下一步（点哪里/输入什么）
  3. click / type / ime text / swipe
  4. 再 observe 4 验证
  5. 没变化 → 换策略（换个坐标/换 App/看报错）
```

### 配方 G：定时任务（AI 定时看/听）

```bash
# 每 5 分钟观察一次（后台跑）
while true; do
  bash /storage/emulated/0/DEH/docs/bin/phone-tools.sh observe 3 1
  sleep 300
done
```

### 配方 H：录屏+听声+读界面（三合一存档）

```bash
P=/storage/emulated/0/DEH/docs/bin/phone-tools.sh
bash $P observe 10 2
# 保存返回的 mosaic（画面）、wav（音频）、text（文字）、ui（结构）
```

---

## 5. AI 使用守则（避免搞坏手机）

1. **先看再动**：任何操作前先 `shot` 或 `observe`，别瞎点
2. **坐标要验证**：点完立刻 `shot` 确认效果，没变化就换坐标
3. **防无障碍 App**：`ui` 只返回 1 个节点 → 直接用截图+坐标
4. **不要杀 App**：**禁止** `am force-stop com.deh.mobile`（会杀掉 DSH 自己）；也尽量别 force-stop 其他 App（会触发风控）
5. **输入法用完切回**：`ime on` 后记得 `ime off`
6. **临时文件清理**：`shot_*.png` / `see_*.png` / `audio_*.wav` 用完删
7. **操作要慢**：App 加载需要时间，点完 `sleep 1-3` 再截图
8. **失败先看日志**：内录 → `.phone/audio.log`；其他 → App 日志

---

## 6. 错误对照表（报错 → 原因 → 解决）

| 报错 | 原因 | 解决 |
|---|---|---|
| `binder haven't been received` | Shizuku 掉线（App 重启后） | App 设置 → **Shizuku 权限** → 允许 |
| `accessibility service not running` | 无障碍没开（Android 16 程序开不了） | 设置 → 无障碍 → **DeepSeek Harness** → 开 |
| `need projection` | 没做内录授权 | App 设置 → **开启内录授权** → 允许录音 → 允许屏幕共享 |
| `capture start failed` | ①没授权 ②没 RECORD_AUDIO ③旧版 APK | 看返回 `detail` + `.phone/audio.log` |
| `NoSuchMethodError: setContext` | Android 11 装了含 setContext 的旧版 | 装 **1542** 及以上版本 |
| `no data (need PACKAGE_USAGE_STATS)` | 没给使用情况访问 | 设置 → 应用 → 特殊权限 → 使用情况访问 |
| `AudioRecord state != INITIALIZED` | RECORD_AUDIO 没授权 / 设备不支持 | 允许录音权限 |
| `{"ok":false,"error":"unknown /phone/xxx"}` | 命令拼错/版本旧 | `help` 看正确命令；升级 APK |
| `401/403 forbidden` | token 不对 | `phone-tools.sh` 已自动带 token，别手写 curl |
| `pm install` 报无法打开文件 | /storage 是 fuse | 先 `cp` 到 `/data/local/tmp/` 再 `pm install` |

---

## 7. 一页速查表

| 命令 | 一句话作用 |
|---|---|
| `shot` | 截屏（给我眼睛） |
| `see N [fps]` | 看 N 秒视频变化 |
| `ui` | 读界面文字/坐标 |
| `listen N` | 录 N 秒声音 |
| `asr N` | 录 N 秒→文字 |
| `asrlive N` | 实时逐段文字 |
| `observe N [fps]` | **看+听+读 一次拿全** |
| `click "文字"` | 按文字点 |
| `click X Y` | 按坐标点 |
| `type "text"` | 输入英文 |
| `swipe x1 y1 x2 y2 [ms]` | 滑动 |
| `ime on` / `ime text "中文"` / `ime off` | 输入中文 |
| `usage [小时]` | App 使用时长 |
| `shell "cmd"` | 任意 shell |
| `enable` | 尝试开无障碍 |
| `help` | 命令清单 |

**遇到问题：先跑 `help`，再查第 6 节，再发日志给我。**

---

## 8. 前置授权总表（一次性配好）

| 权限 | 在哪开 | 影响 |
|---|---|---|
| Shizuku | App 设置 → Shizuku 权限 | shell/截图/点击/安装 |
| 无障碍 | 系统设置 → 无障碍 → DSH | `ui`/`click "文字"` |
| 内录授权（MediaProjection） | App 设置 → 开启内录授权 | `listen`/`asr`/`asrlive`/`observe` |
| 录音权限 | 弹窗 → 允许 | 同上 |
| 使用情况访问 | 系统设置 → 应用 → 特殊权限 | `usage` |
| 输入法启用 | 系统设置 → 输入法 → DSH | `ime text` 中文 |

**全部配好后，AI 就能：看画面、听声音、读界面、点按输入滑动、跑 shell、看使用数据。**
