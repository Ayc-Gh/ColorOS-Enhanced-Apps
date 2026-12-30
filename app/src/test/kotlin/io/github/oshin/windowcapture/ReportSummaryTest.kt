// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import io.github.oshin.windowcapture.ReportSummary.Check
import org.junit.Assert.*
import org.junit.Test

class ReportSummaryTest {
    private val ready = Check("ready")
    private fun report(vararg replies: Check, expected: Int = 1, old: Boolean = false, child: Boolean = false) =
        ReportSummary.overview(replies.toList(), expected, "打开系统设置", old, child)

    @Test fun aReplyMustFinishLoading() {
        assertFalse(report().ready)
        for (state in listOf(null, "loading", "other", "failed", "unsupported")) {
            assertFalse(report(Check(state)).ready)
        }
        assertTrue(report(ready).ready)
    }

    @Test fun staleOrChildRepliesCannotConfirmTheMainProcess() {
        assertFalse(report(ready, old = true).ready)
        assertFalse(report(ready, child = true).ready)
    }

    @Test fun bothAmbientHostsMustReply() {
        val ui = Check("ready", features = List(6) { "loaded" })
        val settings = Check("ready", features = listOf("loaded"))
        assertEquals("已收到 1 / 2 份报告", report(ui, expected = 2).text)
        assertTrue(report(ui, settings, expected = 2).ready)
        assertFalse(report(ui, Check("failed"), expected = 2).ready)
    }

    @Test fun aReadFailureIsNotAnEnabledOrDisabledSetting() {
        val result = report(ready.copy(configurationFailed = true))
        assertFalse(result.ready)
        assertEquals("宿主读取配置失败", result.text)
    }

    @Test fun incompleteChecksNeverGetAGreenMark() {
        for (states in listOf(emptyList(), listOf(""), listOf("loading"), listOf("loaded", "partial"))) {
            assertFalse(report(Check("ready", features = states)).ready)
        }
        val result = report(Check("ready", features = listOf("loaded", "unavailable", "failed")))
        assertEquals("有 2 项未完整加载", result.text)
    }

    @Test fun optionalKeyboardRadiusIsReportedSeparately() {
        val result = report(ready.copy(radiusUnavailable = true))
        assertFalse(result.ready)
        assertTrue(result.text.contains("半径"))
    }

    @Test fun turningOffMemoryDoesNotReportStaleRepairsAsCurrent() {
        val label = ReportSummary.memory(false, "adapted", 8)
        assertTrue(label.contains("已关闭"))
        assertFalse(label.contains("8"))
    }

    @Test fun memoryDescribesRulesWithoutClaimingRecordsWereSaved() {
        for (mode in listOf("adapted", "mixed")) {
            val label = ReportSummary.memory(true, mode, 8)
            assertTrue(label.contains("8 项"))
            assertTrue(label.contains("规则"))
            assertFalse(label.contains("成功"))
            assertFalse(ReportSummary.memory(true, mode, 0).contains("已补齐"))
        }
        assertTrue(ReportSummary.memory(true, "native", 0).contains("已有"))
        assertTrue(ReportSummary.memory(true, "ready", 0).contains("尚未读取"))
    }

    @Test fun memoryCanStillBeFoundUsingThePreviousLabel() {
        assertEquals(Item.BILL, Catalog.search("支持微信自动记账").first().item)
    }
}
