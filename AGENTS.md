# ReMRSS 开发约定

- 解释与回复使用简体中文；标识符、命令和报错保留原文。
- 提交前运行 `python3 tools/check_private_plans.py`（新克隆可执行 `git config --local core.hooksPath .githooks` 启用 pre-commit 钩子）。

## 代理角色与设备边界

- **Luna（`gpt-6-luna`）**：编辑源码、构建/编译、运行 JVM 与 fake-device 测试。
- **Sol（`gpt-6.2-sol`）**：只读调研与代码审查。
- **root**：独占全部真机与模拟器执行。设备操作必须经 `tools/guarded_device.py` 绑定私有 loopback ADB server 与唯一 serial（严禁裸 `adb` 及 `connected*AndroidTest` / `deviceCheck` / `install*` / `uninstall*`）。

## 架构与界面不变量

- **设置界面唯一栈**：Kotlin / Jetpack Compose / Miuix（不恢复已删除的 GlassUi 或新建 Java View/Canvas 设置渲染；业务控制代码可继续使用 Java）。
- **视觉与资源共用**：Compose、Activity 宿主、背屏通知与浮层共用 `theme_colors.xml` 深浅色资源；服务悬浮控件沿用原生 WindowManager 中性主题，背屏通知保留纯黑模式，系统磁贴使用单色线性矢量。
- **模组统一入口**：第三方 Mod 的安装、信任、授权、更新、启停与卸载全部收敛在「模块」栏，其他页面只做选择与配置。

## 按需参考

- **新增或修改设置 UI**：先读 `design-system/mrss-native/MASTER.md`，复用 `MiuixComponents.kt` 共享主题与组件；验收时对照首页，覆盖浅色/深色、大字号、横屏与返回/重建。
- **执行代码审查（`/code-review`）**：读取 `CODING_STANDARDS.md`。
- **多步骤规划、新增/迁移文档或整理公开范围**：读取 `.agents/doc-scope.md`（规划放 `.planning/<任务目录>/`，开发记录放 `dev-docs/`，`docs/` 仅放公开用户指南）。
- **执行真机/模拟器验证、留存或清理验证产物**：读取 `.agents/device-validation.md`。
