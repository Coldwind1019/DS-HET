package com.deh.mobile.kernel;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 多源测速与择优。
 *
 * 移植自 komi-store（https://github.com/komi-store/komi-store，Apache-2.0）的
 * BundledMirrors / MirrorLatencyProbeImpl / MirrorRewriter / FastestMirror 四段逻辑，
 * 改成零依赖 Java + Range 探针（原实现用 octocat 小文件，测不准大文件）。
 */
public final class MirrorPicker {

    public enum Kind { RELEASE_ASSET, RAW_FILE }

    public static final class Mirror {
        public final String id;
        public final String name;
        public final String template; // null = 直连
        public final Set<Kind> kinds;

        Mirror(String id, String name, String template, Set<Kind> kinds) {
            this.id = id; this.name = name; this.template = template; this.kinds = kinds;
        }

        @Override public String toString() {
            return template == null ? id + "(direct)" : id + "(" + template + ")";
        }
    }

    public static final class Result {
        public final Mirror mirror;
        public final int latencyMs;
        Result(Mirror m, int ms) { this.mirror = m; this.latencyMs = ms; }
    }

    private static final Set<Kind> FULL =
            Collections.unmodifiableSet(EnumSet.of(Kind.RELEASE_ASSET, Kind.RAW_FILE));
    private static final Set<Kind> RAW_ONLY =
            Collections.unmodifiableSet(EnumSet.of(Kind.RAW_FILE));

    private static final int MAX_PARALLEL = 6;
    private static final int COLD_MS = 12_000;
    private static final int WARM_MS = 5_000;
    private static final int DIRECT_BIAS_MS = 150;

    private final ExecutorService pool = Executors.newFixedThreadPool(MAX_PARALLEL);

    /** 内置源表：direct + 6 个 GitHub 代理（来自 komi-store）。 */
    public static List<Mirror> defaults() {
        List<Mirror> l = new ArrayList<Mirror>();
        l.add(new Mirror("direct", "Direct GitHub", null, FULL));
        l.add(new Mirror("ghfast_top", "ghfast.top", "https://ghfast.top/{url}", FULL));
        l.add(new Mirror("ghproxy_net", "ghproxy.net", "https://ghproxy.net/{url}", FULL));
        l.add(new Mirror("gh_proxy_com", "gh-proxy.com", "https://gh-proxy.com/{url}", FULL));
        l.add(new Mirror("moeyy_xyz", "github.moeyy.xyz", "https://github.moeyy.xyz/{url}", FULL));
        l.add(new Mirror("ghps_cc", "ghps.cc", "https://ghps.cc/{url}", FULL));
        l.add(new Mirror("gh_99988866", "gh.api.99988866.xyz", "https://gh.api.99988866.xyz/{url}", FULL));
        // jsdelivr 有 50MB 包上限，只能当 raw 小文件源（webpatch 之类）
        l.add(new Mirror("jsdelivr", "fastly.jsdelivr.net",
                "https://fastly.jsdelivr.net/gh/{owner}/{repo}@{ref}/{path}", RAW_ONLY));
        return l;
    }

    public static Mirror byId(String id) {
        for (Mirror m : defaults()) if (m.id.equals(id)) return m;
        return null;
    }

    /** 并发测全部源；失败的源不出现在结果里。 */
    public Map<String, Integer> measureAll(final String probeUrl) {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        List<Future<Result>> futures = new ArrayList<Future<Result>>();
        for (final Mirror m : defaults()) {
            futures.add(pool.submit(new Callable<Result>() {
                @Override public Result call() {
                    String u = rewrite(m, probeUrl);
                    if (u == null) return null;
                    int ms = bestOfTwo(u);
                    return ms > 0 ? new Result(m, ms) : null;
                }
            }));
        }
        for (Future<Result> f : futures) {
            try {
                Result r = f.get(COLD_MS * 2L + 5_000L, TimeUnit.MILLISECONDS);
                if (r != null) out.put(r.mirror.id, r.latencyMs);
            } catch (Throwable ignored) {
                // 超时/取消都当作该源不可用
            }
        }
        return out;
    }

    /** 选一个：直连不比最快慢太多就用直连，否则用最快镜像。 */
    public Result pick(String probeUrl) {
        return pickFrom(measureAll(probeUrl));
    }

    public Result pickFrom(Map<String, Integer> measured) {
        List<Mirror> all = defaults();
        Mirror best = null;
        int bestMs = Integer.MAX_VALUE;
        for (Mirror m : all) {
            Integer ms = measured.get(m.id);
            if (ms == null) continue;
            if (ms < bestMs) { bestMs = ms; best = m; }
        }
        if (best == null) return null;
        Integer direct = measured.get("direct");
        if (direct != null && direct <= bestMs + DIRECT_BIAS_MS) {
            return new Result(find(all, "direct"), direct);
        }
        return new Result(best, bestMs);
    }

    /** 把 GitHub URL 改写成该镜像的 URL；不支持的组合返回 null。 */
    public static String rewrite(Mirror m, String githubUrl) {
        if (m.template == null) return githubUrl;
        boolean isRelease = githubUrl.contains("/releases/download/")
                || githubUrl.contains("objects.githubusercontent.com");
        if (isRelease && !m.kinds.contains(Kind.RELEASE_ASSET)) return null;
        if (m.template.contains("{url}")) return m.template.replace("{url}", githubUrl);
        // {owner}/{repo}@{ref}/{path} 模板：只对 raw 文件有意义
        if (isRelease) return null;
        String[] parts = decomposeRaw(githubUrl);
        if (parts == null) return null;
        return m.template.replace("{owner}", parts[0]).replace("{repo}", parts[1])
                .replace("{ref}", parts[2]).replace("{path}", parts[3]);
    }

    /** raw.githubusercontent.com/{owner}/{repo}/{ref}/{path} -> 四段 */
    static String[] decomposeRaw(String url) {
        try {
            String rest = url.substring(url.indexOf("raw.githubusercontent.com/")
                    + "raw.githubusercontent.com/".length());
            String[] seg = rest.split("/", 4);
            if (seg.length < 4) return null;
            return new String[]{seg[0], seg[1], seg[2], seg[3]};
        } catch (Throwable t) {
            return null;
        }
    }

    private static Mirror find(List<Mirror> all, String id) {
        for (Mirror m : all) if (m.id.equals(id)) return m;
        return null;
    }

    private int bestOfTwo(String url) {
        int cold = probe(url, COLD_MS);
        if (cold <= 0) return -1;
        int warm = probe(url, WARM_MS);
        return warm > 0 ? Math.min(cold, warm) : cold;
    }

    private int probe(String url, int timeoutMs) {
        HttpURLConnection c = null;
        try {
            long t0 = System.nanoTime();
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setRequestProperty("Range", "bytes=0-65535");
            c.setRequestProperty("User-Agent", "DEH-KernelDeploy/1.0");
            int code = c.getResponseCode();
            if (code != 200 && code != 206) return -1;
            InputStream in = c.getInputStream();
            byte[] buf = new byte[8192];
            int total = 0, n;
            while (total < 65536 && (n = in.read(buf)) > 0) total += n;
            in.close();
            return (int) ((System.nanoTime() - t0) / 1_000_000L);
        } catch (Throwable t) {
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    public void close() {
        pool.shutdownNow();
    }

    /** 手动跑一次：java com.deh.mobile.kernel.MirrorPicker [probeUrl] */
    public static void main(String[] args) throws Exception {
        String probe = args.length > 0 ? args[0]
                : "https://raw.githubusercontent.com/komi-store/komi-store/main/README.md";
        MirrorPicker p = new MirrorPicker();
        System.out.println("probe: " + probe);
        Map<String, Integer> r = p.measureAll(probe);
        for (Mirror m : defaults()) {
            Integer ms = r.get(m.id);
            System.out.printf("  %-14s %-26s %s%n", m.id, m.name, ms == null ? "FAIL" : ms + " ms");
        }
        Result pick = p.pickFrom(r);
        System.out.println("pick: " + (pick == null ? "none" : pick.mirror.name + " @" + pick.latencyMs + "ms"));
        p.close();
        System.exit(0);
    }
}
