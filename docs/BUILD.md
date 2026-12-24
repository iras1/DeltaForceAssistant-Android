# Windows 构建与校验

> **安卓运行层**　先阅读 [架构与验收](MAA.md)。`Local` 是默认的独立测试包，`App` 是原包名的正式构建目标。构建脚本不会签名或上传安装包。首次构建按 [Kotlin 依赖清单](../tools/kotlin.json) 获取校验过的 9 个 JAR。`-KotlinCache` 可指定独立缓存，默认在 Cache 下的 kotlin-2.3.21。离线模式适用于两组依赖。

[安装与使用](USAGE.md) · [权限与隐私](PRIVACY.md)

构建只产生**未签名 APK**，不会读取签名密钥、连接手机或覆盖之前的包。应用需签名后才能安装。自行签名的包无法直接接替其他证书签名的版本。

## 环境

- Windows x64、PowerShell 7.2 以上，本次使用 7.6.9。
- JDK 17。历史包复核使用 Oracle 17.0.6，Microsoft OpenJDK 17.0.15 也能编译，但本次所得 DEX 不同。旧工具链只作隔离比对，新版本发布前应锁定并复测维护中的 JDK。
- Android SDK Platform 35 revision 2、Build Tools 35.0.0。Manifest 的 minSdk 为 30、targetSdk 为 33。编译平台与目标版本用途不同。
- [工具文件指纹](toolchain.sha256) 用于比对本次环境，文件名仅列末级名称。JDK、SDK 不随仓库分发。

## 从仓库根目录运行

先将 [MaaFramework 6.0.0 Android ARM64 压缩包](https://github.com/MaaXYZ/MaaFramework/releases/tag/v6.0.0) 放在下方 MaaArchive 指定的位置。文件名 MAA-android-aarch64-v6.0.0.zip，SHA-256 为 4135762ec087f90e672a1a22a063c9c9bf5d487b85183975d7d805b36bb3a86f。脚本校验后提取头文件和九个动态库，以 NDK 编译 libstation.so。引擎压缩包不随代码提交。

先设置 JAVA_HOME 和 ANDROID_SDK_ROOT 指向本机工具目录。另安装 Android NDK r27d，将 ANDROID_NDK_HOME 指向该 NDK 根目录，以便编译 ARM64 工作进程。依赖缓存单独存放在仓库外。

```powershell
$build = @{
    MaaArchive = Join-Path $env:LOCALAPPDATA 'TeqinchuAssistant/deps/MAA-android-aarch64-v6.0.0.zip'
    Jdk = $env:JAVA_HOME
    Platform = Join-Path $env:ANDROID_SDK_ROOT 'platforms/android-35'
    BuildTools = Join-Path $env:ANDROID_SDK_ROOT 'build-tools/35.0.0'
    Cache = Join-Path $env:LOCALAPPDATA 'TeqinchuAssistant/deps'
}
./build.ps1 @build -Variant Local
./build.ps1 @build -Variant App -Offline
```

第一次会按 [dependencies.json](../tools/dependencies.json) 下载并核对 7 份存档。Shizuku API 13.1.5 的 api、provider、shared、aidl 使用 .zip 缓存名，内容为原始 AAR。ort.aar 仅提供编译所需的 ONNX Runtime 1.20 C 接口头文件。旧版文字识别在 Maa 初始化后复用引擎自带的运行库，不打包第二套运行库或 Java 绑定。libsu 6.0.0 的 core、service 保持 AAR。离线时预置同名、同哈希的文件即可。哈希异常时先查来源，不要直接改锁定值。

构建按 [assets.json](../tools/assets.json) 核对完整的 assets 目录，拒绝额外文件。变更资源时需复核来源、分发权和内容，再更新清单。额外加入两份根目录许可证、libsu 的 main.jar 和 ARM64 动态库，逐项核对包内哈希。输出在 build 下独立子目录中，终端最后打印路径。源文件、原生库及模型请保持原字节。临时编译文件在系统临时目录的 delta-apk-* 下。

核对两个输出可以分别运行 `Get-FileHash -Algorithm SHA256 -LiteralPath $apk`。若整包不一致，先逐项比较 ZIP 内的 classes.dex、resources.arsc、清单、动态库和资源。更换编译器、资源或签名后不可沿用旧校验值。当前构建可能提示使用过时 API 或 D8 局部变量调试信息不完整，应以退出码和产物复核结果为准。

## 1.4.0 识别与配方资源

默认构建仅使用内置资源。联网版本需要在构建时指定资源公钥和至少一个来源。双渠道配置、离线制包、版本兼容及目录布局见[资源更新说明](RECOGNITION.md)。资源签名与 APK 签名各自独立。

## 1.3.1 原生库瘦身

默认使用 Slim。Windows x64 的 NDK r27d 提供 llvm-strip.exe，默认与 clang.exe 同目录，也可用 `-LlvmStripPath` 指定。构建脚本在临时目录处理 MaaFramework、MaaUtils、MaaControlUnit、MaaCustomControlUnit 和 libc++_shared 五个库，核对工具及[处理前后哈希](../tools/native-size.json)。OpenCV、OCR、桥接库和启动器保持原样。全部 11 个库沿用原加载方式。调试时可用 `-NativeSize Original` 保留原始符号。

用同一变体、相同依赖及独立输出目录比较两个未签名包。以下示例需 Python 3.10 或以上，无第三方模块。脚本校验运行段、动态符号、依赖关系、页对齐以及其他条目是否一致。反例只在内存中构造。

```powershell
$pair = Join-Path $env:TEMP ('native-size-' + [guid]::NewGuid())
./build.ps1 @build -Variant App -Offline -NativeSize Original -OutputDirectory "$pair/original"
./build.ps1 @build -Variant App -Offline -OutputDirectory "$pair/slim"
$before = "$pair/original/collector-arm64-v8a-unsigned.apk"
$after = "$pair/slim/collector-arm64-v8a-unsigned.apk"
python -B tests/size_elf.py $before $after Slim
python -B tests/size_elf_negative.py $before $after
```

## 运行层和业务回归

主机测试使用模拟 Android 环境和合成数据。单独准备 org.json:json:20240303 的 JAR（SHA-256 为 `3CF6CD6892E32E2B4C1C39E0F52F5248A2F5B37646FDFBB79A66B46B618414ED`），用于验证配方、队列、弹药迁移和收益计算。测试不会安装应用或发送网络通知。离线入口运行 13 组测试，包含权限与交易恢复、双屏、命令超时、特权连接、调度、诊断、音量和业务控制器。

```powershell
$test = @{
    Jdk = $build.Jdk
    Platform = $build.Platform
    KotlinCache = Join-Path $build.Cache 'kotlin-2.3.21'
    JsonJar = Join-Path $build.Cache 'json-20240303.jar'
}
./tools/Test-MaaRuntime.ps1 @test
```

为增加实际 App 编译类的 8 组检查，在上面的测试命令末尾追加 `-AppStage $stage`。把 `$stage` 设为原包名构建日志中 `Android runtime (App)` 输出的完整暂存目录。可选 `-UpstreamGit $repo` 用本机已有的 MaaFwApp 仓库核对固定版本与上游文件哈希。每次运行使用新的临时目录，允许用 `-Work` 指定未创建的目录。

## 本地构建验包

```powershell
./tools/Test-MaaPackage.ps1 -Jdk $build.Jdk -BuildTools $build.BuildTools -App -Unsigned $unsignedApp
./tools/Test-MaaPackage.ps1 -Jdk $build.Jdk -BuildTools $build.BuildTools -Unsigned $unsignedLocal -Signed $signedLocal -ExpectedCertSha256 $trustedTestCertificate
```

未签名文件名均为 `collector-arm64-v8a-unsigned.apk`，按构建目录区分。示例中的三个 APK 变量指向各自文件，证书指纹来自预先登记的本地测试签名。校验签名时使用可信测试证书，避免从待验包反推指纹。

## 独立设备测试

tests/run.ps1 会向所选 Android 设备写入临时测试包与模板并执行检查，构建不会自动调用。仅在明确授权且仅连接目标测试机时单独运行。不要提交本机画面。无额外图片时，EventChecks 使用随包模板构造 7 个场景。

```powershell
./tests/run.ps1 -Jdk $build.Jdk -Platform $build.Platform -BuildTools $build.BuildTools -Adb (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools/adb.exe')
```

## 正式包检查

1.4.0（28）使用 App 构建。下列检查在签名后执行。

签名在仓库外单独完成。不要把签名文件和口令写入仓库、命令行或日志。用可信渠道预先核对证书 SHA-256，避免从待测包本身取值作为信任依据。文件命名为 `TeqinchuAssistant-版本名-内部号-arm64-v8a.apk`。在空发布目录准备已签名文件。设置下列变量为实际路径和预先登记的证书指纹。

```powershell
./tools/Test-Release.ps1 -Jdk $build.Jdk -BuildTools $build.BuildTools -Unsigned $unsignedApk -Signed $signedApk -ExpectedCertSha256 $trustedFingerprint
```

脚本核对单签名证书、已知测试证书、对齐、包名、版本、架构与非签名条目。成功后在签名文件旁新建 SHA256SUMS.txt，已有同名文件时停止。脚本不会上传文件，也无法替代对源码、签名来源、资源许可和升级路径的复核。

## 检查更新

正式版标签使用 v 加三段版本名，例如 v1.4.0。仅上传一个符合 TeqinchuAssistant-1.4.0-28-arm64-v8a.apk 格式的正式安装包，28 对应清单中的 versionCode，更新时必须递增。将该版本标记为最新正式版。客户端只查询 releases/latest，草稿和预发布不参与更新。私有仓库尚未公开时匿名查询无法获取版本。

应用内安装要求 GitHub 返回安装包的 SHA-256 digest，已装版本和新包均须使用 README 公布的签名。自建版本应自行维护仓库地址和签名指纹。不要将访问令牌或私钥写入应用。

### 选择框识别回归

集成回归默认覆盖分身排列与顺序。可用以下命令运行额外的合成文字画面验证，需要支持中文的字体与桌面版 ONNX Runtime 1.20.0。依赖哈希在脚本内校验。

```powershell
./tests/VisualPickerReplay.ps1 -Jdk $build.Jdk -Dest $temp -OrtJar $desktopOrt
```
