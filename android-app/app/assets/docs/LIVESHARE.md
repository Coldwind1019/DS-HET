# LiveShare 使用说明

> DSH 的实时会话共享：让另一台设备**实时看到**你手机上的 DSH 会话，还能双向对话。

---

## 一、它能做什么

| 能做 | 不能做 |
|---|---|
| 实时看到当前会话的完整对话 | 控制你的手机（不是远控） |
| 看到 Agent 的思考、工具调用 | 打开你别的 App |
| 在对端发消息、继续对话 | 修改你的文件（除非给可写权限） |
| 多设备同时观看 | — |

**和"远控"的区别**：远控是镜像整个屏幕；LiveShare 只共享**一个会话的内容**，更轻、更省流量、对端不需要配置任何东西。

---

## 二、怎么开启分享（被分享端）

1. 打开 DSH 会话
2. 点顶部 **分享** 按钮（↗ 图标）
3. 选择 **LiveShare**
4. 复制生成的链接，形如：

```
http://172.19.211.144:38700/?shareId=v7M5UA7LWUww
```

**把它发给对方即可。**

---

## 三、怎么打开（观看端）

### 两条路径，按对方设备选

| 对方设备 | 用哪个 URL | 说明 |
|---|---|---|
| **安卓 8 及以上 / 现代浏览器** | `http://<IP>:38700/?shareId=xxx` | 完整 DSH 界面，能对话 |
| **安卓 5.1.1 及更老** | `http://<IP>:38700/viewer?shareId=xxx` | 轻量 viewer，**只能看** |

**为什么分两条**：
- 完整界面需要 `AbortSignal.any`、`crypto.randomUUID`、`structuredClone` 这些 API，以及 ES2017 语法
- 老设备（WebView 43 以下）**语法都不支持**，补丁救不了，只能用轻量 viewer
- 轻量 viewer 是纯 ES5 写的，老设备能跑

**如果打开是白屏**：说明用错了路径，换另一条。

---

## 四、权限

| 权限 | 效果 |
|---|---|
| **只读**（默认） | 对端只能看，不能发消息 |
| **可写** | 对端能发消息，Agent 会回复 |

**日志里的 `access denied (liveshare/read-only)`** = 对端尝试了只读权限以外的操作（比如看文件变更、发消息）。需要的话在分享设置里改成可写。

---

## 五、故障排查

| 现象 | 原因 | 解决 |
|---|---|---|
| **白屏** | 用错 URL 路径 | 老设备换 `/viewer?shareId=` |
| **打不开** | relay 没运行 | 见下面「relay 没跑」 |
| **一直转圈** | 被分享端 DSH 没启动 | 确认被控端 DSH 正常运行 |
| **只读、发不了消息** | 权限是只读 | 分享时选"可写" |
| **看不到自己发的消息** | 已知问题 | 待修，见下 |

### relay 没跑

LiveShare 依赖 relay 进程（端口 **38700**）。检查：

```bash
# 在设备上（proot 内）
node /storage/emulated/0/DEH/liveshare/relay.mjs
```

正常启动后会打印：

```
liveshare relay listening on 0.0.0.0:38700
```

**验证**：浏览器打开 `http://<IP>:38700/` 能访问即正常。

### 已知未修复

- **SSE 只显示 Agent 回复，看不到自己发的消息**（问题 #8）
- **UI 样式简陋**（问题 #9）
- **长消息不会折叠**（问题 #10）

---

## 六、技术要点（给排障用）

| 组件 | 位置 | 说明 |
|---|---|---|
| relay | `/storage/emulated/0/DEH/liveshare/relay.mjs` | Node 服务，端口 38700，代理到 `127.0.0.1:38600` |
| 轻量 viewer | `/storage/emulated/0/DEH/liveshare/viewer.html` | 纯 ES5，老设备用 |
| 兼容层注入 | relay 的 `proto.viewerCarrierScript()` | 给完整界面的 `<head>` 注入 4 个 API 补丁 |
| DSH 插件 | `@deepseek-ai/dsh-experimental-liveshare` | 官方插件，需在 bundles 里启用 |

**兼容层补的 4 个 API**（非安全上下文下都不可用）：
- `AbortSignal.any()`
- `AbortSignal.timeout()`
- `crypto.randomUUID()`
- `structuredClone()`

**没这 4 个就一定白屏**，因为 DSH 前端启动时就调用它们。


## 命令行开关（等价于面板切档）

```bash
bash /storage/emulated/0/DEH/docs/bin/liveshare-remote.sh status      # 查看远控是否开启
bash /storage/emulated/0/DEH/docs/bin/liveshare-remote.sh on       # 开启 30 分钟完全权限
bash /storage/emulated/0/DEH/docs/bin/liveshare-remote.sh off         # 立即关闭
```

面板里选「完全权限（远控）」时，host 会同步写同一个授权文件；两者等价。
