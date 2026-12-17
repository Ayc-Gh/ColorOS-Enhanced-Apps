# X7u 补全 13.0.4

适用于 OPPO Find X7 Ultra（PHY110），系统版本 `PHY110_17.0.0.100(CN01)`、Android 17（API 37）、LSPosed Modern API 102。包名 `ayc.x7ucoloros.expand`，版本代码 `130004`。其他系统或宿主版本可能只保留原生功能。

[下载 13.0.4](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/releases/tag/v13.0.4) · [对应源码](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/tree/v13.0.4) · [构建记录](provenance.json)

## 首次安装与旧版迁移

**13.0.4 换用新证书。13.0.2 和 13.0.3 都不能直接覆盖升级。卸载会清除应用数据，安装后需要重新设置。**

1. 旧版如果启用了声音分轨扩展，先关闭它，等页面显示“已恢复系统原生应用范围”。如有需要，先记下个人设置。
2. 在 LSPosed 停用旧模块并卸载旧版。使用更早版本 `io.github.oshin.windowcapture` 的用户也请先停用旧模块，避免多个版本同时生效。
3. 校验 APK，安装后启用新模块，勾选模块声明的 [11 个推荐作用域](app/src/main/resources/META-INF/xposed/scope.list)，重启手机。
4. 打开“X7u 补全”，检查框架连接和对应功能的运行状态，按需开启。只有声音分轨扩展需要额外授予模块 Root 权限。

发布证书 SHA-256 为 `d471577138de019416d0c3d1bf34d1cc2354216161304c3213cf68d4a60bfcff`。下载文件的 SHA-256 见同一发布页的 `SHA256SUMS-13.0.4.txt`。

## 本版修复与实机对照

- **息屏显示**。修复系统界面重复初始化导致多组息屏功能失效的问题。适配 SystemUI 179902 的全景单击入口。遮挡期间保留系统防误触逻辑，移开后若系统重新显示时钟，会沿用原截止时间。实机对照中，30 秒、1 分钟、2 分钟、5 分钟均实测到期，10、30、60 分钟核对了系统闹钟的截止时间。
- **相册**。在 17.10.66（17010066）的基础上适配 17.24.84（17024084）。开关切换后，编辑菜单可增加或移除“AI 修图师”。云端处理结果未验证。
- **小布记忆**。增加微信 8.0.80（3202）的声明页面校验，保留 3182 和 3220 的适配。实机核对了支持列表，未生成真实账单。
- **小布输入法**。输入法无权查询启动入口时，核对所选应用包名和绑定 UID。开启质感模糊后请在“选择应用”中保存所选应用。实机普通文本框可见半径变化，数字框与密码框保留原生行为。
- **运行状态**。分屏与小窗、隔空手势、截图与录屏等页面会提示已保存的配置与宿主当前读值不一致。完全退出对应进程或重启后再检查。

**截图与录屏提醒**。开启增强会影响普通窗口的截图保护。关闭开关后，部分进程可能仍沿用旧值。请先停止录屏和投屏，关闭增强并重启手机，在无个人信息的测试页确认保护已恢复。

## 相机与相册

适配原厂相机 7.006.191（60000）。在“相机与相册 → 拍照增强”中按需开启，重启相机进程，并在相机内打开原生实况。下表为 PHY110 后摄实拍的原片参数。

| 后摄模式 | 静帧 | 同一文件内的 HEVC 运动轨 |
| --- | ---: | ---: |
| 普通照片 16:9 4K 实况 | 2304×4096（竖拍） | 3840×2160 |
| 标准 5000 万像素实况 | 6144×8192 | 1920×1440 |
| 哈苏超清 5000 万像素 | 6144×8192 | 仅静帧 |

标准 5000 万像素实况与哈苏超清同时开启时，优先使用实况。高像素实况的运动轨不支持 4K。切换模式后若实况缓存尚未就绪，单次快门最多等 480 毫秒，再交给原生快门，可能只保存静帧。暗处自动夜景可能关闭实况，高曝光也可能降低帧率。拍照增强另提供舞台演出、夕阳剪影、绚烂烟花三个手动预设。

以上对照包括原厂相机、前版未变更的相机代码和本版修复的分宿主测试。实际功能还取决于系统组件版本、硬件和服务可用性。

### Build from the corresponding source

Use JDK 21, Android SDK platform 37 and Build Tools 37.0.0. Configure the SDK location with ANDROID_HOME or a local Gradle SDK configuration. From the source root, run:

    ./gradlew :app:assembleRelease
    ./gradlew :app:testDebugUnitTest :app:lintDebug :app:lintRelease

On Windows, use gradlew.bat in place of ./gradlew. Run unit tests from an ASCII-only checkout path or map the checkout to an unused drive letter with subst so Gradle's test process can resolve the classes. The APK project is app and the independent test application is probe. The checked-in Gradle wrapper uses Gradle 9.6.1. The default release build is unsigned. To sign a local build, supply a local keystore.properties with storeFile, storePassword, keyAlias and keyPassword for your own signing key.

See LICENSE and NOTICE for licensing and OEM LUT attribution. The AOD attribution and license are under third_party/coloros-aod.
