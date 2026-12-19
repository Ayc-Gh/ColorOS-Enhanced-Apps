# X7u 补全 13.0.6

适用于 OPPO Find X7 Ultra（PHY110），系统版本 `PHY110_17.0.0.100(CN01)`、Android 17（API 37）、LSPosed Modern API 102。包名 `ayc.x7ucoloros.expand`，版本代码 `130006`。

[构建记录](provenance.json) · [推荐作用域](app/src/main/resources/META-INF/xposed/scope.list) · [上一版 13.0.5](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/releases/tag/v13.0.5)

## 安装和升级

- 从使用相同证书的 13.0.4 或 13.0.5 升级时可以覆盖安装。若启用了声音分轨扩展，先关闭并等页面显示“已恢复系统原生应用范围”。安装后确认模块已启用，核对 11 项推荐作用域并重启手机。
- 13.0.2 和 13.0.3 的签名与本版不同。确认声音分轨已恢复，再停用和卸载旧模块。卸载会清除应用数据。新装后启用推荐作用域，重新设置所需功能。使用更早包名 `io.github.oshin.windowcapture` 的用户也请先停用旧模块。
- 声音分轨扩展需要另外授予模块 Root 权限。新证书 SHA-256 为 `d471577138de019416d0c3d1bf34d1cc2354216161304c3213cf68d4a60bfcff`。

## 13.0.6 分屏与小窗

- **解除小窗应用限制**。接入本机实际读取名单的 OplusSplitScreenAppReader.isInFlexibleTaskBlackList。仅在当前应用和页面匹配、系统小窗总开关明确开启时放宽名单限制。保留系统对隐藏应用、设备管理和无效目标的检查。桌面、设置等系统界面继续使用原有名单判断。
- **允许不支持的应用分屏**。分别适配页面和任务的分屏判断。ActivityRecord 通过显示区域判断分屏资格，只有 Task 还有 Inner 分支。模块只调整当前普通应用传入分屏策略的尺寸条件，由系统作最终判断。应用仍可能出现布局问题。
- **查看功能运行状态**。新增“小窗应用名单”，区分开关状态和实际放行记录。记录只表示本次开机发生过放行，不包含应用名称。若最近任务的分屏检查或其他接口未能加载，页面会显示具体原因。保存开关后若提示系统框架读数不一致，请重启再检查。

### 13.0.6 验证范围

- 实机只读查询中，2 个应用级和 2 个页面级名单样本在开启后获得小窗资格，关闭并重启后恢复。桌面、设置测试页、无效包名和空参数仍被拒绝。名单样本只查询资格，未启动这些应用。实际小窗与分屏使用自建测试页验证。
- 不可调整大小的测试页保持原声明。开启增强后，最近任务返回可分屏，该页与系统设置同时显示，测试页边界为 1440 × 1490。关闭后，最近任务恢复原判断。
- Debug、Release 两种构建的 Android Lint 均为 0 错误、0 警告。各有 13 项相关单元测试通过，分阶段验证，沿用未改动代码的测试结果。测试方法见 [本机验证说明](tools/VALIDATION.md)。

## 13.0.5 改动

- 修复从通知点开应用仍为全屏的情形。系统界面发送的通知未指定窗口模式时，可按已开启的通知小窗选项请求小窗。保留锁屏、应用锁、加密应用检查和系统明确指定的窗口模式。
- 窗口状态页显示缺少的可选接口名称和原因。小窗或分屏部分接口不匹配时，对应路径沿用系统处理。打开详细日志后，首次生效事件也会写入系统日志，标签为 WindowCapture。日志不包含任务编号。

- 截图录屏状态页显示具体接口和原因。只有在 5 个新版接口齐全、旧版类确实不存在时，才会标为旧接口不适用。方法变动、读取或注册失败仍显示故障。
- 关闭增强时，设置页向系统框架发送仅供停用的请求。框架核对模块 UID 后对新窗口停用增强，优先于仍显示开启的旧缓存。再次开启需重启手机。**请先停止投屏和录制，再关闭增强。已打开窗口可能仍保留先前状态，重启后请在无个人信息的测试页确认保护。**
- 息屏闹钟仅使用 Application。输入法按系统版本处理新增文本标志，继续排除私密输入。系统组件的启动期查询共用受固件限制的回退入口。
- 声音分轨增加系统音频路由权限检查，保留调用 UID 校验。声音能力读取失败时沿用原生策略。应用数据明确排除云备份和系统迁移。
- 相机滤镜与大师胶片共用宿主字符串校验。相机会话、流量管理和分屏布局的接口增加类型检查，接口变化时保留原生路径。
- AndroidX Core KTX 更新至 1.20.0，Kotlin 协程库更新至 1.11.0。模块未携带原生库，已移除多余 ABI 筛选。设备和 ROM 兼容条件不变。

## 13.0.5 检查范围

Debug 与 Release 各 247 项单元测试。两种构建的 Android Lint 各为 0 错误、0 警告。基线 26 项中，14 项直接修复，5 项重复访问合并，7 项在具体函数保留带说明的局部例外。平台非公开接口、外部 APK 字符串标识和旧系统同步写入仍需在宿主升级后复核。构建不使用全局规则屏蔽或 Lint 基线。

## 13.0.4 的实机对照记录

- **息屏显示**。修复系统界面重复初始化导致多组息屏功能失效的问题。适配 SystemUI 179902 的全景单击入口。遮挡期间保留系统防误触逻辑，移开后若系统重新显示时钟，会沿用原截止时间。实机对照中，30 秒、1 分钟、2 分钟、5 分钟均实测到期，10、30、60 分钟核对了系统闹钟的截止时间。
- **相册**。在 17.10.66（17010066）的基础上适配 17.24.84（17024084）。开关切换后，编辑菜单可增加或移除“AI 修图师”。云端处理结果未验证。
- **小布记忆**。增加微信 8.0.80（3202）的声明页面校验，保留 3182 和 3220 的适配。实机核对了支持列表，未生成真实账单。
- **小布输入法**。输入法无权查询启动入口时，核对所选应用包名和绑定 UID。开启质感模糊后请在“选择应用”中保存所选应用。实机普通文本框可见半径变化，数字框与密码框保留原生行为。
- **运行状态**。分屏与小窗、隔空手势、截图与录屏等页面会提示已保存的配置与宿主当前读值不一致。完全退出对应进程或重启后再检查。

## 相机与相册

适配原厂相机 7.006.191（60000）。在“相机与相册 → 拍照增强”中按需开启，重启相机进程，并在相机内打开原生实况。下表为 PHY110 后摄实拍的原片参数。

| 后摄模式 | 静帧 | 同一文件内的 HEVC 运动轨 |
| --- | ---: | ---: |
| 普通照片 16:9 4K 实况 | 2304×4096（竖拍） | 3840×2160 |
| 标准 5000 万像素实况 | 6144×8192 | 1920×1440 |
| 哈苏超清 5000 万像素 | 6144×8192 | 仅静帧 |

标准 5000 万像素实况与哈苏超清同时开启时，优先使用实况。高像素实况的运动轨不支持 4K。切换模式后若实况缓存尚未就绪，单次快门最多等 480 毫秒，再交给原生快门，可能只保存静帧。暗处自动夜景可能关闭实况，高曝光也可能降低帧率。拍照增强另提供舞台演出、夕阳剪影、绚烂烟花三个手动预设。

以上是 13.0.4 及之前版本的对照结果。实际功能还取决于系统组件版本、硬件和服务可用性。

### Build from the corresponding source

Use JDK 21, Android SDK platform 37 and Build Tools 37.0.0. Configure the SDK location with ANDROID_HOME or a local Gradle SDK configuration. From the source root, run:

    ./gradlew :app:assembleRelease
    ./gradlew :app:testDebugUnitTest :app:lintDebug :app:lintRelease

On Windows, use gradlew.bat in place of ./gradlew. Run unit tests from an ASCII-only checkout path or map the checkout to an unused drive letter with subst so Gradle's test process can resolve the classes. The APK project is app and the independent test application is probe. The checked-in Gradle wrapper uses Gradle 9.6.1. The default release build is unsigned. To sign a local build, supply a local keystore.properties with storeFile, storePassword, keyAlias and keyPassword for your own signing key.

See LICENSE and NOTICE for licensing and OEM LUT attribution. The AOD attribution and license are under third_party/coloros-aod.
