package com.deh.mobile.kernel;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 内核部署：多源测速 → 拉 manifest → 选匹配内核 → 下载 → sha256 → 复制进私有目录 → 记状态。
 * 运行在后台线程；UI 只负责显示阶段与百分比。
 */
public final class KernelDeployer {

    public interface Listener {
        void onPhase(String phase, int percent, String message);
        void onDone(File apk);
        void onError(String message);
    }

    private static final String TAG = "DEH";

    /** 之后改为 Releases 附件也行；放仓库里方便多源加速。 */
    public static final String DEFAULT_MANIFEST =
            "https://raw.githubusercontent.com/Coldwind1019/DeepSeek-Harness-Mobile/main/kernel/manifest.json";

    private final Context ctx;

    public KernelDeployer(Context ctx) {
        this.ctx = ctx;
    }

    public void start(final Listener l) {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    KernelDeployer.this.run(l);
                } catch (Throwable e) {
                    Log.i(TAG, "kernel deploy failed: " + e);
                    l.onError(String.valueOf(e));
                }
            }
        }, "kernel-deploy");
        t.setDaemon(true);
        t.start();
    }

    private void run(Listener l) throws Exception {
        KernelGate.externalDir().mkdirs();
        String manifestUrl = KernelGate.prefs(ctx).getString(KernelGate.K_MANIFEST, DEFAULT_MANIFEST);

        l.onPhase("probe", 0, "测速中…");
        MirrorPicker picker = new MirrorPicker();
        try {
            String json = fetchManifest(picker, manifestUrl);
            if (json == null) throw new IOException("manifest unreachable");
            KernelManifest.Entry e = KernelManifest.pick(
                    new JSONObject(json), Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS[0]);
            if (e == null) {
                throw new IOException("no kernel for sdk=" + Build.VERSION.SDK_INT
                        + " abi=" + Build.SUPPORTED_ABIS[0]);
            }
            File ext = new File(KernelGate.externalDir(), e.file);
            boolean reuse = ext.isFile() && e.bytes > 0 && ext.length() == e.bytes;
            if (reuse && !e.sha256.isEmpty()) {
                l.onPhase("verify", 60, "校验已下载内核");
                reuse = sha256(ext).equalsIgnoreCase(e.sha256);
            }
            if (!reuse) {
                l.onPhase("download", 0, "下载 " + e.file + "（" + e.id + "）");
            } else {
                l.onPhase("download", 100, "复用已下载内核");
            }

            KernelDownloader dl = new KernelDownloader(KernelGate.externalDir());
            File ext2 = reuse ? ext
                    : dl.download(new KernelDownloader.Spec(e.url, e.file, e.sha256, e.bytes), picker,
                    new KernelDownloader.Listener() {
                        @Override public void onProgress(long done, long total, String mirrorId) {
                            int pct = total > 0 ? (int) (done * 100 / total) : 0;
                            l.onPhase("download", pct, mirrorId);
                        }

                        @Override public void onMirrorSwitch(String fromId, String toId, Throwable cause) {
                            l.onPhase("download", -1, "换源 " + fromId + " → " + toId + "：" + cause);
                        }
                    });

            l.onPhase("install", 100, "复制到私有目录");
            File dst = new File(KernelGate.kernelDir(ctx), e.file);
            copy(ext2, dst);

            SharedPreferences.Editor ed = KernelGate.prefs(ctx).edit();
            ed.putString(KernelGate.K_ID, e.id);
            ed.putString(KernelGate.K_FILE, e.file);
            ed.putLong(KernelGate.K_AT, System.currentTimeMillis());
            ed.commit();

            Log.i(TAG, "kernel installed: " + e.id + " -> " + dst.length() + "B");
            l.onDone(dst);
        } finally {
            picker.close();
        }
    }

    /** 按延迟顺序找第一个能返回 manifest 的源。 */
    private String fetchManifest(MirrorPicker picker, String manifestUrl) {
        final Map<String, Integer> lat = picker.measureAll(manifestUrl);
        List<String> ids = new ArrayList<String>(lat.keySet());
        Collections.sort(ids, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                return lat.get(a) - lat.get(b);
            }
        });
        for (String id : ids) {
            MirrorPicker.Mirror m = MirrorPicker.byId(id);
            String u = m == null ? null : MirrorPicker.rewrite(m, manifestUrl);
            if (u == null) continue;
            try {
                String body = fetchText(u);
                if (body != null && body.contains("\"kernels\"")) return body;
            } catch (Throwable ignored) {
                // 换下一个源
            }
        }
        try {
            return fetchText(manifestUrl);
        } catch (Throwable t) {
            return null;
        }
    }

    private String fetchText(String url) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15_000);
            c.setReadTimeout(20_000);
            c.setRequestProperty("User-Agent", "DEH-KernelDeploy/1.0");
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String sha256(File f) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            in.close();
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static void copy(File from, File to) throws IOException {
        FileInputStream in = new FileInputStream(from);
        FileOutputStream out = new FileOutputStream(to);
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
            try { out.close(); } catch (Throwable ignored) {}
        }
    }
}
