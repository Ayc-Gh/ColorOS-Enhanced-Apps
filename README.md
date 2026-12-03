## X7u补全 13.0.3 真机复测预发布

适配 OPPO Find X7 Ultra（PHY110）`PHY110_17.0.0.100(CN01)`、Android 17（API 37）和 LSPosed modern API 102。应用包名为 `ayc.x7ucoloros.expand`，内部版本为 `130003`，原厂相机版本为 7.006.191（60000）。相册 AI 修图适配限 17.10.66（17010066）。真机使用的系统相册 17.24.84（17024084）保留原厂行为。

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

- 小布输入法的质感模糊扩展默认关闭。更换输入框或系统重写模糊背景后，模块重新核对半径。真机输入法可以正常弹出，宿主已发出诊断回复，状态页显示和模糊效果仍待验收。
- AOD 将配置和待同步状态一起保存。更新设置时会丢弃已经过期的读取结果。PHY110 审计构建的一分钟 AOD 会话在 60.047 秒结束，已确认内屏熄灭。
- 微信自动记账核对 OCR 数字间空格和换行。`12 .34`、`1 234.50` 等断裂金额需与原生解析值一致。金额后的下一行若只有无标签数字，已写全的两位小数保留在原行，整数或不完整小数按金额未确认处理。当前适配微信 8.0.79（3182）和 8.0.80（3220），本次设备上的 8.0.80（3202）继续走原生记账流程。
- 声音分轨扩展默认关闭。真机已核对开关两态和原厂分轨应用范围的恢复。

### 安装和迁移

- 安装前如已开启声音分轨，先关闭并等待页面显示“已恢复系统原生应用范围”。同包名、同证书的 X7u补全可覆盖安装，更新后重启手机加载新模块。
- 公开的 13.0.2 正式版使用旧证书。通过该版本升级时，请先备份模块设置和 LSPosed 作用域，关闭声音分轨并确认恢复原厂范围，再卸载旧包、安装本版并恢复配置。
- 从旧包 `io.github.oshin.windowcapture` 迁移时，先记录旧设置并关闭声音分轨扩展。停用旧 LSPosed 模块后安装新包、启用推荐作用域并重启。两个包各有独立配置，新装使用默认值。
- 安装后在 LSPosed 核对作用域，再重启手机。需要声音分轨扩展时，为新包授予 Root 权限。

本版发布证书 SHA-256 为 `7219952a72ef6b59bfe56135bff7cf419417361773ed90205b6ed5e50757fa14`。

### Build from the corresponding source

Use JDK 21, Android SDK platform 37 and Build Tools 37.0.0. Configure the SDK location with ANDROID_HOME or a local Gradle SDK configuration. From the source root, run:

    ./gradlew :app:assembleRelease
    ./gradlew :app:testDebugUnitTest :app:lintRelease

On Windows, use gradlew.bat in place of ./gradlew. Run unit tests from an ASCII-only checkout path or map the checkout to an unused drive letter with subst so Gradle's test process can resolve the classes. The APK project is app and the independent test application is probe. The checked-in Gradle wrapper uses Gradle 9.6.1. The default release build is unsigned. To sign a local build, supply a local keystore.properties with storeFile, storePassword, keyAlias and keyPassword for your own signing key.

See LICENSE and NOTICE for licensing and OEM LUT attribution. The AOD attribution and license are under third_party/coloros-aod.
