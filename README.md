<h1 align="center"><img src="docs/images/cover.png" width="770" alt="特勤处助手 · 您的全自动上号收菜助手"></h1>

<p align="center">
  <strong>《三角洲行动》特勤处自动化助手</strong>　·　免费开源　·　Android 11+　·　ARM64
</p>

<p align="center">
  <a href="#下载安装"><strong>下载安装</strong></a>　·　<a href="#第一次使用">第一次使用</a>　·　<a href="docs/USAGE.md">使用手册</a>　·　<a href="docs/PRIVACY.md">权限与隐私</a>　·　<a href="#升级和反馈">反馈问题</a>
</p>

打开任务台，就能看到哪一站可以领取、哪一站还在制造。给每站选好下一件要做的物品，助手会在手机上读取游戏画面，按你的计划领取和续产。

> [!WARNING]
> 第三方自动化可能导致游戏账号受限。识别错误或行情变化可能造成游戏内资源损失。请先了解游戏规则，首次使用建议只同步四站状态，保持自动解锁关闭。

## ✨ 功能一览

- 📱 **后台运行**
  - 游戏在虚拟屏里运行，收菜时也能用手机聊天、看视频。
- 🌾 **四站自动收菜**
  - 自动领取技术中心、工作台、制药台和防具台的产物，再按你的计划继续制造。
  - 想留个空位？把对应站点设为「不进行制造」，就只领不造。
- ⏰ **定时收菜与无人值守**
  - 可以指定每天几点收菜，也可以让助手看着倒计时，按最早完工的站点安排下一轮。
- 🔓 **自动唤醒与解锁**
  - 到点自动亮屏。提前设置好 PIN 或录制解锁手势后，助手可以尝试自动解锁。
  - 自动解锁默认关闭，手动开始任务时不会触发。[查看设置方法](docs/USAGE.md#巡检唤醒)
- 📈 **收益榜与最高时薪**
  - 根据 [moligod.com](https://moligod.com/crafting) 的行情，按站点和等级查看每小时净利润。选「最高时薪」，让助手自动挑选配方。
- 📋 **自定义制造队列**
  - 每个站都能单独设置做什么、做几次、先做哪件。整队做完后，还可以从头循环。
- 💰 **分站补料预算**
  - 每个站每轮最多花多少哈夫币，由你决定。只想用库存材料，就开启预算限制并填 0。
- 🔔 **满仓保护与异常提醒**
  - 仓库空间不足时，助手会停止任务。开启通知后，遇到异常还能及时收到提醒。

## 下载安装

需要 **Android 11 或更高版本的 ARM64 手机**，并在本机安装游戏。控制服务需使用 **Shizuku 或 Root**，任选其一。授权后助手能读取画面并模拟操作，请先阅读[权限与隐私说明](docs/PRIVACY.md)。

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

1. **连接游戏。** 在首页选择已授权的 Shizuku 或 Root，加载服务，确认「安卓控制器」已选中游戏，未识别时手动选择。确认游戏可自动登录，先处理回归奖励等弹窗。
2. **先看四站。** 在助手内打开游戏，点任务台预览进入全屏，手动操作到特勤处制造总览。退出全屏，点击「同步四站状态」。核对站点等级、产物和倒计时。
3. **再试一轮。** 打开「制造策略」，选好各站配方。开启预算限制，四站都填 0。在「任务计划」中选「仅执行一次」，有人值守时点「开始任务」。运行中可随时点「停止任务」。

切换游戏账号后请重新同步。若已解锁的配方仍显示无法制造，可在快捷选项或设置里重置配方排除记录。

## 升级和反馈

- **更新**　在首页点「检查更新」，也可以查看 [Releases](https://github.com/iras1/DeltaForceAssistant-Android/releases)。正式签名版下载后会核对 SHA-256、包名、版本号和签名，再由你确认安装。覆盖安装需要包名和签名兼容，版本号满足系统要求。若提示签名冲突，请保留原应用。卸载会清除本地配置，反馈 ZIP 不能恢复配置。
- **旧预算迁移**　旧共用预算平均分给四站，余数按站点顺序分配。例如 11 会分成 3、3、3、2。单站上限为 9,999,999 哈夫币。升级后请先确认金额和开关。
- **普通问题**　在本仓库 **Issues → New issue** 选择[故障模板](.github/ISSUE_TEMPLATE/bug.yml)或[功能建议模板](.github/ISSUE_TEMPLATE/feature.yml)。请注明应用版本、手机系统、授权方式和复现步骤。
- **隐私与安全**　不要公开原始反馈包、完整日志、账号、解锁信息、Webhook 或密钥。安全问题请按[私密报告说明](SECURITY.md)处理。

## 💙 致谢

### 开源项目与数据源

- [**PaddleOCR**](https://github.com/PaddlePaddle/PaddleOCR) — 提供 PP-OCRv6 文字识别模型。
- [**MaaDeltaForce**](https://github.com/quensol/MaaDeltaForce) — 启发了我开发手机版的想法，也为制造配方和收益计算提供了参考。
- [**MaaEnd**](https://github.com/MaaEnd/MaaEnd) — 界面设计与功能思路的灵感来源。
- [**MAA-Meow**](https://github.com/Aliothmoon/MAA-Meow) — 唤醒解锁功能的[上游来源](https://github.com/Aliothmoon/MaaFwApp/commit/ae7bee7bff3f39ddc31f035e3798b325dd179b86)。感谢最初实现这套功能的开发者。
- [**moligod.com**](https://moligod.com/crafting) — 提供《三角洲行动》特勤处制造行情数据。

---

[从源码构建](docs/BUILD.md) · [第三方来源与修改说明](assets/THIRD-PARTY.md) · [GNU AGPL 第 3 版](LICENSE)

本项目独立开发，与游戏官方、其他 MAA 项目及行情网站无合作或隶属关系。程序按 `AGPL-3.0-only` 发布，不提供担保。对应源码和构建脚本随版本发布。应用图标为社区二创，第三方素材与服务按各自条款使用。
