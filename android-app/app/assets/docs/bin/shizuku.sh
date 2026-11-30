#!/bin/sh
# Shizuku（shell 权限）封装：状态 + 执行任意 shell 命令
# 用法: shizuku.sh status | shizuku.sh "命令"
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token 2>/dev/null)
B=http://127.0.0.1:38620
ENC() { printf '%s' "$1" | python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.stdin.read()))' 2>/dev/null; }
case "$1" in
  ""|help)
    cat <<'TXT'
Shizuku（shell 权限）封装：状态 + 执行任意 shell 命令

用法:
  shizuku.sh status                 查看 Shizuku 授权状态
  shizuku.sh "命令"                 以 shell 权限执行

权限说明:
  Shizuku = shell 用户权限（uid=2000）：比普通 App 高、比 root 低
  phone-tools.sh 的 click/type/swipe/shell、otg-adb.sh 都走这条链路

常用示例（可直接复制）:
  shizuku.sh status
  shizuku.sh "am start -n com.tencent.mm/.ui.LauncherUI"
  shizuku.sh "pm list packages | grep -i chrome"
  shizuku.sh "settings get global airplane_mode_on"
  shizuku.sh "dumpsys activity activities | grep mResumedActivity"
  shizuku.sh "pm install -r /data/local/tmp/app.apk"

被拒时: 先看 shizuku.sh status；装系统应用/改系统设置用 dhizuku.sh
TXT
    ;;
  status) curl -s "$B/status?token=$TOKEN";;
  *) shift 2>/dev/null; curl -s "$B/run?token=$TOKEN&cmd=$(ENC "$*")";;
esac
