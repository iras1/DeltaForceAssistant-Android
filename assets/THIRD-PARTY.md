# 第三方来源与改动

本应用独立开发。以下列出用到的第三方资料及其各自的许可范围。列名不表示合作、授权推广或背书。

- [MaaDeltaForce v1.0.3](https://github.com/quensol/MaaDeltaForce/tree/v1.0.3)（quensol，MIT）。从 config.yaml 的四站分组整理 recipes.json，移除子分类并补充一项。ProfitPlan.java 参考 fetch_crafting_profits.py 中的快照格式和时薪算法，以 Java 实现并适配本应用。随附 MaaDeltaForce-LICENSE.txt。
- [PaddleOCR PP-OCRv6_small_rec](https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx)（PaddlePaddle，模型卡标注 Apache-2.0）。rec.onnx、keys.txt 和同目录 README.md 来自上述 v1.0.3 的 resource/model/ocr，复制时未修改。仅打包识别模型和字符表。字符表取自 inference.yml。此模型文件与模型卡当前下载版本哈希不同，勿混用或据此假定权重相同。Apache-2.0 全文见 libsu-LICENSE.txt。
- [MaaCommonAssets PP-OCRv6 small](https://github.com/MaaXYZ/MaaCommonAssets/tree/dabcd4681ac990dc4361de26416d986abd80e4aa/OCR/ppocr_v6/small)（MAA，MIT，见 MaaCommonAssets-LICENSE.txt）。本包 rec.onnx 与 keys.txt 均与此版本逐字节一致。模型依据 PaddleOCR 模型卡另附 Apache-2.0 许可。
- [Shizuku 管理器 v13.6.0](https://github.com/RikkaApps/Shizuku/releases/tag/v13.6.0)（RikkaApps）。shizuku.apk 为官方发布的原始独立安装包，未修改、未重签。代码许可见 Shizuku-Manager-LICENSE.txt，图标与分发例外见[上游说明](https://github.com/RikkaApps/Shizuku/tree/v13.6.0#license)。
- [Shizuku API](https://github.com/RikkaApps/Shizuku-API) 13.1.5（RikkaW，MIT），api、provider、shared、aidl。见 Shizuku-LICENSE.txt。
- [libsu](https://github.com/topjohnwu/libsu/tree/6.0.0) 6.0.0（topjohnwu，Apache-2.0），core、service 及 service 内的 main.jar。见 libsu-LICENSE.txt。
- [ONNX Runtime](https://github.com/microsoft/onnxruntime/tree/v1.20.0) 1.20.0（Microsoft，MIT）。原生库和 C API 头文件来自官方 onnxruntime-android 发行包，未修改。随附 ONNXRuntime-LICENSE.txt 和 ONNXRuntime-ThirdPartyNotices.txt。
- 行情来自 [moligod](https://moligod.com/crafting/)。recipe_icons.json 保存链接与品质信息，未内置远端物品图。游戏名称、界面片段、第三方图像及行情数据的权利归各权利人，软件许可不延伸到这些内容。
- 应用图标为以《三角洲行动》麦晓雯形象及哈夫币元素为基础的二次创作，构图参考《明日方舟》维什戴尔表情图。应用图标与游戏界面识别模板均不在原创代码许可范围内。本项目与相关游戏官方及其他 MAA 项目没有合作或隶属关系。

## 安卓运行层 1.3.0

**2026-12-21 修改声明**　特勤处助手贡献者从 [Aliothmoon/MaaFwApp v0.3.0](https://github.com/Aliothmoon/MaaFwApp/tree/66ba63ed6f7beb5bfaa712737f8a30715388c227) 引入九份未改动的 Kotlin 源码，另有 43 份改编文件和 6 份本地实现。涉及前台服务、巡检交接、双屏采集与预览、输入、分身启停与活动管理、电源与权限、手势格式转换、Shizuku 和 Root 工作进程、Binder 握手与退出。部分原生采集与帧管理逻辑移植至 Kotlin。保留助手的游戏识别、业务校验和本地存储。运行层目录各文件对应的上游路径、修改类型及哈希见随附源码的 docs/MaaSources.json。

**2026-12-25 修改声明**　特勤处助手贡献者依据 [MaaFwApp 2026-12-24 的版本](https://github.com/Aliothmoon/MaaFwApp/tree/41c6c014004897f48fc0be30ea11f69d38997398) 更新屏幕唤醒与解锁，涉及息屏唤醒后的等待时间、点亮方式，以及系统取消解除锁屏请求时的单次重发。改动位于 WakeUnlockController.kt、ScreenPower.java、UnlockSession.java 和 KeyguardDismissal.java。参考文件为其 WakeUnlockController.kt、WakeKeyguardSupport.kt、PowerManager.java 和 WindowManager.java，采用 AGPL-3.0。同一版本的 ScheduleWakeDaemon、ScheduleDaemonHost 和 ScheduleWakeActivity 启发了 WakeGuard.java 与 WakeEntry.java，即助手被系统停止后由独立的 Shell 进程到点叫起。这两个文件由特勤处助手自行编写，没有使用上游代码。

本项目按 GNU AGPL 第 3 版提供对应源码和构建脚本。随包提供 MaaFwApp-AGPL-3.0.txt 和 Maa-Runtime-NOTICE.txt。本地构建由特勤处助手独立维护。

- 单击时序参考 [MaaFramework v6.0.0](https://github.com/MaaXYZ/MaaFramework/blob/eef3b7d052259603924e8079a87985ef9e9efbec/source/MaaFramework/Controller/ControllerAgent.cpp#L466-L469) 的控制器行为，在两次触控事件间隔 50 毫秒。NativeVision.java 的模板、颜色与文字匹配规则参照 [MaaFramework v6.0.0](https://github.com/MaaXYZ/MaaFramework/releases/tag/v6.0.0) 的 Vision 源码，以 Java 重新实现。LegacyOcr.java 中补充识别的缩放、补边与置信度规则参照其使用的 [FastDeploy](https://github.com/MaaXYZ/FastDeploy)（Apache-2.0，见 Apache-2.0.txt）。自本版起不再打包 MaaFramework 的动态库。许可原文见 MaaFramework-LICENSE.txt。
- Android 系统封装沿用 MaaFwApp 的第三方代码来源，包括 [Genymobile/scrcpy](https://github.com/Genymobile/scrcpy)。Apache-2.0 全文见 Apache-2.0.txt。
- APK 含 JetBrains 及贡献者的 [Kotlin 标准库](https://github.com/JetBrains/kotlin) 2.3.21 与 [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) 1.8.0，使用 Apache-2.0。编译器与 D8 仅用于构建。
- 本实验版独立维护，与 MaaEnd、MaaFwApp、MaaFramework 及游戏官方均无隶属关系。以下历史实现说明保留各版本来源。本版虚拟屏和特权连接的实际接入见随附源码的 docs/MAA.md。

## 控制服务与手势录制

特勤处助手采用 GNU AGPL 第 3 版，随包提供 AGPL-3.0.txt。以下手势实现按 AGPL-3.0 改编部分处理，保留上游作者及贡献者的权利。

**2026-12-20 修改声明**　特勤处助手贡献者依据 [Aliothmoon/MaaFwApp 的 launcher.c](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/app/src/main/native/launcher.c) 改编 native/shell_worker.c，保留原作者和贡献者的权利，采用 [AGPL-3.0](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/LICENSE)。精简附加组，调整进程生命周期和参数，将一次性凭证改经标准输入传递，接入助手原有的独立控制服务。未移植挂载及文件属主调整。程序不提供担保。分发此版本时须一并提供完整对应源码和构建脚本。

- 虚拟屏兼容策略（v1.0.1）。分档创建和独立显示组保活的设计参考 MaaEnd 安卓端使用的 [MaaFwApp 虚拟屏管理](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/app/src/main/java/com/aliothmoon/maafw/remote/internal/VirtualDisplayManager.kt)与[电源管理](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/app/src/main/java/com/aliothmoon/maafw/remote/internal/PowerController.kt)。助手沿用原有的 Shizuku UserService 和 Root 服务。 参考项目 Aliothmoon/MaaFwApp 采用 AGPL-3.0，感谢其作者及贡献者。
- [Aliothmoon/MaaFwApp](https://github.com/Aliothmoon/MaaFwApp/tree/1736e50deef562dc7bc0addf7c232a64897b55ac) 的 InputDeviceProbe、TouchStreamParser、UnlockGestureCodec、GestureRecorder 和 UnlockGestureReplay。参考范围涉及设备筛选、触摸解析、轨迹处理及录制回放。
- [Aliothmoon/MAA-Meow](https://github.com/Aliothmoon/MAA-Meow/tree/f7997e044b909981d431495cd2829f5a51cf1132) 为上述功能的[上游来源](https://github.com/Aliothmoon/MaaFwApp/commit/ae7bee7bff3f39ddc31f035e3798b325dd179b86)。两处链接标识复核版本。

**2026-12-15 修改声明**　特勤处助手贡献者在 GestureUnlock.java 中以 Java 实现相关逻辑，调整了设备评分、线程取消及录制结果传递，使用 DGR2 二进制存储，接入本应用的服务和界面。程序不提供担保。可在发布此 APK 的同一 Release 页面免费获取对应源码。

- 可选直启的分身枚举与启动参数改编自 [DIYgod/pinky](https://github.com/DIYgod/pinky) 的 internal/driver/android/clones.go，移植为 Java 并接入 Android 服务。许可见 Pinky-LICENSE.txt（Apache-2.0）。
