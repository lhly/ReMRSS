# 映桥（ReMRSS）

<img src="pic_res/app-icon.png" alt="映桥图标" width="96" height="96">

面向小米 17 Pro / 17 Pro Max 等双屏设备的背屏工具，通过 Shizuku 实现应用切换、截图、录屏、通知和充电动画，无需 Root。

当前宿主 App 要求 Android 16（API 36）及以上；机型适配范围见[兼容与排障](docs/rear-compatibility.md)。

基于 [MRSS](https://github.com/AntiOblivionis/MiRearScreenSwitcher) 继续开发，由本仓库独立维护。

应用名为 **映桥**（Yingqiao），GitHub 仓库仍为 ReMRSS。

## 功能

- **应用投放**：通过控制中心磁贴将应用切换到背屏，并移回主屏；可选虚拟投放，提供侧滑菜单、摄像头避让和按应用记忆。
- **截图与录屏**：截取背屏画面，可添加手机外壳并保留原图；使用可拖动的悬浮按钮控制录制。
- **背屏通知**：选择来源应用，设置隐私、勿扰跟随、倒扣条件和显示时长；虚拟投放中以可点按关闭的胶囊提示。
- **充电与显示**：液体充电动画，虚拟投放中使用短时充电胶囊；支持DPI、四方向旋转、常亮和遮盖检测。
- **镜头区域信息**：受支持的避让布局可显示摄像头间电量，以及圆弧时间、日期和系统天气。
- **界面与自动化**：Miuix 界面、深浅色主题、简繁英，以及 Tasker / MacroDroid 等工具的 URI 调用。

## 下载

前往 [最新正式版](https://github.com/lhly/ReMRSS/releases/latest) 下载 APK；发布页同时提供 `SHA256SUMS` 和对应版本源码。

[历史版本](https://github.com/lhly/ReMRSS/releases) · [更新日志](CHANGELOG.md)

## 快速上手

1. 在支持背屏的设备上安装 ReMRSS，安装并启动 [Shizuku](https://shizuku.rikka.app/)。
2. 打开映桥，完成 Shizuku 授权，等待控制服务连接。
3. 在“使用教程”中添加“切换至背屏”“获取背屏截图”和“背屏录屏”三个磁贴，也可手动编辑控制中心快捷开关。
4. 在主屏打开目标应用，点击“切换至背屏”磁贴；通知、充电动画等功能在应用内按需开启。

虚拟投放首次默认开启；可在“背屏 → 投放与显示”关闭，已保存的选择保持不变。“应用布局适配”默认关闭，可逐 App 设置，也可统一切换当前全部可投放应用；操作与兼容边界见[虚拟投放说明](docs/virtual-rear-casting.md)。

带壳截图在“背屏 → 截图工具”中设置，自动匹配小米17 Pro / 17 Pro Max / 18 Pro / 18 Pro Max，并按本机列出官方配色；首次准备需联网，外壳仅用于截图。

详细步骤、权限与后台设置见 [使用指南](docs/usage.md)，也可打开“更多”里的“使用教程”和“权限检测”。

从旧 MRSS 迁移时需重新配置、授权并添加磁贴；两者可同时安装，自动化调用可指定 ReMRSS 包名 `top.zainzh.rearscreen`。

## 文档与反馈

- [使用指南](docs/usage.md)：日常操作、权限、后台运行、故障排查和自动化。
- [源码构建](BUILDING.md)：环境准备、调试构建与自行签名。
- [文档索引](docs/README.md)：功能设置、兼容与排障、迁移和更新。
- [提交问题](https://github.com/lhly/ReMRSS/issues)：请附上机型、系统版本、复现步骤和诊断信息。

## 支持映桥

如果映桥让你的小米背屏更好用，欢迎自愿赞赏，支持项目继续开发和适配。是否赞赏不影响功能使用。

<details>
<summary>展开支付宝与微信收款码</summary>

| 支付宝 | 微信支付 |
| :---: | :---: |
| <a href="android/app/src/main/res/drawable-nodpi/appreciation_alipay_qr.png"><img src="android/app/src/main/res/drawable-nodpi/appreciation_alipay_qr.png" alt="支付宝赞赏二维码" width="144" height="144"></a> | <a href="android/app/src/main/res/drawable-nodpi/appreciation_wechat_qr.png"><img src="android/app/src/main/res/drawable-nodpi/appreciation_wechat_qr.png" alt="微信赞赏二维码" width="144" height="144"></a> |

打开对应 App 的「扫一扫」，或点击图片查看大图。

</details>

## 许可证与致谢

采用 [GPL-3.0](LICENSE)，贡献归属和第三方组件说明见 [NOTICE](NOTICE)。已发布版本的完整源码与构建说明可在对应 tag 中查看。

感谢原作者 **AntiOblivionis**、上游测试贡献者 **汐木泽**，以及 [Shizuku](https://github.com/RikkaApps/Shizuku) 和 [Miuix](https://github.com/compose-miuix-ui/miuix) 项目。

应用图标为本项目独立设计，第三方组件和品牌标识归各自权利人所有。本项目为独立第三方工具，与小米官方无关。
