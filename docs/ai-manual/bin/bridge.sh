#!/bin/sh
# LocalBridge 端点封装（App 侧 HTTP 桥：127.0.0.1:38620）
# 用法: bridge.sh <命令> [参数]
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token 2>/dev/null)
B=http://127.0.0.1:38620
ENC() { printf '%s' "$1" | python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.stdin.read()))' 2>/dev/null; }
case "$1" in
  help|"")
    cat <<'TXT'
用法: bridge.sh <命令> [参数]

容器/进程:
  run "cmd"              在容器外（App shell）执行
  proot "cmd"            在容器内（proot）执行 —— 操作 /root/.dsh 的唯一方式
  status                 设备/服务状态（含 shizuku/dhizuku）
  diag                   诊断日志
  cookie                 DSH 鉴权 cookie
  dsh-token              DSH 的 URL token

页面/WebView:
  current                当前 WebView URL
  weburl                 远程可用的 HTTPS 地址（给控制端用）
  dom [since]            实时同步：DOM 变化版本（长轮询）
  ls                     读取 WebView localStorage（DSH 会话状态）
  open <path>            用系统打开文件

输入:
  input tap <x> <y>      坐标点击
  input swipe <x1> <y1> <x2> <y2>
  input text "文本"      输入（ASCII）
  input key <code>       按键（默认 4=返回）

其它:
  任何未列命令会按 /<命令> 直接透传，便于调新端点
TXT
    ;;
  run)     shift; curl -s "$B/run?token=$TOKEN&cmd=$(ENC "$*")";;
  proot)   shift; curl -s "$B/proot-run?token=$TOKEN&cmd=$(ENC "$*")";;
  status)  curl -s "$B/status?token=$TOKEN";;
  diag)    curl -s "$B/diag?token=$TOKEN";;
  cookie)  curl -s "$B/diag/cookie?token=$TOKEN";;
  dsh-token) curl -s "$B/token?token=$TOKEN";;
  current) curl -s "$B/current?token=$TOKEN";;
  weburl)  curl -s "$B/weburl?token=$TOKEN";;
  dom)     curl -s "$B/dom?token=$TOKEN${2:+&since=$2}";;
  ls)      curl -s "$B/ls?token=$TOKEN";;
  open)    curl -s "$B/open?token=$TOKEN&path=$(ENC "$2")";;
  input)
    case "$2" in
      tap)   curl -s "$B/input?token=$TOKEN&action=tap&x=$3&y=$4";;
      swipe) curl -s "$B/input?token=$TOKEN&action=swipe&x1=$3&y1=$4&x2=$5&y2=$6";;
      text)  curl -s "$B/input?token=$TOKEN&action=text&text=$(ENC "$3")";;
      key)   curl -s "$B/input?token=$TOKEN&action=key&key=${3:-4}";;
      *) echo "input: tap|swipe|text|key";;
    esac;;
  *) curl -s "$B/${1}?token=$TOKEN";;
esac
