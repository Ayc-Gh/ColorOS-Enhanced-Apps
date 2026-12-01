## X7u补全 13.0.1 相机整合正式版

适配 OPPO Find X7 Ultra（PHY110）`PHY110_17.0.0.100(CN01)`、Android 17（API 37）和 LSPosed modern API 102。应用包名为 `ayc.x7ucoloros.expand`，内部版本为 `130001`。相机实拍使用原厂相机 7.006.191（60000）和系统相册（17010066）。

### 相机与相册

| 后摄模式 | 同一原片内的静帧 | HEVC 运动轨 |
| --- | ---: | ---: |
| 普通照片 16:9 4K 实况 | 2304×4096（竖拍） | 3840×2160 |
| 高像素 4K 实况 | 6144×8192 | 3840×2160 |
| 5000 万像素实况 | 6144×8192 | 1920×1440 |
| 哈苏超清 5000 万像素 | 6144×8192 | 静态原片 |

三种高像素模式同时启用时，优先级依次为 **高像素 4K 实况 → 5000 万像素实况 → 哈苏超清 5000 万像素**。高像素 4K 实况冷启动会等待 UHD 预览稳定后启用实况。已在 PHY110 实拍验证三项开关的八种组合、系统相册回放和全关后的原厂高像素行为。普通照片 16:9 4K 实况也完成了整机重启后的实拍和系统相册回放。

「相机与相册 → 拍照增强」提供上述四项功能及舞台演出、夕阳剪影、绚烂烟花三个手动预设，七个开关默认关闭。修改后重启相机进程。实况拍摄使用相机原厂实况开关。

### 输入法与声音

- 小布输入法的质感模糊扩展默认关闭。真机已抽查微博、小红书和 Google Play 搜索框，并用系统设置搜索核对原厂模糊。
- 声音分轨扩展默认关闭。真机已核对开关两态和原厂分轨应用范围的恢复。

### 安装和迁移

- 已安装同包名、同发布签名的 X7u补全，可覆盖安装。覆盖前如已开启声音分轨，先关闭并等页面显示“已恢复系统原生应用范围”。
- 从旧包 `io.github.oshin.windowcapture` 迁移时，先记录旧设置并关闭声音分轨扩展。停用旧 LSPosed 模块后安装新包、启用推荐作用域并重启。两个包各有独立配置，新装使用默认值。
- 安装后在 LSPosed 核对作用域，再重启手机。需要声音分轨扩展时，为新包授予 Root 权限。

发布包 SHA-256 为 `10ae714f10755a02105da1a0b9ee26e8d7c7e0c5f1e8242531a01c00652aa619`。发布证书 SHA-256 为 `98aa09400941e6ab1b5059c75b2ccfe6c150786e0a40be492c2d6b854e825255`。对应源码、完整校验表和签名记录随附。

### Build from the corresponding source

Use JDK 21, Android SDK platform 37 and Build Tools 37.0.0. Configure the SDK location with ANDROID_HOME or a local Gradle SDK configuration. From the source root, run:

    ./gradlew :app:assembleRelease
    ./gradlew :app:testDebugUnitTest :app:lintRelease

On Windows, use gradlew.bat in place of ./gradlew. The APK project is app and the independent test application is probe. The checked-in Gradle wrapper uses Gradle 9.6.1. The default release build is unsigned. To sign a local build, supply a local keystore.properties with storeFile, storePassword, keyAlias and keyPassword for your own signing key.

See LICENSE and NOTICE for licensing and OEM LUT attribution. The AOD attribution and license are under third_party/coloros-aod.
