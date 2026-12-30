# CTOOL 1.0.0 验收记录

[下载 APK](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/releases/download/v1.0.0/CTOOL_v1.0.0.apk) · [版本与附件](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/releases/tag/v1.0.0) · [安装与升级](../README.md#安装和升级) · [验收数据](evidence/ctool-1.0.0.json)

## 更名与升级

原「X7u 补全」从本版开始使用名称 CTOOL。桌面与模块标签、设置首页、关于页、预览版标签、Gradle 项目名和相关日志标签已更新。沿用应用 ID、发布证书、配置键、模块入口和作用域。公开版本重新编号，Android 仍能识别此次升级。

| 项目 | 原版 | 本版 |
| --- | --- | --- |
| 版本 | 13.2.0-rc2 | 1.0.0 |
| Android 版本代码 | 130201 | 130202 |
| 正式包名 | `ayc.x7ucoloros.expand` | 相同 |
| 功能分类 | 8 | 8 |
| 模块入口和作用域 | 7 个入口，9 个作用域 | 相同 |

## 安装验证

**真机全新安装**　使用国行 OPPO Find X7 Ultra，系统 `PHY110_17.0.2.300(CN01)`。确认旧模块处于停用状态，声音分轨没有待恢复记录。卸载 13.1.0-rc9 后，核对包管理器记录、凭据加密与设备加密应用目录、外部应用数据及 OBB 目录。确认旧包和目录均不存在后安装 CTOOL。首次安装记录已改变，启动入口可解析，版本为 1.0.0，设备上的 APK 与发布文件 SHA-256 一致。此次没有把旧版本地配置迁回手机，也未在真机启用宿主进行功能回归。

**模拟器覆盖升级**　在独立 Android 17 环境从同签名的 13.2.0-rc2 直接升级。首次安装时间保持不变。核对首页八个设置分类、关于页名称及版本、息屏设置、搜索和深浅色模式。12 个息屏配置字段和 1 个待同步标志在覆盖安装、页面切换、切换外观和重新启动后仍逐字节一致。

模拟器启动阶段出现过一次 Android 系统界面无响应。事件记录指向 `com.android.systemui` 的 `KeyguardService`。选择等待后，复测通过，未记录 CTOOL 的崩溃或无响应。界面截图来自模拟器，未连接 LSPosed。

八类功能的实现沿用上一版。本次检查范围为更名、安装、版本顺序、配置兼容和模块声明。之前的功能验证范围和已知问题见 [13.2.0-rc2 验收记录](PHY110_13.2.0-rc2.md)。

## 构建与发布

- 使用 JDK 21、Android SDK 37 和 Build Tools 37.0.0。Debug 和 Release 各通过 322 项单元测试，未跳过测试，两个变体的 Lint 检查均无问题。
- 从发布源码包在新目录重建，核对 223 个构建输入、未签名文件和同证书签名后的 APK。两个目录生成的 APK 逐字节一致。
- 发布包保留 15 个 Activity 和唯一的导出启动页。模块声明、入口清单、作用域清单与 RC2 一致。未新增权限。通过 APK v3 签名及 4 字节、16 KiB 对齐检查。

| 校验项 | 结果 |
| --- | --- |
| 构建源码 | [6c2393a](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/commit/6c2393ad09d56782184e8dc1b4c63567ebee7ccb) |
| 发布文件 | `CTOOL_v1.0.0.apk`，775,000 字节 |
| APK SHA-256 | `c457e16788f84a9344255ba8441d6fe0f774c90c27e2999eacd4f742eafd7f2e` |
| 签名证书 SHA-256 | `d471577138de019416d0c3d1bf34d1cc2354216161304c3213cf68d4a60bfcff` |

[构建元数据](../provenance.json) · [验收方法](../tools/VALIDATION.md)
