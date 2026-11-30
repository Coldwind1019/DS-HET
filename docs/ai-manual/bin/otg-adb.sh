#!/bin/sh
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token 2>/dev/null)
B=http://127.0.0.1:38620
ENC() { printf '%s' "$1" | python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.stdin.read()))' 2>/dev/null; }
case "$1" in
  ""|help)
    cat <<'TXT'
OTG ADB：用这台手机调试另一台（需要 USB 线 + 对方开启 USB 调试）

用法:
  otg-adb.sh list                      列出 USB 设备（含 adb 标记）
  otg-adb.sh connect <设备路径>         连接指定设备（如 /dev/bus/usb/001/002）
  otg-adb.sh shell "命令"              在被控机上执行 shell
  otg-adb.sh install <apk 路径>        在被控机上安装 APK
  otg-adb.sh push <本地> <远端路径>     推送文件到被控机
  otg-adb.sh pull <远端> <本地路径>     从被控机拉取文件

前提：App 前台运行（LocalBridge 127.0.0.1:38620）；对方手机需已授权本机 USB 调试。
返回：{"ok":true,"output":"...","exit":0} 或 {"error":"..."}
TXT
    ;;
  list) curl -s "$B/adb/list?token=$TOKEN";;
  connect) curl -s "$B/adb/connect?token=$TOKEN&device=$2";;
  shell) shift; curl -s "$B/adb/shell?token=$TOKEN&cmd=$(ENC "$*")";;
  install) curl -s "$B/adb/install?token=$TOKEN&path=$(ENC "$2")";;
  push) curl -s "$B/adb/push?token=$TOKEN&path=$(ENC "$2")&cmd=$(ENC "$3")";;
  pull) curl -s "$B/adb/pull?token=$TOKEN&path=$(ENC "$2")&cmd=$(ENC "$3")";;
  *) echo "用法: otg-adb.sh list|connect <device>|shell <cmd>|install <apk>|push <local> <remote>|pull <remote> <local>";;
esac
