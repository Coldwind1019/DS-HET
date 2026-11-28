# 05 · 故障排查手册

## 万能重启三件套

90% 的"改了没生效"都是这个：

```
① 设置里「清除 WebView 缓存」
② 完全退出 App（从最近任务划掉）
③ 重新打开
```

## 按现象查

| 现象 | 原因 | 解决 |
|---|---|---|
| **界面白屏** | WebView 内核太老 / 前端 bundle 坏 | 先清缓存；再「下载兼容前端」 |
| **按钮点不动** | 老内核缺 API | 「下载兼容前端」 |
| **改过插件没变化** | WebView 缓存旧 bundle | 清缓存 + 重启 |
| **发消息没反应** | 模型列表没加载完 | 等"正在加载模型…"消失；查网络 |
| **Unknown agent preset** | 会话记了不存在的模式 | 把该会话 `agentPreset` 改成 `standard` |
| **DSH 起不来** | proot 环境损坏 | 「重置运行时」；还不行重装 |
| **AI 说没截屏权限** | Shizuku 失效 | 重开 Shizuku → App 点授权 |
| **AI 听不到声音** | 内录没授权 | 「开启内录授权」→「内录 3 秒测试」 |
| **LiveShare 白屏** | 用错 URL | 老设备换 `/viewer?shareId=` |
| **导入插件 Failed to fetch** | 服务端抛非预期异常 | 看 `diag.log` 的 `[import]` 行 |

## 看日志

| 日志 | 位置 | 内容 |
|---|---|---|
| App 日志 | `/storage/emulated/0/DEH/app.log` | 启动流程、DSH stdout、`ctx.logger` |
| 诊断日志 | `/storage/emulated/0/DEH/diag.log` | WebView console、缓存操作、页面事件 |

```bash
# 看最后 30 行
tail -30 /storage/emulated/0/DEH/app.log

# 找错误
grep -iE "error|失败|exception" /storage/emulated/0/DEH/app.log | tail -10
```

## DSH 数据位置

| 数据 | 路径 |
|---|---|
| 会话 | `/root/.dsh/sessions/`（proot 内） |
| 工作区 | `/root/.dsh/storages/workspace.json` |
| 插件 | `/root/.dsh/profiles/web/` |
| API Key | `/root/.dsh/llm-*` |

**访问方式**：用 `/proot-run`（见 01 文档），普通 `adb shell` 看不到 `/root`。

## 会话文件格式

- 路径：`/root/.dsh/sessions/<slug>/<sessionId>/session.v4.jsonl.zstd`
- **多帧 zstd**：第 1 帧是 header，第 2 帧是事件
- **读必须用 `zstd -dc`**，Node 的 `zstdDecompressSync` 只解第一帧
