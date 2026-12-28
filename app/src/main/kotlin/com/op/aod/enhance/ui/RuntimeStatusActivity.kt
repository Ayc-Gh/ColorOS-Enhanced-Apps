package com.op.aod.enhance.ui
import android.os.Bundle
import android.os.SystemClock
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import com.op.aod.enhance.data.RuntimeProtocol
import com.op.aod.enhance.data.RuntimeStatusClient
import io.github.oshin.windowcapture.BuildConfig
import io.github.oshin.windowcapture.Config
import io.github.oshin.windowcapture.CameraOptionStatus
import io.github.oshin.x7ucamera.CameraOption
import io.github.oshin.windowcapture.HostConfiguration
import io.github.oshin.windowcapture.KeyboardBlurPolicy
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import java.util.Locale

class RuntimeStatusActivity:NativeSettingsActivity(){
    private lateinit var client:RuntimeStatusClient
    private var hosts=RuntimeProtocol.hosts
    private var captureOnly=false
    private val moduleUpdatedAt by lazy { packageManager.getPackageInfo(packageName, 0).lastUpdateTime }
    override val observeAod=false
    override fun onCreate(state:Bundle?){
        captureOnly=intent.getStringExtra("section")=="capture"
        hosts=when(intent.getStringExtra("section")){"windows"->RuntimeProtocol.windowHosts;"network"->listOf("com.oplus.trafficmonitor");"memory"->listOf("com.oplus.gleanerservice");"capture"->RuntimeProtocol.windowHosts;"gesture"->listOf("com.oplus.gesture");"gallery"->listOf("com.coloros.gallery3d","com.oplus.camera");"camera"->listOf("com.oplus.camera");"keyboard"->listOf("com.oplus.keyboard");else->RuntimeProtocol.hosts}
        client=RuntimeStatusClient(this,hosts);super.onCreate(state)
        jobs.launch{client.reports.collect{refreshPage()}};jobs.launch{client.message.collect{refreshPage()}}
    }
    override fun content(){
        header("功能运行状态","配置保存、接口加载与实际效果分别确认")
        note(client.message.value);action("刷新功能状态",true){client.refresh()}
        val saved = HostConfiguration.managerValues()
        for(host in hosts){
            section(when(host){"android"->"系统框架";"com.android.systemui"->"系统界面";"com.oplus.trafficmonitor"->"流量管理";"com.oplus.gleanerservice"->"小布记忆";"com.oplus.gesture"->"手势体感";"com.coloros.gallery3d"->"相册";"com.oplus.camera"->"相机";"com.oplus.keyboard"->"小布输入法";else->"系统息屏设置"})
            val report=client.reports.value[host]
            if(report==null){
                note(when(host){
                    "com.oplus.camera"->"尚未收到相机回复。请打开系统相机，再回到本页刷新。"
                    "com.oplus.keyboard"->"未收到可核验的小布输入法回复。请检查作用域和应用列表访问权限，唤出键盘后再刷新。仅凭未收到回复无法确定模糊效果。"
                    else->"未知：尚未收到该进程回复。首次更新需重启手机，并打开对应系统页面后检查。"
                })
                continue
            }
            if (host == "com.oplus.keyboard" && (report.optInt("code") != BuildConfig.VERSION_CODE ||
                    KeyboardBlurPolicy.needsRestartAfterUpdate(
                        report.optJSONObject("keyboardBlur")?.optString("loadedModuleApk"),
                        applicationInfo.sourceDir, report.optLong("startedAt"), moduleUpdatedAt,
                        SystemClock.elapsedRealtime(), System.currentTimeMillis()))) {
                note("小布输入法仍在使用更新前的模块，可能读不到新保存的名单。请打开应用信息，点「强行停止」，再点进输入框唤出键盘并刷新。若系统不允许停止，可重启手机。")
                val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$host".toUri())
                if (details.resolveActivity(packageManager) != null)
                    action("打开小布输入法应用信息") { startActivity(details) }
                continue
            }
            if(report.optInt("code")!=BuildConfig.VERSION_CODE){
                val restart=when(host){
                    "com.oplus.camera"->"请强行停止并重新打开相机。首次更新后若仍显示旧版，请重启手机。"
                    else->"请重启手机一次。"
                }
                note("仍在运行旧版 ${report.optString("version")}。$restart")
                continue
            }
            if(host in RuntimeProtocol.hosts && report.optString("process",host)!=host){note("已收到子进程报告，主进程尚未回复。");continue}
            val adapter=report.optJSONObject("adapter")
            val state=adapter?.optString("state")
            note(if(state=="unsupported"||state=="failed") "模块 ${report.optString("version")} 已回复，当前适配未启用"
                else "宿主已加载模块 ${report.optString("version")}")
            adapter?.optString("hostVersion")?.takeIf { it.isNotBlank() && it!="unknown" }?.let { note("组件版本 $it") }
            adapter?.let{a->note(when(state){"ready"->a.optString("reason","已通过当前功能接口校验");"unsupported","failed"->a.optString("reason","适配不可用，保留原生行为");else->a.optString("reason","适配接口尚未确认")})}
            // A disabled runtime path cannot tell us whether the saved switch is off.
            if ((state == "unsupported" || state == "failed") &&
                (report.has("gallery") || report.has("memory") || report.has("gesture") ||
                    report.has("keyboardBlur") || report.has("network"))) {
                note("当前进程沿用系统行为。已保存的开关请在模块设置页查看。")
                continue
            }
            if (state == "ready") {
                if (host == "android") {
                    val active = report.optJSONObject("windowSettings")
                    if (active == null || !active.has(Config.CAPTURE)) {
                        note("尚未取得系统框架的开关读数。接口已加载不代表设置已生效。")
                    } else {
                        val captureStopped = report.optBoolean("captureStopped")
                        val inUse = active.optBoolean(Config.CAPTURE) && !captureStopped
                        if (captureStopped && (captureOnly || saved?.get(Config.CAPTURE) == true)) {
                            note("系统框架已收到停用请求，本次开机不再增强新窗口。请重开已有窗口；重新开启需要重启手机。")
                            if (active.optBoolean(Config.CAPTURE)) note("框架的配置缓存仍为开启，停用请求优先。请重启后复查。")
                        } else if (captureOnly || saved?.let { (it[Config.CAPTURE] == true) != inUse } == true) {
                            note(if (inUse) "系统框架读取的截图与录屏增强开关为开启" else "系统框架读取的截图与录屏增强开关为关闭")
                        }
                        if (saved != null) {
                            if (!captureStopped && (saved[Config.CAPTURE] == true) != inUse) {
                                note(if (inUse) "已保存关闭，但系统框架仍读为开启。请先重启手机并复查，在确认前请勿投屏或展示私密内容。"
                                     else "已保存开启，但系统框架仍读为关闭。请重启手机后复查。")
                            }
                            if (!captureOnly) {
                                val running = active.keys().asSequence().associateWith { active.opt(it) }
                                val count = HostConfiguration.changedWindowCount(saved, running)
                                if (count > 0) note("分屏与小窗有 ${count} 项设置与系统框架读数不一致。请重启手机后重新打开目标应用并复查。")
                            }
                        }
                    }
                }
                val key = HostConfiguration.toggleKey(host)
                if (key != null && saved != null && adapter?.has("enabled") == true &&
                    (saved[key] == true) != adapter.optBoolean("enabled")) {
                    val target = if (saved[key] == true) "开启" else "关闭"
                    note("已保存$target，但宿主读到的值不同。请完全退出宿主应用，重新打开后再刷新。若无法停止，请重启手机。")
                    continue
                }
            }
            report.optJSONObject("gesture")?.let { g ->
                note(if (g.optBoolean("enabled")) "已请求显示额外手势入口" else "已请求保留原生手势入口")
                if (g.optBoolean("menuMayBeCached")) {
                    note("手势体感可能还在使用修改前的菜单。请在应用信息中强行停止手势体感，然后重新打开隔空手势设置。")
                }
                note("手势识别继续使用系统原生引擎。")
            }
            report.optJSONObject("gallery")?.let{g->
                g.optJSONObject("frame")?.let { v ->
                    note(when {
                        saved != null && (saved[Config.GALLERY_FRAME_COLOR] == true) != v.optBoolean("requested") ->
                            "画框取色设置已变化，请结束编辑后重启相册。"
                        !v.optBoolean("requested") -> "灵感取色画框底色已关闭。"
                        v.optBoolean("unavailable") -> "画框取色接口不匹配，沿用原厂菜单。"
                        !v.optBoolean("installed") -> "请结束编辑并重启相册，再试画框取色。"
                        v.optBoolean("preserved") -> "本次相册进程已处理取色选项并保留原有底色偏好。"
                        v.optBoolean("tapped") -> "已点选取色。请查看画框预览，确认底色和文字效果。"
                        v.optBoolean("expanded") -> "已绑定原厂取色按钮。请打开「灵感取色」的底色面板。"
                        v.optBoolean("matched") -> "已匹配画框，尚未确认取色按钮。"
                        else -> "请从相册照片页编辑普通 JPEG，打开「个性画框」中的「灵感取色」。"
                    })
                }
                g.optJSONObject("lens")?.let { v ->
                    note(when {
                        saved != null && (saved[Config.GALLERY_LENS_DETAILS] == true) != v.optBoolean("requested") ->
                            "镜头详情设置与相册当前状态不同，请重启相册。"
                        !v.optBoolean("requested") -> "镜头详情增强已关闭，重新打开详情后恢复原样。"
                        v.optBoolean("unavailable") -> "镜头详情接口或原厂条件不匹配，保留相册原有显示。"
                        !v.optBoolean("installed") -> "重启相册后再查看镜头详情。"
                        !v.optBoolean("bound") -> "请在相册中查看一张照片的详情。"
                        v.optBoolean("expanded") -> "本次启用后已将原厂镜头行设为可见。"
                        else -> "尚未遇到符合条件的镜头信息。"
                    })
                }
                g.optJSONObject("reverse")?.let { v ->
                    note(when {
                        saved != null && (saved[Config.GALLERY_VIDEO_REVERSE] == true) != v.optBoolean("requested") ->
                            "倒放设置与相册当前状态不同。请结束编辑后重启相册。"
                        !v.optBoolean("requested") -> "视频倒放增强已关闭。"
                        v.optBoolean("unavailable") -> "未匹配倒放接口，保留相册原有行为。"
                        !v.optBoolean("installed") -> "请结束编辑后重启相册，使倒放设置生效。"
                        !v.optBoolean("queried") -> "倒放尚未触发。请在相册中进入视频剪辑菜单。"
                        v.optBoolean("nativeSupport") -> "相册已支持倒放，沿用原厂入口。"
                        v.optBoolean("expanded") -> "原厂倒放已通过菜单判断。选中可用片段并向左滑动工具栏查看。"
                        else -> "未确认原厂倒放条件，未补充入口。"
                    })
                }
                val retouch = g.optBoolean("enabled")
                if (saved != null && (saved[Config.GALLERY_AI_RETOUCH] == true) != retouch) {
                    note("AI 修图师设置与相册当前状态不同。请结束编辑后重启相册。")
                } else {
                    note(if (retouch) "AI 修图师解锁已开启" else "AI 修图师解锁已关闭")
                    note(when {
                        !g.has("nativeSupport") -> "请先进入照片编辑，才能检查 AI 修图师支持情况。"
                        g.optBoolean("nativeSupport") -> "系统已原生支持 AI 修图师，保持原生处理。"
                        g.optBoolean("expanded") -> "已补齐本机隐藏的 AI 修图师入口。"
                        else -> "本机原生未开放 AI 修图师入口。"
                    })
                    note("修图请求、联网授权和保存结果由相册处理。入口已显示不代表本次修图成功。")
                }
            }
            report.optJSONObject("camera")?.let{c->
                if (c.optBoolean("inspirationRequested") && !c.optBoolean("inspirationReady")) {
                    note("灵感推荐接口未匹配，保留原生入口")
                } else {
                    note(if(c.optBoolean("enabled"))"云端灵感推荐解锁已开启" else "云端灵感推荐解锁已关闭")
                    if(c.optBoolean("enabled")) note(if(c.optBoolean("expanded"))"已恢复相机灵感推荐入口" else "尚未触发相机入口")
                }
                note(when{
                    c.optBoolean("logEnabled")&&c.optBoolean("logExpanded")->"Log 功能表已补齐，录制由原生相机处理"
                    c.optBoolean("logEnabled")&&c.optBoolean("logSessionUnavailable")->"Log 适配不可用，保留原生格式"
                    c.optBoolean("logEnabled")->"Log 解锁已开启，等待重启相机进程"
                    c.optBoolean("logExpanded")->"Log 解锁已关闭，重启相机进程后恢复原生功能表"
                    else->"Log 解锁已关闭"
                })
                note("推荐图片、网络请求和参考／跟拍引导由相机及云端服务处理；本地实时灵感构图未加入。")
                c.optJSONObject("photoFeatures")?.let { photos ->
                    if (PHOTO_FEATURE_TITLES.keys.any { !photos.has(it) }) {
                        note("相机尚未报告全部拍照开关，请强行停止并重新打开相机。")
                    }
                    for ((key, title) in PHOTO_FEATURE_TITLES) {
                        val feature = photos.optJSONObject(key) ?: continue
                        val requested = feature.optBoolean("requested")
                        val loaded = feature.optBoolean("loaded")
                        val higherPriority = PHOTO_FEATURE_TITLES[feature.optString("supersededBy")]
                        if (requested || loaded) note("$title · ${when {
                            feature.optBoolean("unavailable") -> "接口或功能表不可用，保持原生拍摄"
                            requested && loaded -> "接口已加载"
                            loaded -> "相机重启后关闭"
                            higherPriority != null -> "本次相机由「$higherPriority」优先"
                            else -> "请重启相机确认加载状态"
                        }}")
                    }
                }
                val x7uRequested = c.opt("x7uRequested") as? Boolean
                val x7uStartup = c.optString("x7uStartup")
                val requestedAtStart = c.optJSONObject("x7uOptions")
                val liveOptions = c.optJSONObject("x7uDesired")
                val features = c.optJSONObject("x7uFeatures")
                val requested = c.opt("x7uAnyRequested") as? Boolean
                note(CameraOptionStatus.startupSummary(requested, x7uStartup))
                val storedMaster = CameraOptionStatus.savedMaster(saved)
                if (x7uRequested != null && storedMaster != null && storedMaster != x7uRequested)
                    note("组合增强的保存值与相机读值不一致。请结束相机进程后再打开。")
                if (requestedAtStart != null && liveOptions != null &&
                    features != null && requestedAtStart.length() > 0) {
                    val loaded = mutableListOf<String>()
                    for (option in CameraOption.values()) {
                        val key = option.id()
                        val state = features.optString(key)
                        val line = CameraOptionStatus.describe(CameraOptionStatus.desired(saved, option),
                            liveOptions.opt(key) as? Boolean, requestedAtStart.opt(key) as? Boolean, state)
                        if (line == CameraOptionStatus.LOADED && !option.bundled()) {
                            val actual = c.optJSONObject("nativeOptionState")?.optString(key)
                            val display = if (option == CameraOption.HASSEL_XL) {
                                when (actual) {
                                    "rendered" -> "原厂已生成特大字号水印图层。请核对保存的录像"
                                    "SIZE" -> "请将哈苏视频文字水印设为「大」"
                                    "FONT" -> "字体尚未就绪，请在原厂水印设置中完成样式下载"
                                    "closed" -> "已停用，重新启用需重启相机"
                                    "LAYOUT", "OTHER", "unavailable" -> "接口或模板不匹配，保留原厂字号"
                                    "pending", "ELIGIBLE" -> "已收到模板，尚未确认图层生成"
                                    else -> "等待哈苏视频文字水印 1 或 2"
                                }
                            } else if (option == CameraOption.HASSEL_BLUR) {
                                when (actual) {
                                    "requested" -> "本次相机进程曾生成虚化参数，请核对保存的画框效果"
                                    "unavailable", "closed" -> "接口不匹配或已停用，保留原厂背景"
                                    else -> "等待相机生成黑底哈苏照片画框 1 至 4 的参数"
                                }
                            } else if (option == CameraOption.REAR_PALM) {
                                when (actual) {
                                    "stock" -> "原厂已支持，沿用原厂行为"
                                    "configured" -> "后摄已请求手势识别，倒计时需实际举掌确认"
                                    "previous" -> "本次相机进程曾请求后摄手势识别，尚未确认举掌结果"
                                    "rejected" -> "相机仍有其他限制，未请求手势识别"
                                    "unavailable" -> "无法核对原厂状态，保持原厂行为"
                                    else -> "请开启手势拍照并进入后摄普通照片，再刷新"
                                }
                            } else if (option == CameraOption.STREET || option == CameraOption.PHOTO_COLORS
                                    || option == CameraOption.VIDEO_COLORS || option == CameraOption.DIRECTOR
                                    || option == CameraOption.DIRECTOR_VIDEO) {
                                val video = option == CameraOption.VIDEO_COLORS || option == CameraOption.DIRECTOR_VIDEO
                                val mode = if (video) "视频" else "照片"
                                val added = CameraOptionStatus.addedFilters(option, actual)
                                when {
                                    added > 0 -> "后摄${mode}列表已增加 $added 款原厂滤镜"
                                    actual == "stock" -> "原厂已提供这些滤镜"
                                    actual == "unavailable" && (option == CameraOption.DIRECTOR
                                            || option == CameraOption.DIRECTOR_VIDEO) ->
                                        "当前版本、原厂策略或滤镜资源不匹配，保留原厂列表"
                                    actual == "unavailable" -> "列表或资源不匹配，保留原厂列表"
                                    else -> "请打开后摄${mode}的滤镜面板，再刷新"
                                }
                            } else when (actual) {
                                "stock" -> "原厂已支持，沿用原厂行为"
                                "exposed" -> "原厂功能判断已生效，具体开关请在相机内设置"
                                "unavailable" -> "未能隔离本次设置，保持原厂行为"
                                else -> "等待相机查询此项，请进入录像设置后刷新"
                            }
                            note(option.title() + " · " + display)
                        } else if (line == CameraOptionStatus.LOADED) loaded.add(option.title())
                        else if (line.isNotBlank()) note("${option.title()} · $line")
                    }
                    if (loaded.isNotEmpty()) note("接口已加载 · " + loaded.joinToString("、"))
                    if (features.optString("gpu") == "ready" && c.optBoolean("x7uLutMonitorInstalled")) {
                        note(when (c.optString("x7uGpu")) {
                            "ineligible" -> "使用 GPU 直出时，请选后摄 1080p、30 帧 Log 和自定义 LUT。"
                            "eligible" -> "当前满足 GPU 直出条件，仍需在相机中选择直出。"
                            "routed" -> "最近一次录像使用 GPU 输入，效果请查看实际文件。"
                            "runtime_failed" -> "本次相机进程已停用 GPU 直出。请检查录像是否保存，再重开相机。"
                            else -> "尚未确认 GPU 是否实际参与录制。"
                        })
                    }
                } else if (x7uRequested == true && x7uStartup !in setOf("unsupported_device", "pending")) {
                    note("缺少相机分项报告。请确认升级已完成，并重开相机。")
                }
                c.optJSONObject("filters")?.let{f->
                    note(when{
                        !f.optBoolean("installed")->"滤镜适配不可用，保留原生列表"
                        f.optBoolean("resourceFailure")->"滤镜资源校验失败，保留原生列表"
                        c.optBoolean("filtersRequested")!=f.optBoolean("sessionEnabled")->"滤镜开关已修改，重启相机进程后生效"
                        !f.optBoolean("sessionEnabled")->"滤镜补齐已关闭，使用原生列表"
                        f.optBoolean("resourcesReady")&&f.optInt("photoFilterCount")>0->"照片滤镜已补齐，共 ${f.optInt("photoFilterCount")} 项"
                        else->"滤镜补齐已开启，等待相机初始化"
                    })
                }
            }
            report.optJSONObject("memory")?.let{m->
                note(if(m.optBoolean("enabled"))"微信支持恢复已开启" else "微信支持恢复已关闭")
                note(when(m.optString("adapter")){"adapted"->"已补齐微信页面配置：${m.optInt("repaired")} 项";"mixed"->"保留原生页面配置，另补齐 ${m.optInt("repaired")} 项缺失页面";"native"->"系统已有微信支持，保持原生配置";"ready"->"适配接口已加载，尚未读取系统列表";else->"未找到可适配配置，保持原生处理"})
                note("本次进程：页面触发 ${m.optInt("pages")} · 原生提取 ${m.optInt("attempts")} · 取得必填字段 ${m.optInt("validMaps")} · 提交记录 ${m.optInt("requests")}")
                note("系统接受请求 ${m.optInt("accepted")} · 文字识别调用 ${m.optInt("ocr")} · 系统去重 ${m.optInt("duplicates")}")
                note("金额校验通过 ${m.optInt("verified")} · 拦截存疑结果 ${m.optInt("blocked")} · 修正金额 ${m.optInt("corrected")} · 依据交易证据区分 ${m.optInt("preciseDedup")}")
                note("最近金额校验：${when(m.optString("validation")){"VERIFIED"->"已确认支付成功与明确金额";"PAGE_NO_LONGER_ACTIVE"->"页面已离开，结果已丢弃";"AMOUNT_AMBIGUOUS"->"存在多个金额，未提交";"AMOUNT_NOT_CONFIRMED"->"未找到明确金额，未提交";"STATUS_NOT_CONFIRMED"->"无法确认支付成功，未提交";"CURRENCY_NOT_SUPPORTED"->"当前币种不支持，未提交";else->"尚未观察"}}")
                note("最近页面：${when(m.optString("page")){"result"->"支付结果页";"detail"->"账单详情";"transfer"->"转账";"redpacket"->"红包";else->"尚未观察"}}\n处理阶段：${when(m.optString("state")){"accepted"->"系统已接受请求";"rejected"->"系统拒绝请求";"requested"->"已提交请求";"duplicate"->"系统判定重复";"validation_blocked"->"存疑结果已拦截";"missing_fields"->"缺少记账必填字段";"fields"->"已取得必填字段";"extracting"->"正在提取";"page"->"已触发页面";else->"尚未观察"}}\n控件识别：${extractionState(m.optString("nativeResult"))}\n文字识别：${extractionState(m.optString("ocrResult"))}")
                if(m.optString("reason")!in listOf("", "none", "unknown"))note("系统拒绝原因：${when(m.optString("reason")){"SWITCH_DISABLED"->"系统总开关关闭";"SCREEN_INFO_NOT_CONSENTED"->"尚未同意使用屏幕信息";"ALREADY_COLLECTING"->"正在处理其他记忆";"SCREEN_OFF"->"屏幕已关闭";else->"系统运行条件不满足"}}")
                note("实际生成账单仍需系统识别规则支持；出现入口和配置条目均不代表已成功记账。")
            }
            val failedFeatures = mutableSetOf<String>()
            report.optJSONArray("features")?.let{features->for(i in 0 until features.length()){
                val f=features.getJSONObject(i);val title=TITLES[f.optString("name")]?:continue
                if(captureOnly&&f.optString("name")!="Window.Capture")continue
                val state=when(f.optString("state")){"loaded"->"已加载";"partial"->"部分可用";else->"不可用"}
                note("$title：$state · ${if(f.optInt("hits")>0)"已触发" else "尚未触发"}")
                if (f.optString("state") in setOf("failed","unavailable")) {
                    failedFeatures.add(f.optString("name"))
                    val errors = f.optJSONArray("failures")?.length() ?: 0
                    if (errors > 0) note("有 $errors 条加载失败记录，本项当前保留系统行为。")
                }
                val isCapture = f.optString("name") == "Window.Capture"
                if (f.has("listApplied")) {
                    note(when (report.optJSONObject("windowSettings")?.opt(Config.UNLOCK)) {
                        false -> "解除小窗应用限制已关闭，沿用系统名单。"
                        true -> if (f.optBoolean("listApplied")) "本次开机已放行过名单限制。实际窗口以应用显示为准。"
                                else "解除小窗应用限制已开启，本次开机尚无放行记录。"
                        else -> "暂未取得小窗应用限制开关的读数。"
                    })
                }
                if (f.optBoolean("areaChecks")) {
                    note("已接入页面和任务的分屏尺寸判断。系统仍会检查应用状态。")
                }
                if (isCapture || f.optInt("optionalMissing") > 0 || f.optString("state") == "failed") {
                    val paths = f.optJSONArray("paths")
                    var available = 0
                    if (paths != null) for (index in 0 until paths.length()) {
                        val path = paths.optJSONObject(index) ?: continue
                        if (path.optBoolean("present")) {
                            available++
                            continue
                        }
                        val title = path.optString("name").substringAfterLast('.').replace('#', '.')
                        if (path.optBoolean("notApplicable")) {
                            note("本机已使用新版窗口接口。旧版 $title 不适用。")
                            continue
                        }
                        val kind = if (path.optBoolean("required")) "必需" else "可选"
                        val reason = when (path.optString("issue")) {
                            "CLASS_ABSENT" -> "系统缺少对应类"
                            "LOOKUP_FAILED" -> "读取接口失败"
                            "SIGNATURE_MISMATCH" -> "未找到匹配的方法"
                            "REGISTRATION_FAILED" -> "注册失败"
                            else -> "不可用"
                        }
                        if (title == "Task.fillTaskInfo" && f.optString("name") == "Window.Split") {
                            note("最近任务的分屏检查未就绪（$title · $reason）。部分应用的分屏入口可能仍不可用。")
                        } else {
                            note("${kind}接口 $title · $reason，对应路径保留系统行为。")
                        }
                    }
                    if (isCapture && available > 0) note("已加载 $available 个截图录屏接口。")
                    if (!isCapture && f.optInt("optionalMissing") > 0 && (paths == null || paths.length() == 0)) {
                        note("${f.optInt("optionalMissing")} 个可选接口不可用，对应路径保持原生处理。")
                    }
                }
                f.optJSONObject("lastValue")?.let{v->note("最近系统取值：${v.optInt("native")} → ${v.optInt("applied")}；最终外观以实际窗口为准。")}
            }}
            report.optJSONObject("network")?.let{n->note(if(n.optBoolean("enabled"))"选项解锁已开启" else "选项解锁已关闭");note(if(n.optInt("expanded")>0)"已触发系统应用分类扩展" else "尚未触发新增应用分类");note("实际联网规则由系统保存和执行；出现控件不代表已经修改应用联网权限。")}
            report.optJSONObject("keyboardBlur")?.let{k->
                val selected = k.optInt("selectedCount")
                note(when {
                    !k.optBoolean("enabled") -> "质感模糊适配已关闭"
                    selected == 0 -> "已开启扩展，但尚未选择应用。请在「小布输入法」中打开「选择应用」，勾选后保存。"
                    else -> "所选应用的质感模糊适配已开启"
                })
                note("已选 $selected 个应用")
                val matches=k.optInt("extended")
                note(if(matches>0)"本次进程已放行 ${matches} 次普通输入框的模糊适配判断。" else "本次进程尚未放行额外应用的模糊适配判断。")
                if(k.has("radiusReady")){
                    val radius=k.optInt("radiusPx")
                    if(k.optBoolean("radiusReady")){
                        note(if(radius>0)"模糊程度：$radius px" else "模糊程度：系统默认")
                        val writes=k.optInt("radiusWrites")
                        if(writes>0)note("本次进程已应用 $writes 次自定义模糊半径。")
                    }else note("模糊程度接口不可用，使用系统默认值。")
                }
                note("实际模糊效果取决于系统视觉模糊、内置皮肤、昼夜跟随系统及当前窗口状态。")
            }
            if(report.optString("configurationRead")=="failed")note("配置读取失败：当前按原生行为处理，保存的设置可在连接恢复后重试。")
            report.optJSONObject("brightness")?.let { b ->
                val name = if (b.optBoolean("initial")) "Brightness.Init" else "Brightness.Running"
                if (name !in failedFeatures) note(when {
                    b.optBoolean("system") -> "最近亮度处理：跟随系统"
                    b.optBoolean("initial") -> "最近亮度处理：保持初始亮度"
                    b.optDouble("original",0.0)>0.0 -> "最近亮度处理：约 ${String.format(Locale.ROOT,"%.2f",b.optDouble("target")/b.optDouble("original"))} 倍"
                    else -> "最近亮度处理：保留系统特殊值"
                })
            }
            if ("Panoramic.AllDay" !in failedFeatures) {
                report.optJSONObject("panoramic")?.let { p ->
                    note(when {
                        p.optBoolean("enhanced") -> "最近全天能力：增强已应用"
                        p.optBoolean("native") -> "最近全天能力：系统原生支持"
                        else -> "最近全天能力：跟随系统"
                    })
                }
            }
            if(!captureOnly)report.optJSONObject("launches")?.let{launches->for((key,title) in LAUNCH_TITLES){val sample=launches.optJSONObject(key);val result=when{sample==null->"尚未观察";!sample.optBoolean("enabled")->"已关闭";else->when(sample.optString("result")){"floating"->"最近一次已观察到小窗";"requested"->"已请求，等待观察";"not_observed"->"最近一次未观察到小窗";else->"尚未确认实际窗口"}};note("$title：$result")}}
        }
        note("已加载表示适配入口可用，已触发表示系统调用过入口；最近一次结果不代表所有应用均兼容。仅在打开本页或刷新时查询。")
    }
    override fun onStart(){super.onStart();client.start()}
    override fun onStop(){client.stop();super.onStop()}
    private fun extractionState(value:String)=when(value){"SUCCESS"->"已取得结果";"VIEW_TREE_FAILED"->"无法读取页面控件";"RULE_FETCH_FAILED"->"缺少页面识别规则";"RULE_PRECONDITION_FAILED"->"页面条件不满足";"RULE_MATCH_FAILED"->"未匹配到账单字段";"SCREENSHOT_FAILED"->"无法获取页面图像";"BILL_EXTRACT_FAILED"->"未识别到支付成功与金额";else->"尚未观察"}
    companion object{
        private val PHOTO_FEATURE_TITLES = mapOf(
            Config.CAMERA_NORMAL_LIVE_UHD to "普通照片 16:9 4K 实况",
            Config.CAMERA_HIGH_PIXEL_LIVE to "5000 万像素实况",
            Config.CAMERA_HASSELBLAD_STATIC to "哈苏超清 5000 万像素",
            Config.CAMERA_SCENE_STAGE to "舞台演出预设",
            Config.CAMERA_SCENE_SUNSET to "夕阳剪影预设",
            Config.CAMERA_SCENE_FIREWORKS to "绚烂烟花预设"
        )
        private val TITLES=mapOf("Brightness.Init" to "初始亮度","Brightness.Running" to "亮度倍率","Duration.NativeTimeout" to "显示时长","Panoramic.AllDay" to "全天全景","SingleClick.Block" to "单击屏蔽","LowLight.Block" to "低光保持","AodSettings.AllDay" to "全天选项","Window.Capture" to "截图录屏","Window.AppList" to "小窗应用名单","Window.Layout" to "小窗数量与比例","Window.Corner" to "圆角","Window.ShadowFocused" to "聚焦阴影","Window.ShadowUnfocused" to "非聚焦阴影","Window.Split" to "分屏","Window.Launch" to "启动策略","Window.Caption" to "操作条","Window.Edge" to "贴边","Window.Status" to "状态查询")
        private val LAUNCH_TITLES=mapOf("LAUNCHER" to "桌面优先小窗","REMEMBER" to "贴边恢复","JUMP" to "应用跳转小窗","NOTIFICATION" to "通知小窗")
    }
}
