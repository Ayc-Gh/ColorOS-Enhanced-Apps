// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import com.op.aod.enhance.data.AodConfigContract
import com.op.aod.enhance.data.AodConfigStore

internal class SearchActivity : SettingsScreen() {
    private lateinit var field: EditText
    private var query = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        title = "搜索"
        query = state?.getString("query").orEmpty()
        val (wrap, input) = searchBar("搜索功能或设置", query) {
            query = it
            refreshFromTop()
        }
        field = input
        bar.setPaddingRelative(dp(16), dp(7), dp(7), dp(6))
        bar.addView(wrap, params(0, WRAP, 1f))
        bar.addView(textButton("取消") { finish() })
        if (state == null) field.post {
            field.requestFocus()
            window.insetsController?.show(WindowInsets.Type.ime())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("query", query)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        AodConfigStore.read(this)
        super.onStart()
    }

    override fun content() {
        if (query.isBlank()) {
            suggestions()
            return
        }
        val aod = AodConfigStore.config.value
        val matches = Catalog.search(query).filter {
            when (it.item) {
                Item.MINUTES -> aod.aodDurationMode == AodConfigContract.DURATION_MODE_CUSTOM
                Item.ENTRY -> !aod.enablePanoramic
                else -> true
            }
        }
        if (matches.isEmpty()) {
            body.addView(icon(R.drawable.ic_find, secondary), params(dp(36), dp(36)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(66)
            })
            body.addView(label("没有找到相关设置", 18f, ink, 550).apply {
                gravity = Gravity.CENTER
                pad(0, 12)
            })
            body.addView(label("换个关键词，例如「小窗」或「息屏」。", 14f, secondary).apply {
                gravity = Gravity.CENTER
            })
            return
        }
        section("找到 ${matches.size} 项")
        for (match in matches) {
            row(match.title, match.context) {
                window.insetsController?.hide(WindowInsets.Type.ime())
                open(match.page, match.item)
            }
        }
    }

    private fun suggestions() {
        body.addView(label("试试搜索", 14f, secondary).apply { pad(14, 9) })
        val max = dp(resources.configuration.screenWidthDp.coerceAtMost(632) - 40)
        var strip: LinearLayout? = null
        var used = 0
        for (term in listOf("小窗", "息屏亮度", "隔空手势", "自动记账", "质感模糊", "联网", "声音分轨")) {
            val pill = textButton(term, ink) {
                field.setText(term)
                field.setSelection(field.length())
            }.apply {
                background = rounded(cardColor, 32)
                textSize = 15f
                pad(17, 8)
                measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            }
            val size = pill.measuredWidth + dp(9)
            if (strip == null || used + size > max) {
                strip = line()
                body.addView(strip, params().apply { topMargin = dp(8) })
                used = 0
            }
            strip.addView(pill, params(WRAP).apply { marginEnd = dp(9) })
            used += size
        }
    }
}
