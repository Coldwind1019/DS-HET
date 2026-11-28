# 04 · OTG ADB 手册

> 用 **OTG 线**让本机去控制另一台手机。前提：另一台开了 USB 调试。

## 快速流程

```bash
# 1. 列出 USB 设备
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh list

# 2. 连接（需要另一台手机在屏幕上点"允许 USB 调试"）
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh connect /dev/bus/usb/001/002

# 3. 执行命令
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh shell "getprop ro.product.model"

# 4. 安装 APK
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh install /sdcard/app.apk

# 5. 推/拉文件
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh push /sdcard/a.txt /sdcard/a.txt
bash /storage/emulated/0/DEH/docs/bin/otg-adb.sh pull /sdcard/shot.png /sdcard/shot.png
```

## 返回格式

```json
{ "ok": true, "output": "...", "exit": 0 }
```
或
```json
{ "error": "..." }
```

## 底层端点

见 `01-localbridge.md` 的 ADB 章节（`/adb/list`、`/adb/connect` 等 7 个）。

## 排错

| 现象 | 原因 | 解决 |
|---|---|---|
| `list` 空的 | OTG 线没插好 / 另一台没开调试 | 检查线、开 USB 调试 |
| `unauthorized` | 另一台没点"允许" | 在另一台屏幕上点允许 |
| `no permissions` | 本机没 OTG 授权 | App 设置里「OTG ADB」授权 |
| 连接后立刻断 | 线材问题 | 换线 |
