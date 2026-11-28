# AI 专用浏览器（代号 Lens）设计

## 定位
DSH 的“第三只眼”：给用户一个能日常用的浏览器，给 AI 一套完整的「看 / 动 / 抓 / 改」能力。
参考 Acid-Browser，但补齐它没有的开发者工具与网络层。

## 与 Acid-Browser 的差异
| 能力 | Acid | Lens |
|---|---|---|
| DOM 语义句柄 [e1..eN] | ✅ | ✅（沿用思路，句柄带稳定性 hash） |
| 原生触摸 / 受控组件填表 | ✅ | ✅ |
| MCP 网关 | ✅ | ✅（再加 LocalBridge 双入口） |
| 抓包（HAR 全量） | ❌ | ✅ 请求头/体/响应/时序/initiator |
| 改包（拦截/重写/mock/限速） | ❌ | ✅ 请求与响应双向 |
| 重放 | ❌ | ✅ 单条/批量/差分 |
| DevTools 端点 | ❌ | ✅ DOM/Console/Network/Perf/Trace |
| 轨迹审计 + 回放 | ❌ | ✅ JSONL 全动作记录 |
| 多标签隔离 | 部分 | ✅ 独立 Cookie/UA/代理规则 |

## 五层架构
1. **内核层**：内置 Chromium 153（已有部署链）+ View 池多标签
2. **采集层**：`agent_bridge.js` 注入
   - 语义句柄表（可见性 + 遮挡检测 + 稳定 hash）
   - console/error/unhandledrejection 汇聚
   - MutationObserver → 页面版本号
3. **网络层**（重点）
   - L1 `shouldInterceptRequest`：只读采集 + 响应改写（无需证书）
   - L2 内置 HTTP 代理：`ProxyController`（API 29+）把 WebView 流量导进来
     - 完整 HAR；请求/响应体截断阈值可配
     - 规则：block / rewrite / mock / delay / throttle / header-inject
     - HTTPS 需本地 CA（引导安装），无 CA 时自动降级 L1
   - L3 重放：把 HAR 条目脱离浏览器重发，支持改 header/body
4. **工具层**
   - MCP：`GET /sse` + `POST /mcp`（JSON-RPC 2.0，Bearer）
   - LocalBridge：`/browse/*`、`/net/*`、`/devtools/*`（复用 38620 的 token 机制）
5. **审计层**
   - 每个动作一条 JSONL：时间、动作、入参、页面版本、耗时、结果
   - 可回放（动作序列 + 初始 URL）

## 工具集（MCP tools）
- `browser(action)`：observe / navigate / click / fill / select / scroll / wait /
  eval / upload / download / tabs / back / reload / screenshot / set_mode / takeover
- `net(action)`：list / get / har / intercept_add / intercept_remove / replay / clear
- `devtools(action)`：dom / console / network / performance / trace_start / trace_stop
- `workspace(action)`：read / write / edit / bash（bash 仅应用内）
- `session(action)`：list / new / switch / close

## HTTP 端点（给 DSH 直接调）
```
GET  /browse/observe?tab=&selector=
POST /browse/act            {action, ref|selector|text, ...}
GET  /net/log?since=&limit=
GET  /net/har?tab=
POST /net/intercept         {pattern, action, response|headers, once}
POST /net/replay            {entry_id, overrides}
GET  /devtools/dom?tab=
GET  /devtools/console?since=
GET  /devtools/perf?tab=
GET  /shot?tab=&som=1
```
所有端点强制 `?token=`，与 LocalBridge 同源。

## HAR 模型（精简）
```json
{"id":"r_001","tab":1,"t":1795...,"req":{"method":"GET","url":"","headers":{},"body":null},
 "res":{"status":200,"headers":{},"mime":"","body_preview":"","bytes":1234},
 "timing":{"dns":3,"connect":12,"tls":40,"ttfb":180,"total":420},"initiator":"document"}
```

## 安全边界
- 网关默认 127.0.0.1；Bearer token；局域网开关默认关
- 危险动作分级：navigate/eval/intercept/replay 记审计并可在设置里二次确认
- `bash` 仅应用内 Agent 可用（MCP 禁止），与 Acid 一致
- 代理 CA 私钥仅存应用私有目录；不导出

## 实施阶段
- **P0**：浏览器壳（多标签 + 地址栏 + 下载）+ `agent_bridge.js` 语义句柄 + `/browse/*`
- **P1**：L1 网络采集 + HAR + `/net/log` + 审计 JSONL
- **P2**：L2 代理（HTTP 先跑通）+ 拦截/改包 + 重放
- **P3**：HTTPS CA + devtools 端点 + 性能/追踪
- **P4**：MCP 网关 + 多标签隔离 + 回放

## 与现有工程
- 复用：内置内核部署、LocalBridge token、Shizuku/ADB、DSH 作为 Agent 本体
- 不另做 AI 对话窗：AI 就是 DSH，浏览器只是它的手
