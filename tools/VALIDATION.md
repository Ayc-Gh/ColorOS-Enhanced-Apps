# 八类设置的验收方法

## 构建

使用 JDK 21 和 Android SDK 37。在同一份干净的源码中分别执行以下检查，记录每次的测试数量、跳过数量、Lint 报告和输出文件摘要。

```sh
./gradlew --init-script tools/enable-release-tests.gradle :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:lintRelease :app:assembleRelease
```

保留原包名产物后，才使用 `-PnativePreview=true` 构建独立验收包。Windows 运行 JVM 测试时使用纯英文路径。对外分发前从同一源码再构建一次，用 Android Build Tools 检查签名证书、对齐、包名、版本、权限和入口。

## 应用和配置

1. 在一次性模拟器中用原签名旧版创建非默认配置，保存基线。覆盖安装同签名新版，比较更新前后各字段的值和类型。检查首次启动、重新启动及切换深浅色后是否一致。
2. 首页必须只有四、二、二三组共八类。点设备卡片进入状态，右上角查看版本。逐个检查返回、搜索、结果定位、空结果、键盘关闭、深浅色、大字体和系统栏边距。使用隔离配置测试可写状态时，不应把它当作真机宿主报告。
3. 核验小窗整数、比例小数、阴影零值、取消操作、恢复默认和独立的日志开关。息屏测试范围包括三组亮度值、跟随系统、时长、待同步状态和高级入口与全天开关的关系。
4. 应用名单使用可控样本。验证取消不写入、旧名单不丢失、全选与清空、保存时写入对应身份。检测不到旧应用时，不能为它生成新的身份。
5. 对照上一版检查保留的宿主策略。确认未连接时不显示虚假开关值，未收到报告的进程不显示成功。声音分轨停用时先等设置成功保存。截图与录屏保留关闭时的安全停止行为。
6. 在最终发布 APK 中比对 `scope.list`、`java_init.list` 和合并后的清单。核查压缩后的类、配置、资源表与资产。不得打包测试组件、签名私钥、个人配置或实机日志。
7. 在状态总览核对旧版本、子进程、部分回复、加载中、配置读取失败、可选功能失效和完整回复。只有完整的当前进程报告才显示绿色确认。手势页面无法直达时应提示原生菜单路径。小布记忆的规则补齐数量不能用作已保存账单数。

8. 对小布输入法先建立非默认半径和应用名单。按项核对 6 个数值与 10 个颜色，覆盖最小值、最大值、零值、黑色、非法色号、取消、单项恢复、整组恢复和进程重启。亮暗共用一套键。复核名单与身份未被整组恢复清除。
   - 分别核对 `1.9.25.17-os` 与 `1.10.24.17-mkt` 的输入框更新、材质、键面、图标、高光、投影、拼音、候选及短按气泡。留意同名成员被改作其他用途的情况。
   - 带旧按压色和文字色升级，确认气泡仍按原设置联动。单独修改气泡底色、文字色和不透明度，比较 0%、50%、100% 及恢复默认的效果。确认关闭原厂「显示26键按键气泡」后不会出现气泡。
   - 核对短按与长按符号菜单、切换到未选应用、撤销自定义设置、重复使用同一视图及绘制异常后的画笔与缓存恢复。确认气泡以外的按键和候选内容没有串色。
   - 在已选的 Chrome 中分别检查地址栏和本机静态页的普通文本框。只输入固定测试字母，避免提交。短按字母看气泡，在空白框按退格看键面按压色，防止气泡遮住按键。用拼音组合检查首选词和其余候选词的颜色。
   - 比较模糊半径时使用静止色条，固定其他参数，重复采样排除动画干扰。分别核对键盘上沿和主体。如果浏览器缩小了网页可视区域，主体可能一直是纯色。只记录可重复观察到的变化。
9. 本机核对时优先使用只有小布输入法作用域的隔离构建。以无数据的普通测试框和数字框做对照，分开记录入口匹配、样式读回和实际渲染。不要在真实聊天、密码、验证码等界面测试，不保存输入内容。不要将宿主接口匹配或设置页示意图当作实机效果。

## 设备恢复

真机只做需要的检查。先确认桌面空闲，记录正式包和临时包状态、测试涉及的配置及恢复方法。若用独立包检查布局，无需在框架内启用它。结束后只卸载本次安装的测试包，两次复核原包和系统设置。用户正在使用设备时，暂停手机操作。

## 旧版可选本机测试入口

`DeviceProbe.java` 仅用于本机测试，不打包进正式模块。它提供小窗启动、按任务启动分屏、退出分屏、清除本测试包任务等命令。`clean` 只处理与本测试应用安装标识完全匹配的任务，实际标识见 `probe/build.gradle.kts`。

用 Android SDK 的 android.jar 编译 DeviceProbe.java，使用 d8 生成 classes.dex，再推送到 /data/local/tmp/windowcapture-probe.dex。启动测试页前还需构建并安装 probe 目录下的测试应用。

13.0.6 增加只读命令 zoom-check。每个参数传一个包名或“包名/页面类名”，按顺序输出系统对主用户（用户 0）的判断。它不启动所查应用，不修改名单。建议选本机上已安装且能复现的普通应用，并保留一个原本允许的小窗作为对照。未安装、系统策略限制或总开关关闭都可能返回 false。资格查询不能替代实际窗口测试。

```powershell
adb shell 'CLASSPATH=/data/local/tmp/windowcapture-probe.dex app_process /system/bin DeviceProbe flex 1'
adb shell 'CLASSPATH=/data/local/tmp/windowcapture-probe.dex app_process /system/bin DeviceProbe zoom-check io.github.oshin.windowcapture.probe/.Probe1'
adb shell 'CLASSPATH=/data/local/tmp/windowcapture-probe.dex app_process /system/bin DeviceProbe split 任务ID'
adb shell 'CLASSPATH=/data/local/tmp/windowcapture-probe.dex app_process /system/bin DeviceProbe dismiss'
adb shell 'CLASSPATH=/data/local/tmp/windowcapture-probe.dex app_process /system/bin DeviceProbe clean'
```

测试应用的 Probe1 不允许调整大小，Probe2–5 允许调整大小，各有独立 taskAffinity。启动 Probe1 时 `--ez secure true` 申请 FLAG_SECURE，`--ez secure false` 关闭申请。私有文件 `.Probe1.txt` 保存任务、ticks、resumed、secure 状态。

截图与录屏对照必须重新创建目标窗口；系统可能缓存既有图层。请只用测试页面采集证据，测试结束后清理自己的测试任务和 APK。
