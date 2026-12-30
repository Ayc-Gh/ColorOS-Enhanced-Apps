// SPDX-License-Identifier: AGPL-3.0-or-later
package com.op.aod.enhance.ui

import com.op.aod.enhance.data.AodConfigStore
import io.github.oshin.windowcapture.*

internal class BrightnessActivity : NativeSettingsActivity() {
    override fun content() {
        val c = AodConfigStore.config.value
        header(Page.BRIGHTNESS.title)
        deliveryNotice()
        section(Item.DARK.group)
        level(Item.DARK, c.initDark.toFloat(), c.useSystemInitDark) { value ->
            update { it.copy(useSystemInitDark = value == null, initDark = value?.toInt() ?: it.initDark) }
        }
        level(Item.LIGHT, c.initBright.toFloat(), c.useSystemInitBright) { value ->
            update { it.copy(useSystemInitBright = value == null, initBright = value?.toInt() ?: it.initBright) }
        }
        hint("下一次息屏时应用。每一项都可单独恢复为跟随系统。")
        section(Item.MULTIPLIER.group)
        level(Item.MULTIPLIER, c.runningMultiplier, c.useSystemRunningMultiplier) { value ->
            update { it.copy(useSystemRunningMultiplier = value == null, runningMultiplier = value ?: it.runningMultiplier) }
        }
        hint("倍率只影响运行中的自动亮度。")
        section("运行与恢复")
        statusLink("aod")
        hint("三项亮度设置分别保存。跟随系统时会保留之前填写的自定义值。")
    }

    private fun level(item: Item, retained: Float, follow: Boolean, change: (Float?) -> Unit) {
        val range = if (item == Item.MULTIPLIER) EditRange.MULTIPLIER else EditRange.LEVEL
        val active = retained.takeUnless { follow }
        row(item.title, value = range.display(active), item = item) {
            Sheet(this, item.title).number(item, range, active, retained, change)
        }
    }
}
