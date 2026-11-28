package com.deh.mobile.phone;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;

import com.deh.mobile.Logx;
import com.deh.mobile.ShizukuBridge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.List;

/**
 * 手机版 see-now 完全体：连续截图 → HSV 变化分 → 三判据（切点/积分/兜底）→ 去重
 * → 档位 → 拼图（灰条+编号）→ 与 UI 树结合（每帧界面摘要 + 文本清单）。
 *
 * 召唤式：/phone/see?sec=N&fps=M
 */
public final class PhoneSee {

    // ===== see-now 口径参数 =====
    static final int GW = 64, GH = 36;
    static final double REF_SCORE = 4.0;
    static final double CUT_ABS = 12.0;
    static final double CUT_SPIKE = 2.5;
    static final double CUT_MIN_GAP = 0.4;
    static final double INTEGRAL_SEC = 3.0;
    static final double MARK_MIN_GAP = 0.5;
    static final double SILENT_FLOOR = 20.0;
    static final double DUP_MIN = 3.0;
    static final int MAX_KEEP = 48;
    static final int COLS = 4;
    static final int CELL_W = 360, CELL_H = 800;

    /** 一帧的完整记录。 */
    static final class Frame {
        double t;
        Bitmap bmp;
        float[] hsv;
        double score;
        int tier = 1;
        String via = "start";
        String uiAct = "";
        String uiTexts = "";
    }

    /** 运行状态（供 decide 修改）。 */
    static final class State {
        List<Frame> kept = new ArrayList<>();
        Frame lastKept = null;
        double acc = 0, lastCut = -1e9, lastBound = -1e9;
        int cuts = 0, marks = 0, floors = 0, dup = 0;
    }

    // ---------------------------------------------------------------- 抓图

    private static Bitmap grab(File out) {
        try {
            ShizukuBridge.run("screencap -p '" + out.getAbsolutePath() + "'", 15000);
            if (!out.isFile() || out.length() < 100) return null;
            // 解码时直接降采样 4 倍：1440×3168 → 360×792，拼图和变化分都够用，
            // 解码和 getPixel 快一个数量级（see 从 2.8s/帧 降到 ~0.4s/帧）
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 4;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(out.getAbsolutePath(), opts);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- 变化分

    static float[] gridHsv(Bitmap bm) {
        float[] out = new float[GW * GH * 3];
        if (bm == null) return out;
        int w = bm.getWidth(), h = bm.getHeight();
        for (int gy = 0; gy < GH; gy++) {
            for (int gx = 0; gx < GW; gx++) {
                int x0 = clamp((int) ((gx + 0.25) * w / GW), 0, w - 1);
                int x1 = clamp((int) ((gx + 0.75) * w / GW), 0, w - 1);
                int y0 = clamp((int) ((gy + 0.25) * h / GH), 0, h - 1);
                int y1 = clamp((int) ((gy + 0.75) * h / GH), 0, h - 1);
                int ca = bm.getPixel(x0, y0), cb = bm.getPixel(x1, y0);
                int cc = bm.getPixel(x0, y1), cd = bm.getPixel(x1, y1);
                int r = (Color.red(ca) + Color.red(cb) + Color.red(cc) + Color.red(cd)) / 4;
                int g = (Color.green(ca) + Color.green(cb) + Color.green(cc) + Color.green(cd)) / 4;
                int b = (Color.blue(ca) + Color.blue(cb) + Color.blue(cc) + Color.blue(cd)) / 4;
                float[] hsv = rgbToHsv(r, g, b);
                int i = (gy * GW + gx) * 3;
                out[i] = hsv[0];
                out[i + 1] = hsv[1];
                out[i + 2] = hsv[2];
            }
        }
        return out;
    }

    static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    static float[] rgbToHsv(int r, int g, int b) {
        float rn = r / 255f, gn = g / 255f, bn = b / 255f;
        float max = Math.max(rn, Math.max(gn, bn));
        float min = Math.min(rn, Math.min(gn, bn));
        float d = max - min;
        float hue = 0;
        if (d != 0) {
            if (max == rn) hue = ((gn - bn) / d) % 6f;
            else if (max == gn) hue = (bn - rn) / d + 2f;
            else hue = (rn - gn) / d + 4f;
            hue *= 60f;
            if (hue < 0) hue += 360f;
        }
        return new float[]{(hue / 360f) * 255f,
                max == 0 ? 0 : (d / max) * 255f,
                max * 255f};
    }

    static double scorePair(float[] prev, float[] cur) {
        if (prev == null) return 0;
        double sum = 0;
        int n = cur.length / 3;
        for (int i = 0; i < cur.length; i += 3) {
            double dh = Math.abs(cur[i] - prev[i]);
            double hueDiff = Math.min(dh, 255 - dh);
            double hueWeight = Math.min(cur[i + 1], prev[i + 1]) / 255.0;
            sum += hueDiff * hueWeight
                    + Math.abs(cur[i + 1] - prev[i + 1])
                    + Math.abs(cur[i + 2] - prev[i + 2]);
        }
        return Math.min(255, sum / (n * 3.0));
    }

    // ---------------------------------------------------------------- UI 摘要

    static String[] uiSummary() {
        try {
            PhoneUiService svc = PhoneUiService.get();
            if (svc == null) return new String[]{"", ""};
            String dump = svc.dumpUi(60);
            if (dump == null) return new String[]{"", ""};
            JSONObject o = new JSONObject(dump);
            JSONArray nodes = o.optJSONArray("nodes");
            String pkg = o.optString("pkg", "");
            StringBuilder sb = new StringBuilder();
            if (nodes != null) {
                for (int i = 0; i < nodes.length() && i < 60; i++) {
                    JSONObject n = nodes.optJSONObject(i);
                    if (n == null) continue;
                    String tx = n.optString("text", "").trim();
                    if (tx.isEmpty()) tx = n.optString("desc", "").trim();
                    if (tx.isEmpty()) continue;
                    if (sb.indexOf(tx) >= 0) continue;
                    sb.append(tx);
                    if (sb.length() > 160) break;
                    sb.append(" | ");
                }
            }
            return new String[]{pkg, sb.toString()};
        } catch (Throwable t) {
            return new String[]{"", ""};
        }
    }

    // ---------------------------------------------------------------- 三判据

    static boolean keep(State st, Frame f, String via) {
        if (st.lastKept != null && f.hsv != null) {
            double dup = scorePair(st.lastKept.hsv, f.hsv);
            if (dup < DUP_MIN && !"cut".equals(via) && !"floor".equals(via)) {
                st.dup++;
                return false;
            }
        }
        if (st.kept.size() >= MAX_KEEP) return false;
        st.kept.add(f);
        st.lastKept = f;
        return true;
    }

    static void decide(State st, Frame f, double prevScore, double nextScore) {
        if (f.score >= CUT_ABS) {
            boolean spike = nextScore < 0
                    || (f.score > CUT_SPIKE * Math.max(1, Math.max(prevScore, nextScore)));
            if (spike && f.t - st.lastCut >= CUT_MIN_GAP) {
                st.lastCut = f.t;
                st.acc = 0;
                st.lastBound = f.t;
                if (keep(st, f, "cut")) {
                    st.cuts++;
                    f.via = "cut"; f.tier = 1;
                    String[] ui = uiSummary();
                    f.uiAct = ui[0]; f.uiTexts = ui[1];
                }
                return;
            }
        }
        st.acc += f.score;
        if (st.acc >= REF_SCORE * 2 * INTEGRAL_SEC && f.t - st.lastBound >= MARK_MIN_GAP) {
            f.via = "mark"; f.tier = 3;
            if (keep(st, f, "mark")) {
                st.marks++;
                st.acc = 0;
                st.lastBound = f.t;
                String[] ui = uiSummary();
                f.uiAct = ui[0]; f.uiTexts = ui[1];
            }
            return;
        }
        if (f.t - st.lastBound >= SILENT_FLOOR) {
            f.via = "floor"; f.tier = 2;
            if (keep(st, f, "floor")) {
                st.floors++;
                st.lastBound = f.t;
                String[] ui = uiSummary();
                f.uiAct = ui[0]; f.uiTexts = ui[1];
            }
        }
    }

    // ---------------------------------------------------------------- 采集帧（供 Node see-now 管线）

    /** 采集 sec 秒 × fps 帧 → 存 PNG 到目录，返回目录路径（JSON）。 */
    public static String captureFrames(int sec, int fps) {
        // 优先进 MediaProjection 连续采集（raw，快一个数量级）；没有授权再回退 screencap
        try {
            if (PhoneAudio.hasProjection()) {
                String r = PhoneScreenCapture.captureFramesRaw(sec, fps);
                if (r != null && r.contains("\"ok\":true")) return r;
            }
        } catch (Throwable ignored) {}
        try {
            int fpsClamped = Math.max(1, Math.min(4, fps));
            int total = Math.max(1, Math.min(80, sec * fpsClamped));
            long interval = 1000L / fpsClamped;
            File dir = new File("/storage/emulated/0/DEH/.phone/frames");
            if (dir.isDirectory()) {
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
            } else dir.mkdirs();
            int ok = 0;
            for (int i = 0; i < total; i++) {
                File out = new File(dir, String.format("frame_%04d.png", i));
                try {
                    ShizukuBridge.run("screencap -p '" + out.getAbsolutePath() + "'", 15000);
                    if (out.isFile() && out.length() > 100) ok++;
                } catch (Throwable ignored) {}
                try { Thread.sleep(interval); } catch (Throwable ignored) {}
            }
            JSONObject o = new JSONObject();
            o.put("ok", ok > 0);
            o.put("dir", dir.getAbsolutePath());
            o.put("frames", ok);
            return o.toString();
        } catch (Throwable t) {
            return "{\"ok\":false,\"error\":\"" + t.toString().replace("\"", "'") + "\"}";
        }
    }

    // ---------------------------------------------------------------- 主流程

    // ---------------------------------------------------------------- see-on-phone 算法（Pipeline 版）

    /** 新版 see：直接复用 see-on-phone 的 Cuts/Pipeline/Packer/Tiers/Sheet。 */
    public static String see(int sec, int fps) {
        // 完全对齐 see-on-phone：ScreenSee = 采集 + 原样 Pipeline + Sheet.compose
        return com.dsh.eye.ScreenSee.see(sec, fps);
    }

    /** Bitmap → 指定尺寸 rgb24。 */
    static byte[] toRgb24(Bitmap src, int w, int h) {
        ByteBuffer bb = ByteBuffer.allocate(w * h * 3);
        int[] pix = new int[w * h];
        Bitmap scaled = Bitmap.createScaledBitmap(src, w, h, true);
        scaled.getPixels(pix, 0, w, 0, 0, w, h);
        for (int i = 0; i < pix.length; i++) {
            int c = pix[i];
            bb.put((byte) (c >> 16 & 0xff));
            bb.put((byte) (c >> 8 & 0xff));
            bb.put((byte) (c & 0xff));
        }
        scaled.recycle();
        return bb.array();
    }

    // ---------------------------------------------------------------- 拼图

    static String compose(List<Frame> frames) {
        try {
            if (frames.isEmpty()) return null;
            int rows = (int) Math.ceil(frames.size() / (double) COLS);
            int W = COLS * CELL_W;
            int H = rows * CELL_H;
            Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(out);
            c.drawColor(Color.rgb(24, 24, 28));
            Paint pad = new Paint();
            pad.setColor(Color.rgb(42, 42, 46));
            Paint imgP = new Paint();
            imgP.setFilterBitmap(true);
            Paint num = new Paint();
            num.setColor(Color.rgb(255, 235, 59));
            num.setTextSize(30);
            for (int i = 0; i < frames.size(); i++) {
                Frame f = frames.get(i);
                int cx = (i % COLS) * CELL_W;
                int cy = (i / COLS) * CELL_H;
                c.drawRect(cx, cy, cx + CELL_W - 1, cy + CELL_H - 1, pad);
                c.drawBitmap(f.bmp, null, new Rect(cx, cy, cx + CELL_W - 1, cy + CELL_H - 1), imgP);
                c.drawText(String.valueOf(i + 1), cx + 8, cy + 36, num);
                f.bmp.recycle();
            }
            File f = new File("/storage/emulated/0/DEH/.phone", "see_" + System.currentTimeMillis() + ".png");
            FileOutputStream fos = new FileOutputStream(f);
            out.compress(Bitmap.CompressFormat.PNG, 80, fos);
            fos.close();
            out.recycle();
            return f.getAbsolutePath();
        } catch (Throwable t) {
            Logx.e("phone-see compose", t);
            return null;
        }
    }
}
