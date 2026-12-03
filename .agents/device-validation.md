# 真机与模拟器验证规程

仅在 **root** 安排或执行真机/模拟器验证、留存或清理验证产物时按本文件执行。

## 设备守卫边界

- 全部 Android 设备与模拟器执行由 **root** 独占；Luna 只做源码、编译、JVM 与 fake-device 测试，Sol 只读审查。未经 root 明确安排不访问设备或 AVD。
- 所有设备操作必须经 `tools/guarded_device.py` 显式绑定 root 提供的私有 loopback ADB server endpoint 与唯一 serial；拒绝默认端口 `5037` 与 `127.0.0.1:15001`，每次操作前核对唯一 ready 目标及身份。
- 严禁裸 `adb` 及直接运行 `connected*AndroidTest`、`deviceCheck`、`install*`、`uninstall*` Gradle 任务，不得以宽泛筛选或注入串号绕过守卫。

## 验证产物命名与存放

- 每轮验证先分配唯一标识 `remrss-validation-<YYYYMMDD>-<任务短名>-<轮次>`（例：`remrss-validation-20261121-notification-tap-r01`）。
- 同轮截图、录屏、日志、界面转储、脚本、临时 APK、测试模组与其他产物统一命名为 `<标识>-<用途>.<扩展名>`，不使用 `ui.xml`、`shot.png` 等不可追溯名称。
- 优先直接写入本机已忽略的验证记录目录；必须落在手机时，用户可见文件放 `/storage/emulated/0/Download/<标识>/`，Shell 临时文件放 `/data/local/tmp/<标识>/`。
- 验证系统自动命名行为时，只核对并重命名本轮新增的确切文件；保持用户原有文件与正式功能默认文件名不变。

## 记录与退出清理完成标准

- 在本轮 `.planning/<任务目录>/` 记录唯一标识、设备目标与实际写入的确切路径。
- 退出验证流程时（含失败或中断），经设备守卫按确切名单清理并回读确认；不以通配符扫删共享目录，不触碰正式版数据、备份与运行设施。
- 若设备断连或用户要求留存产物，在交接中逐条列出剩余确切路径及用途。
