// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

/** A reply confirms contact. The host must also report that its checks finished. */
internal data class ReportSummary(val text: String, val ready: Boolean = false) {
    data class Check(
        val adapter: String?,
        val configurationFailed: Boolean = false,
        // An empty list means the host should report individual features but hasn't yet.
        val features: List<String>? = null,
        val radiusUnavailable: Boolean = false,
        val configurationWarning: String? = null,
    )

    companion object {
        fun overview(replies: List<Check>, expected: Int, help: String,
                     old: Boolean, child: Boolean): ReportSummary {
            if (old) return ReportSummary("仍在运行更新前的版本")
            if (child) return ReportSummary("尚未收到主进程报告")
            if (replies.isEmpty()) return ReportSummary("未收到回复 · $help")
            if (replies.any { it.adapter == "failed" || it.adapter == "unsupported" })
                return ReportSummary("当前适配未启用")
            if (replies.any { it.configurationFailed }) return ReportSummary("宿主读取配置失败")
            if (replies.size != expected) return ReportSummary("已收到 ${replies.size} / $expected 份报告")
            if (replies.any { it.adapter == "loading" }) return ReportSummary("正在核对接口")
            if (replies.any { it.adapter != "ready" || it.features?.isEmpty() == true })
                return ReportSummary("尚未确认接口状态")
            replies.firstNotNullOfOrNull { it.configurationWarning }?.let { return ReportSummary(it) }
            if (replies.any { it.radiusUnavailable }) return ReportSummary("模糊半径暂不可用")
            val states = replies.flatMap { it.features.orEmpty() }
            val missing = states.count { it == "failed" || it == "unavailable" || it == "partial" }
            if (missing > 0) return ReportSummary("有 $missing 项未完整加载")
            if (states.any { it != "loaded" }) return ReportSummary("尚未确认接口状态")
            return ReportSummary("已收到进程报告", ready = true)
        }

        fun memory(enabled: Boolean, rules: String, repaired: Int): String {
            if (!enabled) return "微信记账增强已关闭，沿用系统规则。"
            return when {
                rules == "native" -> "系统已有微信页面规则，已保留原配置。"
                rules == "mixed" && repaired > 0 -> "保留原有微信页面规则，已补齐 $repaired 项。"
                rules == "adapted" && repaired > 0 -> "已补齐 $repaired 项微信页面规则。"
                rules == "ready" || rules == "loading" -> "尚未读取系统列表，请重新打开自动记账页面后刷新。"
                else -> "尚未确认可补齐的微信页面规则，沿用系统处理。"
            }
        }
    }
}
