package com.dsh.eye;

import android.graphics.Bitmap;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;

/**
 * 屏幕捕获版「看一眼」：与 see-on-phone 的 Looker 对齐——
 * 采集帧 → 原样 Pipeline（切点/档位/排布/拼图）→ Sheet.compose 出 JPEG。
 *
 * 唯一替换：相机（CameraEngine）→ 屏幕捕获（MediaProjection，PhoneScreenCapture）。
 * 打分分辨率与 see-on-phone 的 Looker 一致：240×320。
 */
public final class ScreenSee {

    /** 与 Looker.SCORE_W/H 一致。 */
    static final int SCORE_W = 240;
    static final int SCORE_H = 320;

    private ScreenSee() { }

    /** 采集 sec 秒（fps 帧率）→ 跑完整 see-on-phone 管线 → 返回 JSON。 */
    public static String see(int sec, int fps) {
        try {
            Pipeline.Opts opts = new Pipeline.Opts();
            opts.width = SCORE_W;
            opts.height = SCORE_H;
            opts.fps = Math.max(1, Math.min(12, fps));
            opts.queueDepth = 64;   // 保留全部 sheet（默认 1 会挤掉旧图）
            Pipeline pipe = new Pipeline(opts);

            long t0 = android.os.SystemClock.elapsedRealtime();
            int total = Math.max(1, Math.min(120, sec * Math.max(1, fps)));
            long interval = 1000L / Math.max(1, Math.min(12, fps));
            File dir = new File("/storage/emulated/0/DEH/.phone");
            if (!dir.isDirectory()) dir.mkdirs();

            int frames = 0;
            for (int i = 0; i < total; i++) {
                Bitmap bmp = null;
                try {
                    bmp = com.deh.mobile.phone.PhoneScreenCapture.grabFrame();
                } catch (Throwable ignored) {}
                if (bmp == null) {
                    try { Thread.sleep(interval); } catch (Throwable ignored) {}
                    continue;
                }
                byte[] rgb = toRgb24(bmp, SCORE_W, SCORE_H);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, bos);
                bmp.recycle();
                double t = (android.os.SystemClock.elapsedRealtime() - t0) / 1000.0;
                pipe.push(t, rgb, bos.toByteArray());
                frames++;
                try { Thread.sleep(interval); } catch (Throwable ignored) {}
            }
            pipe.finish();

            JSONArray files = new JSONArray();
            int kept = 0;
            while (pipe.pending() > 0) {
                Pipeline.Sheet sh = pipe.take();
                if (sh == null) continue;
                byte[] jpg = Sheet.compose(sh);
                if (jpg == null) continue;
                kept += sh.frames.size();
                File out = new File(dir, "see_" + System.currentTimeMillis() + "_" + files.length() + ".jpg");
                FileOutputStream fos = new FileOutputStream(out);
                fos.write(jpg);
                fos.close();
                files.put(out.getAbsolutePath());
            }
            JSONObject o = new JSONObject();
            o.put("ok", frames > 0);
            o.put("engine", "see-on-phone/Pipeline");
            o.put("capture", "MediaProjection");
            o.put("frames", frames);
            o.put("kept", kept);
            o.put("sheets", files.length());
            if (files.length() > 0) o.put("files", files);
            return o.toString();
        } catch (Throwable t) {
            return "{\"ok\":false,\"error\":\"" + t.toString().replace("\"", "'") + "\"}";
        }
    }

    /** Bitmap → 指定尺寸 rgb24（打分缓冲）。 */
    static byte[] toRgb24(Bitmap src, int w, int h) {
        Bitmap scaled = Bitmap.createScaledBitmap(src, w, h, true);
        ByteBuffer bb = ByteBuffer.allocate(w * h * 3);
        int[] pix = new int[w * h];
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
}
