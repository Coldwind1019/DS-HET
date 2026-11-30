package com.deh.mobile.browser;

import android.app.Activity;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceResponse;
import android.widget.FrameLayout;

import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URLDecoder;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AI 专用浏览器：常驻 WebView（平时停在屏幕外，可挂到展示页）+ 语义桥 + 动作日志。
 */
public final class BrowserEngine {

    private static final String TAG = "DEH";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final SimpleDateFormat TS = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private static final ArrayDeque<String> LOG = new ArrayDeque<String>();
    private static final ArrayDeque<String> NET = new ArrayDeque<String>();
    private static final int NET_MAX = 500;
    private static final int LOG_MAX = 300;

    private static Activity activity;
    private static WebView web;
    private static volatile boolean ready;
    private static volatile boolean attached;
    private static volatile String currentUrl = "";
    private static volatile String currentTitle = "";
    private static volatile int busy;
    private static String bridgeJs;
    /** 原始（去 wv 的）手机 UA；desktop 模式下换 Windows Chrome UA。 */
    private static volatile String baseUa = "";
    private static final String UA_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    /** 设置 UA 模式：mobile（默认）| desktop | 任意自定义 UA 字符串。会持久化。 */
    public static void applyUa(WebView w, String mode) {
        if (w == null || mode == null || mode.isEmpty() || "mobile".equals(mode)) return;
        String ua = "desktop".equals(mode) ? UA_DESKTOP : mode;
        try {
            w.getSettings().setUserAgentString(ua);
            log("UA -> " + ("desktop".equals(mode) ? "desktop" : ua.substring(0, Math.min(48, ua.length()))));
        } catch (Throwable t) {
            log("UA set failed: " + t);
        }
    }

    /** 切换并记住 UA；同时应用到已创建的 WebView（reload 后生效）。 */
    public static String setUa(String mode) {
        if (mode == null || mode.isEmpty()) return "{\"ok\":false,\"error\":\"mode required: mobile|desktop|<ua>\"}";
        try {
            if (activity != null) {
                activity.getSharedPreferences("deh", 0).edit().putString("browse_ua", mode).commit();
            }
        } catch (Throwable ignored) {
        }
        final String m = mode;
        runMain(new Runnable() {
            @Override public void run() {
                applyUa(web, m);
                if (web != null) {
                    web.reload();
                }
            }
        });
        return "{\"ok\":true,\"mode\":" + q("desktop".equals(m) ? "desktop" : m) + "}";
    }

    private BrowserEngine() {
    }

    public static synchronized void init(final Activity act) {
        if (ready) return;
        activity = act;
        runMain(new Runnable() {
            @Override public void run() {
                try {
                    WebView w = new WebView(act);
                    WebSettings s = w.getSettings();
                    s.setJavaScriptEnabled(true);
                    s.setDomStorageEnabled(true);
                    s.setDatabaseEnabled(true);
                    s.setMediaPlaybackRequiresUserGesture(false);
                    s.setJavaScriptCanOpenWindowsAutomatically(true);
                    s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
                    baseUa = s.getUserAgentString().replace("; wv", "");
                    s.setUserAgentString(baseUa);
                    // 恢复上次选择的 UA（desktop 可打开只认电脑端的网站，如微信网页版）
                    try {
                        String saved = act.getSharedPreferences("deh", 0).getString("browse_ua", null);
                        if (saved != null && !saved.isEmpty()) applyUa(w, saved);
                    } catch (Throwable ignored) {
                    }
                    w.setBackgroundColor(Color.WHITE);
                    w.setAlpha(0.01f);
                    w.setWebViewClient(new WebViewClient() {
                        @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                            if (url == null) return false;
                            if (url.startsWith("http://") || url.startsWith("https://")
                                    || url.startsWith("about:")) {
                                return false;
                            }
                            log("blocked scheme: " + url.substring(0, Math.min(80, url.length())));
                            return true;
                        }

                        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                            try {
                                if (r != null && r.getUrl() != null) {
                                    net(r.getMethod(), r.getUrl().toString());
                                }
                            } catch (Throwable ignored) {
                            }
                            return null;
                        }

                        @Override public void onPageFinished(WebView v, String url) {
                            currentUrl = url == null ? "" : url;
                            currentTitle = v.getTitle() == null ? "" : v.getTitle();
                            evalSync(bridge(), 4000);
                            log("page: " + currentTitle + "  " + currentUrl);
                        }
                    });
                    park(w, act);
                    web = w;
                    ready = true;
                    log("engine ready");
                } catch (Throwable t) {
                    log("init failed: " + t);
                }
            }
        });
    }

    public static boolean isReady() {
        return ready && web != null;
    }

    public static String stat() {
        return "{\"ok\":true,\"url\":" + q(currentUrl) + ",\"title\":" + q(currentTitle)
                + ",\"busy\":" + (busy > 0) + ",\"attached\":" + attached + "}";
    }

    public static String open(String url) {
        if (url == null || url.isEmpty()) return "{\"ok\":false,\"error\":\"url required\"}";
        final String u = url;
        log("open: " + u);
        runMain(new Runnable() {
            @Override public void run() {
                if (web != null) {
                    currentUrl = u;
                    web.loadUrl(u);
                }
            }
        });
        return "{\"ok\":true,\"url\":" + q(u) + "}";
    }

    public static String back() {
        log("back");
        runMain(new Runnable() {
            @Override public void run() {
                if (web != null && web.canGoBack()) web.goBack();
            }
        });
        return "{\"ok\":true}";
    }

    public static String reload() {
        log("reload");
        runMain(new Runnable() {
            @Override public void run() {
                if (web != null) web.reload();
            }
        });
        return "{\"ok\":true}";
    }

    public static String observe() {
        if (!isReady()) return "{\"ok\":false,\"error\":\"engine not ready\"}";
        busy++;
        try {
            evalSync(bridge(), 4000);
            String raw = unwrap(evalSync("window.__lens?window.__lens.collect():'{}'", 8000));
            if (raw == null || raw.isEmpty()) return "{\"ok\":false,\"error\":\"no page\"}";
            log("observe: " + currentTitle);
            return "{\"ok\":true,\"page\":" + raw + "}";
        } finally {
            busy--;
        }
    }

    public static String act(String ref, String action, String value) {
        if (!isReady()) return "{\"ok\":false,\"error\":\"engine not ready\"}";
        if (action == null || action.isEmpty()) return "{\"ok\":false,\"error\":\"action required\"}";
        busy++;
        try {
            log(action + ": " + (ref == null ? "" : ref) + (value == null ? "" : " = " + value));
            String js = "window.__lens?window.__lens.act(" + q(ref) + "," + q(action) + "," + q(value) + "):'{}'";
            String raw = unwrap(evalSync(js, 8000));
            if (raw == null || raw.isEmpty()) return "{\"ok\":false,\"error\":\"no result\"}";
            return raw;
        } finally {
            busy--;
        }
    }

    public static String eval(String code) {
        if (!isReady()) return "{\"ok\":false,\"error\":\"engine not ready\"}";
        if (code == null || code.isEmpty()) return "{\"ok\":false,\"error\":\"code required\"}";
        busy++;
        try {
            log("eval: " + (code.length() > 80 ? code.substring(0, 80) : code));
            String raw = unwrap(evalSync("(function(){try{return JSON.stringify(" + code
                    + ");}catch(e){return JSON.stringify({error:String(e)});}})()", 10000));
            return raw == null ? "{\"ok\":false,\"error\":\"eval timeout\"}"
                    : "{\"ok\":true,\"result\":" + raw + "}";
        } finally {
            busy--;
        }
    }

    /** 展示页：把引擎 WebView 挂到容器里（正常尺寸、可见）。 */
    public static void attachTo(final ViewGroup container) {
        runMain(new Runnable() {
            @Override public void run() {
                WebView w = web;
                if (w == null) return;
                ViewGroup old = (ViewGroup) w.getParent();
                if (old != null) old.removeView(w);
                container.addView(w, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                w.setAlpha(1f);
                w.setTranslationX(0f);
                w.setVisibility(View.VISIBLE);
                w.requestLayout();
                w.invalidate();
                attached = true;
                log("ui: 展示页接管");
            }
        });
    }

    /** 展示页关闭：放回屏幕外，AI 继续用。 */
    public static void detach(ViewGroup container) {
        final ViewGroup c = container;
        runMain(new Runnable() {
            @Override public void run() {
                WebView w = web;
                if (w == null) return;
                if (c != null) c.removeView(w);
                park(w, activity);
                attached = false;
                log("ui: 切回后台");
            }
        });
    }

    private static void park(WebView w, Activity act) {
        try {
            ViewGroup parent = (ViewGroup) act.getWindow().getDecorView();
            int wpx = act.getResources().getDisplayMetrics().widthPixels;
            int hpx = act.getResources().getDisplayMetrics().heightPixels;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(wpx, hpx);
            lp.leftMargin = wpx + 50;
            parent.addView(w, lp);
            w.setAlpha(0.01f);
        } catch (Throwable t) {
            Log.i(TAG, "lens: park failed " + t);
        }
    }

    /** LocalBridge 路由入口：path 为 /browse/ 之后的部分。 */
    public static String route(String path, String query) {
        Map<String, String> p = parse(query);
        if (path == null) path = "";
        if (!isReady()) {
            return "{\"ok\":false,\"error\":\"engine not ready\"}";
        }
        if ("stat".equals(path)) return stat();
        if ("ua".equals(path)) return setUa(p.get("mode"));
        if ("open".equals(path)) {
            // /browse/open?url=...&ua=desktop  先切 UA 再打开（微信网页版这类只认桌面端的站点用）
            if (p.get("ua") != null && !p.get("ua").isEmpty()) setUa(p.get("ua"));
            return open(p.get("url"));
        }
        if ("observe".equals(path)) return observe();
        if ("act".equals(path)) return act(p.get("ref"), p.get("action"), p.get("value"));
        if ("eval".equals(path)) return eval(p.get("js"));
        if ("back".equals(path)) return back();
        if ("reload".equals(path)) return reload();
        if ("ui".equals(path)) return openUi();
        if ("net".equals(path)) {
            if ("clear".equals(p.get("action"))) return netClear();
            int limit = 200;
            try { limit = Integer.parseInt(p.get("limit")); } catch (Throwable ignored) {}
            return netLog(limit);
        }
        return "{\"ok\":false,\"error\":\"unknown browse action\"}";
    }

    /** 打开展示页（AI 也可主动调，让用户看到它在浏览什么）。 */
    public static String openUi() {
        try {
            android.content.Intent i = new android.content.Intent(activity, BrowserActivity.class);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
            return "{\"ok\":true}";
        } catch (Throwable t) {
            return "{\"ok\":false,\"error\":" + q(String.valueOf(t)) + "}";
        }
    }

    private static void net(String method, String url) {
        synchronized (NET) {
            NET.addLast("{\"t\":" + System.currentTimeMillis()
                    + ",\"m\":" + q(method == null ? "GET" : method)
                    + ",\"url\":" + q(url) + "}");
            while (NET.size() > NET_MAX) NET.removeFirst();
        }
    }

    public static String netLog(int limit) {
        StringBuilder sb = new StringBuilder("{\"ok\":true,\"entries\":[");
        synchronized (NET) {
            int from = Math.max(0, NET.size() - Math.max(1, limit));
            boolean first = true;
            for (int i = from; i < NET.size(); i++) {
                if (!first) sb.append(',');
                sb.append(NET.toArray()[i]);
                first = false;
            }
        }
        return sb.append("]}").toString();
    }

    public static String netClear() {
        synchronized (NET) {
            NET.clear();
        }
        return "{\"ok\":true}";
    }

    public static List<String> logSnapshot() {
        synchronized (LOG) {
            return new ArrayList<String>(LOG);
        }
    }

    public static void log(String msg) {
        synchronized (LOG) {
            LOG.addLast(TS.format(new Date()) + "  " + msg);
            while (LOG.size() > LOG_MAX) LOG.removeFirst();
        }
        Log.i(TAG, "lens: " + msg);
    }

    private static void runMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else MAIN.post(r);
    }

    private static String evalSync(final String js, long timeoutMs) {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<String> out = new AtomicReference<String>(null);
        runMain(new Runnable() {
            @Override public void run() {
                WebView w = web;
                if (w == null) {
                    latch.countDown();
                    return;
                }
                try {
                    w.evaluateJavascript(js, new ValueCallback<String>() {
                        @Override public void onReceiveValue(String v) {
                            out.set(v);
                            latch.countDown();
                        }
                    });
                } catch (Throwable t) {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
        }
        return out.get();
    }

    private static String unwrap(String v) {
        if (v == null) return null;
        String t = v.trim();
        if (t.isEmpty() || "null".equals(t)) return null;
        try {
            Object o = new JSONTokener(t).nextValue();
            if (o instanceof String) return (String) o;
            return String.valueOf(o);
        } catch (Throwable e) {
            return t;
        }
    }

    private static String bridge() {
        if (bridgeJs != null) return bridgeJs;
        try {
            InputStream in = activity.getAssets().open("browse/bridge.js");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            bridgeJs = new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            log("bridge load failed: " + t);
            bridgeJs = "";
        }
        return bridgeJs;
    }

    private static Map<String, String> parse(String query) {
        Map<String, String> out = new HashMap<String, String>();
        if (query == null) return out;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            try {
                out.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                        URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    private static String q(String s) {
        if (s == null) return "\"\"";
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
