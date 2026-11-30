#!/bin/sh
# Dhizuku（设备所有者/系统级）封装：状态 + 执行命令
# 用法: dhizuku.sh status | dhizuku.sh "命令"
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token 2>/dev/null)
B=http://127.0.0.1:38620
ENC() { printf '%s' "$1" | python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.stdin.read()))' 2>/dev/null; }
case "$1" in
  ""|help)
    cat <<'TXT'
Dhizuku（DeviceOwner 系统级）封装：状态 + 执行需要系统权限的命令

用法:
  dhizuku.sh status                 查看 Dhizuku 状态与设备所有者信息
  dhizuku.sh "命令"                 以 Dhizuku 权限执行

与 Shizuku 的区别:
  Shizuku = shell 权限（uid 2000），一般够用就先用它
  Dhizuku = DeviceOwner：改系统设置、禁用/卸载系统应用、Shizuku 被拒时用

常用示例（可直接复制）:
  dhizuku.sh status
  dhizuku.sh "settings get global airplane_mode_on"
  dhizuku.sh "pm disable-user com.example.bloat"
  dhizuku.sh "settings put global stay_on_while_plugged_in 3"

排障: docs/06-shizuku-dhizuku.md
TXT
    ;;
  status) curl -s "$B/dhizuku?token=$TOKEN";;
  *) shift 2>/dev/null; curl -s "$B/dhizuku-run?token=$TOKEN&cmd=$(ENC "$*")";;
esac
