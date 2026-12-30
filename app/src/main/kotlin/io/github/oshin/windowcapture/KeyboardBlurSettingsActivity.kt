// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

internal class KeyboardBlurSettingsActivity : SettingsScreen() {
    override fun content() {
        header(Page.KEYBOARD.title)
        section(Item.KEYBOARD.group)
        setting(Item.KEYBOARD, Config.KEYBOARD_BLUR_ENABLED,
            "只影响已选应用的普通文本框，原生支持的应用保持原样。")
        val radius = KeyboardBlurPolicy.customRadius(values[Config.KEYBOARD_BLUR_RADIUS])
        val value = when {
            prefs == null -> ""
            radius == 0 -> "系统默认"
            else -> "$radius px"
        }
        row(Item.RADIUS.title, value = value, item = Item.RADIUS, available = writable) {
            Sheet(this, Item.RADIUS.title).number(Item.RADIUS, EditRange.RADIUS, radius.toFloat().takeIf { it > 0 }) {
                val chosen = KeyboardBlurPolicy.customRadius(it?.toInt())
                if (chosen != radius) commit({
                    if (chosen == 0) remove(Config.KEYBOARD_BLUR_RADIUS)
                    else putInt(Config.KEYBOARD_BLUR_RADIUS, chosen)
                })
            }
        }

        section(Item.APPS.group)
        val count = (values[Config.KEYBOARD_BLUR_PACKAGES] as? Set<*>)?.size ?: 0
        row(Item.APPS.title, value = if (prefs != null) "已选 $count 个" else "",
            item = Item.APPS, available = writable) { startActivity(Intent(this, AppPickerActivity::class.java)) }
        hint(if (count > 0 && Config.KEYBOARD_BLUR_IDENTITIES !in values)
            "旧名单尚未记录应用身份。请打开「选择应用」，确认名单后点「保存」。"
            else "系统原有的适配应用无需重复选择。")

        section("生效条件")
        note(version() + "\n" + blurStatus() + "使用内置皮肤，配色跟随系统。修改后收起键盘，重新点入普通输入框。")
        section()
        statusLink("keyboard")
        connectionHint(KeyboardBlurPolicy.HOST)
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
