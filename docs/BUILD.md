# Windows 构建与校验

[安装与使用](USAGE.md) · [权限与隐私](PRIVACY.md)

构建只产生**未签名 APK**，不会读取签名密钥、连接手机或覆盖之前的包。应用需签名后才能安装。自行签名的包无法直接接替其他证书签名的版本。

## 环境

- Windows x64、PowerShell 7.2 以上，本次使用 7.6.9。
- JDK 17。历史包复核使用 Oracle 17.0.6，Microsoft OpenJDK 17.0.15 也能编译，但本次所得 DEX 不同。旧工具链只作隔离比对，新版本发布前应锁定并复测维护中的 JDK。
- Android SDK Platform 35 revision 2、Build Tools 35.0.0。Manifest 的 minSdk 为 30、targetSdk 为 33。编译平台与目标版本用途不同。
- [工具文件指纹](toolchain.sha256) 用于比对本次环境，文件名仅列末级名称。JDK、SDK 不随仓库分发。

## 从仓库根目录运行

先设置 JAVA_HOME 和 ANDROID_SDK_ROOT 指向本机工具目录。另安装 Android NDK r27d，将 ANDROID_NDK_HOME 指向该 NDK 根目录，以便编译 ARM64 工作进程。依赖缓存单独存放在仓库外。

```powershell
$build = @{
    Jdk = $env:JAVA_HOME
    Platform = Join-Path $env:ANDROID_SDK_ROOT 'platforms/android-35'
    BuildTools = Join-Path $env:ANDROID_SDK_ROOT 'build-tools/35.0.0'
    Cache = Join-Path $env:LOCALAPPDATA 'TeqinchuAssistant/deps'
}
./build.ps1 @build
./build.ps1 @build -Offline
```

第一次会按 [dependencies.json](../tools/dependencies.json) 下载并核对 7 份存档。Shizuku API 13.1.5 的 api、provider、shared、aidl 使用 .zip 缓存名，内容为原始 AAR。ONNX Runtime Android 1.20.0 与 libsu 6.0.0 的 core、service 保持 AAR。离线时预置同名、同哈希的文件即可。哈希异常时先查来源，不要直接改锁定值。

构建按 [assets.json](../tools/assets.json) 核对完整的 assets 目录，拒绝额外文件。变更资源时需复核来源、分发权和内容，再更新清单。额外加入两份根目录许可证、libsu 的 main.jar 和 ARM64 动态库，逐项核对包内哈希。输出在 build 下独立子目录中，终端最后打印路径。源文件、原生库及模型请保持原字节。临时编译文件在系统临时目录的 delta-apk-* 下。

核对两个输出可以分别运行 `Get-FileHash -Algorithm SHA256 -LiteralPath $apk`。若整包不一致，先逐项比较 ZIP 内的 classes.dex、resources.arsc、清单、动态库和资源。更换编译器、资源或签名后不可沿用旧校验值。当前 javac 会提示缺少 AndroidX 注解枚举和使用过时 API。

## 测试范围

画面恢复、重复操作保护、辅助权限范围和异常 ZIP 可以用 JDK 离线检查。这组测试使用模拟数据，不修改系统权限，也不需要手机。临时目录中只会生成本次测试的类文件和模拟记录。

```powershell
$out = Join-Path $env:TEMP ("df-recovery-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $out | Out-Null
$src = 'src/local/delta/collector'
& "$($build.Jdk)/bin/javac.exe" --release 8 -encoding UTF-8 -d $out "$src/FlowRecovery.java" "$src/HelperSetup.java" "$src/IncidentArchive.java" "$src/DebugStore.java" tests/RecoveryChecks.java tests/IncidentChecks.java
if ($LASTEXITCODE) { throw 'javac failed' }
foreach ($suite in 'RecoveryChecks', 'IncidentChecks') {
    & "$($build.Jdk)/bin/java.exe" "-Djava.io.tmpdir=$out" -cp $out "local.delta.collector.$suite"
    if ($LASTEXITCODE) { throw $suite }
}
```

tests/run.ps1 会向所选 Android 设备写入临时测试包与模板并执行检查，构建不会自动调用。仅在明确授权且仅连接目标测试机时单独运行。不要提交本机画面。无额外图片时，EventChecks 使用随包模板构造 7 个场景。

```powershell
./tests/run.ps1 -Jdk $build.Jdk -Platform $build.Platform -BuildTools $build.BuildTools -Adb (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools/adb.exe')
```

## 正式包检查

签名在仓库外单独完成。不要把签名文件和口令写入仓库、命令行或日志。用可信渠道预先核对证书 SHA-256，避免从待测包本身取值作为信任依据。文件命名为 `TeqinchuAssistant-版本名-内部号-arm64-v8a.apk`。在空发布目录准备已签名文件。设置下列变量为实际路径和预先登记的证书指纹。

```powershell
./tools/Test-Release.ps1 -Jdk $build.Jdk -BuildTools $build.BuildTools -Unsigned $unsignedApk -Signed $signedApk -ExpectedCertSha256 $trustedFingerprint
```

脚本核对单签名证书、已知测试证书、对齐、包名、版本、架构与非签名条目。成功后在签名文件旁新建 SHA256SUMS.txt，已有同名文件时停止。脚本不会上传文件，也无法替代对源码、签名来源、资源许可和升级路径的复核。

## 检查更新

正式版标签使用 v 加三段版本名，例如 v0.19.14。仅上传一个符合 TeqinchuAssistant-0.19.14-55-arm64-v8a.apk 格式的正式安装包，55 对应清单中的 versionCode，更新时必须递增。将该版本标记为最新正式版。客户端只查询 releases/latest，草稿和预发布不参与更新。私有仓库尚未公开时匿名查询无法获取版本。

应用内安装要求 GitHub 返回安装包的 SHA-256 digest，已装版本和新包均须使用 README 公布的签名。自建版本应自行维护仓库地址和签名指纹。不要将访问令牌或私钥写入应用。
