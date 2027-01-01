// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.View

internal class KeyboardBlurSettingsActivity : SettingsScreen() {
    override fun content() {
        header(Page.KEYBOARD.title)
        section(Item.KEYBOARD.group)
        setting(Item.KEYBOARD, Config.KEYBOARD_BLUR_ENABLED,
            "适用于已选应用的普通文本框。选中 Chrome 后也支持地址栏和网页文本框。")
        val count = (values[Config.KEYBOARD_BLUR_PACKAGES] as? Set<*>)?.size ?: 0
        row(Item.APPS.title, value = if (prefs != null) "已选 $count 个" else "",
            item = Item.APPS, available = writable) { startActivity(Intent(this, AppPickerActivity::class.java)) }
        if (count > 0 && Config.KEYBOARD_BLUR_IDENTITIES !in values) {
            hint("旧名单尚未记录应用身份。请打开「选择应用」，确认名单后点「保存」。")
        } else hint("系统原有的适配应用保持原样。使用内置皮肤，修改后收起键盘再打开。")

        val style = KeyboardStyle.from(values)
        section(Item.RADIUS.group)
        if (prefs != null) {
            addRow(KeyboardBlurPreview(this).apply {
                setStyle(style)
                minimumHeight = dp(152)
            })
        }
        var group = Item.RADIUS.group
        for (control in KeyboardControl.entries) {
            if (control.item.group != group) {
                group = control.item.group
                section(group)
            }
            controlRow(control, style)
        }
        hint("若未显示气泡，请在小布输入法中开启「显示26键按键气泡」。长按符号菜单保持原样。")
        hint("亮色和暗色共用设置。示意图使用固定文字，跟随系统的颜色会随主题变化。")
        if (prefs != null && style != KeyboardStyle.DEFAULT) {
            section()
            action("恢复键盘外观默认值", available = writable) {
                Sheet(this, "恢复键盘外观").confirm(
                    "将模糊、材质、按键、气泡和配色恢复为默认值。扩展开关和应用名单保持不变。", "恢复默认"
                ) {
                    commit({ KeyboardControl.entries.forEach { remove(it.option.key) } })
                }
            }
        }
        section("生效条件")
        note(version() + "\n" + blurStatus() + "不同系统版本和皮肤支持的效果可能不同。")
        section()
        statusLink("keyboard")
        connectionHint(KeyboardBlurPolicy.HOST)
    }

    private fun controlRow(control: KeyboardControl, style: KeyboardStyle) {
        val option = control.option
        val value = style.get(option)
        val swatch = if (value != KeyboardStyle.NATIVE && option.color()) View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(value or Color.BLACK)
                setStroke(dp(1), (ink and 0xffffff) or 0x30000000)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        } else null
        row(control.item.title, value = if (prefs == null) "" else control.display(value),
            item = control.item, leading = swatch, available = writable) {
            Sheet(this, control.item.title).keyboard(control, style) { chosen ->
                if (chosen == null && option.key !in values || chosen == value) return@keyboard
                commit({
                    if (chosen == null) remove(option.key) else putInt(option.key, chosen)
                })
            }
        }
    }

    private fun version(): String = try {
        val info = packageManager.getPackageInfo(KeyboardBlurPolicy.HOST, PackageManager.PackageInfoFlags.of(0))
        "小布输入法 ${info.versionName.orEmpty()}（${info.longVersionCode}）"
    } catch (_: PackageManager.NameNotFoundException) {
        "无法查询小布输入法。请确认已安装，并检查应用列表访问权限。"
    } catch (_: SecurityException) {
        "请检查应用列表访问权限。"
    }

    private fun blurStatus(): String = try {
        when (Settings.System.getInt(contentResolver, "system_material_blur_enable", -1)) {
            1 -> "系统视觉模糊已开启。"
            0 -> "请先开启 ColorOS 的系统视觉模糊。"
            else -> "请在系统设置中确认已开启视觉模糊。"
        }
    } catch (_: SecurityException) {
        "请在系统设置中确认已开启视觉模糊。"
    }
}
