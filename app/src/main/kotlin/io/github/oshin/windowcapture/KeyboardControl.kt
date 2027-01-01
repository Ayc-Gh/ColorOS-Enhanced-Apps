// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import io.github.oshin.windowcapture.KeyboardStyle.Option
import java.util.Locale

/** The editor, search results and runtime comparison all use the same controls. */
internal enum class KeyboardControl(val item: Item, val option: Option, val range: EditRange? = null) {
    BLUR(Item.RADIUS, Option.BLUR, EditRange.RADIUS),
    MATERIAL(Item.MATERIAL, Option.MATERIAL, EditRange.MATERIAL),
    OPACITY(Item.OPACITY, Option.OPACITY, EditRange.OPACITY),
    HIGHLIGHT(Item.HIGHLIGHT, Option.HIGHLIGHT, EditRange.HIGHLIGHT),
    SHADOW(Item.KEY_SHADOW, Option.SHADOW, EditRange.KEY_SHADOW),
    BASE(Item.KEYBOARD_BASE, Option.BASE),
    KEY(Item.KEY_COLOR, Option.KEY),
    PRESSED(Item.KEY_PRESSED, Option.PRESSED),
    TEXT(Item.KEY_TEXT, Option.TEXT),
    ICON(Item.KEY_ICON, Option.ICON),
    PINYIN(Item.PINYIN, Option.PINYIN),
    CANDIDATE(Item.CANDIDATE, Option.CANDIDATE),
    FIRST(Item.FIRST_CANDIDATE, Option.FIRST),
    POPUP_BACKGROUND(Item.POPUP_BACKGROUND, Option.POPUP_BACKGROUND),
    POPUP_TEXT(Item.POPUP_TEXT, Option.POPUP_TEXT),
    POPUP_OPACITY(Item.POPUP_OPACITY, Option.POPUP_OPACITY, EditRange.POPUP_OPACITY);

    val key: String get() = option.key
    val readiness: String get() = when (this) {
        BLUR -> "radiusReady"
        BASE, MATERIAL -> "materialReady"
        KEY, OPACITY, PRESSED -> "keyReady"
        TEXT -> "textReady"
        ICON -> "iconReady"
        HIGHLIGHT -> "highlightReady"
        SHADOW -> "shadowReady"
        PINYIN -> "pinyinReady"
        CANDIDATE, FIRST -> "barReady"
        POPUP_BACKGROUND, POPUP_TEXT, POPUP_OPACITY -> "popupReady"
    }

    val defaultLabel: String get() = when (this) {
        POPUP_BACKGROUND -> "跟随按压颜色"
        POPUP_TEXT -> "跟随文字颜色"
        else -> "跟随系统"
    }

    fun display(value: Int) = when {
        value == KeyboardStyle.NATIVE -> defaultLabel
        range != null -> range.display(value.toFloat())
        else -> String.format(Locale.ROOT, "#%06X", value)
    }

    companion object {
        fun differences(saved: KeyboardStyle, read: KeyboardStyle) = entries.mapNotNull { c ->
            val left = saved.get(c.option)
            val right = read.get(c.option)
            if (left == right) null
            else "${c.item.title}已保存 ${c.display(left)}，输入法读到 ${c.display(right)}。"
        }
    }
}
