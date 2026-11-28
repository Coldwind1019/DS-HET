package com.deh.mobile;

import android.app.Application;
import android.os.Build;
import android.os.StrictMode;
import android.util.Log;

import com.norman.webviewup.lib.UpgradeCallback;
import com.norman.webviewup.lib.WebViewUpgrade;
import com.norman.webviewup.lib.source.UpgradeFileSource;

import java.io.File;
import java.io.FileOutputStream;

/** 全局单例：持有 Runtime，让前台服务与 Activity 共享同一个运行中的 DSH 进程。 */
public class DshApp extends Application {
    private static final String TAG = "DEH";
    public Runtime runtime;

    @Override
    public void onCreate() {
        super.onCreate();
        // 内嵌 Chromium 内核：必须早于任何 WebView 类加载，否则 wvu 报
        // "only can replace before System WebView init"
        installEmbeddedWebView();
        App.init(this);
        try {
            StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
        } catch (Throwable ignored) {
        }
        runtime = new Runtime(this);
        installCrashHandler();
    }

    /**
     * 用 assets 里自带的 Chromium 153 替换系统 WebView（Android 10+）。
     * WebViewUpgrade 的实现下限是 API 29；更老的设备跳过，回落到
     * 系统 WebView + JsCompat 兼容档位。
     */
    private void installEmbeddedWebView() {
        try {
            com.deh.mobile.kernel.KernelGate.Status st =
                    com.deh.mobile.kernel.KernelGate.evaluate(this);
            Log.i(TAG, "kernel gate: " + st);
            if (!st.needInstall) {
                Log.i(TAG, "wvu: skip (system kernel ok)");
                return;
            }
            if (!st.ready) {
                Log.i(TAG, "wvu: kernel missing -> deploy screen");
                return;
            }
            if (Build.VERSION.SDK_INT < 29) {
                Log.i(TAG, "wvu: skip (sdk=" + Build.VERSION.SDK_INT + " < 29)");
                return;
            }
            final File apk = com.deh.mobile.kernel.KernelGate.installedApk(this);
            if (apk == null || !apk.isFile() || apk.length() <= 0L) {
                Log.i(TAG, "wvu: installed apk missing");
                return;
            }
            WebViewUpgrade.addUpgradeCallback(new UpgradeCallback() {
                @Override
                public void onUpgradeProcess(float p) {
                    Log.i(TAG, "wvu: progress " + p);
                }

                @Override
                public void onUpgradeComplete() {
                    Log.i(TAG, "wvu: complete -> "
                            + WebViewUpgrade.getUpgradeWebViewPackageName()
                            + " v" + WebViewUpgrade.getUpgradeWebViewVersion());
                }

                @Override
                public void onUpgradeError(Throwable t) {
                    Log.i(TAG, "wvu: error " + t);
                }
            });
            Log.i(TAG, "wvu: start upgrade from " + apk);
            WebViewUpgrade.upgrade(new UpgradeFileSource(this, apk));
        } catch (Throwable t) {
            Log.i(TAG, "wvu: setup failed -> " + t);
        }
    }

    private void installCrashHandler() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
                try {
                    File dir = new File("/storage/emulated/0/DEH");
                    if (!dir.exists()) dir.mkdirs();
                    FileOutputStream out = new FileOutputStream(new File(dir, "crash.log"), true);
                    java.io.StringWriter sw = new java.io.StringWriter();
                    error.printStackTrace(new java.io.PrintWriter(sw));
                    String text = "===== " + new java.util.Date() + " thread=" + thread.getName() + " =====\n" + sw.toString() + "\n";
                    out.write(text.getBytes("UTF-8"));
                    out.close();
                } catch (Throwable ignored) {
                }
                if (previous != null) {
                    previous.uncaughtException(thread, error);
                }
            }
        });
    }
}
