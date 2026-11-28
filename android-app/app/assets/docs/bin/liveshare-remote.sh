#!/bin/bash
# LiveShare 会话共享远控开关（依赖原版 LiveShare 的 guard 补丁）
# 用法: liveshare-remote.sh on | off | status     —— 开启后一直有效，直到手动 off
G=/storage/emulated/0/DEH/liveshare/remote.json
case "$1" in
  on)
    mkdir -p /storage/emulated/0/DEH/liveshare
    node -e 'const fs=require("fs");fs.writeFileSync("/storage/emulated/0/DEH/liveshare/remote.json",JSON.stringify({enabledAt:Date.now(),note:"permanent"},null,2));console.log("远控已开启（永久，直到 off）")'
    ;;
  off) rm -f "$G"; echo "远控已关闭" ;;
  status)
    if [ -f "$G" ]; then cat "$G"; else echo "远控未开启"; fi ;;
  *) echo "用法: $0 on | off | status" ;;
esac
