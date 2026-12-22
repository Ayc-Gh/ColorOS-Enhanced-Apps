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

## 13.0.7 适配验证

在 PHY110_17.0.2.300(CN01) 上使用已签名且经过 R8 压缩的 Release 包分阶段检查。未改动的功能沿用本轮同一版源码的实测结果。新机型、其他地区和后续 OTA 不在实测范围。

- 先确认设备显示版本、Android API、系统组件名称和版本代码。查看模块状态时要区分接口已加载与系统已调用。息屏设置和系统界面的全天选项均观察到调用。没有重新计时长时段，也未重复遮光、单击或真人手势识别。
- 在相机 7.006.432 上拍摄无隐私测试物。普通 16:9 实况核对内嵌视频分辨率，标准高像素实况和哈苏超清分开开启。专业视频核对 HEVC 像素格式、帧率、画幅和音轨。用临时 3D 色表对比预览和直出短片的颜色，退出后清理样片与色表。
- 相册验证 AI 修图师菜单，小布记忆验证微信 8.0.80（3204）支持列表和 8 项页面配置。未上传图片、发起交易或生成真实账单。声音分轨检查策略生效及关闭后的原生恢复。
- 检查压缩后 APK 保留流量管理使用的协程类名。只读检查软件更新详情页的 WLAN 与移动网络选项。联网对照只切换自建测试应用的 WLAN 权限。请求公开测试页的响应头，允许和恢复后均得到 HTTP 200，禁用时连接失败。测试结束后卸载临时应用。
- 从导出的 242 个构建输入重建。Debug 和 Release 单元测试各 270 项，Lint 均无错误和警告。同一工具链及签名证书下，重建的 APK 与设备安装包的 SHA-256 一致。
