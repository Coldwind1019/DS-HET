package com.deh.mobile;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** 临时 WebView：打开 DeepSeek（登录后）→ 执行导出脚本 → 保存 Markdown。 */
public class DeepSeekWebActivity extends Activity {
    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        Button exportBtn = new Button(this);
        exportBtn.setText("导出（可多选 → ZIP）");
        root.addView(exportBtn);

        webView = new WebView(this);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage msg) {
                android.util.Log.i("DSHEXPORT", msg.messageLevel() + " @" + msg.lineNumber() + ": " + msg.message());
                return true;
            }
        });
        webView.addJavascriptInterface(new Bridge(), "DSH");
        root.addView(webView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        webView.loadUrl("https://chat.deepseek.com");

        exportBtn.setOnClickListener(v -> runExport());
    }

    private String loadScript() {
        try (InputStream in = getAssets().open("ds_export.js")) {
            byte[] buf = new byte[in.available()];
            in.read(buf);
            return new String(buf, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private void runExport() {
        String js = loadScript();
        if (js.isEmpty()) {
            Toast.makeText(this, "脚本缺失", Toast.LENGTH_SHORT).show();
            return;
        }
        webView.evaluateJavascript(js, null);
        android.util.Log.i("DSHEXPORT", "注入脚本长度=" + js.length());
        webView.postDelayed(() -> webView.evaluateJavascript(
            "'DSMD='+(typeof DSMD)+' makeZip='+(typeof makeZip)+' multi='+(window.__DSMD_MULTI__===true)+' panel='+(!!document.getElementById('__dsmd_panel'))+' choice='+(!!document.getElementById('__dsmd_choice'))",
            v -> {
                android.util.Log.i("DSHEXPORT", "探测: " + v);
                Toast.makeText(DeepSeekWebActivity.this, "探测: " + v, Toast.LENGTH_LONG).show();
            }), 1500);
        Toast.makeText(this, "已注入脚本：请在弹出的面板里勾选会话", Toast.LENGTH_LONG).show();

        final int[] tries = {0};
        final Runnable[] poll = new Runnable[1];
        poll[0] = new Runnable() {
            @Override public void run() {
                webView.evaluateJavascript(
                    "JSON.stringify({zip:(window.__DSMD_ZIP||''),name:(window.__DSMD_ZIPNAME||''),md:(window.__DSMD_MD||'')})",
                    value -> {
                        boolean done = false;
                        try {
                            if (value != null && value.length() > 10 && !"null".equals(value)) {
                                String v = unescapeJsonString(value);
                                org.json.JSONObject o = new org.json.JSONObject(v);
                                String zipB64 = o.optString("zip", "");
                                String zipName = o.optString("name", "deepseek-export.zip");
                                String md = o.optString("md", "");
                                if (zipB64.length() > 100) {
                                    byte[] data = android.util.Base64.decode(zipB64, android.util.Base64.DEFAULT);
                                    File out = new File("/storage/emulated/0/DEH/" + zipName);
                                    try (FileOutputStream fos = new FileOutputStream(out)) { fos.write(data); }
                                    Toast.makeText(DeepSeekWebActivity.this,
                                        "已保存 ZIP: " + out.getAbsolutePath(), Toast.LENGTH_LONG).show();
                                    done = true;
                                } else if (md.length() > 10) {
                                    File out = new File("/storage/emulated/0/DEH/deepseek_export.md");
                                    try (FileOutputStream fos = new FileOutputStream(out)) { fos.write(md.getBytes("UTF-8")); }
                                    Toast.makeText(DeepSeekWebActivity.this,
                                        "已保存 Markdown: " + out.getAbsolutePath(), Toast.LENGTH_LONG).show();
                                    done = true;
                                }
                            }
                        } catch (Throwable t) {
                            Toast.makeText(DeepSeekWebActivity.this, "保存失败: " + t, Toast.LENGTH_LONG).show();
                            done = true;
                        }
                        if (done) return;
                        tries[0]++;
                        if (tries[0] < 40) {
                            webView.postDelayed(poll[0], 1500);
                        } else {
                            Toast.makeText(DeepSeekWebActivity.this,
                                "未检测到导出结果：请在面板里勾选会话并点「导出选中为 ZIP」", Toast.LENGTH_LONG).show();
                        }
                    });
            }
        };
        webView.postDelayed(poll[0], 3000);
    }


    private static String unescapeJsonString(String json) {
        // 去掉外层引号并还原常见转义
        String s = json;
        if (s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
        return s.replace("\\n", "\n").replace("\\t", "\t").replace("\\\"", "\"")
                .replace("\\\\", "\\").replace("\\u003c", "<").replace("\\u003e", ">")
                .replace("\\u0026", "&").replace("\\r", "\r");
    }

    private class Bridge {
        @JavascriptInterface
        public void save(String md) { /* reserved */ }
    }
}
