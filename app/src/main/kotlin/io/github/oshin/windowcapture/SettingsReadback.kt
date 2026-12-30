// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import org.json.JSONObject

/** Compare only the reported, non-personal values. Never send or display an IME app list. */
internal data class SettingsReadback(
    val warning: String? = null,
    val windows: List<String> = emptyList(),
    val keyboard: List<String> = emptyList(),
    val toggleMismatch: Boolean = false,
) {
    companion object {
        fun compare(report: JSONObject, saved: Map<String, *>?): SettingsReadback {
            val host = report.optString("host")
            val adapter = report.optJSONObject("adapter")
            if (adapter?.optString("state") != "ready" || report.optString("configurationRead") == "failed")
                return SettingsReadback()
            if (host == "android") return framework(report, saved)
            val key = HostConfiguration.toggleKey(host) ?: return SettingsReadback()
            val enabled = adapter.opt("enabled") as? Boolean
                ?: return SettingsReadback("尚未取得开关读数")
            if (saved != null && (saved[key] == true) != enabled)
                return SettingsReadback("开关与已保存的设置不一致", toggleMismatch = true)
            if (report.optJSONObject("gesture")?.optBoolean("menuMayBeCached") == true)
                return SettingsReadback("手势菜单可能仍在使用旧设置")
            if (host == KeyboardBlurPolicy.HOST && saved != null) {
                val ime = report.optJSONObject("keyboardBlur") ?: return SettingsReadback("尚未取得输入法读数")
                val storedCount = (saved[Config.KEYBOARD_BLUR_PACKAGES] as? Set<*>)?.size ?: 0
                val readCount = ime.optInt("selectedCount", -1)
                val snapshot = ime.optJSONObject("style")
                val expected = KeyboardStyle.from(saved)
                val active = snapshot?.let { json ->
                    KeyboardStyle.from(json.keys().asSequence().associateWith { json.opt(it) })
                }
                val differences = buildList {
                    if (readCount >= 0 && readCount != storedCount)
                        add("应用名单已选 $storedCount 个，输入法读到 $readCount 个。")
                    if (active != null) addAll(KeyboardControl.differences(expected, active))
                    else {
                        // Older diagnostics used zero for the native radius and had no style map.
                        val readRadius = ime.optInt("radiusPx", -1)
                        val storedRadius = expected.or(KeyboardStyle.Option.BLUR, 0)
                        if (readRadius >= 0 && storedRadius != readRadius)
                            add("模糊半径已保存 ${radius(storedRadius)}，输入法读到 ${radius(readRadius)}。")
                    }
                }
                if (differences.isNotEmpty()) return SettingsReadback("输入法仍在使用其他设置", keyboard = differences)
                if (enabled && KeyboardControl.entries.any {
                        expected.has(it.option) && (ime.opt(it.readiness) == false ||
                            it.readiness == "barReady" && ime.opt("expandedReady") == false)
                    }) return SettingsReadback("部分键盘外观接口不可用")
            }
            return SettingsReadback()
        }

        private fun radius(px: Int) = if (px == 0) "系统默认" else "$px px"

        private fun framework(report: JSONObject, saved: Map<String, *>?): SettingsReadback {
            val snapshot = report.optJSONObject("windowSettings")
                ?: return SettingsReadback("尚未取得框架配置")
            val capture = snapshot.opt(Config.CAPTURE) as? Boolean
                ?: return SettingsReadback("尚未取得框架开关读数")
            if (saved == null) return SettingsReadback()
            val running = snapshot.keys().asSequence().associateWith { snapshot.opt(it) }
            val changes = WindowOptions.differences(saved, running)
            val stopped = report.optBoolean("captureStopped")
            val requested = saved[Config.CAPTURE] == true
            val warning = when {
                stopped && requested -> "截图与录屏已停用，重新开启需重启"
                !stopped && capture && !requested -> "截图与录屏关闭尚未确认，请勿投屏"
                stopped && capture -> "已停用，框架仍有旧配置"
                !stopped && capture != requested -> "截图与录屏开关尚未同步"
                changes.isNotEmpty() -> "分屏与小窗有 ${changes.size} 项未同步"
                else -> null
            }
            return SettingsReadback(warning, windows = changes)
        }
    }
}
