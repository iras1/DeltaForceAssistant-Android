<h1 align="center"><img src="docs/images/cover.png" width="770" alt="特勤处助手 · 您的全自动上号收菜助手"></h1>

<p align="center">
  <strong>《三角洲行动》安卓版自动化助手</strong><br>
  免费开源 · 自动收菜 · 定时上号 · 制造收益统计
</p>

<p align="center">
  Android 11+ · ARM64 · Shizuku / Root<br>
  基于 <a href="#特别感谢">MaaFwApp 和 MaaFramework</a>，由 Ciallmiu 独立开发与维护。
</p>

<p align="center">
  <a href="#下载安装"><strong>下载安装</strong></a>　·　<a href="#项目定位与功能边界">功能边界</a>　·　<a href="#第一次使用">第一次使用</a>　·　<a href="docs/USAGE.md">使用手册</a>　·　<a href="docs/PRIVACY.md">权限与隐私</a>　·　<a href="#升级和反馈">反馈问题</a>
</p>

> [!IMPORTANT]
> **关于项目后续更新与维护的说明**
>
> 特勤处助手是出于个人兴趣开发的免费开源项目。即日起，项目不再在抖音、哔哩哔哩等视频和社交平台进行宣传或发布动态。
>
> 后续版本更新与公告统一发布在 [GitHub Releases](https://github.com/iras1/DeltaForceAssistant-Android/releases)。使用中遇到问题，可以通过 [GitHub Issues](https://github.com/iras1/DeltaForceAssistant-Android/issues) 反馈。
>
> 项目转入不定期维护，主要优化现有功能的稳定性并进行必要的适配，不承诺更新频率或长期维护。感谢大家的理解与支持。

> [!WARNING]
> 使用第三方自动化工具存在游戏账号受到处罚的风险，项目无法保证账号安全。请遵守游戏相关规定。识别错误或行情变化也可能造成游戏内资源损失。首次使用建议只同步四站状态，保持自动解锁关闭。

打开任务台，就能看到哪一站可以领取、哪一站还在制造。给每站选好下一件要做的物品，助手会在手机上读取游戏画面，按你的计划领取和续产。

## ✨ 功能一览

- 📊 **制造收益统计**
  - 制造总览显示上次识别的哈夫币余额、更新时间和在制批次的预计净利润。产出日志汇总预计净收益。
- 📱 **后台运行**
  - 游戏在虚拟屏里运行，收菜时也能用手机聊天、看视频。
- 🌾 **四站自动收菜**
  - 自动领取技术中心、工作台、制药台和防具台的产物，再按你的计划继续制造。
  - 想留个空位？把对应站点设为「不进行制造」，就只领不造。
- ⏰ **定时收菜与无人值守**
  - 可以指定每天几点收菜，也可以让助手看着倒计时，按最早完工的站点安排下一轮。
  - 无人值守循环遇到断网或识别超时会提示原因，30 分钟后重新检查四站。下一次收菜更早时按收菜时间上线，仍遵守防顶号排除时段。
- 🔓 **自动唤醒与解锁**
  - 到点自动亮屏。提前设置好 PIN 或录制解锁手势后，助手可以尝试自动解锁。
  - 不需要自动解锁时，请在首页关闭。[查看设置方法](docs/USAGE.md#巡检唤醒)
- 📈 **收益榜与最高时薪**
  - 根据 [moligod.com](https://moligod.com/crafting) 的行情，按站点和等级查看每小时净利润。选「最高时薪」，让助手自动挑选配方。
- 📋 **自定义制造队列**
  - 每个站都能单独设置做什么、做几次、先做哪件。整队做完后，还可以从头循环。
- 💰 **分站补料预算**
  - 指定配方每次打开普通清单都单独核对报价，预算填 0 时只用现有材料。最高时薪不限额。付费后遇到变价提醒仍会继续购买，总花费可能超过预算。
- 🔔 **满仓保护与异常提醒**
  - 领取时满仓会跳过本站。补料购买后满仓会停止该账号的计划，清理后请手动重启。开启通知后，遇到异常还能及时收到提醒。
  - 支持企业微信、邮件、钉钉、飞书 / Lark、Bark、ntfy 和通用 Webhook。本机可分别开启任务开始、任务出错和账号满仓提醒。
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

1. 在本仓库的 [**Releases**](https://github.com/iras1/DeltaForceAssistant-Android/releases) 页面选择提供 APK 的正式版本，下载同一版本中以 `arm64-v8a.apk` 结尾的安装包和 `SHA256SUMS.txt`。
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
3. **再试一轮。** 打开「制造策略」，四站都选指定配方或不进行制造。开启预算限制，四站都填 0。请避开不限额的最高时薪项。在「任务计划」中选「仅执行一次」，有人值守时点「开始任务」。运行中可随时点「停止任务」。

切换游戏账号后请重新同步。若已解锁的配方仍显示无法制造，可在快捷选项或设置里重置配方。

## 升级和反馈

- **更新**　在首页点「检查更新」，也可以查看 [Releases](https://github.com/iras1/DeltaForceAssistant-Android/releases)。正式签名版下载后会核对 SHA-256、包名、版本号和签名，再由你确认安装。覆盖安装需要包名和签名兼容，版本号满足系统要求。若提示签名冲突，请保留原应用。卸载会清除本地配置，反馈 ZIP 不能恢复配置。
- **调试反馈**　在「任务台 → 日志」开启调试模式并复现问题。确认重启后复现异常，可导出日志和可用的游戏画面。请先检查个人信息，详见[调试模式与反馈](docs/USAGE.md#调试模式与反馈)。
- **普通问题**　在本仓库 **Issues → New issue** 选择[故障模板](.github/ISSUE_TEMPLATE/bug.yml)或[功能建议模板](.github/ISSUE_TEMPLATE/feature.yml)。请注明应用版本、手机系统、授权方式和复现步骤。
- **隐私与安全**　不要公开原始反馈包、完整日志、账号、解锁信息、Webhook 或密钥。安全问题请按[私密报告说明](SECURITY.md)处理。

## 💙 致谢

### 特别感谢

最初看到 [MaaDeltaForce](https://github.com/quensol/MaaDeltaForce) 时，我有了把特勤处助手做成手机版的想法。从任务台的布局到每天如何安排任务，[MaaAssistantArknights](https://github.com/MaaAssistantArknights/MaaAssistantArknights) 和 [MaaEnd](https://github.com/MaaEnd/MaaEnd) 都给了我很多启发。

到了 1.3.0，两个 MAA 项目直接支撑着助手的日常运行。

- **[MaaFwApp](https://github.com/Aliothmoon/MaaFwApp/tree/66ba63ed6f7beb5bfaa712737f8a30715388c227)**　助手基于 MaaEnd 使用的 v0.3.0 改编了安卓运行层，负责虚拟屏、任务保活、特权连接和唤醒解锁等工作。
- **[MaaFramework](https://github.com/MaaXYZ/MaaFramework)**　助手使用 6.0.0 版本识别游戏中的文字和图像，定位需要点击的位置。四站制造计划、预算核对和收益记账由助手处理。

感谢 MAA 社区的开发者和贡献者。你们公开的代码和文档，让我在不知道下一步怎么走的时候，找到了方向。

### 开源项目与数据源

- [MaaDeltaForce](https://github.com/quensol/MaaDeltaForce) 提供了四站配方分组和制造时薪算法的参考。[moligod.com](https://moligod.com/crafting) 提供制造行情数据。
- [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) 提供 PP-OCRv6 文字识别模型。助手使用的模型和字符表与 [MaaCommonAssets](https://github.com/MaaXYZ/MaaCommonAssets) 收录的版本一致，模型通过 [ONNX Runtime](https://github.com/microsoft/onnxruntime) 在手机上运行。
- [Shizuku](https://github.com/RikkaApps/Shizuku)、[Shizuku API](https://github.com/RikkaApps/Shizuku-API) 和 [libsu](https://github.com/topjohnwu/libsu) 为安卓控制服务提供支持。
- 感谢 [MAA-Meow](https://github.com/Aliothmoon/MAA-Meow) 最初实现唤醒解锁功能，详见 [MaaFwApp 上游记录](https://github.com/Aliothmoon/MaaFwApp/commit/ae7bee7bff3f39ddc31f035e3798b325dd179b86)。
- 感谢 [XiaoTI](https://github.com/yuctrlv/XiaoTI) 提供单应用静音思路，以及 [VolumeManager](https://github.com/yume-chan/VolumeManager)、[Amply](https://github.com/AgentKosticka/Amply) 和 [Mika](https://github.com/wangzan101/Mika) 分享的音频控制经验。

## 支持项目

特勤处助手的全部功能免费开放。如果它帮你省下了一些时间，欢迎在 [爱发电](https://afdian.com/a/Ciallmiu) 请我喝杯饮料。Ciallo～(∠・ω< )⌒☆

## 开发文档

[架构与验收](docs/MAA.md) · [离线构建与测试](docs/BUILD.md) · [运行层来源清单](docs/MaaSources.json) · [改动声明](licenses/Maa-Runtime-NOTICE.txt) · [第三方来源与修改说明](assets/THIRD-PARTY.md) · [GNU AGPL 第 3 版](LICENSE)

## 项目声明

特勤处助手是独立开发的免费第三方工具，与游戏官方、其他 MAA 项目及行情网站无合作或隶属关系。自动化操作可能导致账号受限或封禁，自动补料会消耗哈夫币。使用前请阅读[用户协议](docs/TERMS.md)和[权限与隐私](docs/PRIVACY.md)。

程序按 `AGPL-3.0-only` 发布，对应源码和构建脚本随版本提供。应用图标为二次创作，游戏素材及第三方组件的权利另有归属。修改、分发或反馈冒名问题，请参阅[名称、图标与再分发](docs/RIGHTS.md)。
