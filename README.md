<h1 align="center"><img src="docs/images/cover.png" width="770" alt="特勤处助手 · 您的全自动上号收菜助手"></h1>

<p align="center">
  <strong>《三角洲行动》安卓版自动化助手</strong><br>
  免费开源 · 自动收菜 · 多分身托管 · 制造收益统计
</p>

<p align="center">
  Android 11+ · ARM64 · Shizuku / Root<br>
  技术实现参考 <a href="#特别感谢">MAA 开源生态</a>，本项目独立开发与维护。
</p>

<p align="center">
  <a href="#下载安装"><strong>下载安装</strong></a>　·　<a href="#项目定位与功能边界">功能边界</a>　·　<a href="#第一次使用">第一次使用</a>　·　<a href="docs/USAGE.md">使用手册</a>　·　<a href="docs/PRIVACY.md">权限与隐私</a>　·　<a href="#升级和反馈">反馈问题</a>
</p>

打开任务台，就能看到哪一站可以领取、哪一站还在制造。给每站选好下一件要做的物品，助手会在手机上读取游戏画面，按你的计划领取和续产。

分身计划按本机游戏入口执行。请先在各入口手动登录，再分别设置计划。助手不会管理登录账号或代你切号。

> [!WARNING]
> 第三方自动化可能导致游戏账号受限。识别错误或行情变化可能造成游戏内资源损失。请先了解游戏规则，首次使用建议只同步四站状态，保持自动解锁关闭。

## ✨ 功能一览

- 🗓️ **多分身托管**
  - 为游戏本体和分身分别安排制造队列、预算和时间。分身数量取决于手机提供的入口，不专门适配第三方多开工具。
- 📊 **制造收益统计**
  - 制造总览显示上次识别的哈夫币余额、更新时间和在制批次的预计净利润。产出日志按分身汇总预计净收益。
- 📱 **后台运行**
  - 游戏在虚拟屏里运行，收菜时也能用手机聊天、看视频。
- 🌾 **四站自动收菜**
  - 自动领取技术中心、工作台、制药台和防具台的产物，再按你的计划继续制造。
  - 想留个空位？把对应站点设为「不进行制造」，就只领不造。
- ⏰ **定时收菜与无人值守**
  - 可以指定每天几点收菜，也可以让助手看着倒计时，按最早完工的站点安排下一轮。
- 🔓 **自动唤醒与解锁**
  - 到点自动亮屏。提前设置好 PIN 或录制解锁手势后，助手可以尝试自动解锁。
  - 不需要自动解锁时，请在首页关闭。[查看设置方法](docs/USAGE.md#巡检唤醒)
- 📈 **收益榜与最高时薪**
  - 根据 [moligod.com](https://moligod.com/crafting) 的行情，按站点和等级查看每小时净利润。选「最高时薪」，让助手自动挑选配方。
- 📋 **自定义制造队列**
  - 每个站都能单独设置做什么、做几次、先做哪件。整队做完后，还可以从头循环。
- 💰 **分站补料预算**
  - 每个站每轮最多花多少哈夫币，由你决定。只想用库存材料，就开启预算限制并填 0。
- 🔔 **满仓保护与异常提醒**
  - 仓库空间不足时，助手会停止任务。开启通知后，遇到异常还能及时收到提醒。
  - 支持企业微信、邮件、钉钉、飞书 / Lark、Bark、ntfy 和通用 Webhook。本机可分别开启任务开始、任务出错和账号满仓提醒。
- 🔐 **游戏二级密码**
  - 可在「更多选项」或「设置」中填写。密码通过 Android Keystore 在本机加密保存，留空保存即可清除。助手可自动填写并提交验证，实际购买结果以游戏内材料和余额为准。

## 项目定位与功能边界

特勤处助手是面向普通玩家的免费开源项目，专注于减少个人玩家在特勤处制造、领取和续产时的重复操作。

为维护游戏环境和经济系统，也为了项目的长期发展，以下功能不在支持范围内：

- 自动切换账号、轮流托管多个账号
- 多实例并行运行、工作室批量管理
- 自动售卖物资、倒卖子弹等市场交易自动化
- 自动对局及其他影响竞技公平的功能

现有的自动补料仅用于当前制造任务。项目不支持工作室运营、批量刷取游戏资源或代练，不接受上述功能的开发请求或合并申请。这些维护范围不限制开源许可证授予的权利。

## 下载安装

需要 **Android 11 或更高版本的 ARM64 手机**，并在本机安装游戏。控制服务需使用 **Shizuku 或 Root**，任选其一。未安装 Shizuku 时，可在首页「权限管理」直接点「安装」，无需另行下载。授权后助手能读取画面并模拟操作，请先阅读[权限与隐私说明](docs/PRIVACY.md)。

1. 在本仓库的 [**Releases**](https://github.com/iras1/DeltaForceAssistant-Android/releases) 页面选择一个正式版本，下载同一版本中以 `arm64-v8a.apk` 结尾的安装包和 `SHA256SUMS.txt`。如果还没有正式附件，请等待首发。
2. 核对文件后用系统文件管理器打开 APK。若系统询问安装来源，仅临时允许本次使用的文件管理器，安装完成后可关闭该权限。
3. 已安装测试版或自签名版的用户，请先看[升级说明](#升级和反馈)，避免丢失配置。

<details>
<summary>如何核对安装包和签名？</summary>

在 Windows PowerShell 中将文件名换成实际下载的 APK 名称，执行以下命令。结果应与同版 `SHA256SUMS.txt` 中的值一致。

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\下载的文件名.apk
```

包名为 `local.delta.collector`。安装了 Android SDK 的用户还可以执行 `apksigner verify --print-certs 下载的文件名.apk`，核对签名证书的 SHA-256 指纹。

```text
AEC0E10785A494076B2DFCB2A20D9EEB5135E784D166E74BDCD151A6088FE954
```

不同版本的文件哈希会变。遇到证书不匹配时，请暂停安装，核实下载来源。

</details>

## 第一次使用

1. **连接游戏。** 在首页选择 Shizuku 或 Root，授权后会自动加载服务。请按首页提示核对后台权限。小米用户请在手机管家中手动确认自启动已开启。确认「安卓控制器」已选中游戏，未识别时手动选择。请提前登录游戏，先处理回归奖励等弹窗。
2. **先看四站。** 在助手内打开游戏，点任务台预览进入全屏，手动操作到特勤处制造总览。退出全屏，点击「同步四站状态」。核对站点等级、产物和倒计时。
3. **再试一轮。** 打开「制造策略」，选好各站配方。开启预算限制，四站都填 0。在「任务计划」中选「仅执行一次」，有人值守时点「开始任务」。运行中可随时点「停止任务」。

切换游戏账号后请重新同步。若已解锁的配方仍显示无法制造，可在快捷选项或设置里重置配方排除记录。

## 升级和反馈

- **更新**　在首页点「检查更新」，也可以查看 [Releases](https://github.com/iras1/DeltaForceAssistant-Android/releases)。正式签名版下载后会核对 SHA-256、包名、版本号和签名，再由你确认安装。覆盖安装需要包名和签名兼容，版本号满足系统要求。若提示签名冲突，请保留原应用。卸载会清除本地配置，反馈 ZIP 不能恢复配置。
- **调试反馈**　在「任务台 → 日志」开启调试模式并复现问题。确认重启后复现异常，可导出日志和可用的游戏画面。请先检查个人信息，详见[调试模式与反馈](docs/USAGE.md#调试模式与反馈)。
- **普通问题**　在本仓库 **Issues → New issue** 选择[故障模板](.github/ISSUE_TEMPLATE/bug.yml)或[功能建议模板](.github/ISSUE_TEMPLATE/feature.yml)。请注明应用版本、手机系统、授权方式和复现步骤。
- **隐私与安全**　不要公开原始反馈包、完整日志、账号、解锁信息、Webhook 或密钥。安全问题请按[私密报告说明](SECURITY.md)处理。

## 💙 致谢

### 特别感谢

特别感谢《明日方舟》的 [**MaaAssistantArknights**](https://github.com/MaaAssistantArknights/MaaAssistantArknights) 和《明日方舟：终末地》的 [**MaaEnd**](https://github.com/MaaEnd/MaaEnd) 项目及其贡献者。

从任务台的界面布局到日常任务的配置与执行，特勤处助手在开发过程中多次参考了这两个项目的设计思路。安卓端的虚拟屏管理和保活设计也参考了 MaaEnd 所用的 MaaFwApp 实现，详见[第三方来源与修改说明](assets/THIRD-PARTY.md)。

文字识别使用 [MaaCommonAssets](https://github.com/MaaXYZ/MaaCommonAssets) 提供的 OCR 模型，Root 工作进程启动器改编自 [MaaFwApp](https://github.com/Aliothmoon/MaaFwApp)。感谢 [XiaoTI](https://github.com/yuctrlv/XiaoTI) 提供单应用静音思路，以及 [VolumeManager](https://github.com/yume-chan/VolumeManager)、[Amply](https://github.com/AgentKosticka/Amply) 和 [Mika](https://github.com/wangzan101/Mika) 分享的音频控制经验。

### 开源项目与数据源

- [**PaddleOCR**](https://github.com/PaddlePaddle/PaddleOCR) — 提供 PP-OCRv6 文字识别模型。
- [**MaaDeltaForce**](https://github.com/quensol/MaaDeltaForce) — 启发了我开发手机版的想法，也为制造配方和收益计算提供了参考。
- [**MAA-Meow**](https://github.com/Aliothmoon/MAA-Meow) — 唤醒解锁功能的[上游来源](https://github.com/Aliothmoon/MaaFwApp/commit/ae7bee7bff3f39ddc31f035e3798b325dd179b86)。感谢最初实现这套功能的开发者。
- [**moligod.com**](https://moligod.com/crafting) — 提供《三角洲行动》特勤处制造行情数据。

---

[从源码构建](docs/BUILD.md) · [第三方来源与修改说明](assets/THIRD-PARTY.md) · [GNU AGPL 第 3 版](LICENSE)

## 项目声明

特勤处助手是独立开发的免费第三方工具，与游戏官方、其他 MAA 项目及行情网站无合作或隶属关系。自动化操作可能导致账号受限或封禁，自动补料会消耗哈夫币。使用前请阅读[用户协议](docs/TERMS.md)和[权限与隐私](docs/PRIVACY.md)。

程序按 `AGPL-3.0-only` 发布，对应源码和构建脚本随版本提供。应用图标为二次创作，游戏素材及第三方组件的权利另有归属。修改、分发或反馈冒名问题，请参阅[名称、图标与再分发](docs/RIGHTS.md)。


### 1.1.0 画面适配与防顶号

1. 重构图色识别逻辑，提升不同设备和屏幕边距设置下的识别稳定性。
2. 支持虚拟屏与原生屏切换，默认使用虚拟屏。
3. 无人值守循环新增「防顶号」，可设置多个排除时段，助手在这些时段内不会自动上号。
4. 优化调试日志抓取，报错时可导出日志和现场截图，方便反馈 Bug。

本次以兼容性优化为主，新增功能较少。如果当前版本运行稳定，功能也够用，可以跳过这次更新。

### 1.0.3 画面恢复与调试反馈

- 页面变化时会重新判断所在步骤。即使你已手动领取或取消操作，也可以按制造总览的实际状态继续。
- 「任务台 → 日志」新增调试模式。开启后，任务异常会自动保存现场，可将日志和可用的虚拟屏截图一起导出为 ZIP。
- 授权后自动加载控制服务，并按设置尝试配置其他权限。默认提前 10 秒登号，已保存的设置不变。选择物品时可在站名旁查看等级。

### 1.0.2 首页虚拟屏提示

首页「服务状态」下方新增 Android 版本和虚拟屏兼容性提示。Android 14 及以上显示绿色，Android 13 显示黄色，Android 11 至 12L 显示红色。高版本设备运行时若退回兼容模式，提示会改为黄色并标明原因。建议保持主屏亮屏并解锁，详见[使用指南](docs/USAGE.md)。

### 1.0.1 虚拟屏兼容性更新

提高不同 Android 系统上的虚拟屏兼容性。Shizuku 服务首次连接超时或连接中断时，在服务运行且授权有效的情况下自动重试一次。已经运行的任务若失去服务连接仍会停止，避免重复启动或重复操作。

Android 11～12 使用兼容模式。Android 13 起优先申请独立显示组，让虚拟屏与主屏分别管理显示状态。Android 14 起同时申请独立焦点。系统拒绝高级显示权限时，助手会自动尝试兼容模式。可在任务台运行日志中查看本次使用的模式。

建议运行时保持主屏亮屏并解锁。部分系统在主屏锁定后仍可能继续显示和操作虚拟屏内的应用，请只选择游戏并在离开前按需停止任务、关闭虚拟屏。另一些系统可能仍有画面但无法响应点击。定时任务的唤醒和解锁检查保持不变。

分档创建和独立显示组保活的设计参考 MaaEnd 安卓端使用的 [MaaFwApp 虚拟屏管理](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/app/src/main/java/com/aliothmoon/maafw/remote/internal/VirtualDisplayManager.kt)与[电源管理](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/app/src/main/java/com/aliothmoon/maafw/remote/internal/PowerController.kt)。助手沿用原有的 Shizuku UserService 和 Root 服务。

针对部分 Android 12 设备启动游戏时的黑屏问题，助手会在非受信任虚拟屏上先准备输入焦点。
