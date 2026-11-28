#!/bin/sh
# 手机能力工具（独立于 otg-adb.sh）：看/听/动/读/输入
# 用法: phone-tools.sh <命令> [参数]
# 需 DSH App 前台运行 + Shizuku 授权；内录/asr 需先「开启内录授权」
TOKEN=$(cat /storage/emulated/0/DEH/.shizuku-token 2>/dev/null)
B=http://127.0.0.1:38620
ENC() { printf '%s' "$1" | python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.stdin.read()))' 2>/dev/null; }
case "$1" in
  help|"")
    cat <<'TXT'
用法: phone-tools.sh <命令> [参数]

看:
  shot                    截屏 -> {"ok":true,"path":"/sdcard/..."}（随后用 read_image 读）
  see N [fps]             屏幕捕获 N 秒 -> see-on-phone 原版算法 -> 多张 JPEG（files 数组）
  see-node N [fps]        备选：App 采集帧 -> 容器 Node 跑 see-now 原版
  ui                      读当前界面 UI 树（文本/坐标/是否可点击）
听（召唤式）:
  listen N                内录 N 秒系统声音 -> WAV 路径
  asr N                   内录 N 秒 -> 离线中文转写 {"text":"..."}
  asrlive N               实时增量：逐段 {"segs":[{"t":..,"text":".."}]}
组合:
  observe N [fps]         一次拿 音频转写 + 画面拼图 + UI 树（并行，时间对齐）
动:
  click "文本"            按文本点击
  click X Y               坐标点击
  type "文本"             输入（仅 ASCII；中文用下面的广播）
  swipe x1 y1 x2 y2 [ms]  滑动
读数据:
  usage [小时]            App 使用时长排行（需「使用情况访问」权限）
中文输入（内置 ADBKeyboard IME）:
  ime on                  切到内置输入法           ime off  切回搜狗
  ime text "中文内容"     广播输入中文到焦点输入框
底层:
  shell "cmd"             Shizuku shell 执行任意命令
  enable                  尝试启用无障碍（Android 16 可能需手动）
TXT
    ;;
  shot)    curl -s "$B/phone/shot?token=$TOKEN";;
  see)
    # 完全对齐 see-on-phone：App 内 ScreenSee = MediaProjection 采集 + 原样 Pipeline + Sheet.compose
    curl -s "$B/phone/see?token=$TOKEN&sec=${2:-6}&fps=${3:-2}"
    ;;
  see-node)
    # 备选：App 只采集帧 → 容器 Node 跑 see-now 原版（main.mjs）
    SEC=${2:-6}; FPS=${3:-2}
    DIR=$(curl -s "$B/phone/see/raw?token=$TOKEN&sec=$SEC&fps=$FPS" 2>/dev/null | python3 -c 'import sys,json;d=json.load(sys.stdin);print(d.get("dir","") if d.get("ok") else "")' 2>/dev/null)
    if [ -n "$DIR" ]; then
      node /storage/emulated/0/DEH/see-android/main.mjs --frames-dir "$DIR" --out "$DIR/see.png" --max 60 2>&1 | grep -E '^\{'
    else
      echo '{"ok":false,"error":"see/raw unavailable"}'
    fi
    ;;
  ui)      curl -s "$B/phone/ui/dump?token=$TOKEN";;
  enable)  curl -s "$B/phone/ui/enable?token=$TOKEN";;
  listen)  curl -s "$B/phone/audio/listen?token=$TOKEN&sec=${2:-3}";;
  asr)     curl -s "$B/phone/asr?token=$TOKEN&sec=${2:-3}";;
  asrlive) curl -s "$B/phone/asr/live?token=$TOKEN&sec=${2:-5}";;
  observe) curl -s "$B/phone/observe?token=$TOKEN&sec=${2:-4}&fps=${3:-2}";;
  click)   if [ -n "$3" ]; then curl -s "$B/phone/ui/click?token=$TOKEN&x=$2&y=$3"; else curl -s "$B/phone/ui/click?token=$TOKEN&text=$(ENC "$2")"; fi;;
  type)    curl -s "$B/phone/ui/type?token=$TOKEN&text=$(ENC "$2")";;
  swipe)   curl -s "$B/phone/ui/swipe?token=$TOKEN&x1=$2&y1=$3&x2=$4&y2=$5&ms=${6:-300}";;
  usage)   curl -s "$B/phone/usage?token=$TOKEN&hours=${2:-24}";;
  ime)
    case "$2" in
      on)  curl -s "$B/phone/shell?token=$TOKEN&cmd=$(ENC 'ime set com.deh.mobile/.ime.AdbIME')";;
      off) curl -s "$B/phone/shell?token=$TOKEN&cmd=$(ENC 'ime set com.sohu.inputmethod.sogou/.SogouIME')";;
      text)
        B64=$(printf '%s' "$3" | base64 | tr -d '\n')
        curl -s "$B/phone/shell?token=$TOKEN&cmd=$(ENC "am broadcast -a ADB_INPUT_B64 --es msg '$B64'")";;
      *) echo "ime on|off|text <内容>";;
    esac;;
  shell)   shift; curl -s "$B/phone/shell?token=$TOKEN&cmd=$(ENC "$*")";;
  *) echo "未知命令，用 phone-tools.sh help 查看用法";;
esac
