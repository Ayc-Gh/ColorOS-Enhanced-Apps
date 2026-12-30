// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SettingsReadbackTest {
    private fun ready(host: String = "android") = JSONObject().put("host", host)
        .put("adapter", JSONObject().put("state", "ready").put("enabled", true))
    private fun framework(values: Map<String, Any>, stopped: Boolean = false) = ready()
        .put("windowSettings", JSONObject(HostConfiguration.windowSnapshot(values)))
        .put("captureStopped", stopped)

    private fun overview(review: SettingsReadback) = ReportSummary.overview(
        listOf(ReportSummary.Check("ready", configurationWarning = review.warning)),
        1, "details", old = false, child = false)

    @Test fun allOriginalWindowKeysHaveExactlyOneDisplayControl() {
        val keys = WindowOptions.options.values.map { it.key }
        assertEquals(17, keys.size)
        assertEquals(Config.WINDOW_KEYS.toSet(), keys.toSet())
        assertFalse(keys.contains(Config.CAPTURE))
        assertFalse(keys.contains(Config.LOG))
        for ((item, option) in WindowOptions.options) {
            val value: Any = if (option.range != null) option.range.start else true
            val saved = mapOf(option.key to value)
            val delta = WindowOptions.differences(saved, emptyMap<String, Any>())
            assertEquals(1, delta.size)
            assertTrue(delta.single().startsWith(item.title))
            assertEquals("已调整 1 项", WindowOptions.summary(item.page, saved))
        }
    }

    @Test fun normalizedNumbersAndDisabledBooleansDoNotCreatePhantomChanges() {
        val local = mapOf(Config.RATIO to 1.875f, Config.HIDE_TOP to false, Config.COUNT to -1)
        val host = framework(mapOf(Config.RATIO to 1.875))
        val result = SettingsReadback.compare(host, local)
        assertTrue(result.windows.isEmpty())
        assertTrue(overview(result).ready)
        assertEquals("默认", WindowOptions.summary(Page.APPEARANCE, local))
    }

    @Test fun windowDetailsNameBothValuesAndPreserveZeroOverrides() {
        val host = framework(mapOf(Config.COUNT to 2, Config.RATIO to 1.25))
        val local = mapOf(Config.COUNT to 3, Config.RATIO to 1.875f, Config.CORNER to 0, Config.LOG to true)
        val review = SettingsReadback.compare(host, local)
        assertFalse(overview(review).ready)
        assertEquals(3, review.windows.size)
        assertTrue(review.windows.any { it.contains("3 个") && it.contains("2 个") })
        assertTrue(review.windows.any { it.contains("1.875") && it.contains("1.25") })
        assertTrue(review.windows.any { it.contains("0 px") && it.contains("跟随系统") })
    }

    @Test fun frameworkHasPriorityWhenStopIsPending() {
        val old = framework(mapOf(Config.CAPTURE to true), stopped = false)
        val review = SettingsReadback.compare(old, mapOf(Config.CAPTURE to false, Config.UNLOCK to true))
        assertTrue(overview(review).text.contains("请勿投屏"))
        assertEquals(1, review.windows.size)
        assertTrue(overview(SettingsReadback.compare(old.put("captureStopped", true),
            mapOf(Config.CAPTURE to false))).text.contains("已停用"))
    }

    @Test fun aStoppedSwitchStaysSeparateFromWindowSettings() {
        val stopped = framework(mapOf(Config.CAPTURE to false), stopped = true)
        val mismatch = SettingsReadback.compare(stopped, mapOf(Config.CAPTURE to true))
        assertFalse(overview(mismatch).ready)
        assertTrue(mismatch.windows.isEmpty())
        assertTrue(overview(SettingsReadback.compare(stopped, mapOf(Config.CAPTURE to false))).ready)
    }

    @Test fun missingOrInvalidReadingsAreNotDisplayedAsOff() {
        for (raw in listOf(JSONObject(), JSONObject().put(Config.CAPTURE, "false"))) {
            val host = ready().put("windowSettings", raw)
            assertFalse(overview(SettingsReadback.compare(host, mapOf(Config.CAPTURE to false))).ready)
        }
        val ime = ready(KeyboardBlurPolicy.HOST)
        ime.getJSONObject("adapter").remove("enabled")
        assertFalse(overview(SettingsReadback.compare(ime, mapOf(Config.KEYBOARD_BLUR_ENABLED to false))).ready)
    }

    @Test fun compareOnlyTheImeCountAndRadiusWithoutReturningAppNames() {
        val saved = mapOf(Config.KEYBOARD_BLUR_ENABLED to true,
            Config.KEYBOARD_BLUR_PACKAGES to setOf("test.one", "test.two"), Config.KEYBOARD_BLUR_RADIUS to 170)
        val ime = ready(KeyboardBlurPolicy.HOST)
            .put("keyboardBlur", JSONObject().put("selectedCount", 1).put("radiusPx", 210))
        val review = SettingsReadback.compare(ime, saved)
        assertFalse(overview(review).ready)
        assertEquals(2, review.keyboard.size)
        assertFalse(review.toString().contains("test.one"))
        assertTrue(review.keyboard.any { it.contains("170 px") && it.contains("210 px") })
        ime.getJSONObject("keyboardBlur").put("selectedCount", 2).put("radiusPx", 170)
        assertTrue(overview(SettingsReadback.compare(ime, saved)).ready)
    }

    @Test fun unavailableConfigurationDoesNotFabricateSettings() {
        val host = ready(AimemoryPolicy.HOST)
        assertFalse(SettingsReadback.compare(host, null).toggleMismatch)
        assertFalse(SettingsReadback.compare(host.put("configurationRead", "failed"),
            mapOf(Config.AIMEMORY_WECHAT_BILL to false)).toggleMismatch)
    }

    @Test fun statusDetectsStaleSwitchAndCachedMenuIndependently() {
        for (host in listOf(AirGesturePolicy.PACKAGE, NetworkPolicy.HOST, AimemoryPolicy.HOST, KeyboardBlurPolicy.HOST)) {
            val mismatch = SettingsReadback.compare(ready(host), mapOf(HostConfiguration.toggleKey(host) to false))
            assertTrue(mismatch.toggleMismatch)
            assertFalse(overview(mismatch).ready)
        }
        val host = ready(AirGesturePolicy.PACKAGE).put("gesture", JSONObject().put("menuMayBeCached", true))
        val cache = SettingsReadback.compare(host, mapOf(Config.AIR_GESTURE to true))
        assertFalse(cache.toggleMismatch)
        assertFalse(overview(cache).ready)
    }
}
