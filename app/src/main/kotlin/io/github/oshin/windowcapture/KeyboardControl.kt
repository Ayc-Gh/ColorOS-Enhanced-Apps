// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import io.github.oshin.windowcapture.KeyboardStyle.Option
import java.util.Locale

/** The editor, search results and runtime comparison all use the same thirteen controls. */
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
    FIRST(Item.FIRST_CANDIDATE, Option.FIRST);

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
    }

    fun display(value: Int) = when {
        value == KeyboardStyle.NATIVE -> "跟随系统"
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
