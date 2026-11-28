# 内核按需部署设计（WebViewUpgrade 外部化）

目标：APK 不带 292MB 内核；首启按需下载到外部目录；wvu 用 `UpgradeFileSource` 挂载；失败回退系统 WebView + JsCompat。

## 目录布局
```
/storage/emulated/0/DEH/webview/
  manifest.json                 # 版本 / 文件名 / 字节数 / sha256 / abi
  v153.0.8010.37/cromite-arm64.apk
  .state.json                   # 已部署版本、首选源、测速缓存(10min)
```
注意：外部目录只省 APK 体积；wvu 解压 libs 仍会占 App 私有空间约 340MB（UpgradePathSource 的 libsPath 由库内部决定，不可外置）。

## 1) MirrorPicker（移植 komi-store，Apache-2.0）
```java
public final class MirrorPicker {
    public static final class Mirror { String id, name, template; Set<Kind> kinds; }
    public static List<Mirror> defaults();                    // direct + 6 个代理
    public Map<String,Integer> measureAll(String assetUrl);   // 并发6，冷12s/热5s，取min
    public Mirror pick(String assetUrl);                      // 直连通且最快则直连
    public String lastGood(); public void remember(String id); // 缓存10min
}
```
改动点：探针对 assetUrl 发 `Range: bytes=0-65535`，2xx/206 才算成功；jsdelivr 因 50MB 上限对 292MB 内核标记为不可用（实测 403）。

## 2) KernelDownloader
```java
public final class KernelDownloader {
    public interface L { void progress(long done,long total,String id); void mirrorFailed(String id,Throwable t); }
    public boolean download(KernelSpec spec, String url, L l); // .part + Range 续传 + sha256
}
```
规则：写 `.part` + `.part.meta`（已收字节/源/etag）；换源保留已下载字节；sha256 不符删档重试（≤2 次，换源）。

## 3) KernelDeployer（状态机）
```java
public enum Phase { IDLE, CHECK_LOCAL, PROBE, DOWNLOAD, VERIFY, INSTALL, READY, FALLBACK_SYSTEM, ERROR }
public final class KernelDeployer {
    void start();                       // 幂等
    Phase phase(); int percent();
    interface Listener { void onPhase(Phase p,int percent); void onReady(File apk); void onFallback(String why); }
}
```
IDLE → CHECK_LOCAL ─命中→ READY
                  └未命中→ PROBE → DOWNLOAD → VERIFY → INSTALL → READY
失败分支：重试(≤2,换源) → FALLBACK_SYSTEM（可被用户手动重试）

## 时序难点（必须先定）
wvu 要求 `upgrade()` 在任何 WebView 类加载前调用，而下载是长任务，两者天然冲突。

- 方案 A（推荐，不卡启动）：`Application.onCreate` 只做「已就绪才挂载」；未就绪 → 本次用系统 WebView，后台下载，**下次冷启动生效**。
- 方案 B（一次到位，会白屏等待）：`onCreate` 里开闸门，等下载+部署完成（最多 60s）再放行，之后 upgrade。

## 4) 接点
- DshApp.onCreate：`installEmbeddedWebView()` 改为「读 .state → 就绪才 upgrade」，再 `deployer.start()`（异步）。
- MainActivity：订阅进度；FALLBACK 时提示「系统内核较旧，部分功能受限」。
- 权限：已具备 MANAGE_EXTERNAL_STORAGE + requestLegacyExternalStorage。

## 档位规则（已定）
```
系统 WebView < 119 → 旧档内核（API 26-28 用 minSdk<=26 的包；API 29+ 可用 153 或 119）
          = 119 → 不装
          > 119 → 系统保持；仅当设置里打开“统一内核”才装 153
```

## 已定参数
- 时序：方案 A（就绪才挂载；未就绪本次用系统内核，后台下载，下次冷启动生效）
- 存储：外部 /storage/emulated/0/DEH/webview/（解压仍在私有空间，不可外置）
- 探针：Range bytes=0-65535，2xx/206 算成功；冷 12s / 热 5s，取 min；并发 6
- 缓存：测速结果 10 分钟；首选源持久化
- 校验：sha256；不符删档换源，重试 <=2 次
- 许可：镜像表/测速/选择逻辑移植自 komi-store（Apache-2.0），保留声明

## 硬性约束（用户定）
- 内核文件放**外部可见目录** `/storage/emulated/0/DEH/webview/`（用户可手动放入/替换/删除）
- **WebViewUpgrade 原封不动**：不改源码、不 fork、不 patch；只用公开 API（`UpgradeFileSource` / `UpgradeAssetSource`）
  - 推论：放弃“只解压 arm64”的优化（那需要改库源码）；要省空间只能裁剪内核 APK 本身
  - 推论：解压后的 libs 仍由库落在 App 私有空间（约 340MB，两份 so），不可外置

## 启动闸门（用户定，覆盖原方案 A）
- 需要内核的档位（系统 WebView < 119）：**未就绪就不许进入 DSH**，只显示原生部署页（下载/校验/安装进度）
- 不再用系统 WebView 兜底启动
- 系统 WebView >= 119 且未开“统一内核”：系统内核视为就绪，直接进
- 时序硬约束：wvu 只能在 WebView 初始化前挂载 → 部署页必须用**原生 View（不创建 WebView）**，装完自动重启进程后才生效
- 离线通道（待定）：允许把 APK + manifest 手动放进 /sdcard/DEH/webview/，App 扫到即视为已就绪

## 兼容层退场（用户定）
- 停用：JsCompat polyfill 注入、AutoFix 自动注入、Runtime 转译链（localTranspile / ensureAdaptiveWebpatch / patchDshFrontend）、webpatch 下载
- 保留：WebViewProbe 的 UA 解析（仅用于判定档位/选内核）
- 原则改为：**兼容性只靠“装对应内核”，不再靠前端补丁**

## 实现顺序
1. MirrorPicker（纯 Java，可独立单测）
2. KernelDownloader（Range 续传 + sha256）
3. KernelDeployer（状态机 + .state.json）
4. 接 DshApp / MainActivity（就绪才 upgrade，未就绪走系统内核）
