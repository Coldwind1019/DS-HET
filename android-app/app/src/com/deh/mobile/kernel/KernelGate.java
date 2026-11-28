package com.deh.mobile.kernel;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;

import java.io.File;

/**
 * 启动闸门：判断“需不需要装内核”和“本地是否已就绪”。
 *
 * 注意：这里故意不调用 android.webkit.WebView 的任何静态方法——
 * 那会提前初始化 WebViewFactory，导致 WebViewUpgrade 报
 * "only can replace before System WebView init"。改用 PackageManager 探测包名。
 */
public final class KernelGate {

    public static final String PREFS = "kernel_gate";
    public static final String K_UNIFIED = "unified_kernel";
    public static final String K_ID = "installed_id";
    public static final String K_FILE = "installed_file";
    public static final String K_AT = "installed_at";
    public static final String K_MANIFEST = "manifest_url";
    /** 首次（未被内置内核替换前）探测到的系统内核 Chromium 主版本。 */
    public static final String K_SYS_CHROME = "system_chrome";
    public static final String K_SYS_UA = "system_ua";

    /** DSH 前端的硬门槛（见 DESIGN.md：ES2024 API）。 */
    public static final int MIN_CHROME = 119;

    /**
     * 系统 WebView 提供者优先级：Google 系 > 厂商包 > com.android.webview（最后，可能是
     * WebViewUpgrade 注入的包，版本号不代表系统内核）。
     */
    private static final String[] CANDIDATES = {
            "com.google.android.webview",
            "com.android.chrome",
            "com.huawei.webview",
            "com.miui.webview",
            "com.oppo.webview",
            "com.vivo.webview",
            "com.bbk.webview",
            "com.android.webview",
    };

    public static final class Status {
        public final boolean needInstall;
        public final boolean ready;
        public final int systemChrome;
        public final String systemPkg;
        public final String systemVersion;
        public final String kernelId;
        public final String reason;

        Status(boolean needInstall, boolean ready, int systemChrome, String systemPkg,
               String systemVersion, String kernelId, String reason) {
            this.needInstall = needInstall;
            this.ready = ready;
            this.systemChrome = systemChrome;
            this.systemPkg = systemPkg;
            this.systemVersion = systemVersion;
            this.kernelId = kernelId;
            this.reason = reason;
        }

        @Override public String toString() {
            return "need=" + needInstall + " ready=" + ready + " chrome=" + systemChrome
                    + " pkg=" + systemPkg + " ver=" + systemVersion + " kernel=" + kernelId
                    + " (" + reason + ")";
        }
    }

    public static Status evaluate(Context ctx) {
        String pkg = "";
        String ver = "";
        int major = 0;
        for (String c : CANDIDATES) {
            try {
                PackageInfo pi = ctx.getPackageManager().getPackageInfo(c, 0);
                if (pi == null) continue;
                pkg = c;
                ver = pi.versionName;
                // 只信任 Google 系包的版本号（Chrome/x.y.z 格式）；厂商包版本号不可映射
                if (c.startsWith("com.google.android.webview") || "com.android.chrome".equals(c)) {
                    major = chromeMajor(ver);
                }
                break;
            } catch (Throwable ignored) {
                // 未安装
            }
        }

        SharedPreferences sp = prefs(ctx);
        boolean unified = sp.getBoolean(K_UNIFIED, false);
        File apk = installedApk(ctx);
        boolean have = apk != null && apk.isFile() && apk.length() > 0L;

        boolean need = Build.VERSION.SDK_INT >= 26 && (unified || major < MIN_CHROME);
        boolean ready = need ? have : true;
        String id = sp.getString(K_ID, "");

        String reason;
        if (!need) {
            reason = "system chrome " + major + " >= " + MIN_CHROME;
        } else if (have) {
            reason = "kernel installed: " + id;
        } else if (unified) {
            reason = "unified kernel on, kernel missing";
        } else {
            reason = "system chrome " + (major == 0 ? "vendor/unknown" : String.valueOf(major))
                    + " < " + MIN_CHROME + ", kernel required";
        }
        return new Status(need, ready, major, pkg, ver, id, reason);
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 外部可见目录：下载落地 + 手动查看。 */
    public static File externalDir() {
        return new File("/storage/emulated/0/DEH/webview");
    }

    /** 私有目录：wvu 的 libs 必须落在可执行分区，所以 APK 也要在这里。 */
    public static File kernelDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "kernel");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File installedApk(Context ctx) {
        String f = prefs(ctx).getString(K_FILE, "");
        if (f == null || f.isEmpty()) return null;
        return new File(kernelDir(ctx), f);
    }

    public static boolean unified(Context ctx) {
        return prefs(ctx).getBoolean(K_UNIFIED, false);
    }

    /** 只信任 Google 系包的版本号；厂商包（如 12.1.2.326）一律返回 0。 */
    public static int chromeMajor(Context ctx) {
        Status s = evaluate(ctx);
        return s.systemChrome;
    }

    static int chromeMajor(String versionName) {
        if (versionName == null) return 0;
        int dot = versionName.indexOf('.');
        String head = dot > 0 ? versionName.substring(0, dot) : versionName;
        try {
            return Integer.parseInt(head.trim());
        } catch (Throwable t) {
            return 0;
        }
    }
}
