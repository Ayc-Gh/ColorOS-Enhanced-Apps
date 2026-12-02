## X7u补全 13.0.2 预发布

适配 OPPO Find X7 Ultra（PHY110）`PHY110_17.0.0.100(CN01)`、Android 17（API 37）和 LSPosed modern API 102。应用包名为 `ayc.x7ucoloros.expand`，内部版本为 `130002`，原厂相机版本为 7.006.191（60000）。相册 AI 修图适配限 17.10.66（17010066）。真机使用的系统相册 17.24.84（17024084）保留原厂行为。

### 相机与相册

| 后摄模式 | 同一原片内的静帧 | HEVC 运动轨 |
| --- | ---: | ---: |
| 普通照片 16:9 4K 实况 | 2304×4096（竖拍） | 3840×2160 |
| 标准 5000 万像素实况 | 6144×8192 | 成功样片为 1920×1440，极暗封装仍待复测 |
| 哈苏超清 5000 万像素 | 6144×8192 | 静态原片 |

5000 万像素实况和哈苏超清 5000 万像素同时开启时，优先加载 5000 万像素实况。普通照片 16:9 4K 实况已在 PHY110 整机重启后完成实拍和系统相册回放。

13.0.2 移除了高像素 4K 实况，保留标准 5000 万像素实况和普通照片 16:9 4K 实况。刚切入高像素时，已接收的单次快门会等待当前实况缓存。等待上限为 480 毫秒，实况仍未就绪时，只要取景与快门仍可用，就执行一次原厂快门，允许保存静帧。亮场真机三次快切都保存了实况，关闭实况后单拍正常保存静帧。此前极暗场景中，录像仍有未写入原片的情况，需继续复测。

「相机与相册 → 拍照增强」提供上述三项功能及舞台演出、夕阳剪影、绚烂烟花三个手动预设，六个开关默认关闭。修改后重启相机进程。实况拍摄使用相机原厂实况开关。

### 输入法、AOD、微信记账与声音

- 小布输入法的质感模糊扩展默认关闭。覆盖安装后，运行状态页会提示仍在使用旧模块的输入法进程，并提供「打开小布输入法应用信息」按钮。按提示刷新进程后，可在目标应用的输入框重新检查模糊效果。
- AOD 将配置和待同步状态一起保存。本轮在 PHY110 上切换「暗光亮度跟随系统」，重开亮度页确认保存，再恢复原值，12 项框架配置全部回到测试前状态。写入失败与进程重建的恢复路径已做单元测试。
- 微信自动记账修正 OCR 数字间空格导致金额截短的问题。合成用例覆盖 `12 .34` 和 `1 234.50`。金额后紧邻无标签纯数字行时，仍可能出现跨行误归并或判为未确认，请核对实际金额。
- 声音分轨扩展默认关闭。真机已核对开关两态和原厂分轨应用范围的恢复。

### 安装和迁移

- 已安装同包名、同发布签名的 X7u补全，可覆盖安装。覆盖前如已开启声音分轨，先关闭并等页面显示“已恢复系统原生应用范围”。
- 从旧包 `io.github.oshin.windowcapture` 迁移时，先记录旧设置并关闭声音分轨扩展。停用旧 LSPosed 模块后安装新包、启用推荐作用域并重启。两个包各有独立配置，新装使用默认值。
- 安装后在 LSPosed 核对作用域，再重启手机。需要声音分轨扩展时，为新包授予 Root 权限。

发布证书 SHA-256 为 `98aa09400941e6ab1b5059c75b2ccfe6c150786e0a40be492c2d6b854e825255`。

### Build from the corresponding source

Use JDK 21, Android SDK platform 37 and Build Tools 37.0.0. Configure the SDK location with ANDROID_HOME or a local Gradle SDK configuration. From the source root, run:

    ./gradlew :app:assembleRelease
    ./gradlew :app:testDebugUnitTest :app:lintRelease

On Windows, use gradlew.bat in place of ./gradlew. The APK project is app and the independent test application is probe. The checked-in Gradle wrapper uses Gradle 9.6.1. The default release build is unsigned. To sign a local build, supply a local keystore.properties with storeFile, storePassword, keyAlias and keyPassword for your own signing key.

See LICENSE and NOTICE for licensing and OEM LUT attribution. The AOD attribution and license are under third_party/coloros-aod.
