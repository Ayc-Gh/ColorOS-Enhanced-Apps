// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

internal class WindowSettingsActivity : SettingsScreen() {
    private val page by lazy {
        Page.entries.find { it.name == intent.getStringExtra("page") && it.parent == Page.WINDOWS }
            ?: Page.WINDOWS
    }

    override fun content() {
        header(page.title)
        when (page) {
            Page.APPEARANCE -> appearance()
            Page.PRIORITY -> priority()
            Page.EDGE -> edge()
            else -> windows()
        }
        if (page != Page.WINDOWS) {
            section("运行与恢复")
            statusLink("windows")
        }
        connectionHint("system")
    }

    private fun windows() {
        section(Item.FREE.group)
        setting(Item.FREE, Config.UNLOCK, "仍遵循系统小窗开关和设备管理规则。")
        setting(Item.SPLIT, Config.SPLIT, "具体显示效果取决于应用布局。")
        setting(Item.MULTI, Config.MULTI, "只调整小窗调用时的多窗口选项。")
        section(Item.COUNT.group)
        number(Item.COUNT, Config.COUNT, EditRange.COUNT)
        number(Item.RATIO, Config.RATIO, EditRange.RATIO)
        section("外观与行为")
        for (child in Page.entries.filter { it.parent == Page.WINDOWS }) row(child.title) { open(child) }
        section(Item.LOG.group)
        setting(Item.LOG, Config.LOG, "记录接口适配与首次生效事件。")
        statusLink("windows")
        section(gap = 14)
        action("恢复分屏与小窗默认设置", available = writable, color = getColor(R.color.destructive)) {
            Sheet(this, "恢复分屏与小窗默认设置").confirm(
                "将重置本分类的开关和数值。详细日志和其他功能会保留。", "恢复"
            ) { commit({ Config.WINDOW_KEYS.forEach { remove(it) } }) }
        }
        hint("升级后请重启手机。修改比例或外观后，重新打开目标应用。")
    }

    private fun appearance() {
        section(Item.CORNER.group)
        number(Item.CORNER, Config.CORNER, EditRange.CORNER)
        number(Item.FOCUS, Config.SHADOW_FOCUS, EditRange.SHADOW)
        number(Item.BLUR, Config.SHADOW_BLUR, EditRange.UNFOCUSED)
        section(Item.BOTTOM.group)
        setting(Item.BOTTOM, Config.HIDE_BOTTOM, "保留系统触摸区域。")
        setting(Item.TOP, Config.HIDE_TOP, "关闭后恢复原有控制视图。")
        hint("修改外观后，重新打开目标应用。")
    }

    private fun priority() {
        section(Item.JUMP.group)
        setting(Item.JUMP, Config.JUMP, "同一应用内的页面跳转保持原样。")
        setting(Item.NOTIFICATION, Config.NOTIFICATION)
        setting(Item.LAUNCHER, Config.LAUNCHER)
        section(Item.EXCLUDE.group)
        setting(Item.EXCLUDE, Config.EXCLUDE_SYSTEM, "桌面和系统界面始终保持原有行为。")
    }

    private fun edge() {
        section(Item.EDGE_COUNT.group)
        number(Item.EDGE_COUNT, Config.EDGE_COUNT, EditRange.EDGE)
        setting(Item.REMEMBER, Config.REMEMBER, "重开时恢复为小窗。")
        setting(Item.FOREGROUND, Config.FOREGROUND, "部分应用仍可能主动暂停。")
        hint("降低上限后，已有贴边小窗可以保留，展开或关闭后按新上限管理。")
    }

    private fun number(item: Item, key: String, range: EditRange) {
        val value = (values[key] as? Number)?.toFloat()?.takeIf { it.isFinite() && it >= 0 }
        row(item.title, value = if (prefs != null) range.display(value) else "",
            item = item, available = writable) {
            Sheet(this, item.title).number(item, range, value) { new ->
                commit({
                    when {
                        new == null -> remove(key)
                        key == Config.RATIO -> putFloat(key, new)
                        else -> putInt(key, new.toInt())
                    }
                })
            }
        }
    }
}
