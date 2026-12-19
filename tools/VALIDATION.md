# 可选的 root ADB 测试入口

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
