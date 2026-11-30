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
  ""|help)
    cat <<'TXT'
LiveShare 远控开关（等价于分享面板的「完全权限（远控）」档）

用法:
  liveshare-remote.sh on       开启远控（永久有效，直到 off）
  liveshare-remote.sh off      关闭
  liveshare-remote.sh status   查看状态（显示开启时间和标记）

三档说明:
  仅可查看       观众只能读会话 + 发消息
  工作区内修改   观众可改工作区文件、跑工具
  完全权限（远控） 观众可执行全部工具（shell/文件/ADB/手机控制）—— 只发给可信设备

实现: 写 /storage/emulated/0/DEH/liveshare/remote.json；App 启动时读取
排障: docs/03-liveshare.md、docs/LIVESHARE.md
TXT
    ;;
  *) echo "用法: $0 on | off | status    （help 看完整说明）" ;;
esac
