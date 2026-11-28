#!/bin/sh
# Dhizuku（设备所有者/系统级）封装：状态 + 执行命令
# 用法: dhizuku.sh status | dhizuku.sh "命令"
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token 2>/dev/null)
B=http://127.0.0.1:38620
ENC() { printf '%s' "$1" | python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.stdin.read()))' 2>/dev/null; }
case "$1" in
  ""|help)
    cat <<'TXT'
用法: dhizuku.sh status            查看 Dhizuku 状态与设备所有者信息
      dhizuku.sh "命令"            以 Dhizuku 权限执行

说明：Dhizuku 走 DeviceOwner/系统级 API，比 Shizuku 权限更高，
      部分「无障碍被拒」的 App、系统设置、包管理只能用这条。
TXT
    ;;
  status) curl -s "$B/dhizuku?token=$TOKEN";;
  *) shift 2>/dev/null; curl -s "$B/dhizuku-run?token=$TOKEN&cmd=$(ENC "$*")";;
esac
