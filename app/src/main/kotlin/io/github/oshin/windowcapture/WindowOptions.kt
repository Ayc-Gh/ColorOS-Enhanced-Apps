// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

/** Keep reset scope, page summaries and comparisons aligned with the original preference keys. */
internal object WindowOptions {
    data class Option(val key: String, val range: EditRange? = null) {
        fun describe(value: Any?): String {
            if (range == null) return if (value == true) "开启" else "关闭"
            return range.display((value as? Number)?.toFloat()?.takeIf { it.isFinite() && it >= 0 })
        }
    }

    val options = linkedMapOf(
        Item.FREE to Option(Config.UNLOCK),
        Item.SPLIT to Option(Config.SPLIT),
        Item.MULTI to Option(Config.MULTI),
        Item.COUNT to Option(Config.COUNT, EditRange.COUNT),
        Item.RATIO to Option(Config.RATIO, EditRange.RATIO),
        Item.CORNER to Option(Config.CORNER, EditRange.CORNER),
        Item.FOCUS to Option(Config.SHADOW_FOCUS, EditRange.SHADOW),
        Item.BLUR to Option(Config.SHADOW_BLUR, EditRange.UNFOCUSED),
        Item.BOTTOM to Option(Config.HIDE_BOTTOM),
        Item.TOP to Option(Config.HIDE_TOP),
        Item.JUMP to Option(Config.JUMP),
        Item.NOTIFICATION to Option(Config.NOTIFICATION),
        Item.LAUNCHER to Option(Config.LAUNCHER),
        Item.EXCLUDE to Option(Config.EXCLUDE_SYSTEM),
        Item.EDGE_COUNT to Option(Config.EDGE_COUNT, EditRange.EDGE),
        Item.REMEMBER to Option(Config.REMEMBER),
        Item.FOREGROUND to Option(Config.FOREGROUND),
    )

    fun summary(page: Page, values: Map<String, *>): String {
        val active = HostConfiguration.windowSnapshot(values)
        val count = options.count { (item, option) ->
            item.page == page && if (option.range == null) active[option.key] == true else option.key in active
        }
        return if (count == 0) "默认" else "已调整 $count 项"
    }

    fun differences(saved: Map<String, *>, running: Map<String, *>): List<String> {
        val left = HostConfiguration.windowSnapshot(saved)
        val right = HostConfiguration.windowSnapshot(running)
        return options.mapNotNull { (item, option) ->
            val a = left[option.key]
            val b = right[option.key]
            if (a == b) null
            else "${item.title}　已保存 ${option.describe(a)}，框架 ${option.describe(b)}"
        }
    }
}
