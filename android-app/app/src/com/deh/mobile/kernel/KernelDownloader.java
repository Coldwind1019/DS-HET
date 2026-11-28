package com.deh.mobile.kernel;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 内核包下载器：多源测速 → 按延迟顺序尝试 → Range 续传 → sha256 校验。
 * 换源时保留已下载字节（.part），只从断点继续。
 */
public final class KernelDownloader {

    public static final class Spec {
        public final String url;      // 原始 GitHub 地址（如 release asset）
        public final String fileName; // 落地文件名
        public final String sha256;   // 小写 hex
        public final long bytes;      // 期望字节数，<=0 表示未知

        public Spec(String url, String fileName, String sha256, long bytes) {
            this.url = url; this.fileName = fileName; this.sha256 = sha256; this.bytes = bytes;
        }
    }

    public interface Listener {
        void onProgress(long done, long total, String mirrorId);
        void onMirrorSwitch(String fromId, String toId, Throwable cause);
    }

    private static final int READ_BUF = 64 * 1024;

    private final File dir;

    public KernelDownloader(File dir) {
        this.dir = dir;
        if (!dir.exists()) dir.mkdirs();
    }

    public File download(Spec spec, MirrorPicker picker, Listener l) throws IOException {
        File part = new File(dir, spec.fileName + ".part");
        File out = new File(dir, spec.fileName);

        List<MirrorPicker.Mirror> order = orderBySpeed(picker, spec.url, l);
        if (order.isEmpty()) throw new IOException("no mirror available");

        Throwable last = null;
        for (int i = 0; i < order.size(); i++) {
            MirrorPicker.Mirror m = order.get(i);
            String target = MirrorPicker.rewrite(m, spec.url);
            if (target == null) continue;
            try {
                fetch(target, m.id, part, spec.bytes, l);
                if (spec.sha256 != null && !sha256(part).equalsIgnoreCase(spec.sha256)) {
                    part.delete();
                    throw new IOException("sha256 mismatch from " + m.id);
                }
                if (!part.renameTo(out)) {
                    copy(part, out);
                    part.delete();
                }
                return out;
            } catch (Throwable t) {
                last = t;
                if (i + 1 < order.size()) l.onMirrorSwitch(m.id, order.get(i + 1).id, t);
            }
        }
        throw new IOException("all mirrors failed", last);
    }

    /** 测速并按延迟升序；直连不比最快慢 150ms 时排第一。 */
    private List<MirrorPicker.Mirror> orderBySpeed(MirrorPicker picker, String url, Listener l) {
        final Map<String, Integer> lat = picker.measureAll(url);
        List<MirrorPicker.Mirror> all = new ArrayList<MirrorPicker.Mirror>();
        for (MirrorPicker.Mirror m : MirrorPicker.defaults()) {
            if (lat.containsKey(m.id) && MirrorPicker.rewrite(m, url) != null) all.add(m);
        }
        Collections.sort(all, new Comparator<MirrorPicker.Mirror>() {
            @Override public int compare(MirrorPicker.Mirror a, MirrorPicker.Mirror b) {
                return lat.get(a.id) - lat.get(b.id);
            }
        });
        Integer direct = lat.get("direct");
        if (direct != null && !all.isEmpty() && direct <= lat.get(all.get(0).id) + 150) {
            for (int i = 0; i < all.size(); i++) {
                if ("direct".equals(all.get(i).id)) {
                    all.add(0, all.remove(i));
                    break;
                }
            }
        }
        return all;
    }

    /** Range 续传；part 已有内容时从断点继续。 */
    private void fetch(String url, String mirrorId, File part, long expected, Listener l) throws IOException {
        long have = part.exists() ? part.length() : 0L;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setRequestProperty("User-Agent", "DEH-KernelDeploy/1.0");
            if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
            int code = c.getResponseCode();
            boolean resumed = (code == 206);
            if (code != 200 && code != 206) throw new IOException("HTTP " + code + " from " + mirrorId);
            if (!resumed) have = 0L; // 服务端不支持 Range，从头写

            long total = expected > 0 ? expected : (have + c.getContentLength());
            InputStream in = c.getInputStream();
            FileOutputStream fos = new FileOutputStream(part, resumed);
            try {
                byte[] buf = new byte[READ_BUF];
                long done = have;
                long lastReport = 0L;
                int n;
                while ((n = in.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                    done += n;
                    if (done - lastReport >= 512 * 1024) {
                        lastReport = done;
                        l.onProgress(done, total, mirrorId);
                    }
                }
                l.onProgress(done, total, mirrorId);
            } finally {
                try { in.close(); } catch (Throwable ignored) {}
                try { fos.close(); } catch (Throwable ignored) {}
            }
            if (expected > 0 && part.length() < expected) {
                throw new IOException("short read from " + mirrorId + ": " + part.length() + "/" + expected);
            }
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String sha256(File f) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            RandomAccessFile raf = new RandomAccessFile(f, "r");
            try {
                byte[] buf = new byte[READ_BUF];
                int n;
                while ((n = raf.read(buf)) > 0) md.update(buf, 0, n);
            } finally {
                raf.close();
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static void copy(File from, File to) throws IOException {
        InputStream in = new java.io.FileInputStream(from);
        FileOutputStream out = new FileOutputStream(to);
        try {
            byte[] buf = new byte[READ_BUF];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
            try { out.close(); } catch (Throwable ignored) {}
        }
    }
}
