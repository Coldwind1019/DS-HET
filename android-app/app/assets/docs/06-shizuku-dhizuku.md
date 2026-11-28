# Shizuku 与 Dhizuku：两级系统权限

本 App 的系统级能力有两条通道，权限来源不同、适用场景不同。

## 一、Shizuku（shell 权限）

**是什么**：通过 Shizuku 服务以 `shell` 用户身份执行命令。比普通 App 高，比 root 低。

**能做什么**：
- `am start/force-stop`、`pm install/uninstall`、`settings put`
- `input tap/swipe/text`（模拟触控与输入）
- 读部分系统信息（`getprop`、`dumpsys`）
- `screencap`（当 MediaProjection 不可用时）

**不能做什么**：无障碍被禁的 App（微信、银行等）里的控件操作、系统级 API（如 `device_policy`）。

**怎么用**：
```bash
bash /storage/emulated/0/DEH/docs/bin/shizuku.sh status
bash /storage/emulated/0/DEH/docs/bin/shizuku.sh "getprop ro.product.model"
bash /storage/emulated/0/DEH/docs/bin/shizuku.sh "am start -n com.tencent.mm/.ui.LauncherUI"
```
`phone-tools.sh` 的 `shell` / `click` / `type` / `swipe` 内部都走这条链路。

## 二、Dhizuku（DeviceOwner / 系统级）

**是什么**：通过 Dhizuku 以 Device Owner 身份调用系统 API，权限高于 Shizuku。

**能做什么**：
- 系统设置写（`settings put` 的受限项、策略）
- 包管理（安装/卸载/禁用系统应用）
- 部分 Shizuku 被拒的操作（如锁定任务、禁用 Accessibility 限制）

**风险**：Device Owner 一旦设定，App 权限接近「设备管理员」，**卸载/重置前要先解除**，否则可能残留限制。

**怎么用**：
```bash
bash /storage/emulated/0/DEH/docs/bin/dhizuku.sh status
bash /storage/emulated/0/DEH/docs/bin/dhizuku.sh "settings get global airplane_mode_on"
```

## 三、怎么选

| 需求 | 用哪个 |
|---|---|
| 模拟点击/输入、启动应用、装 APK | **Shizuku** |
| 改系统设置、禁用系统应用、DeviceOwner 级操作 | **Dhizuku** |
| 无障碍被禁的 App（微信/银行） | 先用 `shot` 看图 + `click X Y`（走 Shizuku input），仍不行再用 Dhizuku |

## 四、授权状态与排障

- Shizuku 未授权：App 设置里点「请求 Shizuku 权限」；Shizuku 服务需先启动（可用无线调试启动）
- Dhizuku 未授权：需要先设为 Device Owner（`adb shell dpm set-device-owner com.deh.mobile/.DhizukuReceiver` 或 Dhizuku App 引导）
- 两端状态查询：`bridge.sh status` 里含 `shizuku` / `dhizuku` 字段

## 五、调用端点（底层）

| 端点 | 作用 |
|---|---|
| `GET /shizuku` | Shizuku 状态 |
| `GET /run?cmd=...` | Shizuku 执行命令 |
| `GET /dhizuku` | Dhizuku 状态 + 设备所有者信息 |
| `GET /dhizuku-run?cmd=...` | Dhizuku 执行命令 |
