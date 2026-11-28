package com.deh.mobile.kernel;

import org.json.JSONArray;
import org.json.JSONObject;

/** kernel/manifest.json 的解析与选择。 */
public final class KernelManifest {

    public static final class Entry {
        public final String id;
        public final String abi;
        public final String file;
        public final String url;
        public final String sha256;
        public final int chrome;
        public final int minSdk;
        public final long bytes;

        Entry(JSONObject o) {
            id = o.optString("id", "");
            abi = o.optString("abi", "arm64-v8a");
            file = o.optString("file", "");
            url = o.optString("url", "");
            sha256 = o.optString("sha256", "");
            chrome = o.optInt("chrome", 0);
            minSdk = o.optInt("minSdk", 29);
            bytes = o.optLong("bytes", 0L);
        }

        @Override public String toString() {
            return id + " chrome=" + chrome + " minSdk=" + minSdk + " abi=" + abi + " " + file;
        }
    }

    private KernelManifest() {
    }

    /** 选 minSdk 满足、abi 匹配、chrome 最高的那一条。 */
    public static Entry pick(JSONObject root, int sdk, String abi) {
        JSONArray arr = root.optJSONArray("kernels");
        if (arr == null) return null;
        String want = abi == null ? "arm64-v8a" : abi;
        Entry best = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Entry e = new Entry(o);
            if (e.url.isEmpty() || e.file.isEmpty()) continue;
            if (e.minSdk > sdk) continue;
            if (!e.abi.equals(want)) continue;
            if (best == null || e.chrome > best.chrome) best = e;
        }
        return best;
    }
}
