// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Rect
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.core.view.isEmpty
import androidx.core.view.isNotEmpty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Rows are the touch and accessibility targets, including their trailing indicators.
 * A configuration event replaces the body without recreating the Activity or its toolbar. */
internal abstract class SettingsScreen : SettingsUi() {
    protected val jobs = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    protected lateinit var body: LinearLayout
    protected lateinit var bar: LinearLayout
    private lateinit var scroll: ScrollView
    private var currentCard: LinearLayout? = null
    private val targets = mutableMapOf<Item, View>()
    private val observer = Runnable { refreshPage() }
    private val redraw = Runnable { if (!isDestroyed && !isFinishing) render() }
    private var restored: Int? = null
    private var active = false
    private var initial = true
    protected var saving = false
        private set
    protected var prefs: SharedPreferences? = null
        private set
    protected var values: Map<String, *> = emptyMap<String, Any>()
        private set
    protected val writable get() = prefs != null && !saving
    protected val focusItem by lazy { Item.entries.find { it.name == intent.getStringExtra("focus") } }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        restored = state?.getInt("offset")
        bar = line()
        body = column().apply {
            setPadding(dp(16), dp(4), dp(16), dp(30))
            isFocusableInTouchMode = true
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(body, FrameLayout.LayoutParams(FILL, WRAP))
        }
        mount(column().apply {
            addView(bar, params())
            addView(scroll, params(FILL, 0, 1f))
        })
    }

    override fun onStart() {
        super.onStart()
        active = true
        SettingsBridge.observe(observer)
        render()
    }

    override fun onStop() {
        active = false
        SettingsBridge.unobserve(observer)
        body.removeCallbacks(redraw)
        super.onStop()
    }

    override fun onDestroy() {
        jobs.cancel()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("offset", scroll.scrollY)
        super.onSaveInstanceState(outState)
    }

    protected fun refreshPage() {
        if (!active) return
        body.removeCallbacks(redraw)
        body.post(redraw)
    }

    protected fun refreshFromTop() {
        nextOffset = 0
        refreshPage()
    }

    private var nextOffset: Int? = null
    private fun render() {
        val offset = restored ?: nextOffset ?: scroll.scrollY
        val target = if (initial && restored == null) focusItem else null
        nextOffset = offset
        restored = null
        initial = false
        val current = SettingsBridge.prefs
        val snapshot = runCatching { current?.all }.getOrNull()
        prefs = current?.takeIf { snapshot != null }
        values = snapshot ?: emptyMap<String, Any>()
        currentCard = null
        targets.clear()
        body.removeAllViews()
        content()
        val selected = targets[target]
        body.doOnNextLayout {
            nextOffset = null
            if (selected != null && selected.isAttachedToWindow) {
                val bounds = Rect()
                selected.getDrawingRect(bounds)
                body.offsetDescendantRectToMyCoords(selected, bounds)
                scroll.scrollTo(0, (bounds.top - scroll.height / 3).coerceAtLeast(0))
                selected.background = rounded(getColor(R.color.tint), 12)
                selected.postDelayed({ selected.background = null }, 1800)
            } else scroll.scrollTo(0, offset)
        }
    }

    protected abstract fun content()

    protected fun header(heading: String, home: Boolean = false, search: Boolean = true,
                         refresh: (() -> Unit)? = null) {
        if (bar.tag == heading) return
        bar.tag = heading
        title = heading
        bar.removeAllViews()
        bar.minimumHeight = dp(if (home) 62 else 54)
        bar.setPaddingRelative(dp(if (home) 23 else 8), 0, dp(9), 0)
        if (!home) bar.addView(navIcon(R.drawable.ic_back, "返回上一页") { finish() })
        bar.addView(label(heading, if (home) 30f else 21f, ink, if (home) 700 else 600).apply {
            isAccessibilityHeading = true
            pad(1, 5)
        }, params(0, WRAP, 1f))
        when {
            home -> bar.addView(navIcon(R.drawable.ic_more, "关于与版本") { open(Page.ABOUT) })
            refresh != null -> bar.addView(navIcon(R.drawable.ic_rotate, "刷新状态", refresh))
            search -> bar.addView(navIcon(R.drawable.ic_find, "搜索功能", ::search))
        }
    }

    protected fun search() = startActivity(Intent(this, SearchActivity::class.java))

    protected fun section(title: String = "", gap: Int = if (body.isEmpty()) 6 else 17) {
        if (title.isNotEmpty()) {
            body.addView(label(title, 13.5f, secondary, 500).apply {
                isAccessibilityHeading = true
                setPaddingRelative(dp(14), dp(gap), dp(12), dp(8))
            }, params())
        }
        currentCard = column().apply {
            background = rounded(cardColor)
            clipToOutline = true
        }
        body.addView(currentCard, params().apply { topMargin = if (title.isEmpty()) dp(gap) else 0 })
    }

    protected fun hint(message: String, color: Int = secondary) {
        body.addView(label(message, 13f, color).apply {
            setLineSpacing(dp(3).toFloat(), 1.05f)
            setPaddingRelative(dp(14), dp(9), dp(14), dp(1))
        }, params())
    }

    protected fun addRow(view: View, indent: Int = 18, item: Item? = null) {
        if (currentCard == null) section()
        val card = requireNotNull(currentCard)
        if (card.isNotEmpty()) card.addView(divider(indent))
        card.addView(view, params())
        if (item != null) targets[item] = view
    }

    protected fun note(value: String, item: Item? = null): TextView =
        label(value, 14f, secondary).apply {
            pad(18, 13)
            setLineSpacing(dp(4).toFloat(), 1.02f)
            addRow(this, item = item)
        }

    // Leave space for both navigation modes without shrinking below a 52 dp touch target.
    private val homeRowHeight by lazy {
        val metrics = windowManager.currentWindowMetrics
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
            android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
        )
        val height = (metrics.bounds.height() - bars.top - bars.bottom) / resources.displayMetrics.density
        val chrome = 62 + 4 + 48 + 14 + 119 + 15 + 26 + 4 + 12
        ((height - chrome) / 8).toInt().coerceIn(52, 61)
    }

    protected fun row(title: String, detail: String = "", value: String = "", item: Item? = null,
                      leading: View? = null, available: Boolean = true, checked: Boolean? = null,
                      external: Boolean = false, home: Boolean = false, valueColor: Int = secondary,
                      arrow: Int = R.drawable.ic_chevron_right,
                      onClick: (() -> Unit)? = null) {
        val side = if (home) 16 else 18
        val container = line().apply {
            minimumHeight = dp(if (home) homeRowHeight else if (detail.isEmpty()) 56 else 67)
            pad(side, if (detail.isEmpty()) 10 else 12)
        }
        if (leading != null) {
            val lp = leading.layoutParams as? LinearLayout.LayoutParams ?: params(dp(22), dp(22))
            lp.marginEnd = dp(if (home) 15 else 12)
            container.addView(leading, lp)
        }
        val main = column()
        main.addView(label(title, 16.5f, ink, if (home) 475 else 450))
        if (detail.isNotBlank()) {
            main.addView(label(detail, 13f, secondary).apply {
                setLineSpacing(dp(2).toFloat(), 1.04f)
            }, params().apply { topMargin = dp(4) })
        }
        val stackValue = value.isNotBlank() && (resources.configuration.fontScale >= 1.27f ||
            resources.configuration.screenWidthDp < 352 || value.length > 14)
        val suffix = if (value.isEmpty()) null else label(value, 14.5f, valueColor)
        if (suffix != null && stackValue) main.addView(suffix, params().apply { topMargin = dp(4) })
        container.addView(main, params(0, WRAP, 1f).apply { marginEnd = dp(9) })
        if (suffix != null && !stackValue) {
            suffix.maxWidth = dp(144)
            container.addView(suffix)
        }
        if (!available && prefs == null) {
            container.addView(icon(R.drawable.ic_lock, secondary), params(dp(19), dp(19)))
        } else if (checked != null) {
            container.addView(indication(checked))
        } else if (onClick != null) {
            container.addView(icon(if (external) R.drawable.ic_arrow else arrow,
                getColor(R.color.arrow)), params(dp(if (external) 18 else 16), dp(20)).apply {
                marginStart = dp(5)
                marginEnd = -dp(2)
            })
        }
        if (onClick != null) {
            val description = listOf(title, detail, value, if (available) "" else "暂不可修改")
                .filter(String::isNotBlank).joinToString("，")
            container.action(description, available, checked?.takeIf { available || prefs != null }, onClick)
            if (!available) container.alpha = .75f
        }
        addRow(container, if (leading == null) side else if (home) 63 else 52, item)
    }

    protected fun action(title: String, primary: Boolean = false, available: Boolean = true,
                         color: Int = if (primary) accent else ink, callback: () -> Unit) {
        val button = textButton(title, color, callback).apply {
            minimumHeight = dp(54)
            isEnabled = available
            if (!available) alpha = .55f
        }
        addRow(button)
    }

    protected fun setting(item: Item, key: String, info: String = "",
                          beforeOff: () -> Unit = {}, afterOff: () -> Unit = {}) {
        val on = values[key] == true
        row(item.title, info, item = item, checked = on, available = writable) {
            if (!writable) return@row
            if (on) beforeOff()
            commit({ putBoolean(key, !on) }) { if (on) afterOff() }
        }
    }

    protected fun commit(change: SharedPreferences.Editor.() -> Unit, success: () -> Unit = {}) {
        if (saving || prefs == null) return
        if (prefs !== SettingsBridge.prefs) {
            toast("配置服务已变化，请核对后再试")
            refreshPage()
            return
        }
        saving = true
        SettingsBridge.save({ it.change() }) { ok ->
            saving = false
            if (ok) success()
            if (!isDestroyed && !isFinishing) {
                if (!ok) toast("未能确认保存结果，请重新连接并核对设置")
                refreshPage()
            }
        }
    }

    protected fun statusLink(section: String) =
        row("查看运行状态", leading = icon(R.drawable.ic_status)) { runtime(section) }

    protected fun notice(title: String, text: String, symbol: Int) {
        val color = getColor(R.color.caution)
        val block = line().apply {
            background = rounded(getColor(R.color.amber), 17)
            pad(16, 13)
            addView(icon(symbol, color), params(dp(21), dp(21)).apply {
                gravity = Gravity.TOP
                marginEnd = dp(11)
            })
            addView(column().apply {
                addView(label(title, 15f, color, 550))
                addView(label(text, 13.5f, color), params().apply { topMargin = dp(4) })
            }, params(0, WRAP, 1f))
        }
        body.addView(block, 0, params().apply { topMargin = dp(5); bottomMargin = dp(8) })
    }

    protected fun connectionHint(vararg scope: String) {
        if (prefs == null) {
            val reason = if (SettingsBridge.prefs != null) "暂时无法读取配置，请重新打开。"
                else SettingsBridge.status.removePrefix("未连接 LSPosed。")
            notice("未连接 LSPosed", reason, R.drawable.ic_lock)
        } else if (scope.isNotEmpty() && scope.any { it !in SettingsBridge.scope }) {
            hint("请在 LSPosed 检查此功能的作用域，修改后重启手机。", getColor(R.color.caution))
        }
    }
}
