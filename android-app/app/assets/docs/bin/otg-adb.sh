#!/bin/sh
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token 2>/dev/null)
B=http://127.0.0.1:38620
ENC() { printf '%s' "$1" | python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.stdin.read()))' 2>/dev/null; }
case "$1" in
  list) curl -s "$B/adb/list?token=$TOKEN";;
  connect) curl -s "$B/adb/connect?token=$TOKEN&device=$2";;
  shell) shift; curl -s "$B/adb/shell?token=$TOKEN&cmd=$(ENC "$*")";;
  install) curl -s "$B/adb/install?token=$TOKEN&path=$(ENC "$2")";;
  push) curl -s "$B/adb/push?token=$TOKEN&path=$(ENC "$2")&cmd=$(ENC "$3")";;
  pull) curl -s "$B/adb/pull?token=$TOKEN&path=$(ENC "$2")&cmd=$(ENC "$3")";;
  *) echo "用法: otg-adb.sh list|connect <device>|shell <cmd>|install <apk>|push <local> <remote>|pull <remote> <local>";;
esac
