// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.os.Bundle
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import com.op.aod.enhance.data.RuntimeProtocol
import com.op.aod.enhance.data.RuntimeStatusClient
import kotlinx.coroutines.launch

internal enum class RuntimeGroup(val id: String, val label: String, val page: Page, val hosts: List<String>,
                                 val help: String) {
    SYSTEM("windows", "系统框架", Page.WINDOWS, RuntimeProtocol.windowHosts, "分屏、小窗、截图与录屏"),
    AOD("aod", "息屏显示", Page.AOD, RuntimeProtocol.hosts, "系统界面与息屏设置"),
    GESTURE("gesture", "手势体感", Page.GESTURE, listOf(AirGesturePolicy.PACKAGE), "打开手势体感后刷新"),
    MEMORY("memory", "小布记忆", Page.MEMORY, listOf(AimemoryPolicy.HOST), "打开自动记账后刷新"),
    KEYBOARD("keyboard", "小布输入法", Page.KEYBOARD, listOf(KeyboardBlurPolicy.HOST), "请先唤出小布输入法"),
    NETWORK("network", "流量管理", Page.NETWORK, listOf(NetworkPolicy.HOST), "打开流量管理后刷新")
}

/** The service connection and the host reports are independent. No reply is never a success. */
internal class OverviewActivity : SettingsScreen() {
    private val client by lazy { RuntimeStatusClient(this, RuntimeGroup.entries.flatMap { it.hosts }.distinct()) }
    private val installedAt by lazy { packageManager.getPackageInfo(packageName, 0).lastUpdateTime }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        jobs.launch { client.reports.collect { refreshPage() } }
        jobs.launch { client.message.collect { refreshPage() } }
    }

    override fun onStart() {
        client.start()
        super.onStart()
    }

    override fun onStop() {
        client.stop()
        super.onStop()
    }

    private fun marker(good: Boolean?, resource: Int = when (good) {
        true -> R.drawable.ic_check
        false -> R.drawable.ic_clock
        null -> R.drawable.ic_about
    }) = icon(resource, when (good) {
        true -> getColor(R.color.good)
        false -> getColor(R.color.caution)
        null -> accent
    }).apply {
        val tint = imageTintList!!.defaultColor
        background = rounded(ColorUtils.setAlphaComponent(tint, 29), 15)
        pad(6, 6)
        layoutParams = params(dp(29), dp(29))
    }

    override fun content() {
        header(Page.STATUS.title, refresh = { client.refresh(); refreshPage() })
        section("配置服务")
        val connected = prefs != null
        val service = SettingsBridge.status
        row(if (connected) "LSPosed 已连接" else "LSPosed 未连接",
            if (connected) service.substringBefore('\n').removePrefix("配置服务已连接 ") else "请确认模块已启用并检查作用域。",
            leading = marker(connected)) { explain("配置服务与作用域", service) }
        section("系统")
        for (group in RuntimeGroup.entries) {
            if (group == RuntimeGroup.MEMORY) section("应用与服务")
            host(group)
        }
        row(Page.SOUND.title, SoundController.state(this), leading = marker(null)) { open(Page.SOUND) }
        hint(client.message.value + "。配置连接和进程回复只用于核对加载情况，实际效果请在对应应用中确认。")
    }

    private fun host(group: RuntimeGroup) {
        val received = group.hosts.mapNotNull { client.reports.value[it] }
        val old = received.any { report ->
            report.optInt("code") != BuildConfig.VERSION_CODE ||
                (group == RuntimeGroup.KEYBOARD && KeyboardBlurPolicy.needsRestartAfterUpdate(
                    report.optJSONObject("keyboardBlur")?.optString("loadedModuleApk"), applicationInfo.sourceDir,
                    report.optLong("startedAt"), installedAt, SystemClock.elapsedRealtime(), System.currentTimeMillis()))
        }
        val child = received.any {
            group == RuntimeGroup.AOD && it.optString("process", it.optString("host")) != it.optString("host")
        }
        val replies = received.map { report ->
            val features = if (group == RuntimeGroup.SYSTEM || group == RuntimeGroup.AOD) {
                val list = report.optJSONArray("features")
                if (list == null) emptyList()
                else List(list.length()) { list.optJSONObject(it)?.optString("state").orEmpty() }
            } else null
            ReportSummary.Check(
                adapter = report.optJSONObject("adapter")?.optString("state"),
                configurationFailed = report.optString("configurationRead") == "failed",
                configurationWarning = SettingsReadback.compare(report, if (prefs != null) values else null).warning,
                features = features,
                radiusUnavailable = group == RuntimeGroup.KEYBOARD &&
                    report.optJSONObject("keyboardBlur")?.optBoolean("radiusReady", true) == false,
            )
        }
        val summary = ReportSummary.overview(replies, group.hosts.size, group.help, old, child)
        row(group.label, summary.text, leading = marker(summary.ready)) { runtime(group.id) }
    }
}
