package com.deh.mobile.browser;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** AI 浏览器展示页：能看到 AI 正在浏览什么、点过什么。 */
public final class BrowserActivity extends Activity {

    private FrameLayout stage;
    private TextView urlView;
    private TextView logView;
    private TextView stateView;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(build());
        BrowserEngine.attachTo(stage);
        refresh();
        handler.post(tick);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(tick);
        BrowserEngine.detach(stage);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        BrowserEngine.back();
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B1020);

        // 顶栏
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(12), dp(16), dp(8));

        TextView title = new TextView(this);
        title.setText("AI 浏览器");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(17);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        stateView = new TextView(this);
        stateView.setText("● 空闲");
        stateView.setTextColor(0xFF6EE7B7);
        stateView.setTextSize(12);
        bar.addView(stateView);

        TextView reload = new TextView(this);
        reload.setText("  刷新  ");
        reload.setTextColor(0xFF7DD3FC);
        reload.setTextSize(13);
        reload.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                BrowserEngine.reload();
            }
        });
        bar.addView(reload);

        TextView hide = new TextView(this);
        hide.setText("  收起  ");
        hide.setTextColor(0xFF7DD3FC);
        hide.setTextSize(13);
        hide.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                finish();
            }
        });
        bar.addView(hide);

        root.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 地址栏
        urlView = new TextView(this);
        urlView.setText("about:blank");
        urlView.setTextColor(0xFFB0B8CC);
        urlView.setTextSize(11);
        urlView.setSingleLine(true);
        urlView.setPadding(dp(16), 0, dp(16), dp(6));
        root.addView(urlView);

        // 舞台
        stage = new FrameLayout(this);
        stage.setBackgroundColor(0xFFFFFFFF);
        root.addView(stage, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 日志
        logView = new TextView(this);
        logView.setTextColor(0xFF7A8599);
        logView.setTextSize(10);
        logView.setPadding(dp(12), dp(8), dp(12), dp(8));
        logView.setBackgroundColor(0xFF060A14);
        root.addView(logView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(150)));

        return root;
    }

    private void refresh() {
        try {
            List<String> logs = BrowserEngine.logSnapshot();
            int from = Math.max(0, logs.size() - 14);
            StringBuilder sb = new StringBuilder();
            for (int i = from; i < logs.size(); i++) {
                sb.append(logs.get(i)).append('\n');
            }
            logView.setText(sb.toString());
            String st = BrowserEngine.stat();
            urlView.setText(extract(st, "url"));
            boolean busy = st.contains("\"busy\":true");
            stateView.setText(busy ? "● AI 执行中" : "● 空闲");
            stateView.setTextColor(busy ? 0xFFFBBF24 : 0xFF6EE7B7);
        } catch (Throwable ignored) {
        }
    }

    private static String extract(String json, String key) {
        String k = "\"" + key + "\":\"";
        int i = json.indexOf(k);
        if (i < 0) return "";
        int start = i + k.length();
        int end = json.indexOf('"', start);
        return end > start ? json.substring(start, end) : "";
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
