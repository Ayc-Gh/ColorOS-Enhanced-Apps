// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.core.graphics.ColorUtils
import androidx.core.widget.doAfterTextChanged
import kotlin.math.roundToInt

internal const val FILL = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Common shell for the settings pages, search and the application picker. */
internal abstract class SettingsUi : Activity() {
    val ink get() = getColor(R.color.ink)
    val secondary get() = getColor(R.color.secondary)
    val accent get() = getColor(R.color.accent)
    val cardColor get() = getColor(R.color.card)

    fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    fun params(width: Int = FILL, height: Int = WRAP, weight: Float = 0f) =
        LinearLayout.LayoutParams(width, height, weight)
    fun rounded(color: Int, radius: Int = 21) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    fun line() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    fun View.pad(h: Int, v: Int) = setPaddingRelative(dp(h), dp(v), dp(h), dp(v))
    fun label(value: CharSequence, size: Float = 16.5f, color: Int = ink, weight: Int = 400) =
        TextView(this).apply {
            text = value
            textSize = size
            includeFontPadding = false
            setTextColor(color)
            if (weight != 400) typeface = Typeface.create(typeface, weight, false)
            setLineSpacing(dp(2).toFloat(), 1.02f)
        }

    fun icon(drawable: Int, tint: Int = ink) = ImageView(this).apply {
        setImageResource(drawable)
        imageTintList = ColorStateList.valueOf(tint)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun badge(drawable: Int, tint: Int, size: Int = 32) = icon(drawable, Color.WHITE).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(ColorUtils.blendARGB(tint, Color.WHITE, .24f), tint)).apply {
            cornerRadius = dp(size / 3).toFloat()
        }
        pad(size / 6, size / 6)
        layoutParams = params(dp(size), dp(size))
    }

    fun View.action(description: CharSequence, enabled: Boolean = true, checked: Boolean? = null,
                    onClick: () -> Unit) {
        contentDescription = description
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = true
        isEnabled = enabled
        setOnClickListener { if (isEnabled) onClick() }
        foreground = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, 24)),
            null, rounded(Color.WHITE, if (background == null) 0 else 24))
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = if (checked == null) Button::class.java.name else Switch::class.java.name
                if (checked != null) {
                    info.isCheckable = true
                    if (android.os.Build.VERSION.SDK_INT >= 36) {
                        info.setChecked(if (checked) AccessibilityNodeInfo.CHECKED_STATE_TRUE else
                            AccessibilityNodeInfo.CHECKED_STATE_FALSE)
                    } else {
                        @Suppress("DEPRECATION")
                        info.isChecked = checked
                    }
                }
            }
        }
    }

    fun navIcon(drawable: Int, title: String, block: () -> Unit) = icon(drawable).apply {
        layoutParams = params(dp(48), dp(48))
        pad(12, 12)
        action(title, onClick = block)
    }

    fun textButton(title: String, color: Int = accent, block: () -> Unit) =
        label(title, 16f, color, 500).apply {
            gravity = Gravity.CENTER
            pad(10, 8)
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            action(title, onClick = block)
        }

    fun mount(contents: View) {
        // Insets apply to the whole page. The toolbar stays put while the body scrolls.
        val outer = FrameLayout(this).apply {
            setBackgroundColor(getColor(R.color.canvas))
            addView(contents, FrameLayout.LayoutParams(FILL, FILL, Gravity.CENTER_HORIZONTAL))
            setOnApplyWindowInsetsListener { _, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                val side = ((width - safe.left - safe.right - dp(632)) / 2).coerceAtLeast(0)
                setPadding(safe.left + side, safe.top, safe.right + side, safe.bottom)
                WindowInsets.CONSUMED
            }
            addOnLayoutChangeListener { view, left, _, right, _, oldLeft, _, oldRight, _ ->
                if (right - left != oldRight - oldLeft) view.requestApplyInsets()
            }
        }
        setContentView(outer)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
    }

    private var activeSheet: android.app.Dialog? = null

    fun present(dialog: android.app.Dialog) {
        activeSheet?.dismiss()
        activeSheet = dialog
        dialog.setOnDismissListener { if (activeSheet === dialog) activeSheet = null }
        dialog.show()
    }

    override fun onDestroy() {
        activeSheet?.dismiss()
        activeSheet = null
        super.onDestroy()
    }

    fun open(page: Page, item: Item? = null) {
        val target = when (page) {
            Page.WINDOWS, Page.APPEARANCE, Page.PRIORITY, Page.EDGE -> WindowSettingsActivity::class.java
            Page.CAPTURE -> CaptureSettingsActivity::class.java
            Page.AOD -> com.op.aod.enhance.ui.MainActivity::class.java
            Page.BRIGHTNESS -> com.op.aod.enhance.ui.BrightnessActivity::class.java
            Page.GESTURE -> GestureSettingsActivity::class.java
            Page.MEMORY -> AimemorySettingsActivity::class.java
            Page.KEYBOARD -> KeyboardBlurSettingsActivity::class.java
            Page.NETWORK -> NetworkSettingsActivity::class.java
            Page.SOUND -> SoundSettingsActivity::class.java
            Page.STATUS -> OverviewActivity::class.java
            Page.ABOUT -> AboutActivity::class.java
        }
        startActivity(Intent(this, target).putExtra("page", page.name).putExtra("focus", item?.name))
    }

    fun runtime(section: String) = startActivity(Intent(this,
        com.op.aod.enhance.ui.RuntimeStatusActivity::class.java).putExtra("section", section))

    fun external(destination: Intent, fallback: String? = null) {
        try {
            startActivity(destination)
        } catch (_: android.content.ActivityNotFoundException) {
            toast(fallback ?: "当前系统没有提供此入口")
        } catch (_: SecurityException) {
            toast(fallback ?: "系统限制了该入口，请在系统设置中打开")
        }
    }

    fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    fun searchBar(hint: String, initial: String, changed: (String) -> Unit): Pair<LinearLayout, EditText> {
        val area = line().apply {
            background = rounded(getColor(R.color.field), 32)
            minimumHeight = dp(48)
            setPaddingRelative(dp(15), 0, 0, 0)
            addView(icon(R.drawable.ic_find, secondary), params(dp(20), dp(20)))
        }
        val input = EditText(this).apply {
            background = null
            setTextColor(ink)
            setHintTextColor(secondary)
            setSingleLine()
            setHint(hint)
            contentDescription = hint
            textSize = 16f
            pad(9, 5)
            minimumHeight = dp(48)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(100))
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
                EditorInfo.IME_FLAG_NO_EXTRACT_UI
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setText(initial)
            setSelection(length())
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_SEARCH) false else {
                    window.insetsController?.hide(WindowInsets.Type.ime())
                    true
                }
            }
        }
        area.addView(input, params(0, WRAP, 1f))
        val clear = navIcon(R.drawable.ic_close, "清空") { input.text.clear() }.apply {
            pad(15, 15)
            imageTintList = ColorStateList.valueOf(secondary)
            visibility = if (initial.isEmpty()) View.GONE else View.VISIBLE
        }
        area.addView(clear)
        input.doAfterTextChanged {
            clear.visibility = if (it.isNullOrEmpty()) View.GONE else View.VISIBLE
            changed(it.toString())
        }
        return area to input
    }

    fun divider(start: Int) = View(this).apply {
        setBackgroundColor(getColor(R.color.hairline))
        layoutParams = params(FILL, (resources.displayMetrics.density * .65f).roundToInt().coerceAtLeast(1)).apply {
            marginStart = dp(start)
            marginEnd = dp(18)
        }
    }

    fun indication(isOn: Boolean) = FrameLayout(this).apply {
        background = rounded(getColor(if (isOn) R.color.blue else R.color.track), 20)
        layoutParams = params(dp(44), dp(26))
        pad(3, 3)
        addView(View(context).apply {
            background = rounded(Color.WHITE, 20)
            elevation = dp(1).toFloat()
        }, FrameLayout.LayoutParams(dp(20), dp(20), if (isOn) Gravity.END else Gravity.START))
    }
}
