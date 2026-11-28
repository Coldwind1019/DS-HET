package com.deh.mobile.phone;

import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.HandlerThread;

import com.deh.mobile.Logx;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;

/**
 * MediaProjection 连续采集：VirtualDisplay + ImageReader，按帧率把 raw RGB565 写盘。
 * 比 screencap 快一个数量级（无 shell、无 PNG 编码），用于 see-now 管线的帧源。
 */
public final class PhoneScreenCapture {
    private static ImageReader reader;
    private static VirtualDisplay vd;
    private static HandlerThread thread;
    private static volatile boolean running = false;

    /** 启动镜像（宽高按手机实际，比如 1440x3168 太大，用 720x1584）。 */
    public static synchronized boolean start(int w, int h) {
        if (running) return true;
        MediaProjection mp = PhoneAudio.getProjection();
        if (mp == null) {
            Logx.e("screen-capture: no MediaProjection (需先开内录授权)");
            return false;
        }
        try {
            thread = new HandlerThread("see-cap");
            thread.start();
            Handler handler = new Handler(thread.getLooper());
            reader = ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 3);
            vd = mp.createVirtualDisplay("see-cap", w, h, 160,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.getSurface(), null, handler);
            running = true;
            Logx.i("screen-capture started " + w + "x" + h);
            return true;
        } catch (Throwable t) {
            Logx.e("screen-capture start fail", t);
            stop();
            return false;
        }
    }

    /** 读最新一帧 → Bitmap（ARGB_8888）。没有新帧返回 null。 */
    static Bitmap grab(int w, int h) {
        if (!running || reader == null) return null;
        Image img = null;
        try {
            img = reader.acquireLatestImage();
            if (img == null) return null;
            Image.Plane plane = img.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            int rowStride = plane.getRowStride();
            if (rowStride == w * 4) {
                buf.rewind();
                bmp.copyPixelsFromBuffer(buf);
            } else {
                // 行对齐不一致：逐行拷贝
                byte[] row = new byte[w * 4];
                int[] pix = new int[w * h];
                for (int y = 0; y < h; y++) {
                    buf.position(y * rowStride);
                    buf.get(row, 0, w * 4);
                    for (int x = 0; x < w; x++) {
                        int o = x * 4;
                        int a = row[o + 3] & 0xff;
                        int r = row[o] & 0xff;
                        int g = row[o + 1] & 0xff;
                        int b = row[o + 2] & 0xff;
                        pix[y * w + x] = (a << 24) | (r << 16) | (g << 8) | b;
                    }
                }
                bmp.setPixels(pix, 0, w, 0, 0, w, h);
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        } finally {
            if (img != null) img.close();
        }
    }

    /** 供 see 用的单帧：读最新 ImageReader 帧 → Bitmap（不存在返回 null）。 */
    public static Bitmap grabFrame() {
        try {
            if (!running) {
                if (!start(720, 1584)) return null;
                try { Thread.sleep(300); } catch (Throwable ignored) {}
            }
            return grab(720, 1584);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 连续采集 sec 秒 → 存 raw RGB565 帧（frame_0001.rgb）+ meta.json。 */
    public static String captureFramesRaw(int sec, int fps) {
        try {
            int w = 720, h = 1584;
            if (!start(w, h)) {
                return "{\"ok\":false,\"error\":\"no projection: 先在设置里开启内录授权\",\"needProjection\":true}";
            }
            int total = Math.max(1, Math.min(120, sec * Math.max(1, Math.min(4, fps))));
            long interval = 1000L / Math.max(1, Math.min(4, fps));
            File dir = new File("/storage/emulated/0/DEH/.phone/frames");
            if (dir.isDirectory()) {
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
            } else dir.mkdirs();
            int ok = 0;
            Bitmap prev = null;
            for (int i = 0; i < total; i++) {
                Bitmap bmp = grab(w, h);
                if (bmp == null) {
                    try { Thread.sleep(interval / 2); } catch (Throwable ignored) {}
                    continue;
                }
                // RGB565 压缩一半字节（2 字节/像素），Node 侧再转 rgb24
                Bitmap small = bmp;
                try {
                    small = bmp.copy(Bitmap.Config.RGB_565, false);
                    if (small == null) small = bmp;
                } catch (Throwable ignored) {}
                ByteBuffer bb = ByteBuffer.allocate(small.getRowBytes() * small.getHeight());
                small.copyPixelsToBuffer(bb);
                File out = new File(dir, String.format("frame_%04d.rgb", i));
                FileOutputStream fos = new FileOutputStream(out);
                fos.write(bb.array());
                fos.close();
                if (small != bmp) small.recycle();
                bmp.recycle();
                ok++;
                try { Thread.sleep(interval); } catch (Throwable ignored) {}
            }
            // meta
            JSONObject meta = new JSONObject();
            meta.put("w", w);
            meta.put("h", h);
            meta.put("format", "rgb565");
            meta.put("frames", ok);
            File mf = new File(dir, "meta.json");
            FileOutputStream mfos = new FileOutputStream(mf);
            mfos.write(meta.toString().getBytes());
            mfos.close();
            JSONObject o = new JSONObject();
            o.put("ok", ok > 0);
            o.put("dir", dir.getAbsolutePath());
            o.put("frames", ok);
            o.put("w", w);
            o.put("h", h);
            o.put("raw", true);
            return o.toString();
        } catch (Throwable t) {
            return "{\"ok\":false,\"error\":\"" + t.toString().replace("\"", "'") + "\"}";
        }
    }

    public static synchronized void stop() {
        running = false;
        try { if (vd != null) vd.release(); } catch (Throwable ignored) {}
        vd = null;
        try { if (reader != null) reader.close(); } catch (Throwable ignored) {}
        reader = null;
        try { if (thread != null) thread.quitSafely(); } catch (Throwable ignored) {}
        thread = null;
        Logx.i("screen-capture stopped");
    }
}
