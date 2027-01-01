// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KeyboardControlTest {
    @Test fun eachSettingHasOneSearchResultAndOneStorageKey() {
        assertEquals(16, KeyboardControl.entries.size)
        assertEquals(10, KeyboardControl.entries.count { it.option.color() })
        assertEquals(KeyboardStyle.Option.values().toSet(), KeyboardControl.entries.map { it.option }.toSet())
        for (c in KeyboardControl.entries) {
            assertEquals(c.item, Catalog.search(c.item.title).first().item)
            assertEquals(c.option.color(), c.range == null)
            assertEquals(when (c) {
                KeyboardControl.POPUP_BACKGROUND -> "跟随按压颜色"
                KeyboardControl.POPUP_TEXT -> "跟随文字颜色"
                else -> "跟随系统"
            }, c.display(-1))
            if (c.range != null) assertEquals(c.option.max, c.range.max.toInt())
            else {
                assertEquals("#000000", c.display(0))
                assertEquals("#FFFFFF", c.display(0xffffff))
                assertEquals("#0000A0", c.display(0xa0))
            }
        }
        assertEquals(Item.RADIUS, Catalog.search("模糊半径").first().item)
        assertEquals(10, Catalog.search("调色盘").size)
        val popups = setOf(Item.POPUP_BACKGROUND, Item.POPUP_TEXT, Item.POPUP_OPACITY)
        for (query in listOf("按键气泡", "弹出气泡", "放大预览", "显示26键按键气泡")) {
            assertEquals(popups, Catalog.search(query).map { it.item }.toSet())
        }
        assertEquals("0%", KeyboardControl.POPUP_OPACITY.display(0))
        assertEquals("100%", KeyboardControl.POPUP_OPACITY.display(100))
    }

    private fun report(snapshot: Map<String, Int>, missing: String? = null): JSONObject {
        val values = JSONObject().put("style", JSONObject(snapshot)).put("selectedCount", 0)
        if (missing != null) values.put(missing, false)
        return JSONObject().put("host", KeyboardBlurPolicy.HOST).put("keyboardBlur", values)
            .put("adapter", JSONObject().put("state", "ready").put("enabled", true))
    }

    @Test fun allAppearanceSettingsAreComparedSeparately() {
        val saved = KeyboardControl.entries.associate { it.key to it.option.max }
        val config = saved + mapOf(Config.KEYBOARD_BLUR_ENABLED to true, "unrelated" to 17)
        assertNull(SettingsReadback.compare(report(saved), config).warning)
        for (field in KeyboardControl.entries) {
            val check = SettingsReadback.compare(report(saved - field.key), config)
            assertNotNull(check.warning)
            assertEquals(1, check.keyboard.size)
            assertTrue(check.keyboard.single().contains(field.item.title))
            assertFalse(check.keyboard.single().contains("unrelated"))
            assertNotNull(SettingsReadback.compare(report(saved, field.readiness), config).warning)
        }
    }

    @Test fun popupReadinessIsIndependentOfKeysAndCandidates() {
        for (c in listOf(KeyboardControl.POPUP_BACKGROUND, KeyboardControl.POPUP_TEXT, KeyboardControl.POPUP_OPACITY)) {
            val saved = mapOf(c.key to 0)
            val config = saved + (Config.KEYBOARD_BLUR_ENABLED to true)
            assertEquals("popupReady", c.readiness)
            for (missing in listOf("keyReady", "textReady", "barReady", "expandedReady"))
                assertNull(SettingsReadback.compare(report(saved, missing), config).warning)
            assertNotNull(SettingsReadback.compare(report(saved, "popupReady"), config).warning)
            val disabled = report(saved, "popupReady")
            disabled.getJSONObject("adapter").put("enabled", false)
            assertNull(SettingsReadback.compare(disabled, config + (Config.KEYBOARD_BLUR_ENABLED to false)).warning)
        }
    }

    @Test fun missingOptionalPartDoesNotInvalidateOtherChoices() {
        val saved = mapOf(KeyboardControl.BLUR.key to 165)
        val config = saved + (Config.KEYBOARD_BLUR_ENABLED to true)
        assertNull(SettingsReadback.compare(report(saved, "iconReady"), config).warning)
        assertTrue(SettingsReadback.compare(report(saved, "radiusReady"), config).warning != null)
    }
}
