package com.deh.mobile;

import android.content.Intent;
import android.net.Uri;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;

/** 本地命令桥：127.0.0.1:38620，供容器内 agent/脚本调用 Shizuku 或请求打开文件。 */
public final class LocalBridge {
    private static ServerSocket server;
    private static volatile String token = "";
    private static volatile android.content.Context appContext = null;

    private LocalBridge() {
    }

    public static String token() {
        return token;
    }

    /** 切换监听地址时重绑（先关旧 server 再 start）。 */
    public static synchronized void restart(final android.content.Context context) {
        try {
            if (server != null) {
                server.close();
                server = null;
            }
        } catch (Throwable ignored) {}
        start(context);
    }

    public static void start(final android.content.Context context) {
        if (server != null) return;
        appContext = context.getApplicationContext();
        try {
            token = Prefs.shizukuToken(context);
            if (token == null || token.isEmpty()) {
                token = randomToken();
                Prefs.setShizukuToken(context, token);
            }
            server = new ServerSocket();
            server.setReuseAddress(true);
            // 远程桥**总是**监听 0.0.0.0（token 必填；远程控制端需要 /weburl 等接口）
            String bindHost = "0.0.0.0";
            server.bind(new InetSocketAddress(bindHost, 38620));
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (server != null && !server.isClosed()) {
                        try {
                            final Socket socket = server.accept();
                            // 每个连接独立线程，避免 /dom 长轮询阻塞 /__liveshare/* 等请求
                            new Thread(new Runnable() {
                                @Override public void run() {
                                    try { handle(socket); } catch (Throwable ignored) {}
                                }
                            }, "bridge-conn").start();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }, "dsh-bridge");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable t) {
            server = null;
        }
    }

    private static void handle(Socket socket) {
        int code = 200;
        String body = "{\"error\":\"unknown\"}";
        byte[] binBody = null;
        String contentType = "application/json";
        try {
            socket.setSoTimeout(60000);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
            String requestLine = in.readLine();
            if (requestLine == null) {
                socket.close();
                return;
            }
            String[] parts = requestLine.split(" ");
            String path = parts.length > 1 ? parts[1] : "/";
            String tokenParam = null;
            String cmd = null;
            String target = null;
            String deviceParam = null;
            int q = path.indexOf('?');
            String queryStr = "";
            if (q >= 0) {
                String query = path.substring(q + 1);
                queryStr = query;
                path = path.substring(0, q);
                for (String pair : query.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq < 0) continue;
                    String key = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                    String value = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                    if ("token".equals(key)) tokenParam = value;
                    else if ("cmd".equals(key)) cmd = value;
                    else if ("path".equals(key)) target = value;
                    else if ("device".equals(key)) deviceParam = value;
                }
            }
            // Liveshare gateway 注册：WebSocket 握手（只需 101，握手成功即 share-connected）
            if (path.startsWith("/__tunnel_gateway__")) {
                String wsKey = null;
                String hl;
                while ((hl = in.readLine()) != null && !hl.isEmpty()) {
                    int c = hl.indexOf(':');
                    if (c > 0) {
                        String k = hl.substring(0, c).trim().toLowerCase();
                        String v = hl.substring(c + 1).trim();
                        if ("sec-websocket-key".equals(k)) wsKey = v;
                    }
                }
                try {
                    String accept = wsAccept(wsKey);
                    if (accept == null) {
                        code = 400;
                        body = "{\"error\":\"bad websocket handshake\"}";
                    } else {
                        String resp = "HTTP/1.1 101 Switching Protocols\r\n"
                                + "Upgrade: websocket\r\n"
                                + "Connection: Upgrade\r\n"
                                + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
                        java.io.OutputStream os = socket.getOutputStream();
                        os.write(resp.getBytes("UTF-8"));
                        os.flush();
                        Logx.i("[ws] gateway 101 " + path);
                        // 保持连接（不做 pong，客户端 30s 后重连，注册已完成）
                        try {
                            socket.setSoTimeout(120000);
                            java.io.InputStream raw = socket.getInputStream();
                            byte[] sbuf = new byte[512];
                            long until = System.currentTimeMillis() + 120000L;
                            while (System.currentTimeMillis() < until) {
                                int n = raw.read(sbuf);
                                if (n < 0) break;
                            }
                        } catch (Throwable ignored) {}
                        return;
                    }
                } catch (Throwable t) {
                    code = 500;
                    body = "{\"error\":" + jsonString(String.valueOf(t)) + "}";
                }
            } else if (path.startsWith("/__liveshare/")) {
                String ap = path.substring("/__liveshare/".length());
                long exp = System.currentTimeMillis() + 86400000L;
                if (ap.startsWith("owner-credential")) {
                    String method = parts.length > 0 ? parts[0] : "GET";
                    if ("POST".equalsIgnoreCase(method)) {
                        // 登录完成：直接发一个本地 credential（免 OAuth）
                        String inst = "local";
                        try {
                            int ii = queryStr.indexOf("instanceKey=");
                            if (ii >= 0) inst = queryStr.substring(ii + 12).split("&")[0];
                        } catch (Throwable ignored) {}
                        // host 侧读的是 credential 字段
                        body = "{\"credential\":\"local-" + inst + "\"}";
                    } else {
                        // 支持凭证：liveshare 才会允许分享（会先开一个登录弹窗）
                        body = "{\"supported\":true,\"ownerCredentialExpiresAt\":" + exp + "}";
                    }
                } else if (ap.startsWith("owner-authorize")) {
                    // 弹窗登录页：自动把 code postMessage 回主页面，主页面再 redeem
                    String st = "";
                    try {
                        int si = queryStr.indexOf("state=");
                        if (si >= 0) {
                            String raw = queryStr.substring(si + 6);
                            int amp = raw.indexOf('&');
                            st = java.net.URLDecoder.decode(amp >= 0 ? raw.substring(0, amp) : raw, "UTF-8");
                        }
                    } catch (Throwable ignored) {}
                    String html = "<!doctype html><html><head><meta charset=\"utf-8\">"
                            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                            + "<title>LiveShare</title></head>"
                            + "<body style=\"font-family:sans-serif;padding:28px;background:#fff;color:#333\">"
                            + "<p style=\"font-size:16px\">正在完成登录…</p>"
                            + "<script>(function(){var s=" + jsonString(st) + ";var code='local-'+s;"
                            + "try{if(window.opener){window.opener.postMessage({type:'liveshare-auth-code',state:s,code:code},location.origin);}}catch(e){}"
                            + "setTimeout(function(){try{window.close();}catch(e){}},400);})();</script>"
                            + "</body></html>";
                    body = html;
                    contentType = "text/html; charset=utf-8";
                } else if (ap.startsWith("share/claim")) {
                    body = "{\"ok\":true,\"ownerCredentialExpiresAt\":" + exp + "}";
                } else if (ap.startsWith("share")) {
                    body = "{\"ok\":true}";
                } else if (ap.startsWith("requests")) {
                    body = "{\"requests\":[]}";
                } else {
                    body = "{\"ok\":true}";
                }
            } else if (tokenParam == null || !tokenParam.equals(token)) {
                code = 403;
                body = "{\"error\":\"forbidden\"}";
            } else if ("/token".equals(path)) {
                // 返回 DSH 的 token（不是 bridge token）
                String dshTok = "";
                try {
                    String u = Runtime.lastUrl;
                    if (u != null) {
                        int i = u.indexOf("token=");
                        if (i >= 0) {
                            String rest = u.substring(i + 6);
                            int amp = rest.indexOf('&');
                            dshTok = amp >= 0 ? rest.substring(0, amp) : rest;
                        }
                    }
                } catch (Throwable ignored) {}
                body = "{\"token\":" + jsonString(dshTok) + "}";
            } else if ("/status".equals(path)) {
                body = "{\"shizuku\":\"" + ShizukuBridge.status() + "\"}";
            } else if ("/proot-run".equals(path)) {
                // 在 proot（Android 容器）里执行命令，返回 stdout+stderr
                if (cmd == null || cmd.isEmpty()) {
                    code = 400;
                    body = "{\"error\":\"cmd required\"}";
                } else {
                    try {
                        Runtime rt = Runtime.current;
                        if (rt == null) {
                            code = 503;
                            body = "{\"error\":\"runtime not ready\"}";
                        } else {
                            String out = rt.runProotCapture(cmd, 120000);
                            body = "{\"output\":" + jsonString(out == null ? "" : out) + "}";
                        }
                    } catch (Throwable t) {
                        code = 500;
                        body = "{\"error\":" + jsonString(String.valueOf(t)) + "}";
                    }
                }
            } else if ("/diag/cookie".equals(path)) {
                try {
                    String ck = android.webkit.CookieManager.getInstance().getCookie("http://127.0.0.1:38600");
                    body = "{\"cookie\":" + jsonString(ck == null ? "" : ck) + "}";
                } catch (Throwable t) {
                    code = 500;
                    body = "{\"error\":" + jsonString(String.valueOf(t)) + "}";
                }
            } else if ("/run".equals(path)) {
                if (cmd == null || cmd.isEmpty()) {
                    code = 400;
                    body = "{\"error\":\"cmd required\"}";
                } else {
                    try {
                        String output = ShizukuBridge.run(cmd, 60000);
                        body = "{\"output\":" + jsonString(output) + "}";
                    } catch (Throwable t) {
                        code = 500;
                        body = "{\"error\":" + jsonString(String.valueOf(t)) + "}";
                    }
                }
                        } else if ("/phone/image".equals(path)) {
                if (target == null || !target.startsWith("/storage/emulated/0/DEH/.phone/")) {
                    code = 400;
                    body = "{\"error\":\"path must be under DEH/.phone\"}";
                } else {
                    java.io.File f = new java.io.File(target);
                    if (!f.isFile() || f.length() > 20L * 1024 * 1024) {
                        code = 404;
                        body = "{\"error\":\"not found or too large\"}";
                    } else {
                        try {
                            java.io.FileInputStream fis = new java.io.FileInputStream(f);
                            binBody = new byte[(int) f.length()];
                            int off = 0;
                            while (off < binBody.length) {
                                int n = fis.read(binBody, off, binBody.length - off);
                                if (n <= 0) break;
                                off += n;
                            }
                            fis.close();
                            contentType = f.getName().endsWith(".png") ? "image/png" : "image/jpeg";
                            body = null;
                        } catch (Throwable t) {
                            code = 500;
                            body = "{\"error\":\"read failed\"}";
                        }
                    }
                }
            } else if ("/screen.jpg".equals(path)) {
                // 远程桌面：返回被控端当前屏幕 JPEG（连续帧流，控制端轮询显示）
                try {
                    android.graphics.Bitmap bmp = com.deh.mobile.phone.PhoneScreenCapture.grabFrame();
                    if (bmp == null) {
                        com.deh.mobile.phone.PhoneScreenCapture.start(720, 1584);
                        for (int i = 0; i < 20 && bmp == null; i++) {
                            Thread.sleep(100);
                            bmp = com.deh.mobile.phone.PhoneScreenCapture.grabFrame();
                        }
                    }
                    if (bmp == null) {
                        body = "{\"ok\":false,\"error\":\"no frame (需要内录授权)\"}";
                    } else {
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, bos);
                        int bw = bmp.getWidth(), bh = bmp.getHeight();
                        bmp.recycle();
                        binBody = bos.toByteArray();
                        contentType = "image/jpeg";
                        body = null;
                        Logx.i("[screen] jpeg " + bw + "x" + bh + " " + binBody.length + "B");
                    }
                } catch (Throwable t) {
                    body = "{\"ok\":false,\"error\":" + jsonString(String.valueOf(t)) + "}";
                }
            } else if ("/input".equals(path)) {
                android.net.Uri uu = android.net.Uri.parse("?" + queryStr);
                String act = uu.getQueryParameter("action");
                if (act == null) act = "tap";
                int ix = 0, iy = 0;
                try { ix = Integer.parseInt(uu.getQueryParameter("x")); } catch (Throwable ignored) {}
                try { iy = Integer.parseInt(uu.getQueryParameter("y")); } catch (Throwable ignored) {}
                try {
                    switch (act) {
                        case "tap":
                            ShizukuBridge.run("input tap " + ix + " " + iy, 4000);
                            break;
                        case "swipe": {
                            int x2 = 0, y2 = 0, ms = 200;
                            try { x2 = Integer.parseInt(uu.getQueryParameter("x2")); } catch (Throwable ignored) {}
                            try { y2 = Integer.parseInt(uu.getQueryParameter("y2")); } catch (Throwable ignored) {}
                            try { ms = Integer.parseInt(uu.getQueryParameter("ms")); } catch (Throwable ignored) {}
                            ShizukuBridge.run("input swipe " + ix + " " + iy + " " + x2 + " " + y2 + " " + ms, 5000);
                            break;
                        }
                        case "text": {
                            String t = uu.getQueryParameter("text");
                            if (t == null) t = "";
                            boolean ascii = t.matches("[\\x20-\\x7E]*");
                            if (ascii) {
                                ShizukuBridge.run("input text '" + t.replace("'", "\\'") + "'", 4000);
                            } else {
                                ShizukuBridge.run("am broadcast -a ADB_INPUT_TEXT --es msg '" + t.replace("'", "\\'") + "'", 4000);
                            }
                            break;
                        }
                        case "key": {
                            String k = uu.getQueryParameter("key");
                            ShizukuBridge.run("input keyevent " + (k == null ? "4" : k), 4000);
                            break;
                        }
                        default:
                            break;
                    }
                    body = "{\"ok\":true}";
                } catch (Throwable t) {
                    body = "{\"ok\":false,\"error\":" + jsonString(String.valueOf(t)) + "}";
                }
            } else if ("/dom".equals(path)) {
                // 实时同步：MutationObserver 计数，since 长轮询
                String initJs = "if(!window.__dshRev){window.__dshRev=0;"
                        + "try{new MutationObserver(function(){window.__dshRev++}).observe(document.documentElement,"
                        + "{subtree:true,childList:true,characterData:true,attributes:true});}catch(e){}}";
                MainActivity.evalJsSync(initJs, 3000);
                int since = -1;
                try {
                    int i = queryStr == null ? -1 : queryStr.indexOf("since=");
                    if (i >= 0) {
                        int j = queryStr.indexOf('&', i);
                        String v = j > 0 ? queryStr.substring(i + 6, j) : queryStr.substring(i + 6);
                        since = Integer.parseInt(v.trim());
                    }
                } catch (Throwable ignored) {}
                String revJs = "(window.__dshRev||0)";
                int rev = parseI(MainActivity.evalJsSync(revJs, 2000));
                if (since >= 0 && rev == since) {
                    long waitUntil = System.currentTimeMillis() + 20000;
                    while (System.currentTimeMillis() < waitUntil) {
                        try { Thread.sleep(120); } catch (InterruptedException ignored) {}
                        int nr = parseI(MainActivity.evalJsSync(revJs, 1500));
                        if (nr != since) { rev = nr; break; }
                    }
                }
                String js = "(function(){try{var h=document.documentElement.outerHTML;"
                        + "h=h.replace(/<script[\\s\\S]*?<\\/script>/gi,'');var y=0;var ns=document.querySelectorAll('*');"
                        + "for(var i=0;i<ns.length;i++){var st=ns[i].scrollTop||0;if(st>y)y=st;}"
                        + "return JSON.stringify({h:h,y:y});}catch(e){return JSON.stringify({h:'ERR:'+e,y:0});}})()";
                String v = MainActivity.evalJsSync(js, 8000);
                String h = "";
                int y = 0;
                if (v != null) {
                    try {
                        String inner = v;
                        if (inner.length() > 1 && inner.charAt(0) == '"') {
                            inner = new org.json.JSONArray("[" + inner + "]").getString(0);
                        }
                        org.json.JSONObject d = new org.json.JSONObject(inner);
                        h = d.optString("h", "");
                        y = d.optInt("y", 0);
                    } catch (Throwable ignored) {}
                }
                body = "{\"ok\":" + (v != null) + ",\"rev\":" + rev + ",\"y\":" + y
                        + ",\"h\":" + jsonString(h) + "}";
                } else if ("/ls".equals(path)) {
                // 导出被控端 WebView 的 localStorage（DSH 的会话状态在这里）
                String js = "(function(){var o={};for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);o[k]=localStorage.getItem(k);}return JSON.stringify(o);})()";
                String v = MainActivity.evalJsSync(js, 4000);
                body = "{\"ok\":" + (v != null) + ",\"data\":" + (v == null ? "null" : jsonString(v)) + "}";
            } else if ("/current".equals(path)) {
                String cur = MainActivity.currentWebUrl;
                if (cur == null || cur.isEmpty()) cur = MainActivity.getCurrentUrl();
                body = "{\"url\":" + (cur == null ? "null" : jsonString(cur)) + "}";
            } else if ("/weburl".equals(path)) {
                // 返回**远程可用**的 HTTPS 地址（控制端要的是这个，不是 127.0.0.1）
                String dsh = Runtime.getLastUrl();
                String tok = "";
                if (dsh != null) {
                    int qTok = dsh.indexOf("?token=");
                    if (qTok >= 0) tok = dsh.substring(qTok + 7);
                }
                // 远程控制已移除：38600 是 DSH 本机 HTTP，不能再用 https
                String url = "http://127.0.0.1:38600/?token=" + tok;
                if (false) {
                } else if (dsh != null) {
                    url = dsh;  // 兜底（本机访问）
                } else {
                    url = null;
                }
                body = "{\"url\":" + (url == null ? "null" : jsonString(url)) + "}";
            } else if (path.startsWith("/phone/")) {
                body = com.deh.mobile.phone.PhoneRouter.handle(path, queryStr);
            } else if ("/dhizuku".equals(path)) {
                body = "{\"dhizuku\":\"" + DhizukuBridge.status() + "\",\"info\":" + jsonString(DhizukuBridge.info()) + "}";
            } else if ("/dhizuku-run".equals(path)) {
                if (cmd == null || cmd.isEmpty()) {
                    code = 400;
                    body = "{\"error\":\"cmd required\"}";
                } else {
                    try {
                        body = "{\"output\":" + jsonString(DhizukuBridge.run(cmd)) + "}";
                    } catch (Throwable t) {
                        code = 500;
                        body = "{\"error\":" + jsonString(String.valueOf(t)) + "}";
                    }
                }
            } else if ("/adb/list".equals(path)) {
                body = AdbBridge.list();
            } else if ("/adb/connect".equals(path)) {
                body = AdbBridge.connect(deviceParam);
            } else if ("/adb/tcpip".equals(path)) {
                body = AdbBridge.tcpip(5555);
            } else if ("/adb/shell".equals(path)) {
                body = AdbBridge.shell(cmd);
            } else if ("/adb/install".equals(path)) {
                body = AdbBridge.install(target);
            } else if ("/adb/push".equals(path)) {
                body = AdbBridge.push(target, cmd);
            } else if ("/adb/pull".equals(path)) {
                body = AdbBridge.pull(target, cmd);
            } else if (path.startsWith("/browse/")) {
                // AI 浏览器：/browse/stat|open|observe|act|eval|back|reload
                body = com.deh.mobile.browser.BrowserEngine.route(path.substring(8), queryStr);
            } else if ("/open".equals(path)) {
                if (target == null || target.isEmpty()) {
                    code = 400;
                    body = "{\"error\":\"path required\"}";
                } else {
                    body = "{\"result\":" + jsonString(openPath(target)) + "}";
                }
            } else {
                code = 404;
                body = "{\"error\":\"not found\"}";
            }
        } catch (Throwable t) {
            code = 500;
            body = "{\"error\":" + jsonString(String.valueOf(t)) + "}";
        }
        try {
            byte[] payload = body.getBytes("UTF-8");
            String header = "HTTP/1.1 " + code + " OK\r\n"
                    + "Content-Type: application/json; charset=utf-8\r\n"
                    + "Content-Length: " + payload.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream os = socket.getOutputStream();
            if (binBody != null) {
                String h = "HTTP/1.1 " + code + " OK\r\nContent-Type: " + contentType
                        + "\r\nContent-Length: " + binBody.length + "\r\n"
                        + "Access-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n";
                os.write(h.getBytes("UTF-8"));
                os.write(binBody);
            } else {
                os.write(header.getBytes("UTF-8"));
                os.write(payload);
            }
            os.flush();
            socket.close();
        } catch (Throwable ignored) {
        }
    }

    private static void diag(String message) {
        try {
            java.io.File dir = new java.io.File("/storage/emulated/0/DEH");
            if (!dir.exists()) dir.mkdirs();
            java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(dir, "diag.log"), true);
            String line = new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(new java.util.Date())
                    + " [open] " + message + "\n";
            out.write(line.getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
        }
    }

    private static String openPath(String path) {
        try {
            File file = new File(path);
            if (!file.exists()) return "not found: " + path;
            MainActivity.pickOpenForBridge(path);
            diag("pick open requested path=" + path);
            return "ok";
        } catch (Throwable t) {
            return "error: " + t;
        }
    }

    private static String guessMime(String path) {
        String lower = path.toLowerCase();
        if (lower.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".txt") || lower.endsWith(".log") || lower.endsWith(".json") || lower.endsWith(".md")) return "text/plain";
        if (lower.endsWith(".zip")) return "application/zip";
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        return "application/octet-stream";
    }


    /** 计算 WebSocket 握手响应里的 Sec-WebSocket-Accept。 */
    private static String wsAccept(String key) {
        if (key == null || key.isEmpty()) return null;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes("UTF-8"));
            return android.util.Base64.encodeToString(d, android.util.Base64.NO_WRAP);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int parseI(String v) {
        try { return Integer.parseInt(v == null ? "0" : v.trim()); } catch (Throwable t) { return 0; }
    }

    private static String jsonString(String value) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; value != null && i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append("\"").toString();
    }

    private static String randomToken() {
        StringBuilder sb = new StringBuilder();
        java.util.Random random = new java.util.Random();
        for (int i = 0; i < 24; i++) {
            sb.append("0123456789abcdef".charAt(random.nextInt(16)));
        }
        return sb.toString();
    }
}
