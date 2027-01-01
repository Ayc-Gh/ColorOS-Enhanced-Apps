# CTOOL 维护说明

以 CTOOL v1.1.0 为当前基线，版本代码为 130203。版本号以 `app/build.gradle.kts` 为准，发布包与源码的对应关系见根目录 `provenance.json`。正式版沿用原包名及签名。Debug 版使用 `.debug` 后缀、独立配置和调试证书。仅供本机验收的 `.native` 变体仍由 `-PnativePreview=true` 构建，不随 Release 发布。早期验收报告记录当时的状态。

## 从哪里开始

- 设置界面在 `app/src/main/kotlin/io/github/oshin/windowcapture/`。首页、搜索、状态、八个分类共用原生 Android View、系统栏边距和日夜资源。保留原有启动 Activity 和包名。
- `Catalog.kt` 维护标题、同义词、分类关系和目的控件。新增条目需要同时更新目的页面和测试。搜索标识与永久存储键相互独立。
- `SettingsUi.kt` 处理布局和无障碍语义，`SettingsScreen.kt` 处理分组、定位、配置观察和提交。数字编辑的校验、滑杆步长与显示分别由 `EditRange.kt` 和 `Sheets.kt` 管理。
- 息屏页面保留在 `com.op.aod.enhance.ui`。其配置通过 `AodConfigStore` 和 `AodConfigSync` 读写。不要将远程未连接与本地保存失败合并为同一个状态。

## 宿主与配置边界

| 功能 | 入口或策略 | 持久化与恢复 |
| --- | --- | --- |
| 分屏与小窗 | MainHook、LaunchPolicy、EdgeCountPolicy、WindowAppearanceHooks | 数量和尺寸为整数，高宽比为浮点。跟随系统移除对应键。只按 Config.WINDOW_KEYS 进行分类重置。 |
| 截图与录屏 | MainHook、CaptureSafety | 与小窗共用框架宿主。保留原有停用请求和独立开关，关闭时先发停止请求。 |
| 息屏显示 | ModuleEntry、AodDurationController、BrightnessHook | 保留 12 个配置字段及本地待同步标志。时长模式使用既有数字枚举，自定义值为 1 至 1440 分钟。 |
| 隔空手势 | AirGestureEntry、AirGesturePolicy | 开关控制系统设置入口，识别算法及训练由系统提供。 |
| 小布记忆 | AimemoryEntry、AimemoryPolicy、PaymentEvidence | 保留原有页面校验、识别与去重策略。开关不删除已保存的账单。 |
| 小布输入法 | KeyboardBlurEntry、KeyboardBlurPolicy、KeyboardStyle | 名单、启动器身份和半径沿用原键。名单与身份在同一次提交中写入。保留不可见旧条目，不为其创建新身份。 |
| 联网管理 | NetworkEntry、NetworkPolicy | 仅影响可显示选项，实际规则由系统流量管理保管。 |
| 声音分轨 | SoundEntry、SoundController、SoundBridgeProvider | 关闭保存成功后停止续期。保持原有身份校验和恢复流程。 |

共享配置名为 `window_capture`。息屏使用 `aod_config`。禁止在升级时用默认状态批量覆盖旧配置。保留不认识的键，只对明确废弃且有迁移逻辑的条目执行原有定向清理。

## 输入法外观

`KeyboardStyle.Option` 列出亮暗共用的 16 项偏好，含 6 个数值和 10 个颜色。原有 13 项的键名和类型保留。气泡底色和文字色未设置时分别跟随按压色和按键文字色，气泡不透明度只控制底色。数值按整数保存，RGB 黑色和透明度零均为有效值。旧应用暂时不可见时保留已有身份，只有重新枚举并保存才更新可见应用的身份。

`KeyboardControl` 连接搜索、分组、调节范围和单项编辑。`KeyboardPaletteColor` 负责色号、色相和饱和度，`KeyboardPalette` 提供二维色板、预设和键盘操作。`KeyboardBlurPreview` 仅渲染固定示意内容。

`KeyboardHost` 匹配系统版和市场版的绘制接口。`KeyboardBlurEntry` 监听配置与输入状态。`KeyboardMaterial` 处理背景，`KeyboardKeys` 处理键面、文字和图标，`KeyboardEdges` 处理高光和投影，`KeyboardPopup` 只处理原生短按预览，`KeyboardCandidates` 区分拼音、首候选和普通候选。不要通过输入文本判断首候选，也不要记录按键、拼音或候选词内容。可选接口不匹配时，检查详细状态与已加载的组件版本。

## 运行状态

`META-INF/xposed/java_init.list` 声明 7 个模块入口，`scope.list` 声明 9 个宿主。系统框架由两个分类共用，息屏和声音分轨各需要两个宿主。范围清单、实际勾选情况和进程报告分别核对。

状态总览使用 `ReportSummary` 汇总各宿主的当前报告。加载中、子进程、接口缺失和读配置失败时均不显示绿色确认。只根据实际接口检查结果展示适配状态，组件版本仅供诊断。

状态总览和详情使用同一个 `RuntimeStatusClient` 协议。核对请求标识、来源、版本及进程，不把无回复视作成功或失败。声音分轨单独读取组件状态。系统框架读数应与保存的设置逐项核对。诊断数据不要包含用户的输入内容、账单或应用名单。

构建与升级检查见 [测试流程](../tools/VALIDATION.md) 和 [本版报告](CTOOL_1.1.0.md)。历史记录见 [1.0.0 验收](CTOOL_1.0.0.md) 和 [RC2 功能验收](PHY110_13.2.0-rc2.md)。对照原厂组件时查阅 [PHY110 固件复核](PHY110_17.0.2.300_AUDIT.md)。旧版本交接记录可从对应 Git 标签查阅。
