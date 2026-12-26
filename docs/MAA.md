# 特勤处助手安卓运行层

本分支继续使用“特勤处助手”。代码从正式版 1.2.0（24）提交 `7721b12e9cbc4410509fe3ee590084058e7686c2` 和本地验证工程 `5cf4d30f` 演进。Local 和 App 共用同一组游戏业务和安卓运行层，最低 Android 11，ARM64。正式 APK 对应 App 构建，签名在仓库外完成。

| 构建参数 | 应用标识 | 版本 | 用途 |
| --- | --- | --- | --- |
| `-Variant Local`（默认） | `local.delta.maatest` | 1.3.1（31） | 独立测试签名，可与正式版共存。沿用本机 Maa.3 的测试数据，设置、授权和定时计划与原版分开。首页的“本地说明”取代自动更新。 |
| `-Variant App` | `local.delta.collector` | 1.3.1（26） | 用于核对原包名、Provider、AIDL 和原有更新入口的未签名构建。 |

## 源码来源

本地固定 [MaaEnd v3.6.0](https://github.com/MaaEnd/MaaEnd/releases/tag/v3.6.0) 使用的 [MaaFwApp v0.3.0](https://github.com/Aliothmoon/MaaFwApp/tree/66ba63ed6f7beb5bfaa712737f8a30715388c227)。[运行层目录](../maa/com/aliothmoon/maafw/) 中有 9 份原样源码、43 份适配文件和 6 份本地实现。[逐文件清单](MaaSources.json) 记录了文件 SHA-256、改编来源、Git 对象和上游 SHA-256。几个文件综合使用了多处来源，部分 C++ 逻辑改写为 Kotlin。文件数量不能换算成整个应用的复用率。

## 各模块的职责

| 模块 | 运行时调用路径 | 关键约束 |
| --- | --- | --- |
| 保活 | Main → ForegroundRunKeepAlive → RunForegroundService → PatrolService | 每轮持有可过期的 CPU 和亮屏锁。用现有任务检查点续期。等待下一次巡检时保留通知和停止入口，释放本轮执行锁。 |
| 调度 | PatrolAlarmReceiver、PatrolTimer、PatrolHandoff → schedule 下的闹钟、计时和前台交接服务 | 计划、分身与任务所有者由助手决定。定时器、闹钟、冷启动回调按同一轮标识交接。过期回调不得启动下一轮。特权计时器临近到点可单独持有短时锁。 |
| 特权连接 | Main / TransientControl → RemoteServiceHost → RemoteServiceManager → WorkerConnector | Shizuku 授权复核、授权实例与 UID 变化、一次性 Binder 回连、死亡监听和超时由运行层管理。Root 保留已有 libsu 授权和本地启动器，优先为工作进程使用 Shell 身份。兼容入口只处理连接，不重放游戏动作。 |
| 断开 | OwnerHeartbeat、RootServiceBootstrapRegistry、ProcessExit | 一次连接持有一个所有者，退出只清理本次资源。不会扫描终止其他助手或重启 Shizuku。 |
| 可选权限 | HelperSetup → PermissionGrantHelper / AppOpsHelper | 只对已校验的助手本身请求原有选项，读回结果。只读查询不写入，状态缺失保留手动设置，不修改全局后台进程限制。 |
| 虚拟屏 | ScreenService → ScreenManager → VirtualDisplayManager、DisplayWindows、PowerController | 默认 1280×720、240 dpi。按 API 分档，刷新率不支持时卸下该参数再建屏。拒绝受信任标记时可回退，包与 UID 不匹配时直接报错。仅在已确认独立显示组且工作或预览可见时做心跳。 |
| 虚拟画面 | GameFrames → VirtualFrameCapture | 统一新帧序号、有效期、预览与释放。预览失败单独摘除，保留助手 EGL、坐标转换及独立读取副本。断开时先停止生产者再释放目标 Surface。 |
| 原生屏 | NativeScreen → NativeCapture → PrimaryDisplayManager | 只接收请求后的帧。等图 220 毫秒无新帧时请求一次系统截图。该数值不含系统建屏与图形调用。镜像空闲 3.2 秒释放，停止则立即释放。不会调整主屏尺寸。 |
| 活动与分身 | PickerSession、ScreenService → ActivityUtils → ActivityManagerBridge | 保留系统分身选择和原来的组件检查。游戏启动后按画面判断，焦点和窗口字段仅用于诊断。 |
| 输入 | MaaInput → InputControlUtils → TouchPointerSequence | 原生屏显式指定显示号 0，虚拟屏用对应显示号。按下前失败可走系统命令，已发送或结果不明时尝试取消，不重新派发触控。 |
| 命令与电源 | BoundedCommand、ScreenPower → WakeUnlockController、Polling | 命令从启动、读取到退出共用时限。亮屏和休眠采用单方向请求，分别反馈状态已到达、命令已受理、拒绝或取消。 |
| 解锁 | Main / PatrolHandoff → ScreenService → UnlockSession → WakeUnlockController | 设置自测在授权服务内上锁、等待锁屏、尝试息屏、等待 0.5 或 15 秒，再按无密码、PIN 或已录手势解锁。定时任务直接进入唤醒解锁。保留单轮防重、系统身份验证和独立的游戏业务。 |
| 手势 | TouchStreamParser → TouchCoordMapper → UnlockGestureCodec → GestureData | 录制入口和采集器保持原样。旧 DGR2 由 GestureData 解码后交给 UnlockGestureReplay 缩放和回放。保留 Android 本地加密存储，不记录轨迹。 |

### 游戏启停与多分身

原生屏和虚拟屏共用 `ActivityUtils`。移除原来的 `ActivityCommands`，按固定版本的 MaaFwApp 改编 `ActivityManagerBridge`。本项目继续管理分身计划、系统选择页识别和执行顺序。一个计划结束后再运行下一个。

- 直启时把已选 Android 用户、启动组件和目标显示屏一起交给系统。若启动前恰好找到另一个屏幕上的同用户、同入口任务，尝试在同一次启动中复用。可选查询最多等 450 毫秒。字段缺失、候选冲突或查询失败时照常启动。不会先结束游戏来换屏。
- 直接调用系统接口前发现方法不可用，可使用指定用户的系统命令。Binder 启动限时 20 秒，关闭限时 8 秒。请求已发出后响应丢失、被拒绝或超时，报告失败，避免重复发送。启动后的操作仍由游戏画面决定。
- 已知用户时，仅关闭该用户下的游戏。兼容模式保留原有系统选择。只有一个入口时沿用当前用户，多入口弹窗的顺序不能当作 Android 用户编号。无法取得编号时，沿用只带国服游戏包名的关闭命令。命令成功即继续，可以同时结束其他分身。脱离启动会话后手动关闭兼容模式中的游戏也使用这条命令。指定用户关闭失败时不会自动扩大范围。
- 每次启动有单独的 Binder 标识。延迟关闭、任务轮换和服务端都核对原有会话。相同入口重新打开后，旧回调不能关闭新游戏。断开后的手动关闭单独处理。升级前的启停事务号已停用。

### 兼容模式分身 OCR

1.3.0 对无标题选择页也进行全屏检测。系统节点中的重复标签转入视觉流程，按游戏名称、相对间距和行列对齐情况分组。存在其他散落的同名文字时，忽略未成组的文字。遇到多组冲突不直接点击。选择顺序仍为从上到下、同一行从左到右。

可区分的文字沿用原有顺序标识。同名格子使用有序名称与每行格数共同生成标识，同名账号互换位置仍需人工核对。两次采样和点击前复核的位置容差按画面短边除以 45 取整，最小 12、最大 32 像素。数量、顺序、目标序号和显示几何仍需匹配。

### 保留的业务

识别全部由助手完成。LegacyVision 和 LegacyOcr 先读取画面，同时由 NativeVision 查找页面标志，缺失的结果、新版页面与动作定位也由它按 assets/maa_claims.json 查找图标、颜色和文字。文字识别使用 4 个线程。助手处理分身、物品和金额复核、配方、预算、队列、提醒、游戏音量及领取和制造记账。浏览时允许列表移动，未知画面等待新帧。所有点击都用当前画面定位，认清一次就操作，只有断网提示会再看一张画面。制造总览的一张画面同时用于四个站，不需要操作的站不再单独截图。列表滚动停稳后再截图，按当前页选择配方。确认二级密码前，圆点数量须与密码位数一致。已发出的购买、领取或开工先看新画面，按钮仍在时可以再次点击。每个页面出现可识别的下一页就继续，否则等到时限，时限集中在 Waits.java。单站页面卡住时先回总览重试一次，仍不行则跳过本站。中途离开总览时自动返回，每轮最多三次。游戏识别路径没有加入包名、前台、系统焦点或厂商白名单要求。

### 点击时序

MaaFwApp 的触控方法负责按下与抬起，MaaFramework 的控制层会在两者间留出时间。自 Maa.2 起，单点按压参照 [MaaFramework v6.0.0 ControllerAgent::handle_click 第 466–469 行](https://github.com/MaaXYZ/MaaFramework/blob/eef3b7d052259603924e8079a87985ef9e9efbec/source/MaaFramework/Controller/ControllerAgent.cpp#L466-L469) 的 50 毫秒间隔。按压时序由本地输入通道执行。该版源码文件的 SHA-256 为 `dc177b47425bee573a1ddba335a94db6c51136721b4510631c58489fdad24df8`。此处选用一个固定的时序对照版本，未判定 MaaEnd 发布包的引擎版本。

只改变 Maa 游戏点击的按下到抬起间隔。单击收到取消请求时发 CANCEL，原有滑动距离与时长、系统解锁及业务防重保持原状。系统输入兼容路径仅在直接注入尚未开始时使用。

### 解锁时序

2026-12-25 起，唤醒解锁对齐 [MaaFwApp 2026-12-24 的版本](https://github.com/Aliothmoon/MaaFwApp/tree/41c6c014004897f48fc0be30ea11f69d38997398)。先由授权进程直接点亮主屏，未点亮再发 KEYCODE_WAKEUP。等主屏真正亮起后再等 300 毫秒请求解除锁屏，系统取消这次请求时只重发一次。密码页至少等 2 秒，录制手势至少等 2.4 秒，不区分冷热唤醒。整个过程保持亮屏，每次到点只输入一次。未解锁时跳过本轮并保留计划，连续 3 次失败才关闭自动解锁。

两处与上游不同。不发电源键，以免把已亮的屏幕关掉。未引入临时修改荣耀和华为防误触系统设置的实验选项。

### 虚拟屏操作前唤醒主屏

虚拟屏任务固定按需唤醒主屏，升级时忽略旧版保存的关闭设置。进入制造总览的过程中，识别到已知页面且主屏休眠时，每轮最多请求一次亮屏，重新取帧后再判断目标。亮屏可能显示锁屏通知并增加耗电。原生屏、空闲预览、巡检等待和独立的自动解锁设置保持原样。

引入上游 ScreenPowerAttempts 并改编 WakeUnlockController 的单向唤醒逻辑。先请求有时限的 Android 亮屏锁，系统仍处于休眠时才尝试向当前助手的授权工作进程请求 KEYCODE_WAKEUP。锁在本轮结束时释放，最长 90 秒。只在本轮已自动点亮主屏后，复用 Maa 的 4 秒心跳在同一时限内向已点亮的主屏报告活动。任务结束、观察到主屏休眠或超时后停止，绝不因心跳重复点亮。系统仍可能提前息屏。状态不明时不唤醒，唤醒未确认时仍按游戏画面处理。不发电源切换键，不解除系统锁定，不接触凭据，不改屏幕超时，不重发游戏动作。

## 验证方式

Local 与 App 必须使用不同的安装和更新通道。只在授权测试机安装对应签名的 Local 包，先停掉其他版本的任务。首次加载需要当前应用的 Shizuku 或 Root 授权。首页“本地说明”可核对测试包身份。计划和解锁凭据无需在不同应用之间复制。

1. 用“同步四站状态”验证游戏启动、分身入口、双屏取帧、输入和回到总览。核对本轮日志和更新时间，避免读到上次结果。
2. 原生屏看 MaaPrimary 首帧、超时及系统截图回退。虚拟屏看显示编号、分档、独立显示组与预览。原生镜像也可能使用虚拟显示设备，单看设备数量无法区分。
3. 任务到期前后分别检查前台通知、执行锁和特权计时器。主屏休眠、系统是否锁定、游戏是否接受输入是三种独立状态。按需唤醒仅对本轮虚拟屏游戏操作生效。
4. 业务实测需单独授权。每站补料预算为 0 时可以使用库存，跳过需要付款的补料。遇到安全验证按原规则处理，缺少验证信息则暂停。核对四站结果后，再从“更多选项”关闭游戏、从首页关闭所有服务。

分身启停可单独运行 [ActivityReplay.ps1](../tests/ActivityReplay.ps1) 检验双屏、未取得用户编号、旧回调和取消时序。具备双用户测试机时，可参考[双用户对照](../tests/fixtures/ActivityScope/README.md)。

## 构建和复核

使用 PowerShell 7、JDK 17、Android SDK 35 和 NDK r27d。参见 [构建说明](BUILD.md)。构建阶段仅在临时目录替换 Local 的 Java 包名、Provider、AIDL 标识与更新界面。应用常规源码保留原标识。编译器、D8 与依赖参见 [锁定清单](../tools/kotlin.json)。

- `tools/Test-MaaSources.ps1` 核对当前运行层每一份文件，传入 `-UpstreamGit` 后还会按固定提交逐个核对上游对象。该仓库仅用于离线校验。
- `tools/Test-MaaRuntime.ps1` 运行 14 组主机测试。可选传入原包名构建的暂存目录，再对实际编译类和 APK 增加 8 组检查。模拟 Android 类型只存在于测试目录。
- `tools/Test-MaaPackage.ps1` 分别接受未签名 App 或签名前后的 Local。核对清单身份、更新通道、DEX 类定义、架构、许可证与条目内容。Local 还校验指定的测试证书和 v3 签名。正式签名与测试签名均不随源码交付。

## 游戏识别

原生屏和虚拟屏使用同一份脚本和识别资源。GameScript 是一轮任务的脚本入口，CollectTask 通过 local.delta.bridge 为它提供截图、点击和记录。更新包里的脚本由 ScriptModule 加载，见[更新说明](RECOGNITION.md)。MaaReader 调用 NativeVision，文字识别经 native/legacy_ocr.c 使用 ONNX Runtime。NativeVision 的模板、颜色与文字匹配规则参照 MaaFramework 6.0.0，以 Java 重新实现。CollectTask 和 CraftTaskHost 保留关键动作前复核、预算、断网恢复与记账。手动配方仅在本机存储。安装包内置完整的脚本和识别资源，也可随签名更新包更新。

tests/reference 中的旧实现和图片只供历史对照。tests/collector.ps1 使用当前游戏流程和内存模拟数据。整机测试与模拟结果应分开记录。

## 许可和边界

修改日期为 2026-12-21。保留 [MaaFwApp 许可](../licenses/MaaFwApp-AGPL-3.0.txt)、[改动与来源](../licenses/Maa-Runtime-NOTICE.txt) 以及 [第三方声明](../assets/THIRD-PARTY.md)。对应源码与构建脚本随正式版提供。未引入 MaaEnd 业务脚本、全局系统限制修改或上游品牌。

Android ARM64 包内的 ONNX Runtime 版本为 1.20.0，来自官方 onnxruntime-android 发行包。参见[第三方声明](../assets/ONNXRuntime-ThirdPartyNotices.txt)。识别规则参照的 MaaFramework 6.0.0 [源码](https://github.com/MaaXYZ/MaaFramework/tree/v6.0.0)与[编译依赖](BUILD.md)可供复核。
