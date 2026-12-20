# 第三方来源与改动

本应用独立开发。以下列出用到的第三方资料及其各自的许可范围。列名不表示合作、授权推广或背书。

- [MaaDeltaForce v1.0.3](https://github.com/quensol/MaaDeltaForce/tree/v1.0.3)（quensol，MIT）。从 config.yaml 的四站分组整理 recipes.json，移除子分类并补充一项。ProfitPlan.java 参考 fetch_crafting_profits.py 中的快照格式和时薪算法，以 Java 实现并适配本应用。随附 MaaDeltaForce-LICENSE.txt。
- [PaddleOCR PP-OCRv6_small_rec](https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx)（PaddlePaddle，模型卡标注 Apache-2.0）。rec.onnx、keys.txt 和同目录 README.md 来自上述 v1.0.3 的 resource/model/ocr，复制时未修改。仅打包识别模型和字符表。字符表取自 inference.yml。此模型文件与模型卡当前下载版本哈希不同，勿混用或据此假定权重相同。Apache-2.0 全文见 libsu-LICENSE.txt。
- [MaaCommonAssets PP-OCRv6 small](https://github.com/MaaXYZ/MaaCommonAssets/tree/dabcd4681ac990dc4361de26416d986abd80e4aa/OCR/ppocr_v6/small)（MAA，MIT，见 MaaCommonAssets-LICENSE.txt）。本包 rec.onnx 与 keys.txt 均与此版本逐字节一致。模型依据 PaddleOCR 模型卡另附 Apache-2.0 许可。
- [Shizuku 管理器 v13.6.0](https://github.com/RikkaApps/Shizuku/releases/tag/v13.6.0)（RikkaApps）。shizuku.apk 为官方发布的原始独立安装包，未修改、未重签。代码许可见 Shizuku-Manager-LICENSE.txt，图标与分发例外见[上游说明](https://github.com/RikkaApps/Shizuku/tree/v13.6.0#license)。
- [Shizuku API](https://github.com/RikkaApps/Shizuku-API) 13.1.5（RikkaW，MIT），api、provider、shared、aidl。见 Shizuku-LICENSE.txt。
- [libsu](https://github.com/topjohnwu/libsu/tree/6.0.0) 6.0.0（topjohnwu，Apache-2.0），core、service 及 service 内的 main.jar。见 libsu-LICENSE.txt。
- [ONNX Runtime Android](https://github.com/microsoft/onnxruntime/tree/v1.20.0) 1.20.0（Microsoft，MIT），使用 Java 接口和 ARM64 动态库。见 ONNXRuntime-LICENSE.txt 和 ONNXRuntime-ThirdPartyNotices.txt。
- 行情来自 [moligod](https://moligod.com/crafting/)。recipe_icons.json 保存链接与品质信息，未内置远端物品图。游戏名称、界面片段、第三方图像及行情数据的权利归各权利人，软件许可不延伸到这些内容。
- 应用图标为以《三角洲行动》麦晓雯形象及哈夫币元素为基础的二次创作，构图参考《明日方舟》维什戴尔表情图。应用图标与游戏界面识别模板均不在原创代码许可范围内。本项目与相关游戏官方及其他 MAA 项目没有合作或隶属关系。

## 控制服务与手势录制

特勤处助手采用 GNU AGPL 第 3 版，随包提供 AGPL-3.0.txt。以下手势实现按 AGPL-3.0 改编部分处理，保留上游作者及贡献者的权利。

**2026-12-20 修改声明**　特勤处助手贡献者依据 [Aliothmoon/MaaFwApp 的 launcher.c](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/app/src/main/native/launcher.c) 改编 native/shell_worker.c，保留原作者和贡献者的权利，采用 [AGPL-3.0](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/LICENSE)。精简附加组，调整进程生命周期和参数，将一次性凭证改经标准输入传递，接入助手原有的独立控制服务。未移植挂载及文件属主调整。程序不提供担保。分发此版本时须一并提供完整对应源码和构建脚本。

- 虚拟屏兼容策略（v1.0.1）。分档创建和独立显示组保活的设计参考 MaaEnd 安卓端使用的 [MaaFwApp 虚拟屏管理](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/app/src/main/java/com/aliothmoon/maafw/remote/internal/VirtualDisplayManager.kt)与[电源管理](https://github.com/Aliothmoon/MaaFwApp/blob/66ba63ed6f7beb5bfaa712737f8a30715388c227/app/src/main/java/com/aliothmoon/maafw/remote/internal/PowerController.kt)。助手沿用原有的 Shizuku UserService 和 Root 服务。 参考项目 Aliothmoon/MaaFwApp 采用 AGPL-3.0，感谢其作者及贡献者。
- [Aliothmoon/MaaFwApp](https://github.com/Aliothmoon/MaaFwApp/tree/1736e50deef562dc7bc0addf7c232a64897b55ac) 的 InputDeviceProbe、TouchStreamParser、UnlockGestureCodec、GestureRecorder 和 UnlockGestureReplay。参考范围涉及设备筛选、触摸解析、轨迹处理及录制回放。
- [Aliothmoon/MAA-Meow](https://github.com/Aliothmoon/MAA-Meow/tree/f7997e044b909981d431495cd2829f5a51cf1132) 为上述功能的[上游来源](https://github.com/Aliothmoon/MaaFwApp/commit/ae7bee7bff3f39ddc31f035e3798b325dd179b86)。两处链接标识复核版本。

**2026-12-15 修改声明**　特勤处助手贡献者在 GestureUnlock.java 中以 Java 实现相关逻辑，调整了设备评分、线程取消及录制结果传递，使用 DGR2 二进制存储，接入本应用的服务和界面。程序不提供担保。可在发布此 APK 的同一 Release 页面免费获取对应源码。

- 可选直启的分身枚举与启动参数改编自 [DIYgod/pinky](https://github.com/DIYgod/pinky) 的 internal/driver/android/clones.go，移植为 Java 并接入 Android 服务。许可见 Pinky-LICENSE.txt（Apache-2.0）。
