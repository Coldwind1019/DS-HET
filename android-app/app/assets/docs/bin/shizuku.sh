#!/bin/sh
# Shizuku（shell 权限）封装：状态 + 执行任意 shell 命令
# 用法: shizuku.sh status | shizuku.sh "命令"
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token 2>/dev/null)
B=http://127.0.0.1:38620
ENC() { printf '%s' "$1" | python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.stdin.read()))' 2>/dev/null; }
case "$1" in
  ""|help)
    cat <<'TXT'
用法: shizuku.sh status            查看 Shizuku 授权状态
      shizuku.sh "命令"            以 shell 权限执行（am/pm/settings/pm install…）

说明：Shizuku 给的是 shell 用户权限（比 App 高、比 root 低）。
      phone-tools.sh 的 click/type/swipe/shell 也是走这条链路。
TXT
    ;;
  status) curl -s "$B/status?token=$TOKEN";;
  *) shift 2>/dev/null; curl -s "$B/run?token=$TOKEN&cmd=$(ENC "$*")";;
esac
