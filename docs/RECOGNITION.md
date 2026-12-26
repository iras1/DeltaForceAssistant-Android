# 脚本、识别与配方更新

## 使用

「设置 → 帮助与关于 → 关于」会在应用版本下方显示资源版本。点击「资源更新」可查看当前生效的版本、检查更新或回退。未设置更新源及验签公钥的构建只用内置资源，更新开关不可用。

接入后默认打开。「自动更新脚本与配方」打开时，在前台或任务开始时后台检查，同一进程内自动检查间隔 12 小时，不需要时可以关闭。从 1.4.0 升级时，动过这个开关或用过回退的，保留原来的选择。首页「检查更新」和「资源更新」中的手动资源检查共用 60 秒冷却，从发起时计时。关闭弹窗或切换开关不会重置冷却。应用版本和资源版本分别管理。

每轮从开始至最后一个执行线程退出都用同一份只读数据，原生屏和虚拟屏共用。任务无需等待检查，下载完成后在空闲时切换。关闭更新保留当前版本并取消待生效下载。「切回上一版」或「恢复内置」会关闭更新。重新开启后，需要更高的资源版本才能自动替换回退结果。断网或新包不合格时继续使用可用的本地数据。

## 能更新的内容

一个更新包就是一个 `script.zip`，最多 1 MiB，解开后最多 4 MiB。每个包都是完整内容，缺少的部分用安装包内置的，不继承上一版。

| 文件 | 内容 |
|---|---|
| game-data.json | 必需。补充数据，格式见下一节 |
| classes.dex | 可选。整个游戏脚本：看图认字的规则、页面判断、点击流程、领取、开工、补料、异常恢复和仓库整理 |
| assets/文件名 | 可选。替换同名的小图和 `maa_claims.json`。文字模型 `rec.onnx` 约 21 MB，超出更新包上限，只能随 APK 更换，`keys.txt` 与它配套，不要单独替换 |

脚本和内置脚本是同一份源码，单独编译成模块，入口是 `GameScript`。它通过 `local.delta.bridge` 里的接口使用助手的截图、点击、制造计划、记录和密码填写。脚本只能看到二级密码的位数，填写由助手完成。但模块运行时和助手权限相同，系统不会隔离，所以能否信任只取决于签名，签名私钥泄露等于把用户手机上的助手交给别人。

以下仍要更新 APK：界面、权限、截图和触控、ONNX Runtime 与 native 库、文字模型、提醒与定时、亮屏解锁、保活与到点叫起、价格与预算计划，以及 `local.delta.bridge` 接口本身。空闲时的断线重连和分身选择页使用内置识别，不随更新包改变。

更新的脚本加载或启动失败时，当轮直接改用内置脚本。运行途中出现程序错误时，本轮报告失败，下一轮改用内置脚本。出错的版本号不再使用，更新开关保持开启，发布更高的版本号即可修复。网络中断、页面超时等游戏内失败不算脚本出错。

## 补充数据

`game-data.json` 为无 BOM 的 UTF-8 JSON，最多 128 KiB。最小内容为 `{"additionalTerms":[]}`。[完整格式样例](../tests/resources/season.json) 使用虚构名称和弹窗，只供测试。字段名固定，未知字段、重复键和越界值会使整包失效。
| 字段 | 格式与效果 |
|---|---|
| additionalTerms | 必填数组，0 至 8 条仓满补充词，每条 4 至 12 个汉字，保留四条内置提示 |
| recipes | 最多 256 项，格式为 `站号\|名称\|材料*2,合金*1`。无材料时保留末尾分隔符。每项至多 16 种不同材料，数量 1 至 9999。补充配方候选及材料说明，材料仅供展示 |
| aliases | 最多 256 项，格式为 `站号\|识别错字\|目标配方`，按站点纠正列表和标题识别。不可连锁替换或与本包配方同名 |
| stationOrder | 首次巡站顺序，默认 `0123`，四个编号各用一次。只处理已启用站点 |
| navigation | 最多四项，格式为 `NavPlay\|-610,540,860,164\|74`。仅调整补充识别的 NavPlay、NavWar、NavService、NavEntered 搜索范围和 55 至 99 的匹配阈值，沿用内置模板与原识别优先级 |
| notices | 最多六项进场提示，按数组顺序识别标题和按钮，格式见下文 |
| entryRepeatMs、modeRepeatMs、entryPollMs | 进场重复间隔、模式选择重复间隔、进场轮询间隔，单位毫秒。默认 800、2000、160，范围依次为 500–2500、900–4000、80–500 |

站号 0、1、2、3 分别对应技术中心、工作台、制药台、防具台。名称最长 48 字符，使用常用汉字、英文字母、数字与有限标点，避免首尾空格和连续空格。

区域以高 720 的画面为基准，四个整数依次表示左边缘相对屏幕中线的水平偏移、距顶部的距离、宽、高。宽屏随中线平移。提示示例为 `活动提示|-180,220,360,48|知道了|-75,460,150,50`。标题为 4 至 18 个汉字，按钮仅限「知道了」「我知道了」「确定」「关闭」。标题区域位于按钮上方，按钮限于画面下部中央。可选追加 `|32位小写十六进制掩码|匹配百分比`，对标题区域按 16×8 网格中心取样，按行从高位开始记录亮度是否高于平均值，阈值 80 至 100。具体范围见 [GameData.java](../src/local/delta/collector/GameData.java)。

发布前应核对双屏和不同宽度下的命中与误识别情况。

## 离线制包

在工程根目录使用 PowerShell 7.2 及以上和 JDK 17。只改数据或图片时省略脚本模块。下例使用一次性测试密钥，输出目录须不存在。

```powershell
./tools/Build-Script.ps1 -Jdk $build.Jdk -Platform $build.Platform -BuildTools $build.BuildTools -KotlinCache $build.KotlinCache -Output ./build/classes.dex
$params = @{
    Jdk = $build.Jdk
    Dictionary = './tests/resources/season.json'
    Script = './build/classes.dex'
    Pictures = './build/pictures'      # 可选，只放要替换的文件
    Previous = './上一版/script.zip'   # 可选，用于列出改动
    Version = 2026122501
    MinApkCode = 28
    MaxApkCode = 28
    Notes = '本地样例'
    OutputDirectory = (Join-Path $env:TEMP ('resource-example-' + [guid]::NewGuid()))
}
./tools/New-RecognitionRelease.ps1 @params
```

工具结束时列出适用的 APK 版本、接口号，以及和上一包相比改了哪些字段和文件。带脚本的包不能写高于当前 `AndroidManifest.xml` 的版本号，避免旧脚本盖过以后安装包里更新的脚本。每次发布 APK 都要提高版本号，旧包随之停用。

修改脚本时只动 `GameScript` 及它用到的类，先跑 `tools/Test-MaaRuntime.ps1`。接口有增减时提高 `ScriptHost.API`，并随新 APK 发布。

测试制品使用 test 渠道，常规客户端仅信任 stable。正式制包先替换样例数据、兼容版本范围、说明与递增版本号，再为脚本提供专用 P-256 PKCS12 文件 `-SigningStore` 和 `-SigningAlias`。可在 Java 控制台输入口令，或由本机凭据管理方式提供进程环境变量 `DF_RESOURCE_SIGN_PASSWORD`。私钥与 APK 签名分开，勿放入项目、安装包或公共存储。工具只制作文件并回读验签，不上传。
## 接入与分发

1. 参照 [构建指南](BUILD.md) 准备构建参数。额外给 `build.ps1` 提供 `-ResourcePublicKey`（制包导出的 resource-public.spki，DER 格式）、`-ResourceRepository`（独立资源仓库 owner/repo）和 `-ResourceDomain`（Cloudflare Pages 或 R2 专用小写 HTTPS 主机名，不带协议与路径）。允许公钥配单个渠道，也可全部省略。公钥和来源随 APK 固定。更换时需要重新构建并安装。
2. 一次制包，两端复制相同字节。GitHub 资源仓库使用 `resources-v<整数版本号>` 标签，上传 `releases/download/resources-v<版本号>/` 下的 script.zip、manifest.json、manifest.sig 三个附件，不要设为最新发行版。再把同一份清单和签名上传到固定标签 `recognition-v3`。客户端从 `recognition-v3` 读取清单及签名，按版本标签获取数据。1.4.0 客户端仍读取 `releases/latest` 里的旧格式，两种格式互不影响。保持应用安装包仓库独立。
3. Cloudflare 端复用制包目录 `r2/` 下的结构。选用 Pages 时，以该目录的内容作为站点根目录，保留仍在支持的旧版本目录，上传前核对 ZIP 第一层为 `recognition/`。通过 [Pages 自定义域名](https://developers.cloudflare.com/pages/configuration/custom-domains/) 绑定主机名后，在现有 DNS 服务商处添加对应 CNAME。使用 [Pages 直接上传](https://developers.cloudflare.com/pages/get-started/direct-upload/) 时，整站一起切换。也可用 R2 存储，先放 `recognition/v3/resources-v<版本号>/`，再更新 `recognition/v3/latest/` 的清单与签名。两种方案都要求 HTTPS 直接返回文件，不接受跳转。版本目录保持不变，latest 宜短缓存。禁止将存储密钥写入客户端。
4. 两个渠道分别校验原始清单字节上的 SHA256withECDSA 签名及 APK 兼容范围，再核对整个 script.zip 的大小、SHA-256 和内容格式，每次从手机存储读取时都重新核对。脚本、图片和数据都在这一个文件里，改动任何一处都会被拒绝。清单格式 delta-game-v3，接口号即 `ScriptHost.API`。清单与签名分别最多 4096 和 128 字节。避免重复使用同一版本号，对已发数据的修正应提高版本号。
5. 最后成功的渠道优先 24 小时，双渠道会比较有效版本。两路共享 25 秒网络预算，拒绝同版冲突和自动降级。上线前先在受控环境验证各渠道独立可用、交替断网、同版一致、回退、升级安装和双屏实跑。
