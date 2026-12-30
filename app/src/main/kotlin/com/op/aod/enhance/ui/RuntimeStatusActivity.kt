package com.op.aod.enhance.ui
import android.os.Bundle
import android.os.SystemClock
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import com.op.aod.enhance.data.RuntimeStatusClient
import io.github.oshin.windowcapture.BuildConfig
import io.github.oshin.windowcapture.Config
import io.github.oshin.windowcapture.HostConfiguration
import io.github.oshin.windowcapture.KeyboardBlurPolicy
import kotlinx.coroutines.launch
import io.github.oshin.windowcapture.SettingsScreen
import io.github.oshin.windowcapture.Page
import io.github.oshin.windowcapture.RuntimeGroup
import io.github.oshin.windowcapture.ReportSummary
import io.github.oshin.windowcapture.SettingsReadback
import io.github.oshin.windowcapture.KeyboardControl
import java.util.Locale

internal class RuntimeStatusActivity : SettingsScreen() {
    private val captureOnly by lazy { intent.getStringExtra("section") == "capture" }
    private val group by lazy {
        if (captureOnly) RuntimeGroup.SYSTEM
        else RuntimeGroup.entries.firstOrNull { it.id == intent.getStringExtra("section") } ?: RuntimeGroup.AOD
    }
    private val hosts get() = group.hosts
    private val client by lazy { RuntimeStatusClient(this, hosts) }
    private val moduleUpdatedAt by lazy { packageManager.getPackageInfo(packageName, 0).lastUpdateTime }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        jobs.launch { client.reports.collect { refreshPage() } }
        jobs.launch { client.message.collect { refreshPage() } }
    }

    override fun content() {
        header(group.label + "运行状态", refresh = client::refresh)
        section("当前状态")
        note(client.message.value)
        val saved = HostConfiguration.managerValues()
        for(host in hosts){
            section(when(host){"android"->"系统框架";"com.android.systemui"->"系统界面";"com.oplus.trafficmonitor"->"流量管理";"com.oplus.gleanerservice"->"小布记忆";"com.oplus.gesture"->"手势体感";"com.oplus.keyboard"->"小布输入法";else->"系统息屏设置"})
            val report=client.reports.value[host]
            if(report==null){
                note(when(host){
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
                val restart="请重启手机一次。"
                note("仍在运行旧版 ${report.optString("version")}。$restart")
                continue
            }
            if(group == RuntimeGroup.AOD && report.optString("process",host)!=host){note("已收到子进程报告，主进程尚未回复。");continue}
            val adapter=report.optJSONObject("adapter")
            val state=adapter?.optString("state")
            note(if(state=="unsupported"||state=="failed") "模块 ${report.optString("version")} 已回复，当前适配未启用"
                else "宿主已加载模块 ${report.optString("version")}")
            adapter?.optString("hostVersion")?.takeIf { it.isNotBlank() && it!="unknown" }?.let { note("组件版本 $it") }
            adapter?.let{a->note(when(state){"ready"->a.optString("reason","已通过当前功能接口校验");"unsupported","failed"->a.optString("reason","适配不可用，保留原生行为");else->a.optString("reason","适配接口尚未确认")})}
            // Only a ready adapter can report the current value of an app switch.
            if (state != "ready" && group != RuntimeGroup.SYSTEM && group != RuntimeGroup.AOD) {
                if (state == "failed" && group == RuntimeGroup.MEMORY) {
                    note("小布记忆服务未通过接口检查。请检查系统应用更新，再打开自动记账页面并刷新。原有规则和已保存的开关会保留。")
                } else if (state == "unsupported" || state == "failed") {
                    note("当前进程沿用系统行为。已保存的开关请在模块设置页查看。")
                } else {
                    note("开关状态尚未确认，请稍后刷新。")
                }
                continue
            }
            val readback = SettingsReadback.compare(report, saved)
            if (report.optString("configurationRead") == "failed" && group != RuntimeGroup.SYSTEM && group != RuntimeGroup.AOD) {
                note("宿主暂时无法读取配置，已保存的开关保持原样。请稍后刷新。")
                continue
            }
            if (state == "ready") {
                if (host == "android") {
                    val active = report.optJSONObject("windowSettings")
                    if (active == null || active.opt(Config.CAPTURE) !is Boolean) {
                        note("尚未取得系统框架的开关读数。接口已加载不代表设置已生效。")
                    } else {
                        val captureStopped = report.optBoolean("captureStopped")
                        val inUse = active.optBoolean(Config.CAPTURE) && !captureStopped
                        if (captureStopped && (captureOnly || saved?.get(Config.CAPTURE) == true || active.optBoolean(Config.CAPTURE))) {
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
                            if (!captureOnly && readback.windows.isNotEmpty()) {
                                note("分屏与小窗有 ${readback.windows.size} 项设置与系统框架读数不一致。")
                                note(readback.windows.joinToString("\n"))
                                note("请刷新后复查。若读数仍有差异，请重启手机并重新打开目标应用。")
                            }
                        }
                    }
                }
                val key = HostConfiguration.toggleKey(host)
                if (key != null && adapter?.opt("enabled") !is Boolean) {
                    note("尚未取得开关读数，请稍后刷新。")
                    continue
                }
                if (key != null && saved != null && readback.toggleMismatch) {
                    val target = if (saved[key] == true) "开启" else "关闭"
                    note("已保存$target，但宿主读到的值不同。请完全退出宿主应用，重新打开后再刷新。若无法停止，请重启手机。")
                    continue
                }
            }
            report.optJSONObject("gesture")?.let { g ->
                note(if (g.optBoolean("enabled")) "已请求显示额外手势入口" else "已请求保留原生手势入口")
                if (g.optBoolean("menuMayBeCached")) {
                    note("请退出并重新打开隔空手势设置。如果菜单仍未更新，可在应用信息中强行停止手势体感后再打开。")
                }
                note("手势识别继续使用系统原生引擎。")
            }
            report.optJSONObject("memory")?.let{m->
                note(ReportSummary.memory(m.optBoolean("enabled"), m.optString("adapter"), m.optInt("repaired")))
                note("本次进程：页面触发 ${m.optInt("pages")} · 原生提取 ${m.optInt("attempts")} · 取得必填字段 ${m.optInt("validMaps")} · 提交记录 ${m.optInt("requests")}")
                note("系统接受请求 ${m.optInt("accepted")} · 文字识别调用 ${m.optInt("ocr")} · 系统去重 ${m.optInt("duplicates")}")
                note("金额校验通过 ${m.optInt("verified")} · 拦截存疑结果 ${m.optInt("blocked")} · 修正金额 ${m.optInt("corrected")} · 依据交易证据区分 ${m.optInt("preciseDedup")}")
                note("最近金额校验：${when(m.optString("validation")){"VERIFIED"->"已确认支付成功与明确金额";"PAGE_NO_LONGER_ACTIVE"->"页面已离开，结果已丢弃";"AMOUNT_AMBIGUOUS"->"存在多个金额，未提交";"AMOUNT_NOT_CONFIRMED"->"未找到明确金额，未提交";"STATUS_NOT_CONFIRMED"->"无法确认支付成功，未提交";"CURRENCY_NOT_SUPPORTED"->"当前币种不支持，未提交";else->"尚未观察"}}")
                note("最近页面：${when(m.optString("page")){"result"->"支付结果页";"detail"->"账单详情";"transfer"->"转账";"redpacket"->"红包";else->"尚未观察"}}\n处理阶段：${when(m.optString("state")){"accepted"->"系统已接受请求";"rejected"->"系统拒绝请求";"requested"->"已提交请求";"duplicate"->"系统判定重复";"validation_blocked"->"存疑结果已拦截";"missing_fields"->"缺少记账必填字段";"fields"->"已取得必填字段";"extracting"->"正在提取";"page"->"已触发页面";else->"尚未观察"}}\n控件识别：${extractionState(m.optString("nativeResult"))}\n文字识别：${extractionState(m.optString("ocrResult"))}")
                if(m.optString("reason")!in listOf("", "none", "unknown"))note("系统拒绝原因：${when(m.optString("reason")){"SWITCH_DISABLED"->"系统总开关关闭";"SCREEN_INFO_NOT_CONSENTED"->"尚未同意使用屏幕信息";"ALREADY_COLLECTING"->"正在处理其他记忆";"SCREEN_OFF"->"屏幕已关闭";else->"系统运行条件不满足"}}")
                note("规则补齐和系统接受请求都无法确认账单已保存。请以小布记忆中的实际账单为准。")
            }
            val failedFeatures = mutableSetOf<String>()
            report.optJSONArray("features")?.let{features->for(i in 0 until features.length()){
                val f=features.optJSONObject(i)?:continue;val title=TITLES[f.optString("name")]?:continue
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
            report.optJSONObject("network")?.let{n->note(if(n.optBoolean("enabled"))"选项解锁已开启" else "选项解锁已关闭");note(if(n.optInt("expanded")>0)"已触发系统应用分类扩展" else "尚未触发新增应用分类");note("联网规则由系统保存和执行。显示选项不会改动规则，关闭扩展也不会撤销你已设置的规则。")}
            report.optJSONObject("keyboardBlur")?.let{k->
                if (readback.keyboard.isNotEmpty()) {
                    note(readback.keyboard.joinToString("\n"))
                    note("收起键盘后重新点入普通输入框，再刷新运行状态。")
                }
                k.optJSONObject("style")?.let { config ->
                    val loaded = KeyboardControl.entries.filter { config.has(it.key) }
                    val missing = KeyboardControl.entries.filter { k.opt(it.readiness) == false }
                    note("输入法读到 ${loaded.size} 项自定义外观，亮色和暗色共用。")
                    if (missing.isNotEmpty())
                        note("以下接口未加载，相关设置保留。\n" + missing.joinToString("、") { it.item.title })
                    if (k.opt("popupReady") == false && loaded.any {
                            it == KeyboardControl.PRESSED || it == KeyboardControl.TEXT
                        }) note("字母放大气泡使用原厂配色。键面和按键文字单独生效。")
                    if (k.opt("expandedReady") == false) note("展开候选页的配色接口未加载。横向候选栏单独生效。")
                    if (loaded.isNotEmpty()) note("配置回读只核对保存值，外观效果请在已选应用的普通输入框查看。")
                }
                val selected = k.optInt("selectedCount")
                note(when {
                    !k.optBoolean("enabled") -> "质感模糊适配已关闭"
                    selected == 0 -> "已开启扩展，但尚未选择应用。请在「小布输入法」中打开「选择应用」，勾选后保存。"
                    else -> "所选应用的质感模糊适配已开启"
                })
                note("输入法读到 $selected 个已选应用")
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
        section("相关设置")
        row(group.page.title) { open(group.page) }
        if (group == RuntimeGroup.SYSTEM) row(Page.CAPTURE.title) { open(Page.CAPTURE) }
        hint("已加载表示适配入口可用，已触发表示系统调用过入口；最近一次结果不代表所有应用均兼容。仅在打开本页或刷新时查询。")
    }
    override fun onStart(){client.start();super.onStart()}
    override fun onStop(){client.stop();super.onStop()}
    private fun extractionState(value:String)=when(value){"SUCCESS"->"已取得结果";"VIEW_TREE_FAILED"->"无法读取页面控件";"RULE_FETCH_FAILED"->"缺少页面识别规则";"RULE_PRECONDITION_FAILED"->"页面条件不满足";"RULE_MATCH_FAILED"->"未匹配到账单字段";"SCREENSHOT_FAILED"->"无法获取页面图像";"BILL_EXTRACT_FAILED"->"未识别到支付成功与金额";else->"尚未观察"}
    companion object{
        private val TITLES=mapOf("Brightness.Init" to "初始亮度","Brightness.Running" to "亮度倍率","Duration.NativeTimeout" to "显示时长","Panoramic.AllDay" to "全天全景","SingleClick.Block" to "单击屏蔽","LowLight.Block" to "低光保持","AodSettings.AllDay" to "全天选项","Window.Capture" to "截图录屏","Window.AppList" to "小窗应用名单","Window.Layout" to "小窗数量与比例","Window.Corner" to "圆角","Window.ShadowFocused" to "聚焦阴影","Window.ShadowUnfocused" to "非聚焦阴影","Window.Split" to "分屏","Window.Launch" to "启动策略","Window.Caption" to "操作条","Window.Edge" to "贴边","Window.Status" to "状态查询")
        private val LAUNCH_TITLES=mapOf("LAUNCHER" to "桌面优先小窗","REMEMBER" to "贴边恢复","JUMP" to "应用跳转小窗","NOTIFICATION" to "通知小窗")
    }
}
