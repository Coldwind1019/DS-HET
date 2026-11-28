# 插件系统（内置插件自动释放 + 三档分享）

> 这份文档解释 DS-HET 里**插件是怎么被释放的**、`DEH/plugins/` 是什么、以及"完全权限（远控）"
> 开关到底做了什么。排查"插件没生效"时先看这里。

---

## 一、内置插件自动释放

### 是什么

App 里内置了一组插件源码（`assets/plugins/`），启动时按需释放到：

```
/storage/emulated/0/DEH/plugins/
```

DSH 启动时会把 `DEH/plugins/` 加进插件搜索路径，所以**用户不用自己装**，改这里就是改插件。

### 两个开关

| 设置项 | 行为 |
|---|---|
| **「完全权限（远控）」** 开启 | 释放内置插件包（`dsh-liveshare-remote`）到 `DEH/plugins/`，并让 DSH 加载 |
| 关闭 | **删除** `DEH/plugins/` 里的插件目录，且**不再检查释放** |

> 这个开关和 LiveShare 的第三档权限是同一个：开了它，分享里的「完全权限（远控）」才真正能把
> 工具执行权交给观众；关了它，只剩前两档（只读 / 工作区写）。

### 释放逻辑（实现要点）

- 位置：`app/src/com/deh/mobile/Runtime.java` → `releasePlugins()` / `releaseBuiltinAssets()`
- **版本戳**：`lib/index.js` + `package.json` 的哈希。改了插件源码，戳会变，下次启动自动重放。
  （早期只哈希 `package.json`，改 `lib/` 不重放，是个坑，已修）
- 设置写入必须用 `commit()` 而不是 `apply()`：`apply` 是异步的，紧接着 `restartSelf()` 会
  把进程杀掉，写盘丢失（这是"开关点了没反应"的根因）

### 排查"插件没生效"

```bash
# 1) 看插件目录在不在
ls -la /storage/emulated/0/DEH/plugins/

# 2) 看 DSH 是否加载（日志里找 liveshare-remote）
tail -50 /storage/emulated/0/DEH/app.log | grep -i liveshare

# 3) 看版本戳（改了源码但没重放时）
ls -la /storage/emulated/0/DEH/plugins/.release-stamp 2>/dev/null
```

---

## 二、LiveShare 三档权限

| 档位 | 观众能做什么 | 实现要点 |
|---|---|---|
| **仅可查看** | 读会话 + 发消息 | 基础 relay，无写层 |
| **工作区内修改** | 改工作区文件、跑工具 | 装 `sourceAccess` 写层，`sessionNeedsWrite(mode)` 认 `write` |
| **完全权限（远控）** | **全部工具 + 文件系统 + 设备控制** | 写层 + `confinedExecution` 放行 + `remoteAccess.decide` 绕过 owner-only 端点 + relay 保留 carrier 但注入 `delete window.__DSH_LIVESHARE_VIEWER__`（渲染成 owner 视图） |

### 第三档成立需要四层同时同意（少一层就报错）

1. **协议层**：Typert schema 的 `SESSION_MODES` 要含 `remote`（否则 worker 丢弃帧）
2. **relay 层**：把 `sessionMode` 传下去
3. **写层**：`sessionNeedsWrite` 要认 `remote`（否则 `source-write-unavailable`）
4. **owner-only 端点**：`remoteAccess.decide` 要放行（否则 `liveshare/read-only`）

### 常见报错对照

| 报错 | 缺哪层 |
|---|---|
| `无法连接 DSH Liveshare 分享服务` | 协议层拒绝 `remote`（worker 静默丢帧） |
| `viewer-read-failed` / `Relay access state is unavailable` | relay 层 `parseShareAccessState` 拒绝 `remote` |
| `source-write-unavailable` | 写层没装（remote 被当只读） |
| `liveshare/read-only` | owner-only 端点没放行 |

### 命令行开关

```bash
bash /storage/emulated/0/DEH/docs/bin/liveshare-remote.sh on 30   # 开 30 分钟
bash /storage/emulated/0/DEH/docs/bin/liveshare-remote.sh off
bash /storage/emulated/0/DEH/docs/bin/liveshare-remote.sh status
```

> 第三档 = **把设备控制权交给对方**。只发给可信设备，用完 `off` 或面板里停止。
