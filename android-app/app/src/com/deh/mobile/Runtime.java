package com.deh.mobile;

import android.content.Context;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 独立版运行时：解压内置 rootfs/Node/proot，安装 DSH，按工作区根启动本地 dsh web。
 * 工作区根支持「内部存储」与「应用私有目录」两种，由 Prefs 决定。
 */
public final class Runtime {
    /** 当前 Runtime 实例（供 LocalBridge 等静态类调用 proot）。 */
    public static volatile Runtime current;
    public interface LogListener { void onLog(String line); }
    public interface UrlListener { void onUrl(String url); }

    private static final Pattern URL_PATTERN = Pattern.compile("dsh web:\\s*(http://\\S+)");
    private static final String NODE_DIR = "node-v24.21.0-linux-arm64";
    private static final String GUEST_NODE_BIN = "/usr/local/" + NODE_DIR + "/bin";
    private static final String DSH_BIN = "/usr/local/" + NODE_DIR + "/lib/node_modules/@deepseek-ai/dsh/lib/bin.js";

    private final Context context;
    public final File base;
    /** 旧兼容链（polyfill/转译/webpatch）总开关：已停用，兼容性统一由“装内核”负责。 */
    private static final boolean LEGACY_COMPAT = false;

    public final File rootfs;
    /** 本次启动是否更新过 relay.mjs（更新后需先杀旧 relay）。 */
    private boolean relayScriptUpdated;
    public final File bin;
    public final File tmp;

    /** 工作区根（宿主路径）与容器内路径。 */
    public final File workRoot;
    public final String guestWorkRoot;
    public final String guestHome;

    private Process hostProcess;
    /** 本机 LAN IPv4（WiFi 优先 192.168.x.x，其次 10.x/172.x）。失败返回 null。 */
    /** 供远程 URL 使用（本机 LAN IP）。 */
    public static String lanIpPublic() { return lanIp(); }

    private static String lanIp() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> ifs = java.net.NetworkInterface.getNetworkInterfaces();
            String fallback = null;
            while (ifs != null && ifs.hasMoreElements()) {
                java.net.NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                java.util.Enumeration<java.net.InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress a = addrs.nextElement();
                    if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress()) {
                        String ip = a.getHostAddress();
                        if (ip == null || ip.isEmpty()) continue;
                        // 排除 .1 结尾（热点 AP 网关 / 路由器网关上本机不可达）
                        if (ip.endsWith(".1")) continue;
                        if (ip.startsWith("192.168.")) return ip;
                        if (fallback == null) fallback = ip;
                    }
                }
            }
            return fallback;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 最近一次解析到的 dsh web URL（含 token，供远程控制端取用）。 */
    public static String getLastUrl() { return lastUrl; }

    /** 当前运行的 dsh web 地址（供 Activity 重建时复用）。 */
    public static volatile String lastUrl;

    public Runtime(Context context) {
        current = this;
        this.context = context;
        this.base = new File(context.getFilesDir(), "dsh");
        this.rootfs = new File(base, "rootfs");
        this.bin = new File(base, "bin");
        this.tmp = new File(base, "tmp");

        if ("private".equals(Prefs.workRootMode(context))) {
            File priv = new File(context.getFilesDir(), "work");
            this.workRoot = new File(priv, "DEH");
            this.guestWorkRoot = "/work/DEH";
            this.guestHome = "/work";
        } else {
            this.workRoot = new File(Environment.getExternalStorageDirectory(), "DEH");
            this.guestWorkRoot = "/sdcard/DEH";
            this.guestHome = "/storage/emulated/0";
        }
        if (!workRoot.exists()) workRoot.mkdirs();
    }

    public String workModeLabel() {
        return "private".equals(Prefs.workRootMode(context)) ? "应用私有目录" : "内部存储";
    }

    public boolean isPrepared() {
        return new File(bin, "proot").isFile()
                && new File(bin, "loader").isFile()
                && new File(rootfs, "bin/bash").isFile()
                && new File(rootfs, "usr/local/" + NODE_DIR + "/bin/node").isFile();
    }

    public boolean isInstalled() {
        return isPrepared() && new File(base, ".installed").isFile();
    }

    public void prepare(LogListener log) throws Exception {
        base.mkdirs();
        bin.mkdirs();
        tmp.mkdirs();

        log.onLog("[1/4] 解压 Linux 根文件系统（约 30MB，首次较慢）...");
        extractAsset("runtime/ubuntu-base-arm64.tar.gz", rootfs, log);

        log.onLog("[2/4] 解压 Node.js 运行时（约 56MB）...");
        File usrLocal = new File(rootfs, "usr/local");
        if (!usrLocal.exists() && !usrLocal.mkdirs()) throw new IOException("无法创建 /usr/local");
        extractAsset("runtime/node-linux-arm64.tar.gz", usrLocal, log);

        log.onLog("[3/4] 解压 proot 与依赖库...");
        copyAsset("runtime/proot", new File(bin, "proot"));
        copyAsset("runtime/libtalloc.so.2", new File(bin, "libtalloc.so.2"));
        copyAsset("runtime/libandroid-shmem.so", new File(bin, "libandroid-shmem.so"));
        copyAsset("runtime/loader", new File(bin, "loader"));
        copyAsset("runtime/loader32", new File(bin, "loader32"));
        new File(bin, "proot").setExecutable(true, false);
        new File(bin, "loader").setExecutable(true, false);

        log.onLog("[4/4] 写入初始化脚本...");
        writeInitScript();
        selfCheck(log);
        new File(base, ".prepared").createNewFile();
        log.onLog("运行环境准备完成。");
    }

    /** 从备份包恢复整个 rootfs（跳过首次安装），恢复后 .installed 标记存在。 */
    public void restoreFromBackup(File backupGz, LogListener log) throws Exception {
        base.mkdirs();
        bin.mkdirs();
        tmp.mkdirs();
        log.onLog("[恢复] 正在从备份恢复运行时（" + (backupGz.length() / 1024 / 1024) + " MB），请耐心等待...");
        InputStream in = new FileInputStream(backupGz);
        try {
            TarGzExtractor.extract(in, rootfs, new TarGzExtractor.ProgressListener() {
                @Override
                public void onFile(int count, long bytes) {
                }
            });
        } finally {
            in.close();
        }
        copyAsset("runtime/proot", new File(bin, "proot"));
        copyAsset("runtime/libtalloc.so.2", new File(bin, "libtalloc.so.2"));
        copyAsset("runtime/libandroid-shmem.so", new File(bin, "libandroid-shmem.so"));
        copyAsset("runtime/loader", new File(bin, "loader"));
        copyAsset("runtime/loader32", new File(bin, "loader32"));
        new File(bin, "proot").setExecutable(true, false);
        new File(bin, "loader").setExecutable(true, false);
        new File(base, ".prepared").createNewFile();
        new File(base, ".installed").createNewFile();
        log.onLog("[恢复] 运行时恢复完成（包含 DSH 与历史会话）。");
    }

    public void install(LogListener log) throws Exception {
        writeInitScript();
        log.onLog("开始安装系统依赖与 DeepSeek Harness（需要联网，约 5-20 分钟）...");
        log.onLog("如果长时间无输出属于正常现象（apt/npm 在下载）。");
        int code = runProot("bash /root/.dsh-init.sh", log);
        if (code != 0) {
            throw new IOException("安装失败（退出码 " + code + "）。请检查网络后重试。");
        }
        new File(base, ".installed").createNewFile();
        log.onLog("DeepSeek Harness 安装完成。");
    }

    /** 启动前健康自检（幂等、快速）：允许 install scripts、修复 node-pty spawn-helper 执行位。 */

    /** 检测服务端文件是否被误转译（minify 单行），若是则重装 DSH 恢复。 */
    private void repairDshIfBroken(LogListener log) {
        try {
            File boot = new File(rootfs, "usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-app-boot/lib/index.js");
            if (!boot.isFile()) return;
            // 校验 semver 完整性（npm 安装中断时 semver 会缺 internal/re.js）
            File semverRe = new File(rootfs, "usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/semver/internal/re.js");
            if (!semverRe.isFile()) {
                log.onLog("[修复] 检测到 semver 不完整，正在重装 semver…");
                try {
                    runProot("export PATH=/usr/local/node-v24.21.0-linux-arm64/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin; npm config set registry https://registry.npmmirror.com; npm install --prefix /usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh semver@7 --force 2>&1 | tail -3", log);
                } catch (Exception e) {
                    log.onLog("[修复] semver 重装失败: " + e.getMessage());
                }
            }
            int len = (int) Math.min(boot.length(), 8192);
            byte[] head = new byte[len];
            java.io.FileInputStream in = new java.io.FileInputStream(boot);
            int n = in.read(head);
            in.close();
            if (n <= 0) return;
            String text = new String(head, 0, n, "UTF-8");
            if (text.indexOf('\n') < 0) {
                log.onLog("[修复] 服务端文件被误转译（单行 minify），重装 DSH 组件…");
                runProot("npm i -g @deepseek-ai/dsh@latest --force 2>&1 | tail -3", log);
                log.onLog("[修复] DSH 组件已重装");
            }
        } catch (Throwable t) {
            log.onLog("[修复] 检测失败: " + t);
        }
    }

    private void ensureRuntimeHealth(LogListener log) {
        try {
            String script = "npm config set allow-scripts \"@deepseek-ai/dsh-subprocess-local,koffi,node-pty,@google/genai,protobufjs\" --location=user >/dev/null 2>&1 || true; "
                    + "node /usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-subprocess-local/scripts/ensure-spawn-helper.mjs >/dev/null 2>&1 || true; true";
            runProot(script, log);
        } catch (Throwable t) {
            log.onLog("[自检] 失败: " + t);
        }
    }

    /** 用内置的 ES2017 转译版前端覆盖 DSH Web 前端（兼容旧 WebView）。 */

    /** 根据本机能力下载对应的转译前端到外部存储（一次性，1.3MB）。 */

    private boolean downloadTo(File ext, String url, LogListener log) {
        java.net.HttpURLConnection conn = null;
        try {
            log.onLog("[自适应] 尝试获取: " + url);
            conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "DeepSeekHarnessMobile");
            int code = conn.getResponseCode();
            if (code != 200) {
                log.onLog("[自适应] HTTP " + code);
                return false;
            }
            ext.mkdirs();
            TarGzExtractor.extract(conn.getInputStream(), ext, null);
            return true;
        } catch (Throwable t) {
            log.onLog("[自适应] 获取失败: " + t);
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 手动触发：下载/重新生成兼容前端到外部存储。 */
    public void downloadWebpatchNow(LogListener log) {
        try {
            File ext = new File("/storage/emulated/0/DEH/webpatch");
            if (ext.isDirectory()) {
                File[] olds = ext.listFiles();
                if (olds != null) {
                    for (File f : olds) {
                        deleteTree(f);
                    }
                }
            }
            if (LEGACY_COMPAT) ensureAdaptiveWebpatch(log);
        } catch (Throwable t) {
            log.onLog("[自适应] 手动下载失败: " + t);
        }
    }

    private void deleteTree(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteTree(c);
            }
        }
        f.delete();
    }


    /** 本机转译：内置 transpile.mjs → proot + esbuild（npmmirror）生成匹配当前版本的前端。 */
    private void localTranspile(final String target, LogListener log) {
        try {
            File script = new File("/storage/emulated/0/DEH/transpile.mjs");
            java.io.InputStream in = context.getAssets().open("transpile.mjs");
            java.io.FileOutputStream out = new java.io.FileOutputStream(script);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            in.close();
            out.close();
            String front = "/usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-web-frontend/dist";
            String cmd = "mkdir -p /root/esb; cd /root/esb; "
                    + "[ -d node_modules/esbuild ] || npm i esbuild --registry=https://registry.npmmirror.com --no-audit --no-fund 2>&1 | tail -2; "
                    + "node /storage/emulated/0/DEH/transpile.mjs " + target + " " + front + " /storage/emulated/0/DEH/webpatch 2>&1 | tail -3";
            log.onLog("[自适应] 本机转译（匹配当前 DSH 版本）…");
            runProot(cmd, log);
            File[] files = new File("/storage/emulated/0/DEH/webpatch").listFiles();
            log.onLog("[自适应] 本机转译完成，条目 " + (files == null ? 0 : files.length));
        } catch (Throwable t) {
            log.onLog("[自适应] 本机转译失败: " + t);
        }
    }

    private void ensureAdaptiveWebpatch(LogListener log) {
        try {
            File ext = new File("/storage/emulated/0/DEH/webpatch");
            if (ext.isDirectory() && ext.list() != null && ext.list().length > 0) {
                return;
            }
            com.deh.mobile.JsCompat.Profile p = com.deh.mobile.JsCompat.PROFILE;
            String target = (p != null && p.needsEs2015()) ? "es2015" : "es2017";
            String[] sources = new String[] {
                    "https://github.com/Coldwind1019/DeepSeek-Harness-Mobile/releases/download/v3.0-stable/webpatch-" + target + ".tgz",
                    "https://cdn.jsdelivr.net/gh/Coldwind1019/DeepSeek-Harness-Mobile@main/webpatch-" + target + ".tgz",
                    "https://raw.githubusercontent.com/Coldwind1019/DeepSeek-Harness-Mobile/main/webpatch-" + target + ".tgz"
            };
            boolean ok = false;
            for (String url : sources) {
                if (downloadTo(ext, url, log)) {
                    java.io.File[] files = ext.listFiles();
                    log.onLog("[自适应] 已生成外部 webpatch（" + target + "），条目 " + (files == null ? 0 : files.length));
                    ok = true;
                    break;
                }
            }
            if (!ok) {
                log.onLog("[自适应] 兼容前端下载失败：页面可能残缺，请在设置里点“下载兼容前端”或手动放入 DEH/webpatch");
            }
        } catch (Throwable t) {
            log.onLog("[自适应] 获取/解压失败（降级为原生前端 + polyfill）: " + t);
        }
    }


    private String indexHash(File indexHtml) {
        try {
            byte[] data = new byte[(int) indexHtml.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(indexHtml);
            int n = in.read(data);
            in.close();
            return indexHashText(new String(data, 0, n, "UTF-8"));
        } catch (Throwable t) {
            return "?";
        }
    }

    private String indexHashText(String html) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("assets/(index-[A-Za-z0-9_]+\\.js)").matcher(html);
            if (m.find()) return m.group(1);
        } catch (Throwable ignored) {
        }
        return "?";
    }


    /** 应用插件 client.js 兼容版（76 个插件，sidebar 等旧 WebView 会崩）。 */
    private void applyPluginClients(File webpatchDir, LogListener log) {
        try {
            File plugins = new File(webpatchDir, "plugins");
            if (!plugins.isDirectory()) {
                return;
            }
            File dsh = new File(rootfs, "usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh");
            File target = new File(dsh, "node_modules/@deepseek-ai");
            File[] pkgs = plugins.listFiles();
            int n = 0;
            if (pkgs != null) {
                for (File pkg : pkgs) {
                    File pkgLib = new File(pkg, "lib");
                    File dstLib = new File(target, pkg.getName() + "/lib");
                    if (pkgLib.isDirectory()) {
                        // transform-all 模式：整个 lib 目录（client.js + 依赖模块）
                        n += copyDirTree(pkgLib, dstLib);
                    } else {
                        File cj = new File(pkg, "client.js");
                        if (!cj.isFile()) continue;
                        File dst = new File(target, pkg.getName() + "/lib/client.js");
                        File parent = dst.getParentFile();
                        if (parent != null) parent.mkdirs();
                        copyFile(cj, dst);
                        n++;
                    }
                }
            }
            log.onLog("[兼容] 已应用插件兼容版文件 " + n + " 个");
        } catch (Throwable t) {
            log.onLog("[兼容] 插件兼容应用失败: " + t);
        }
    }

    private void copyFile(File src, File dst) throws java.io.IOException {
        java.io.FileInputStream in = new java.io.FileInputStream(src);
        java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
        in.close();
        out.close();
    }

    private void patchDshFrontend(LogListener log) {
        try {
            File dist = new File(rootfs, "usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-web-frontend/dist");
            if (!dist.isDirectory()) {
                log.onLog("[兼容] DSH 前端目录不存在，跳过");
                return;
            }
            String wv = "unknown";
            try {
                android.content.pm.PackageInfo pi = android.webkit.WebView.getCurrentWebViewPackage();
                if (pi != null && pi.versionName != null) wv = pi.versionName;
            } catch (Throwable ignored) {
            }
            com.deh.mobile.JsCompat.Profile profile = com.deh.mobile.JsCompat.PROFILE;
            log.onLog("[自适应] WebView " + wv + " " + (profile == null ? "未探测" : profile.toString()));
            // 依据 UA 检测到的 Chrome 主版本选择兼容档位
            String tier = "unknown";
            try {
                if (com.deh.mobile.WebViewProbe.LAST != null) {
                    tier = com.deh.mobile.WebViewProbe.LAST.tier();
                }
            } catch (Throwable ignored) {
            }
            log.onLog("[检测] 兼容档位: " + tier);
            if ("native".equals(tier)) {
                log.onLog("[兼容] Chrome 119+：使用原生前端 + 轻量 polyfill");
                return;
            }
            final String transpileTarget = "es2015".equals(tier) ? "es2015" : "es2017";

            // 开源版：外部 webpatch 优先，但必须与当前 DSH 版本匹配（index hash 一致）
            File external = new File("/storage/emulated/0/DEH/webpatch");
            String distHash = indexHash(new File(dist, "index.html"));
            String extHash = "?";
            File extIndex = new File(external, "index.html");
            if (extIndex.isFile()) {
                extHash = indexHash(extIndex);
            }
            boolean extExists = external.isDirectory() && external.list() != null && external.list().length > 0;
            if (extExists && extHash.equals(distHash)) {
                int count = copyDirTree(external, dist);
                log.onLog("[兼容] 已应用外部 webpatch（版本匹配 " + distHash + "），文件数 " + count);
                applyPluginClients(external, log);
                return;
            }
            if (extExists && !extHash.equals(distHash)) {
                log.onLog("[自适应] 外部 webpatch 版本不匹配（" + extHash + " != " + distHash + "），丢弃并本机转译");
                deleteTree(external);
            }
            // 本机转译：按当前 DSH 版本生成匹配前端（不依赖下载 / 不受版本更新影响）
            log.onLog("[自适应] 本机转译当前 DSH 前端（" + distHash + "）…");
            localTranspile(transpileTarget, log);
            File localPatch = new File("/storage/emulated/0/DEH/webpatch");
            if (localPatch.isDirectory()) {
                int c2 = copyDirTree(localPatch, dist);
                log.onLog("[兼容] 已应用本机转译前端，文件数 " + c2);
                applyPluginClients(localPatch, log);
            } else {
                // 私用版兜底：内置 es2017 前端（私用 APK 内含 assets/webpatch）
                try {
                    int builtin = copyAssetTree(context.getAssets(), "webpatch", dist);
                    log.onLog("[兼容] 已应用内置 webpatch（es2017），文件数 " + builtin);
                } catch (Throwable t) {
                    log.onLog("[兼容] 本机转译失败，页面可能残缺（请检查网络/npm）: " + t);
                }
            }
        } catch (Throwable t) {
            log.onLog("[兼容] 前端补丁失败: " + t);
        }
    }


    private int copyDirTree(File src, File dst) throws java.io.IOException {
        if (src.isFile()) {
            dst.getParentFile().mkdirs();
            java.io.FileInputStream in = new java.io.FileInputStream(src);
            java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            in.close();
            out.close();
            return 1;
        }
        File[] children = src.listFiles();
        if (children == null) return 0;
        int total = 0;
        for (File child : children) {
            total += copyDirTree(child, new File(dst, child.getName()));
        }
        return total;
    }

    private int copyAssetTree(android.content.res.AssetManager am, String path, File target) throws java.io.IOException {
        String[] children = am.list(path);
        if (children == null || children.length == 0) {
            java.io.InputStream in = am.open(path);
            target.getParentFile().mkdirs();
            java.io.FileOutputStream fos = new java.io.FileOutputStream(target);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                fos.write(buf, 0, n);
            }
            in.close();
            fos.close();
            return 1;
        }
        int total = 0;
        for (String child : children) {
            total += copyAssetTree(am, path + "/" + child, new File(target, child));
        }
        return total;
    }


    /** 后台检查并自动升级 DSH（不阻塞启动，升级后下次启动生效）。 */

    /** 从 npm registry 拉取可用 DSH 版本列表（新→旧）；24h 缓存 + 离线回退。 */
    public java.util.List<String> listDshVersions(LogListener log) {
        java.util.List<String> out = new java.util.ArrayList<>();
        final File cache = new File("/storage/emulated/0/DEH/.dsh_versions.json");
        try {
            // 24h 内直接用缓存（秒开）
            if (cache.isFile() && System.currentTimeMillis() - cache.lastModified() < 86400000L) {
                out = readVersionCache(cache);
                if (!out.isEmpty()) {
                    log.onLog("[版本] 使用本地缓存（" + out.size() + " 个版本）");
                    return out;
                }
            }
            log.onLog("[版本] 获取 DSH 可用版本…");
            String json = runProotCapture("npm view @deepseek-ai/dsh versions --json 2>/dev/null", 30000);
            if (json != null && json.contains("[")) {
                org.json.JSONArray arr = new org.json.JSONArray(json.trim());
                for (int i = arr.length() - 1; i >= 0 && out.size() < 40; i--) {
                    out.add(arr.getString(i));
                }
                writeVersionCache(cache, out);
            }
            if (out.isEmpty() && cache.isFile()) {
                out = readVersionCache(cache);
                log.onLog("[版本] 网络失败，使用旧缓存（" + out.size() + " 个版本）");
            }
        } catch (Throwable t) {
            log.onLog("[版本] 获取失败: " + t);
            if (cache.isFile()) out = readVersionCache(cache);
        }
        return out;
    }

    private java.util.List<String> readVersionCache(File f) {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            byte[] data = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(data);
            in.close();
            org.json.JSONArray arr = new org.json.JSONArray(new String(data, 0, n, "UTF-8"));
            for (int i = 0; i < arr.length(); i++) out.add(arr.getString(i));
        } catch (Throwable t) {
            // ignore
        }
        return out;
    }

    private void writeVersionCache(File f, java.util.List<String> versions) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (String v : versions) arr.put(v);
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            out.write(arr.toString().getBytes("UTF-8"));
            out.close();
        } catch (Throwable t) {
            // ignore
        }
    }

    /** 校验当前 DSH 是否完整可用（版本 + semver + app-boot）。 */
    public boolean verifyDsh(String expected, StringBuilder why) {
        try {
            File dsh = new File(rootfs, "usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh");
            if (!new File(dsh, "lib/bin.js").isFile()) {
                if (why != null) why.append("缺少 lib/bin.js");
                return false;
            }
            if (!new File(dsh, "node_modules/semver/internal/re.js").isFile()) {
                if (why != null) why.append("semver 不完整（internal/re.js 缺失）");
                return false;
            }
            if (!new File(dsh, "node_modules/@deepseek-ai/dsh-app-boot/lib/index.js").isFile()) {
                if (why != null) why.append("缺少 dsh-app-boot");
                return false;
            }
            if (expected != null) {
                String out = runProotCapture("dsh --version 2>/dev/null | tail -1", 30000);
                if (out == null || !out.contains(expected)) {
                    if (why != null) why.append("版本校验不符（期望 " + expected + "，实际 " + (out == null ? "无输出" : out.trim()) + "）");
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            if (why != null) why.append("校验异常: " + t.getMessage());
            return false;
        }
    }

    /** 安装指定版本的 DSH：预检 → 备份 → 安装 → 校验 → 失败回滚。返回 true=成功。 */
    public boolean installDshVersion(final String version, LogListener log) {
        final String dshPath = "usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh";
        File dshDir = new File(rootfs, dshPath);
        File bakDir = new File(rootfs, dshPath + ".bak");
        try {
            // 1. 预检：磁盘空间（留 2GB 余量）
            long free = new File("/storage/emulated/0").getUsableSpace();
            log.onLog("[版本] 磁盘可用 " + (free / 1024 / 1024) + " MB");
            if (free < 2L * 1024 * 1024 * 1024) {
                log.onLog("[版本] 空间不足（需 ≥2GB），取消安装");
                return false;
            }
            // 2. 预检：registry 可达
            String ping = runProotCapture("npm ping --registry=https://registry.npmmirror.com 2>&1 | tail -1", 20000);
            log.onLog("[版本] registry: " + (ping == null ? "无响应（继续尝试）" : ping.trim()));
            // 3. 备份当前版本（原子性：失败可回滚）
            if (bakDir.exists()) deleteTree(bakDir);
            if (dshDir.exists()) {
                log.onLog("[版本] 备份当前版本…");
                if (!dshDir.renameTo(bakDir)) {
                    log.onLog("[版本] 备份失败，保守取消");
                    return false;
                }
            }
            // 4. 安装
            log.onLog("[版本] 安装 DSH " + version + " …（可能需要几分钟）");
            runProot("export PATH=/usr/local/node-v24.21.0-linux-arm64/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin; "
                    + "npm config set registry https://registry.npmmirror.com >/dev/null 2>&1; "
                    + "npm i -g @deepseek-ai/dsh@" + version + " 2>&1 | tail -5; "
                    + "node /usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-subprocess-local/scripts/ensure-spawn-helper.mjs >/dev/null 2>&1 || true; true", log);
            // 5. 校验
            StringBuilder why = new StringBuilder();
            boolean ok = verifyDsh(version, why);
            log.onLog("[版本] 校验: " + (ok ? "通过" : "失败（" + why + "）"));
            // 6. 失败回滚
            if (!ok) {
                log.onLog("[版本] 回滚到旧版本…");
                deleteTree(dshDir);
                if (bakDir.exists()) bakDir.renameTo(dshDir);
                log.onLog("[版本] 已回滚，当前版本未变");
                return false;
            }
            // 7. 成功：清理备份 + 清空 webpatch（下次启动重转译）
            deleteTree(bakDir);
            deleteTree(new File("/storage/emulated/0/DEH/webpatch"));
            log.onLog("[版本] 已切换到 " + version + "（兼容前端已清空，重启后自动重新转译）");
            return true;
        } catch (Throwable t) {
            log.onLog("[版本] 安装异常: " + t);
            // 异常也回滚
            try {
                if (dshDir.exists()) deleteTree(dshDir);
                if (bakDir.exists()) bakDir.renameTo(dshDir);
            } catch (Throwable ignored) {}
            return false;
        }
    }

    /** 执行命令并返回 stdout（通过临时文件捕获）。 */
    public String runProotCapture(String cmd, int timeoutMs) {
        try {
            File out = new File("/storage/emulated/0/DEH/.probe-out.txt");
            if (out.exists()) out.delete();
            runProot(cmd + " > /storage/emulated/0/DEH/.probe-out.txt 2>&1", null);
            if (!out.isFile()) return null;
            byte[] data = new byte[(int) out.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(out);
            int n = in.read(data);
            in.close();
            return new String(data, 0, n, "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    /** 独立的 relay 重启脚本：pkill 在脚本里执行，避免杀掉当前 shell 自身。 */
    private void writeRelayRestartScript(java.io.File dir) {
        try {
            String sh = "#!/bin/bash\n"
                    + "export PATH=/usr/local/node-v24.21.0-linux-arm64/bin:$PATH\n"
                    + "pkill -f \"node relay\\.mjs$\" 2>/dev/null\n"
                    + "sleep 1\n"
                    + "cd /storage/emulated/0/DEH/liveshare || exit 0\n"
                    + "nohup node relay.mjs >> relay.log 2>&1 < /dev/null &\n"
                    + "sleep 1\n";
            java.io.File f = new java.io.File(dir, "restart-relay.sh");
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            out.write(sh.getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
        }
    }

    /** 内置 relay.mjs：缺失/损坏时释放整版；已有文件只做已知 bug 的定点修补，不整体覆盖。 */
    private void ensureRelayScript(LogListener log) {
        ensureViewerHtml(log);
        try {
            String builtin = readAsset("liveshare-relay.mjs");
            if (builtin == null || builtin.isEmpty()) return;
            java.io.File dir = new java.io.File("/storage/emulated/0/DEH/liveshare");
            dir.mkdirs();
            java.io.File target = new java.io.File(dir, "relay.mjs");
            String have = readText(target);
            String next;
            boolean wholeFile;
            // 内置版本带了新能力（远控档不注入 carrier）时，整文件覆盖，保证设备 relay 跟上
            if (have != null && have.contains("__liveshare/owner-credential") && builtin.contains("remote tier: no carrier") && !have.contains("remote tier: no carrier")) {
                next = builtin;
                wholeFile = true;
            } else if (have == null || have.isEmpty() || !have.contains("__liveshare/owner-credential")) {
                next = builtin;
                wholeFile = true;
            } else {
                String patched = patchRelayOrigin(have);
                // 若修补结果仍带着“无反斜杠”的错误正则，直接用内置完整版兜底
                if (patched.contains("https?://[A-Za-z0-9._:-]+$")) patched = builtin;
                if (patched.equals(have)) {
                    writeRelayRestartScript(dir); // 保证重启脚本始终存在
                    return; // 文件已最新
                }
                next = patched;
                wholeFile = false;
            }
            // 覆盖前备份
            try {
                if (target.isFile()) {
                    java.nio.file.Files.copy(target.toPath(),
                            new java.io.File(dir, "relay.mjs.bak").toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Throwable ignored) {
            }
            java.io.FileOutputStream out = new java.io.FileOutputStream(target);
            out.write(next.getBytes("UTF-8"));
            out.close();
            relayScriptUpdated = true;
            writeRelayRestartScript(dir);
            ensureViewerHtml(log);
            log.onLog(wholeFile ? "[relay] 已释放内置 relay.mjs" : "[relay] 已修补 relay.mjs 的 origin 问题");
        } catch (Throwable t) {
            log.onLog("[relay] relay.mjs 自愈失败: " + t);
        }
    }

    /** viewer.html：缺失或旧版时用内置版本覆盖（纯静态页，风险低）。 */
    private void ensureViewerHtml(LogListener log) {
        try {
            String builtin = readAsset("liveshare-viewer.html");
            if (builtin == null || builtin.isEmpty()) return;
            java.io.File dir = new java.io.File("/storage/emulated/0/DEH/liveshare");
            dir.mkdirs();
            java.io.File target = new java.io.File(dir, "viewer.html");
            String have = readText(target);
            if (builtin.equals(have)) return;
            try {
                if (target.isFile()) {
                    java.nio.file.Files.copy(target.toPath(),
                            new java.io.File(dir, "viewer.html.bak").toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Throwable ignored) {
            }
            java.io.FileOutputStream out = new java.io.FileOutputStream(target);
            out.write(builtin.getBytes("UTF-8"));
            out.close();
            log.onLog("[relay] 已更新 viewer.html");
        } catch (Throwable t) {
            log.onLog("[relay] viewer.html 更新失败: " + t);
        }
    }

    /** 只修一处：授权页 postMessage 的 targetOrigin 误用 location.origin。 */
    private static String patchRelayOrigin(String src) {
        try {
            String closeBad = "setTimeout(()=>window.close(),300)";
            if (src.contains(closeBad)) {
                // 不要立即关闭授权页：前端拿到 postMessage 后还要 redeem，关太快会被判 cancelled
                src = src.replace(closeBad, "setTimeout(function(){},30000)");
            }
            String broken = "return /^https?://[A-Za-z0-9._:-]+$/.test(o)?o:'*'";
            if (src.contains(broken)) {
                src = src.replace(broken,
                        "if(o.indexOf('http://')!==0&&o.indexOf('https://')!==0)o='*';return o||'*'");
            }
            String bad = ",location.origin)}catch";
            if (!src.contains(bad)) return src;
            String expr = "(function(){try{var o=new URLSearchParams(location.search).get('origin')||'';"
                    + "if(o.indexOf('http://')!==0&&o.indexOf('https://')!==0)o='*';"
                    + "return o||'*'}catch(e){return '*'}})()";
            return src.replace(bad, "," + expr + ")}catch");
        } catch (Throwable t) {
            return src;
        }
    }

    private String readText(java.io.File f) {
        try {
            if (f == null || !f.isFile()) return "";
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(b);
            in.close();
            return new String(b, 0, n, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }



    /** 内置插件：APK assets/plugins/* → /storage/emulated/0/DEH/plugins/（按内容哈希决定是否覆盖）。 */
    private void releasePlugins(LogListener log) {
        try {
            java.io.File dst = new java.io.File("/storage/emulated/0/DEH/plugins");
            dst.mkdirs();
            String[] names = context.getAssets().list("plugins");
            if (names == null || names.length == 0) return;
            for (String name : names) {
                java.io.File dir = new java.io.File(dst, name);
                // 远控插件：开关关闭时不释放，并把已有目录删掉（用户要求：关闭=删除，不再检测释放）
                if ("dsh-liveshare-remote".equals(name) && !Prefs.remoteTier(context)) {
                    if (dir.exists()) {
                        deleteTree(dir);
                        log.onLog("[插件] dsh-liveshare-remote 已关闭，删除插件目录");
                    } else {
                        log.onLog("[插件] dsh-liveshare-remote 未启用（不释放）");
                    }
                    continue;
                }
                // stamp 用 lib/index.js（插件逻辑本体）：只改 package.json 之外的代码也能触发更新
                String pkg = readAsset("plugins/" + name + "/package.json");
                String entry = readAsset("plugins/" + name + "/lib/index.js");
                String basis = (entry == null ? "" : entry) + "|" + (pkg == null ? "" : pkg);
                String stamp = Integer.toHexString(basis.hashCode()) + "-" + basis.length();
                java.io.File verFile = new java.io.File(dir, ".version");
                String have = "";
                try {
                    have = new String(java.nio.file.Files.readAllBytes(verFile.toPath()), "UTF-8").trim();
                } catch (Throwable ignored) {
                }
                if (stamp.equals(have)) {
                    log.onLog("[插件] " + name + " 已是最新");
                    continue;
                }
                deleteTree(dir);
                copyAssetTree("plugins/" + name, dir);
                try {
                    java.nio.file.Files.write(verFile.toPath(), stamp.getBytes("UTF-8"));
                } catch (Throwable ignored) {
                }
                log.onLog("[插件] 已释放内置插件 " + name);
            }
            linkBuiltinPlugins(log);
        } catch (Throwable t) {
            log.onLog("[插件] 内置插件释放失败: " + t);
        }
    }

    private String readAsset(String path) {
        try (java.io.InputStream in = context.getAssets().open(path)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    private void copyAssetTree(String assetPath, java.io.File dest) throws Exception {
        String[] kids = context.getAssets().list(assetPath);
        if (kids == null || kids.length == 0) {
            java.io.File parent = dest.getParentFile();
            if (parent != null) parent.mkdirs();
            try (java.io.InputStream in = context.getAssets().open(assetPath);
                 java.io.FileOutputStream os = new java.io.FileOutputStream(dest)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
        } else {
            dest.mkdirs();
            for (String k : kids) copyAssetTree(assetPath + "/" + k, new java.io.File(dest, k));
        }
    }

    /** 在 proot 里给内置插件建 link，并写进 profile 的 bundles。
     *  插件实体复制进 DSH 安装目录：/storage 下没有 node_modules，Node 从那里解析
     *  @deepseek-ai/* 会失败（插件加载时报 undefined.render），复制后与官方包同源。 */
    private void linkBuiltinPlugins(LogListener log) {
        String cmd = "REMOTE_TIER=" + (Prefs.remoteTier(context) ? "1" : "0") + "; "
                + "DSD=/usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@local; "
                + "mkdir -p /root/.dsh/profiles/web/node_modules/@local \"$DSD\"; "
                + "for d in /storage/emulated/0/DEH/plugins/*; do "
                + "  [ -d \"$d\" ] || continue; n=$(basename \"$d\"); "
                + "  if [ \"$n\" = \"dsh-liveshare-remote\" ] && [ \"$REMOTE_TIER\" != \"1\" ]; then echo '[plugin] skip liveshare-remote (off)'; continue; fi; "
                + "  rm -rf \"$DSD/$n\"; cp -r \"$d\" \"$DSD/$n\" 2>/dev/null; "
                + "  ln -sfn \"$DSD/$n\" \"/root/.dsh/profiles/web/node_modules/@local/$n\"; "
                + "done; "
                + "node -e \"const fs=require('fs');const f='/root/.dsh/profiles/web/package.json';"
                + "let p={};try{p=JSON.parse(fs.readFileSync(f,'utf8'))}catch(e){};"
                + "p.dsh=p.dsh||{};p.dsh.profile=p.dsh.profile||{};"
                + "let b=p.dsh.profile.bundles||[];"
                + "for(const n of fs.readdirSync('/storage/emulated/0/DEH/plugins')){const id='@local/'+n;if(!b.includes(id))b.push(id);}"
                + "p.dsh.profile.bundles=b;fs.writeFileSync(f,JSON.stringify(p,null,2));"
                + "console.log('[plugin] builtin linked '+JSON.stringify(b));\"";
        try {
            runProot(cmd, log);
        } catch (Throwable t) {
            log.onLog("[插件] link 失败: " + t);
        }
    }

    /**
     * 把 APK 内置的 AI 能力脚本释放到外部存储。
     * 目标文件已存在则跳过（保留用户的修改版）。
     */
    private void releaseBuiltinAssets(LogListener log) {
        java.io.File dir = new java.io.File("/storage/emulated/0/DEH");
        if (!dir.exists() && !dir.mkdirs()) {
            log.onLog("[assets] 无法创建 " + dir);
            return;
        }
        int released = 0;
        // AI 能调用的脚本统一放 docs/bin/（每次覆盖，保证入口最新）
        final String[] scripts = {"phone-tools.sh", "otg-adb.sh", "browse.sh", "bridge.sh", "shizuku.sh", "dhizuku.sh", "liveshare-remote.sh"};
        java.io.File binDir = new java.io.File(dir, "docs/bin");
        binDir.mkdirs();
        for (String name : scripts) {
            java.io.File out = new java.io.File(binDir, name);
            try (java.io.InputStream in = context.getAssets().open("docs/bin/" + name);
                 java.io.FileOutputStream os = new java.io.FileOutputStream(out)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                released++;
                log.onLog("[assets] 已更新 docs/bin/" + name);
            } catch (Throwable t) {
                log.onLog("[assets] docs/bin/" + name + " 释放失败: " + t);
            }
            // 清理旧位置（DEH 根）的副本，避免两个入口
            try {
                java.io.File old = new java.io.File(dir, name);
                if (old.isFile()) old.delete();
            } catch (Throwable ignored) {
            }
        }
        // 会话标题扫描器：App「会话清理」依赖它（根目录，覆盖保证有）
        try {
            try (java.io.InputStream in = context.getAssets().open("docs/bin/session-titles.mjs");
                 java.io.FileOutputStream os = new java.io.FileOutputStream(new java.io.File(dir, "session-titles.mjs"))) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            log.onLog("[assets] 已更新 session-titles.mjs");
        } catch (Throwable t) {
            log.onLog("[assets] session-titles.mjs 更新失败: " + t);
        }
        // 工作区根的 AGENTS.md：AI 能力入口，每次启动覆盖为最新版
        try {
            try (java.io.InputStream in = context.getAssets().open("AGENTS.md");
                 java.io.FileOutputStream os = new java.io.FileOutputStream(new java.io.File(dir, "AGENTS.md"))) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            log.onLog("[assets] 已更新 AGENTS.md（AI 能力入口）");
        } catch (Throwable t) {
            log.onLog("[assets] AGENTS.md 更新失败: " + t);
        }
        // 教程统一释放到 DEH/docs/（存在不覆盖），并清理旧位置的同名副本
        try {
            String[] docs = context.getAssets().list("docs");
            if (docs != null && docs.length > 0) {
                java.io.File ddir = new java.io.File(dir, "docs");
                ddir.mkdirs();
                for (String name : docs) {
                    if (!name.endsWith(".md")) continue;
                    java.io.File out = new java.io.File(ddir, name);
                    if (!out.exists()) {
                        try (java.io.InputStream in = context.getAssets().open("docs/" + name);
                             java.io.FileOutputStream os = new java.io.FileOutputStream(out)) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                            released++;
                            log.onLog("[assets] 已释放 docs/" + name);
                        } catch (Throwable t) {
                            log.onLog("[assets] docs/" + name + " 释放失败: " + t);
                        }
                    }
                    // 旧位置（根目录 / ai-docs/）的副本删掉，避免重复
                    try {
                        // AGENTS.md 是工作区根的能力入口，不能删
                        if (name.equals("AGENTS.md")) continue;
                        java.io.File oldRoot = new java.io.File(dir, name);
                        if (oldRoot.isFile()) oldRoot.delete();
                        java.io.File oldAi = new java.io.File(dir, "ai-docs/" + name);
                        if (oldAi.isFile()) oldAi.delete();
                    } catch (Throwable ignored) {
                    }
                }
                // docs/bin/README.md：脚本清单（子目录文件单独释放）
                try {
                    java.io.File binReadme = new java.io.File(ddir, "bin/README.md");
                    if (!binReadme.exists()) {
                        binReadme.getParentFile().mkdirs();
                        try (java.io.InputStream in = context.getAssets().open("docs/bin/README.md");
                             java.io.FileOutputStream os = new java.io.FileOutputStream(binReadme)) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                        }
                        log.onLog("[assets] 已释放 docs/bin/README.md");
                    }
                } catch (Throwable t) {
                    log.onLog("[assets] docs/bin/README.md 释放失败: " + t);
                }
                java.io.File ad = new java.io.File(dir, "ai-docs");
                String[] left = ad.list();
                if (ad.isDirectory() && left != null && left.length == 0) ad.delete();
                log.onLog("[assets] 教程已集中到 " + ddir.getAbsolutePath());
            }
        } catch (Throwable t) {
            log.onLog("[assets] 教程释放失败: " + t);
        }
        try {
            java.lang.Runtime.getRuntime().exec(new String[]{"chmod", "755",
                    new java.io.File(dir, "docs/bin/phone-tools.sh").getAbsolutePath(),
                    new java.io.File(dir, "docs/bin/otg-adb.sh").getAbsolutePath()}).waitFor();
        } catch (Throwable ignored) {
        }
        log.onLog("[assets] 内置脚本释放完成（新增 " + released + " 个）");
    }

    private void autoUpdateAsync(final LogListener log) {
        if (!Prefs.autoUpdate(context)) {
            log.onLog("[更新] 自动更新已关闭");
            return;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    log.onLog("[更新] 检查 DSH 新版本...");
                    String script = "npm config delete disturl >/dev/null 2>&1 || true; "
                            + "npm config set fund false >/dev/null 2>&1 || true; "
                            + "npm config set update-notifier false >/dev/null 2>&1 || true; "
                            + "npm config set audit false >/dev/null 2>&1 || true; "
                            + "echo '[维护] 清理 npm 废弃配置完成'; "
                            + "echo '[维护] 更新系统包（apt upgrade，可能较慢）...'; "
                            + "apt-get update >/dev/null 2>&1; "
                            + "apt-get -y upgrade 2>&1 | tail -3; "
                            + "echo '[维护] 检查 pnpm...'; "
                            + "npm i -g pnpm@latest 2>&1 | tail -2; "
                            + "echo '[维护] 检查 DSH...'; "
                            + "if [ -d /storage/emulated/0/DEH/webpatch ] && [ -n \"$(ls -A /storage/emulated/0/DEH/webpatch 2>/dev/null)\" ]; then echo '[更新] 已存在兼容前端，跳过 DSH 更新以保持前端一致'; else "
                            + "latest=$(npm view @deepseek-ai/dsh version 2>/dev/null | tail -1); "
                            + "current=$(dsh --version 2>/dev/null | tail -1); "
                            + "if [ -n \"$latest\" ] && [ \"$latest\" != \"$current\" ]; then "
                            + "  echo \"[更新] 发现新版本 $latest（当前 $current），开始更新...\"; "
                            + "  npm config set allow-scripts \"@deepseek-ai/dsh-subprocess-local,koffi,node-pty,@google/genai,protobufjs\" --location=user >/dev/null 2>&1 || true; "
                            + "  npm i -g @deepseek-ai/dsh@latest 2>&1 | tail -5; "
                            + "  node /usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-subprocess-local/scripts/ensure-spawn-helper.mjs >/dev/null 2>&1 || true; "
                            + "  echo \"[更新] 完成，下次启动生效\"; "
                            + "else echo \"[更新] DSH 已是最新版本 $current\"; fi; fi; "
                            + "node /usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-subprocess-local/scripts/ensure-spawn-helper.mjs >/dev/null 2>&1 || true; "
                            + "echo '[维护] 完成'";
                    runProot(script, log);
                    // npm 更新 DSH 会覆盖前端 dist → 重新应用兼容前端（幂等）
                    try {
                        if (LEGACY_COMPAT) patchDshFrontend(log);
                    } catch (Throwable t2) {
                        log.onLog("[兼容] 维护后重新应用前端失败: " + t2);
                    }
                } catch (Throwable t) {
                    log.onLog("[更新] 检查失败: " + t);
                }
            }
        }, "dsh-auto-update");
        thread.setDaemon(true);
        thread.start();
    }

    public Process startHost(final LogListener log, final UrlListener urlListener) throws Exception {
        if (hostProcess != null && hostProcess.isAlive()) {
            log.onLog("[启动] 检测到 DSH 进程已在运行，复用现有实例");
            if (lastUrl != null && !lastUrl.isEmpty()) {
                urlListener.onUrl(lastUrl);
            }
            return hostProcess;
        }
        log.onLog("[启动] 准备 DSH 环境...");
        repairDshIfBroken(log);
        killStaleHosts(log);
        // 端口占用兜底：用 Shizuku shell 权限 + 容器内 pkill 杀旧的 dsh web 进程
        try {
            if ("granted".equals(ShizukuBridge.status())) {
                ShizukuBridge.run("pkill -f 'dsh/lib/bin.js web' 2>/dev/null; sleep 1; true", 15000);
                log.onLog("[启动] 已用 Shizuku 清理旧 dsh 进程");
            }
        } catch (Throwable t) {
            log.onLog("[启动] Shizuku 清理跳过: " + t);
        }
        try {
            runProot("pkill -f 'dsh/lib/bin.js web' 2>/dev/null; sleep 1; true", log);
            log.onLog("[启动] 已用容器内 pkill 清理旧 dsh 进程");
        } catch (Throwable t) {
            log.onLog("[启动] 容器内清理跳过: " + t);
        }
        ensureRuntimeHealth(log);
        if (LEGACY_COMPAT) patchDshFrontend(log);
        // 自动更新已移除：用户可在设置里自主选择 DSH 版本
        // 每次启动：重写 cordis.patch.yml（保留 zh-think，按开关决定是否加 liveshare，格式必须正确）
        try {
            StringBuilder patch = new StringBuilder();
            patch.append("# 中文思考插件\n");
            patch.append("- insert:\n");
            patch.append("    - id: dsh-zh-think\n");
            patch.append("      name: '@local/dsh-zh-think'\n");
            patch.append("      config:\n");
            patch.append("        mode: all\n");
            patch.append("        dedupe: true\n");
            patch.append("        injectOnStep: first\n");
            patch.append("        text: ''\n");

            // 会话共享远控：随内置 patch 一起挂载
            patch.append("- insert:\n");
            patch.append("    - id: liveshare-remote\n");
            patch.append("      name: '@local/dsh-liveshare-remote'\n");

            // 只在 AUTO 标记块内更新，块外内容（用户/其它插件配置）一律不动。
            String beginMark = "# >>> DSH-MOBILE AUTO BEGIN >>>";
            String endMark = "# <<< DSH-MOBILE AUTO END <<<";
            String autoBlock = beginMark + "\n" + patch.toString() + endMark + "\n";
            String b64 = android.util.Base64.encodeToString(autoBlock.getBytes("UTF-8"), android.util.Base64.NO_WRAP);
            String cmd = "echo '" + b64 + "' | base64 -d > /tmp/dshm_auto_block.yml; "
                    + "for p in /root/.dsh/profiles/*/cordis.patch.yml; do "
                    + "if grep -q 'DSH-MOBILE AUTO BEGIN' \"$p\" 2>/dev/null; then "
                    + "python3 - \"$p\" /tmp/dshm_auto_block.yml <<'PY'\n"
                    + "import sys\n"
                    + "p,blockf=sys.argv[1],sys.argv[2]\n"
                    + "s=open(p).read()\n"
                    + "block=open(blockf).read()\n"
                    + "b='# >>> DSH-MOBILE AUTO BEGIN >>>'\n"
                    + "e='# <<< DSH-MOBILE AUTO END <<<'\n"
                    + "i=s.index(b); j=s.index(e)+len(e)\n"
                    + "n=s[:i]+block.rstrip('\\n')+s[j:]\n"
                    + "open(p,'w').write(n)\n"
                    + "PY\n"
                    + "echo \"[patch] updated $p\"; "
                    + "elif [ ! -f \"$p\" ]; then cp /tmp/dshm_auto_block.yml \"$p\"; echo \"[patch] created $p\"; "
                    + "else echo \"[patch] kept $p (no auto block)\"; fi; "
                    + "done";
            runProot(cmd, log);
            log.onLog("[patch] cordis.patch.yml 已重写（liveshare=" + Prefs.liveshare(context) + "）");
        } catch (Throwable t) {
            log.onLog("[patch] 重写失败: " + t);
        }
        // 抗更新：DSH 升级会覆盖会话导入插件的 lib/*.js，启动时把外部补丁恢复回去
        try {
            runProot("D=/usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-deepseek-chat-import; "
                    + "P=/storage/emulated/0/DEH/import-plugin-patch; "
                    + "if [ -d \"$P\" ] && [ -d \"$D/lib\" ]; then "
                    + "cp \"$P/index.js\" \"$D/lib/index.js\" 2>/dev/null; "
                    + "cp \"$P/client.js\" \"$D/lib/client.js\" 2>/dev/null; "
                    + "echo '[import-patch] 已恢复会话导入插件补丁'; "
                    + "else echo '[import-patch] 未找到补丁或插件目录'; fi", log);
        } catch (Throwable t) {
            log.onLog("[import-patch] 恢复失败: " + t);
        }
        // 内置 AI 能力脚本：首次启动从 APK assets 释放到 /storage/emulated/0/DEH/（存在不覆盖）
        releaseBuiltinAssets(log);
        // relay.mjs 自愈：版本不一致就覆盖，随后重启 relay
        ensureRelayScript(log);
        releasePlugins(log);
        String killOld = "for p in /proc/[0-9]*; do pid=${p#/proc/}; [ \"$pid\" = \"$$\" ] && continue; cmd=$(tr '\\0' ' ' < \"$p/cmdline\" 2>/dev/null); case \"$cmd\" in node\\ *dsh/lib/bin.js\\ web*) kill -9 \"$pid\" 2>/dev/null;; esac; done; sleep 1; ";
        String prep = "[ -x /usr/local/node-v24.21.0-linux-arm64/bin/pnpm ] || npm i -g pnpm >/dev/null 2>&1; [ -x /usr/bin/adb ] || apt-get install -y android-tools-adb >/dev/null 2>&1; ";
        // DSH Web 永远绑 127.0.0.1（本机 WebView 在安全上下文，功能完整）；
        // 远程控制由 HTTPS 代理（38602）对外，控制端用 https 访问（安全上下文）
        String webHost = "127.0.0.1";
        // App 开关 = 权威：按 Prefs.liveshare 同步 profile.bundles
        try {
            boolean lsOn = Prefs.liveshare(context);
            String sync = "node -e \""
                    + "const fs=require('fs');const f='/root/.dsh/profiles/web/package.json';"
                    + "let p={};try{p=JSON.parse(fs.readFileSync(f,'utf8'))}catch(e){};"
                    + "p.dsh=p.dsh||{};p.dsh.profile=p.dsh.profile||{};"
                    + "let b=(p.dsh.profile.bundles||[]).filter((x)=>x!=='@local/dsh-liveshare-full');"
                    + (lsOn
                        ? "if(!b.includes('@deepseek-ai/dsh-experimental-liveshare'))b.push('@deepseek-ai/dsh-experimental-liveshare');"
                        : "b=b.filter((x)=>x!=='@deepseek-ai/dsh-experimental-liveshare');")
                    + "p.dsh.profile.bundles=b;fs.writeFileSync(f,JSON.stringify(p,null,2));"
                    + "console.log('[plugin] liveshare=" + (lsOn ? "on" : "off") + " bundles='+JSON.stringify(b));\"";
            runProot(sync, log);
            // 清理我们自己的实验包（不再使用）
            runProot("rm -rf /root/.dsh/profiles/web/node_modules/@local/dsh-liveshare-full "
                    + "/root/node_modules/@local/dsh-liveshare-full "
                    + "/usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@local/dsh-liveshare-full 2>/dev/null; "
                    + "rm -f /root/.dsh/profiles/web/node_modules/@deepseek-ai /root/.dsh/profiles/web/node_modules/ws 2>/dev/null; "
                    + "echo '[plugin] ours cleaned'; ", log);
        } catch (Throwable t) {
            log.onLog("[plugin] sync failed: " + t);
        }
        String relayStart = "export PATH=/usr/local/node-v24.21.0-linux-arm64/bin:$PATH; "
                + "bash /storage/emulated/0/DEH/liveshare/restart-relay.sh 2>/dev/null; "
                // 端口已监听就跳过（force-stop 会连带杀掉旧 relay，无需 pkill）
                + "if ! curl -s -m 1 http://127.0.0.1:38700/__liveshare/owner-credential >/dev/null 2>&1; then "
                + "  cd /storage/emulated/0/DEH/liveshare 2>/dev/null && (nohup node relay.mjs >> /storage/emulated/0/DEH/liveshare/relay.log 2>&1 < /dev/null &) ; "
                + "  cd / >/dev/null 2>&1; "
                + "fi; sleep 1; "
                + "echo '[relay] probe:' $(curl -s -m 2 http://127.0.0.1:38700/__liveshare/owner-credential 2>/dev/null | head -c 60); ";
        // drawai 的视频运行环境需要 symlink，/sdcard 不支持 -> 落到容器内 ext4 目录
        String drawaiEnv = "export DRAWAI_VIDEO_RUNTIME_DIR=/root/.drawai-runtime; "
                + "export DRAWAI_CHROME_PATH=/root/chrome-headless/chrome-headless-shell-linux-arm64/headless_shell; ";
        String command = killOld + relayStart + prep + drawaiEnv + "node " + DSH_BIN + " web --host " + webHost + " --port 38600 --no-open < /dev/null; echo '[dsh] exit=' $?";
        ProcessBuilder builder = prootBuilder(command);
        builder.redirectErrorStream(true);
        final Process process = builder.start();
        hostProcess = process;

        final AtomicBoolean urlSent = new AtomicBoolean(false);
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        log.onLog("[dsh] " + line);
                        Matcher m = URL_PATTERN.matcher(line);
                        if (m.find()) {
                            // **每次**都用最新 URL（DSH 重启后 token 会变，旧 token 会 401）
                            lastUrl = m.group(1);
                            if (!urlSent.get()) {
                                urlSent.set(true);
                                urlListener.onUrl(m.group(1));
                            }
                        }
                    }
                } catch (Exception e) {
                    log.onLog("[dsh] 读取输出失败: " + e.getMessage());
                }
            }
        }, "dsh-host-reader");
        reader.setDaemon(true);
        reader.start();

        Thread watchdog = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(45000);
                    if (!urlSent.get()) log.onLog("[dsh] 启动较慢（45 秒未检测到地址），继续等待...");
                } catch (InterruptedException ignored) {
                }
            }
        }, "dsh-startup-watch");
        watchdog.setDaemon(true);
        watchdog.start();
        return process;
    }

    public boolean isHostRunning() {
        return hostProcess != null && lastUrl != null;
    }

    public void stopHost() {
        if (hostProcess != null) {
            hostProcess.destroy();
            hostProcess = null;
        }
    }

    /** 宿主层清理：杀同 uid 的 node/bash 旧进程（不依赖 cmdline 读取权限）。 */
    private void killStaleHosts(LogListener log) {
        diagLine("killStaleHosts start");
        try {
            File[] procs = new File("/proc").listFiles();
            if (procs == null) return;
            int self = android.os.Process.myPid();
            int myUid = android.os.Process.myUid();
            for (File proc : procs) {
                String name = proc.getName();
                if (!name.matches("\\d+")) continue;
                int pid;
                try {
                    pid = Integer.parseInt(name);
                } catch (Exception e) {
                    continue;
                }
                if (pid == self) continue;
                try {
                    byte[] commBytes = new byte[64];
                    java.io.FileInputStream commIn = new java.io.FileInputStream(new File(proc, "comm"));
                    int commLen = commIn.read(commBytes);
                    commIn.close();
                    String comm = commLen > 0 ? new String(commBytes, 0, commLen, "UTF-8").trim() : "";
                    if (!"node".equals(comm)) continue;
                    // 只清理 dsh web 进程，避免误杀自检/更新等 bash 进程
                    byte[] cmdBytes = new byte[512];
                    java.io.FileInputStream cmdIn = new java.io.FileInputStream(new File(proc, "cmdline"));
                    int cmdLen = cmdIn.read(cmdBytes);
                    cmdIn.close();
                    String cmdline = cmdLen > 0 ? new String(cmdBytes, 0, cmdLen, "UTF-8") : "";
                    if (!cmdline.contains("dsh/lib/bin.js") || !cmdline.contains("web")) continue;

                    boolean sameUid = false;
                    java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                            new java.io.FileInputStream(new File(proc, "status")), "UTF-8"));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("Uid:")) {
                            String[] parts = line.trim().split("\\s+");
                            if (parts.length > 1 && String.valueOf(myUid).equals(parts[1])) sameUid = true;
                            break;
                        }
                    }
                    reader.close();
                    if (sameUid) {
                        log.onLog("[启动] 清理旧进程 pid=" + pid + " (" + comm + ")");
                        diagLine("kill pid=" + pid + " comm=" + comm);
                        try {
                            android.os.Process.killProcess(pid);
                        } catch (Throwable ignored) {
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            Thread.sleep(800);
            diagLine("killStaleHosts done");
        } catch (Throwable ignored) {
        }
    }

    private static void diagLine(String message) {
        try {
            File dir = new File("/storage/emulated/0/DEH");
            if (!dir.exists()) dir.mkdirs();
            java.io.FileOutputStream out = new java.io.FileOutputStream(new File(dir, "diag.log"), true);
            String line = new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(new java.util.Date())
                    + " [runtime] " + message + "\n";
            out.write(line.getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
        }
    }

    private void ensurePnpm(LogListener log) throws Exception {
        File pnpm = new File(rootfs, "usr/local/" + NODE_DIR + "/bin/pnpm");
        if (!pnpm.exists()) {
            log.onLog("[启动] 未检测到 pnpm，正在安装...");
            int code = runProot("npm i -g pnpm", log);
            if (code != 0) throw new IOException("安装 pnpm 失败（退出码 " + code + "）");
            log.onLog("[启动] pnpm 安装完成");
        }
    }

    private void ensureAdb(LogListener log) throws Exception {
        writeAdbHelper();
        File adb = new File(rootfs, "usr/bin/adb");
        if (!adb.exists()) {
            log.onLog("[adb] 未检测到 adb，正在安装（约 30 秒）...");
            int code = runProot("apt-get install -y android-tools-adb", log);
            if (code != 0) log.onLog("[adb] 安装失败（退出码 " + code + "）");
        }
    }

    private void writeInitScript() throws IOException {
        File script = new File(rootfs, "root/.dsh-init.sh");
        script.getParentFile().mkdirs();
        StringBuilder sb = new StringBuilder();
        sb.append("#!/bin/bash\n");
        sb.append("set -e\n");
        sb.append("export PATH=" + GUEST_NODE_BIN + ":/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\n");
        sb.append("export HOME=/root\n");
        sb.append("export DEBIAN_FRONTEND=noninteractive\n");
        sb.append("echo 'nameserver 223.5.5.5' > /etc/resolv.conf\n");
        sb.append("echo 'nameserver 8.8.8.8' >> /etc/resolv.conf\n");
        sb.append("sed -i 's|http://archive.ubuntu.com/ubuntu/|http://mirrors.aliyun.com/ubuntu/|g; s|http://security.ubuntu.com/ubuntu/|http://mirrors.aliyun.com/ubuntu/|g' /etc/apt/sources.list.d/ubuntu.sources 2>/dev/null || true\n");
        sb.append("sed -i 's|http://archive.ubuntu.com/ubuntu|http://mirrors.aliyun.com/ubuntu|g; s|http://security.ubuntu.com/ubuntu|http://mirrors.aliyun.com/ubuntu|g' /etc/apt/sources.list 2>/dev/null || true\n");
        sb.append("apt-get update\n");
        sb.append("apt-get -y upgrade || true\n");
        sb.append("apt-get install -y --no-install-recommends build-essential python3 ca-certificates curl git android-tools-adb\n");
        sb.append("npm config set registry https://registry.npmmirror.com\n");
        sb.append("unset npm_config_disturl 2>/dev/null || true\n");
        sb.append("npm config set allow-scripts \"@deepseek-ai/dsh-subprocess-local,koffi,node-pty,@google/genai,protobufjs\" --location=user 2>/dev/null || true\n");
        sb.append("npm i -g @deepseek-ai/dsh\n");
        sb.append("DSHDIR=/usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh\n");
        sb.append("if [ ! -f $DSHDIR/node_modules/semver/internal/re.js ]; then echo '[fix] semver 不完整，重新安装'; npm install --prefix $DSHDIR semver@7 --force 2>&1 | tail -2; fi\n");
        sb.append("if [ ! -f $DSHDIR/node_modules/semver/internal/re.js ]; then echo '[fix] semver 仍缺失，尝试全量重装'; npm i -g @deepseek-ai/dsh --force 2>&1 | tail -3; fi\n");
        sb.append("node /usr/local/node-v24.21.0-linux-arm64/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-subprocess-local/scripts/ensure-spawn-helper.mjs 2>/dev/null || true\n");
        sb.append("npm i -g pnpm\n");
        // 用户开关：启用 liveshare 时把 bundle 写进所有 profile 的 cordis.patch.yml
        sb.append("if [ -f /root/.dsh/liveshare.on ]; then\n");
        sb.append("  for p in /root/.dsh/profiles/*/cordis.patch.yml; do\n");
        sb.append("    [ -f \"$p\" ] || continue\n");
        sb.append("    grep -q 'dsh-experimental-liveshare' \"$p\" 2>/dev/null || { \n");
        sb.append("      printf '%s\\n' '- insert:' '    - id: liveshare-viewer-declarations' '      name: \'@deepseek-ai/dsh-experimental-liveshare/viewer-declarations\'' '    - id: liveshare-share-host' '      name: \'@deepseek-ai/dsh-experimental-liveshare\'' >> \"$p\"\n");
        sb.append("      echo \"[liveshare] 已写入 $p\";\n");
        sb.append("    };\n");
        sb.append("  done\n");
        sb.append("fi\n");
        sb.append("echo '[DSH-INIT] 安装完成'\n");
        writeText(script, sb.toString());
        script.setExecutable(true, false);
    }

    private void writeAdbHelper() throws IOException {
        File script = new File(rootfs, "root/adb-connect.sh");
        script.getParentFile().mkdirs();
        StringBuilder sb = new StringBuilder();
        sb.append("#!/bin/bash\n");
        sb.append("export PATH=" + GUEST_NODE_BIN + ":/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\n");
        sb.append("export HOME=/root\n");
        sb.append("adb start-server >/dev/null 2>&1\n");
        sb.append("if [ -n \"$1\" ]; then\n");
        sb.append("  pair_port=$(adb mdns services 2>/dev/null | grep '_adb-tls-pairing' | grep -o '127\\.0\\.0\\.1:[0-9]*' | head -n1)\n");
        sb.append("  if [ -n \"$pair_port\" ]; then adb pair \"$pair_port\" \"$1\"; else echo '[adb] 未发现配对服务，请确认已开启无线调试'; fi\n");
        sb.append("fi\n");
        sb.append("connect_port=$(adb mdns services 2>/dev/null | grep '_adb-tls-connect' | grep -o '127\\.0\\.0\\.1:[0-9]*' | head -n1)\n");
        sb.append("if [ -n \"$connect_port\" ]; then adb connect \"$connect_port\"; else adb connect 127.0.0.1:5555; fi\n");
        sb.append("adb devices\n");
        writeText(script, sb.toString());
        script.setExecutable(true, false);
    }

    private void selfCheck(LogListener log) {
        log.onLog("[CHECK] rootfs bash exists=" + new File(rootfs, "bin/bash").exists());
        log.onLog("[CHECK] proot loader exists=" + new File(bin, "loader").exists());
    }

    public int runProot(String command, LogListener log) throws Exception {
        ProcessBuilder builder = prootBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"));
        String line;
        while ((line = reader.readLine()) != null) log.onLog(line);
        return process.waitFor();
    }

    private ProcessBuilder prootBuilder(String command) {
        List<String> cmd = new ArrayList<String>();
        String nativeDir = context.getApplicationInfo().nativeLibraryDir;
        File proot = new File(nativeDir, "libproot.so");
        File loader = new File(nativeDir, "libprootloader.so");

        cmd.add(proot.getAbsolutePath());
        cmd.add("-0");
        cmd.add("--link2symlink");
        cmd.add("-r");
        cmd.add(rootfs.getAbsolutePath());
        cmd.add("-b");
        cmd.add("/dev");
        cmd.add("-b");
        cmd.add("/proc");
        cmd.add("-b");
        cmd.add("/sys");
        if (new File("/storage").exists()) {
            cmd.add("-b");
            cmd.add("/storage:/storage");
        }
        if (new File("/storage/emulated/0").exists()) {
            cmd.add("-b");
            cmd.add("/storage/emulated/0:/sdcard");
        }
        if ("private".equals(Prefs.workRootMode(context))) {
            cmd.add("-b");
            cmd.add(new File(context.getFilesDir(), "work").getAbsolutePath() + ":/work");
        }
        cmd.add("-w");
        cmd.add(guestWorkRoot);
        cmd.add("/usr/bin/env");
        cmd.add("-i");
        cmd.add("HOME=" + guestHome);
        cmd.add("DSH_HOME=/root/.dsh");
        cmd.add("TERM=xterm-256color");
        cmd.add("DISPLAY=:0");
        cmd.add("WAYLAND_DISPLAY=wayland-0");
        cmd.add("PATH=" + GUEST_NODE_BIN + ":/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        cmd.add("/bin/bash");
        cmd.add("-l");
        cmd.add("-c");
        cmd.add(command);

        ProcessBuilder builder = new ProcessBuilder(cmd);
        builder.directory(bin);
        Map<String, String> env = builder.environment();
        env.put("LD_LIBRARY_PATH", nativeDir);
        env.put("PROOT_TMP_DIR", tmp.getAbsolutePath());
        env.put("PROOT_NO_SECCOMP", "1");
        env.put("PROOT_LOADER", loader.getAbsolutePath());
        env.put("DISPLAY", ":0");
        env.put("WAYLAND_DISPLAY", "wayland-0");
        return builder;
    }

    private void extractAsset(String assetName, File dest, LogListener log) throws Exception {
        InputStream in = null;
        try {
            in = context.getAssets().open(assetName);
            TarGzExtractor.extract(in, dest, new TarGzExtractor.ProgressListener() {
                @Override
                public void onFile(int count, long bytes) {
                }
            });
        } finally {
            if (in != null) in.close();
        }
    }

    private void copyAsset(String assetName, File dest) throws Exception {
        InputStream in = context.getAssets().open(assetName);
        try {
            dest.getParentFile().mkdirs();
            OutputStream out = new FileOutputStream(dest);
            try {
                byte[] buf = new byte[65536];
                int read;
                while ((read = in.read(buf)) >= 0) out.write(buf, 0, read);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    private static void writeText(File file, String text) throws IOException {
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(text.getBytes("UTF-8"));
        } finally {
            out.close();
        }
    }

    public static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }
}
