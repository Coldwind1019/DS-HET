#!/bin/sh
# AI 浏览器（/browse/*）封装：打开网页 → 语义句柄 → 点击/填表/执行 JS
# 用法: browse.sh <命令> [参数]
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token 2>/dev/null)
B=http://127.0.0.1:38620
ENC() { printf '%s' "$1" | python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.stdin.read()))' 2>/dev/null; }
case "$1" in
  help|"")
    cat <<'TXT'
用法: browse.sh <命令> [参数]

  open <url>              在隐藏 WebView 打开页面
  stat                    当前页面状态（url/title/busy）
  observe                 读取页面语义句柄 [e1..eN] + 文本
  click <eN>              点击句柄
  fill <eN> "文本"        填入输入框
  text <eN>               读取该元素文本
  scroll <eN>             滚动到该元素
  submit <eN>             提交
  eval "js"               在页面执行 JS
  net                     查看网络请求记录（清空: net clear）
  back | reload           后退 / 重载
  ui                      UI 树（备用）
TXT
    ;;
  open)    curl -s "$B/browse/open?token=$TOKEN&url=$(ENC "$2")";;
  stat)    curl -s "$B/browse/stat?token=$TOKEN";;
  observe) curl -s "$B/browse/observe?token=$TOKEN";;
  click)   curl -s "$B/browse/act?token=$TOKEN&ref=$2&action=click";;
  fill)    curl -s "$B/browse/act?token=$TOKEN&ref=$2&action=fill&value=$(ENC "$3")";;
  text)    curl -s "$B/browse/act?token=$TOKEN&ref=$2&action=text";;
  scroll)  curl -s "$B/browse/act?token=$TOKEN&ref=$2&action=scroll";;
  submit)  curl -s "$B/browse/act?token=$TOKEN&ref=$2&action=submit";;
  eval)    curl -s "$B/browse/eval?token=$TOKEN&js=$(ENC "$2")";;
  net)     curl -s "$B/browse/net?token=$TOKEN${3:+&action=$3}";;
  back)    curl -s "$B/browse/back?token=$TOKEN";;
  reload)  curl -s "$B/browse/reload?token=$TOKEN";;
  ui)      curl -s "$B/browse/ui?token=$TOKEN";;
  *) echo "未知命令: $1（browse.sh help 看用法）";;
esac
