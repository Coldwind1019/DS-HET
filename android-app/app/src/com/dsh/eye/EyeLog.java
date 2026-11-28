package com.dsh.eye;

import com.deh.mobile.Logx;

/** 最小日志桥：保持算法类原样（它们只调 EyeLog.w/i/e）。 */
final class EyeLog {
    static void w(String tag, String msg) { Logx.e("[" + tag + "] " + msg); }
    static void i(String tag, String msg) { Logx.i("[" + tag + "] " + msg); }
    static void e(String tag, String msg) { Logx.e("[" + tag + "] " + msg); }
    static void e(String tag, String msg, Throwable t) { Logx.e("[" + tag + "] " + msg, t); }
}
