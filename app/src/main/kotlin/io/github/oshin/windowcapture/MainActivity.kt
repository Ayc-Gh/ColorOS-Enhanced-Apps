// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.net.toUri

internal class MainActivity : SettingsScreen() {
    override fun content() {
        header(getString(R.string.app_name), home = true)
        body.setPadding(dp(16), dp(4), dp(16), dp(10))
        body.addView(line().apply {
            minimumHeight = dp(48)
            background = rounded(getColor(R.color.field), 28)
            pad(17, 7)
            addView(icon(R.drawable.ic_find, secondary), params(dp(20), dp(20)))
            addView(label("搜索功能或设置", 15.5f, secondary), params().apply { marginStart = dp(10) })
            action("搜索功能或设置", onClick = ::search)
        }, params())
        body.addView(deviceCard(), params().apply { topMargin = dp(14) })
        Page.groups.forEachIndexed { index, group ->
            section(gap = if (index == 0) 15 else 13)
            for (page in group) {
                val (drawable, tint) = when (page) {
                    Page.WINDOWS -> R.drawable.ic_home_windows to 0xff7462f3
                    Page.CAPTURE -> R.drawable.ic_home_capture to 0xff02b68a
                    Page.AOD -> R.drawable.ic_home_aod to 0xff526c8c
                    Page.GESTURE -> R.drawable.ic_home_gesture to 0xffff8e33
                    Page.MEMORY -> R.drawable.ic_home_memory to 0xff9162f8
                    Page.KEYBOARD -> R.drawable.ic_home_keyboard to 0xff3385f6
                    Page.NETWORK -> R.drawable.ic_home_network to 0xff17b079
                    Page.SOUND -> R.drawable.ic_home_sound to 0xfff25c68
                    else -> error("Only feature pages belong on the home screen")
                }
                row(page.title, leading = badge(drawable, tint.toInt()), home = true) { open(page) }
            }
        }
    }

    private fun deviceCard() = FrameLayout(this).apply {
        val connected = prefs != null
        val message = if (connected) "配置服务已连接" else "配置服务未连接"
        val sky = getColor(R.color.sky_info)
        val width = resources.configuration.screenWidthDp.coerceAtMost(632) - 32
        val pictureWidth = (width / 2).coerceAtMost(204)
        val showPicture = width >= 303 && resources.configuration.fontScale < 1.35f
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            getColor(R.color.sky_start), getColor(R.color.sky_mid), getColor(R.color.sky_end)
        )).apply { cornerRadius = dp(21).toFloat() }
        clipToOutline = true
        minimumHeight = dp(119)
        if (showPicture) {
            addView(ImageView(context).apply {
                setImageResource(R.drawable.phone_front)
                scaleType = ImageView.ScaleType.FIT_END
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                translationY = dp(8).toFloat()
            }, FrameLayout.LayoutParams(dp(pictureWidth), dp(pictureWidth * 146 / 222), Gravity.END or Gravity.BOTTOM))
        }
        val content = column().apply {
            setPaddingRelative(dp(20), dp(15), dp(if (showPicture) pictureWidth * 2 / 3 else 18), dp(15))
            addView(label("Find X7 Ultra", 21f, getColor(R.color.sky_title), 650).apply { letterSpacing = -.02f })
            addView(label("ColorOS 17　·　PHY110", 13f, getColor(R.color.sky_sub)), params().apply { topMargin = dp(4) })
            addView(line().apply {
                minimumHeight = dp(20)
                addView(View(context).apply {
                    background = rounded(if (connected) getColor(R.color.dot) else 0xffe89a33.toInt())
                }, params(dp(7), dp(7)))
                addView(label(message, 13f, sky, 500), params(WRAP).apply {
                    marginStart = dp(7)
                    marginEnd = dp(3)
                })
                addView(icon(R.drawable.ic_chevron_right, sky), params(dp(13), dp(13)))
            }, params().apply { topMargin = dp(11) })
        }
        addView(content, FrameLayout.LayoutParams(FILL, WRAP, Gravity.CENTER_VERTICAL))
        action("适配 Find X7 Ultra，ColorOS 17，PHY110，$message，运行状态") { open(Page.STATUS) }
    }
}

internal class AboutActivity : SettingsScreen() {
    override fun content() {
        header(Page.ABOUT.title, search = false)
        section()
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_module)
            layoutParams = params(dp(46), dp(46))
        }
        row(getString(R.string.app_name), "v${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}",
            leading = logo)
        section("设备与外观")
        row("适配机型", value = "Find X7 Ultra")
        row("适配系统", value = "ColorOS 17")
        row("当前设备", value = Build.MODEL)
        row("外观", value = "跟随系统")
        hint("浅色与深色模式随系统自动切换。")
        section("项目")
        row("许可协议", value = "AGPL-3.0", external = true) { browse("/blob/main/LICENSE") }
        row("项目主页", value = "GitHub", external = true) { browse("") }
    }

    private fun browse(path: String) = external(Intent(Intent.ACTION_VIEW,
        ("https://github.com/Ayc-Gh/ColorOS-Enhanced-Apps" + path).toUri()))
}
