// SPDX-License-Identifier: AGPL-3.0-or-later
package com.op.aod.enhance.ui

import android.os.Bundle
import com.op.aod.enhance.data.AodConfig
import com.op.aod.enhance.data.AodConfigContract as C
import com.op.aod.enhance.data.AodConfigStore as Store
import io.github.oshin.windowcapture.*

internal class MainActivity : NativeSettingsActivity() {
    private var advanced = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        advanced = state?.getBoolean("advanced") ?: (focusItem == Item.ENTRY)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("advanced", advanced)
        super.onSaveInstanceState(outState)
    }

    override fun content() {
        val config = Store.config.value
        header(Page.AOD.title)
        deliveryNotice()
        section(Item.DURATION.group)
        row(Page.BRIGHTNESS.title, leading = icon(R.drawable.ic_sun)) { open(Page.BRIGHTNESS) }
        duration(config)
        hint("时长只作用于全景息屏的自动超时，解锁、来电与主动唤醒仍可结束显示。")
        section(Item.PANORAMA.group)
        row(Item.PANORAMA.title, "还需在系统息屏设置中选择「全天显示」。",
            item = Item.PANORAMA, checked = config.enablePanoramic) {
            update { it.copy(enablePanoramic = !config.enablePanoramic) }
        }
        row(Item.TAP.title, "双击行为由系统设置管理。",
            item = Item.TAP, checked = config.blockSingleClick) {
            update { it.copy(blockSingleClick = !config.blockSingleClick) }
        }
        row(Item.LOW_LIGHT.title, "在极暗环境下保留显示，仍遵循时长设置。",
            item = Item.LOW_LIGHT, checked = config.blockLowLightHide) {
            update { it.copy(blockLowLightHide = !config.blockLowLightHide) }
        }
        section(Item.ENTRY.group)
        row("单独显示设置入口", value = if (advanced) "收起" else "展开",
            arrow = if (advanced) R.drawable.ic_up else R.drawable.ic_down) {
            advanced = !advanced
            refreshPage()
        }
        if (advanced) {
            if (config.enablePanoramic) {
                note("全天全景已包含设置入口，之前的独立选择会保留。", Item.ENTRY)
            } else {
                row(Item.ENTRY.title, "只显示系统选项，不改变自动息屏时长。",
                    item = Item.ENTRY, checked = config.enableSettingsSupport) {
                    update { it.copy(enableSettingsSupport = !config.enableSettingsSupport) }
                }
            }
        }
        section(Item.SYNC.group)
        syncStatus()
        statusLink("aod")
        action("恢复息屏系统默认", color = getColor(R.color.destructive)) {
            Sheet(this, "恢复息屏系统默认").confirm("亮度和时长跟随系统，关闭息屏增强。其他分类设置会保留。", "恢复") {
                update { AodConfig() }
            }
        }
        hint("只重置本模块的息屏设置。")
    }

    private fun duration(config: AodConfig) {
        val mode = config.aodDurationMode
        val minutes = config.aodDurationCustomMinutes
        val labels = (C.DURATION_MODE_SYSTEM..C.DURATION_MODE_CUSTOM).map(::durationLabel)
        val custom = mode == C.DURATION_MODE_CUSTOM
        row(Item.DURATION.title, value = if (custom) "$minutes 分钟" else durationLabel(mode),
            item = Item.DURATION, leading = icon(R.drawable.ic_clock)) {
            Sheet(this, Item.DURATION.title).choices(labels, mode) { index ->
                if (index == C.DURATION_MODE_CUSTOM) customMinutes(minutes)
                else update { it.copy(aodDurationMode = index) }
            }
        }
        if (custom) {
            row(Item.MINUTES.title, value = "$minutes 分钟", item = Item.MINUTES) { customMinutes(minutes) }
        }
    }

    private fun customMinutes(minutes: Int) {
        Sheet(this, Item.MINUTES.title).number(Item.MINUTES, EditRange.MINUTES, minutes.toFloat()) { value ->
            if (value != null) update {
                it.copy(aodDurationMode = C.DURATION_MODE_CUSTOM, aodDurationCustomMinutes = value.toInt())
            }
        }
    }
}

internal fun durationLabel(mode: Int) = when (mode) {
    C.DURATION_MODE_30_SECONDS -> "30 秒"
    C.DURATION_MODE_1_MINUTE -> "1 分钟"
    C.DURATION_MODE_5_MINUTES -> "5 分钟"
    C.DURATION_MODE_10_MINUTES -> "10 分钟"
    C.DURATION_MODE_30_MINUTES -> "30 分钟"
    C.DURATION_MODE_60_MINUTES -> "60 分钟"
    C.DURATION_MODE_ALWAYS -> "始终显示"
    C.DURATION_MODE_CUSTOM -> "自定义"
    else -> "跟随系统"
}
