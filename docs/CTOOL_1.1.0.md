# CTOOL 1.1.0 验收记录

[正式版](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/releases/download/v1.1.0/CTOOL_v1.1.0.apk) · [Debug 版](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/releases/download/v1.1.0/CTOOL_v1.1.0_debug.apk) · [源码 ZIP](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/releases/download/v1.1.0/CTOOL_v1.1.0_source.zip) · [构建与安装数据](evidence/ctool-1.1.0.json) · [构建来源](../provenance.json)

## 两种安装包

| 项目 | 正式版 | Debug 版 |
| --- | --- | --- |
| 应用名 | CTOOL | CTOOL Debug |
| 包名 | `ayc.x7ucoloros.expand` | `ayc.x7ucoloros.expand.debug` |
| 版本及版本代码 | 1.1.0 · 130203 | 1.1.0 · 130203 |
| 签名 | 沿用 1.0.0 发布证书 | 独立调试证书 |
| 可调试 | 否 | 是 |
| 配置 | 覆盖安装时保留 | 使用独立目录 |
| 签名方案验证 | APK v3 | APK v2 |

已核对两个 APK 内的包名、版本、入口、组件导出状态、签名、文件对齐和 LSPosed 声明。每个 APK 都有 15 个 Activity，仅主 Activity 对外开放。正式版和 Debug 版分别声明各自的组件地址。7 个模块入口和 9 个作用域与 1.0.0 一致，没有新增系统权限。`.native` 仅用于本机预览，未随本版发布。

## 安装和配置检查

在全新的 Android 17 模拟器中安装 1.0.0 正式版，通过原生页面修改息屏偏好，再直接覆盖安装本次签名的正式版。核对系统报告的应用身份、首次安装时间、版本和设备端 APK 摘要。12 个息屏字段与 1 个待同步标志所在的文件逐字节一致。

随后安装 Debug 版，两版同时存在，分别启动并核对首页八类设置与关于页版本号。通过 Debug 版单独修改息屏偏好，确认写入独立文件，正式版文件不变。更换深浅色、结束进程并重新启动后再次比对，通过检查。验收期间未记录两版应用崩溃或无响应。模拟器没有连接 LSPosed，未在模拟器中验证厂商宿主功能。

## 小布输入法

相对 1.0.0，新增短按气泡的三项独立设置，修复 Chrome 地址栏及网页文本框的外观适配，并分别匹配小布输入法 `1.9.25.17-os` 和 `1.10.24.17-mkt` 的绘制接口。

[版本调整前的功能提交](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/commit/8a605b8a6a1c92472f582d043805d93bef25f699)已在 PHY110、ColorOS 17 和市场版输入法上进行 16 项实测。本次核对了 `app/src/main` 的 Git 目录对象，功能源码与该提交相同。1.1.0 本轮调整版本信息和 Debug 版标识，安装验证使用上述模拟器。

- 分开检查 Chrome 地址栏和网页文本框的键面、文字、图标、拼音、首候选及其他候选颜色。
- 短按字母验证默认联动与独立气泡色，比较 0%、40%、100% 三档气泡底色。单独按退格键确认按压色，避免气泡遮挡。
- 分别对照模糊、材质、键面透明度、高光与投影。Chrome 可能缩小网页区域，固定色条对照中模糊变化集中在键盘上沿。
- 真机验收后恢复原配置。不同输入法版本、第三方皮肤及页面布局仍可能影响效果。

## 构建和校验

使用 JDK 21、Android SDK 37、Build Tools 37.0.0 和 Gradle 9.6.1。Debug 与 Release 各通过 332 项单元测试，其中小布输入法各 49 项，失败、错误与跳过均为 0。两个版本的 Lint 均无问题。

在两个独立目录分别导出并构建相同的 227 份输入。正式版未签名文件和签名后的 APK 均逐字节一致。两次构建的 Debug APK 也逐字节一致。

| 文件 | SHA-256 |
| --- | --- |
| `CTOOL_v1.1.0.apk` | `ea440c223b849e50ac9e27e30898c3e9a3a834fac966a9893192df8e329c1e33` |
| `CTOOL_v1.1.0_debug.apk` | `f840a714fdff6f61327e6cfdf956399fc3eb36f7bf4e9a5ac338032e900e4567` |

源码构建提交为 [`71f3e492968a`](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/commit/71f3e492968ad183528c19349c7416746d267e43)。发布标签只在此基础上补充说明、界面截图和验收记录。完整附件校验清单及证书指纹见 [GitHub Release](https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps/releases/tag/v1.1.0)。
