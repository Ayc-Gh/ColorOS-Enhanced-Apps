// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityNodeInfo.RangeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import kotlin.math.roundToInt

/** A single RGB draft. The containing sheet owns preview, cancellation and persistence. */
internal class KeyboardPalette(
    private val page: SettingsUi,
    initialRgb: Int,
    private val onColor: (Int) -> Unit
) {
    private val color = KeyboardPaletteColor(initialRgb)
    private val field = Picker(hueStrip = false)
    private val strip = Picker(hueStrip = true)
    private val input = HexInput()
    private val warning = page.label("请输入 6 位十六进制色号，例如 #1A73E8", 13f,
        page.getColor(R.color.destructive))
    private val sample = object : View(page) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val radius = page.dp(12).toFloat()
        override fun onDraw(canvas: Canvas) {
            paint.color = color.rgb or Color.BLACK
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        }
    }
    private val presets = arrayOf(
        Preset("黑色", 0x000000), Preset("白色", 0xffffff), Preset("海蓝", 0x3478f6),
        Preset("薄荷绿", 0x25b992), Preset("杏橙", 0xff9a52), Preset("丁香紫", 0x9975eb)
    )
    private var displayed = initialRgb

    val view = LinearLayout(page).apply {
        orientation = LinearLayout.VERTICAL
        isMotionEventSplittingEnabled = false
        with(page) {
            addView(field, params(FILL, dp(144)))
            addView(strip, params(FILL, dp(48)))
            addView(HorizontalScrollView(page).apply {
                isFillViewport = true
                isHorizontalScrollBarEnabled = false
                addView(line().apply {
                    for (preset in presets) addView(preset, params(WRAP, dp(48), 1f))
                }, FrameLayout.LayoutParams(WRAP, WRAP))
            }, params())

            val row = line().apply {
                background = rounded(cardColor, 18)
                pad(12, 0)
                sample.foreground = rounded(Color.TRANSPARENT, 12).apply {
                    setStroke(dp(1), getColor(R.color.hairline))
                }
                addView(sample, params(dp(32), dp(32)))
                addView(label("色号", 15f, secondary).apply {
                    labelFor = input.id
                }, params(WRAP).apply { marginStart = dp(10) })
                addView(input, params(0, WRAP, 1f))
            }
            addView(row, params().apply { topMargin = dp(8) })
            warning.visibility = View.GONE
            warning.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            warning.pad(9, 4)
            addView(warning, params())
        }
    }

    fun selectedRgb(): Int? = color.selectedRgb()

    private inner class Preset(name: String, private val rgb: Int) : FrameLayout(page) {
        private val fill = rgb or Color.BLACK
        private val mark = page.icon(R.drawable.ic_check,
            if (Color.luminance(fill) > .18f) Color.BLACK else Color.WHITE)

        init {
            with(page) {
                mark.background = rounded(fill, 16).apply { setStroke(dp(1), getColor(R.color.hairline)) }
                mark.pad(6, 6)
                minimumWidth = dp(48)
                addView(mark, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
                action(name) {
                    color.select(rgb)
                    render()
                }
            }
            sync()
        }

        fun sync() {
            isSelected = rgb == color.rgb
            mark.imageAlpha = if (isSelected) 255 else 0
        }
    }

    private inner class HexInput : EditText(page) {
        private val hex = StringBuilder(7)
        private var writing = false
        var dragging = false

        init {
            id = generateViewId()
            background = null
            setTextColor(page.ink)
            setHintTextColor(page.secondary)
            hint = "#RRGGBB"
            textSize = 18f
            textDirection = TEXT_DIRECTION_LTR
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minimumHeight = page.dp(50)
            setPadding(page.dp(8), page.dp(6), page.dp(3), page.dp(6))
            setSingleLine()
            setSelectAllOnFocus(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            typeface = Typeface.MONOSPACE
            // Allow enough space to reject an alpha byte instead of truncating it to valid RGB.
            filters = arrayOf(InputFilter.LengthFilter(9))
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
            sync()
            doAfterTextChanged {
                if (!writing) {
                    color.edit(text)
                    render(fromInput = true)
                }
            }
            setOnFocusChangeListener { _, focused -> if (!focused && color.valid) sync() }
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_DONE) false else {
                    if (color.valid) {
                        windowInsetsController?.hide(WindowInsets.Type.ime())
                        clearFocus()
                    }
                    true
                }
            }
        }

        // A drag should not create an undo record or restart text layout for every sample.
        override fun onDraw(canvas: Canvas) {
            if (!dragging) return super.onDraw(canvas)
            paint.color = currentTextColor
            val x = scrollX + width - paddingRight - paint.measureText(hex, 0, hex.length)
            canvas.drawText(hex, 0, hex.length, x, baseline.toFloat(), paint)
        }

        fun sync() {
            color.writeHex(hex)
            invalidate()
            if (dragging || TextUtils.equals(text, hex)) return
            writing = true
            try {
                text.replace(0, text.length, hex)
                setSelection(text.length)
            } finally {
                writing = false
            }
        }
    }

    private fun render(fromInput: Boolean = false) {
        if (!color.valid) {
            warning.isVisible = true
            return
        }
        val recovered = warning.isVisible
        // A bottom-aligned sheet would shift under the finger if its height changed mid-drag.
        if (warning.visibility != View.GONE) warning.visibility = if (input.dragging) View.INVISIBLE else View.GONE
        // Moving a cursor can leave the same RGB bytes, particularly at black and grey.
        field.invalidate()
        strip.invalidate()
        if (!fromInput) input.sync()
        if (displayed != color.rgb || recovered) {
            displayed = color.rgb
            sample.invalidate()
            for (preset in presets) preset.sync()
            onColor(displayed)
        }
    }

    /** Both controls use the same inset for the gradient stops, thumb and hit mapping. */
    private inner class Picker(private val hueStrip: Boolean) : View(page) {
        private val margin = page.dp(13).toFloat()
        private val radius = page.dp(if (hueStrip) 8 else 18).toFloat()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val horizontal = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        private var pointer = MotionEvent.INVALID_POINTER_ID

        init {
            isFocusable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = if (hueStrip) "色相" else "饱和度与明度"
            if (!hueStrip) {
                ViewCompat.addAccessibilityAction(this, "提高明度") { _, _ -> moveBy(0f, .05f) }
                ViewCompat.addAccessibilityAction(this, "降低明度") { _, _ -> moveBy(0f, -.05f) }
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 2 * margin || h <= 2 * margin) return
            val clamp = Shader.TileMode.CLAMP
            if (hueStrip) {
                horizontal.shader = LinearGradient(margin, 0f, w - margin, 0f,
                    intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN,
                        Color.BLUE, Color.MAGENTA, Color.RED), null, clamp)
            } else {
                horizontal.shader = LinearGradient(margin, 0f, w - margin, 0f,
                    Color.WHITE, 0x00ffffff, clamp)
                shade.shader = LinearGradient(0f, margin, 0f, h - margin,
                    Color.TRANSPARENT, Color.BLACK, clamp)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val hue = color.hueRgb or Color.BLACK
            val x: Float
            val y: Float
            if (hueStrip) {
                x = margin + color.hue / 360f * (w - 2 * margin)
                y = h / 2
                canvas.drawRoundRect(0f, y - radius, w, y + radius, radius, radius, horizontal)
            } else {
                paint.color = hue
                canvas.drawRoundRect(0f, 0f, w, h, radius, radius, paint)
                canvas.drawRoundRect(0f, 0f, w, h, radius, radius, horizontal)
                canvas.drawRoundRect(0f, 0f, w, h, radius, radius, shade)
                x = margin + color.saturation * (w - 2 * margin)
                y = margin + (1f - color.value) * (h - 2 * margin)
            }
            val unit = resources.displayMetrics.density
            paint.color = 0x54000000
            canvas.drawCircle(x, y + .5f * unit, 12f * unit, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(x, y, 11f * unit, paint)
            paint.color = if (hueStrip) hue else color.rgb or Color.BLACK
            canvas.drawCircle(x, y, 8f * unit, paint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!isEnabled) return false
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                pointer = event.getPointerId(0)
                input.dragging = true
                parent.requestDisallowInterceptTouchEvent(true)
            }
            if (pointer == MotionEvent.INVALID_POINTER_ID) return true
            val index = event.findPointerIndex(pointer)
            val lifted = action == MotionEvent.ACTION_POINTER_UP && index == event.actionIndex
            val canceled = action == MotionEvent.ACTION_CANCEL || index < 0
            if (canceled || action == MotionEvent.ACTION_UP || lifted) {
                pointer = MotionEvent.INVALID_POINTER_ID
                input.dragging = false
                parent.requestDisallowInterceptTouchEvent(false)
            }
            if (canceled) {
                if (color.valid) render()
                return true
            }
            val x = (event.getX(index) - margin) / (width - 2 * margin).coerceAtLeast(1f)
            val y = (event.getY(index) - margin) / (height - 2 * margin).coerceAtLeast(1f)
            if (hueStrip) color.adjust(x * 360f, color.saturation, color.value)
            else color.adjust(color.hue, x, 1f - y)
            render()
            if (action == MotionEvent.ACTION_UP) performClick()
            return true
        }

        override fun performClick() = super.performClick()

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = SeekBar::class.java.name
            val max = if (hueStrip) 360f else 100f
            val current = if (hueStrip) color.hue else color.saturation * 100f
            info.rangeInfo = RangeInfo(RangeInfo.RANGE_TYPE_FLOAT, 0f, max, current)
            info.stateDescription = if (hueStrip) "${current.roundToInt()} 度"
                else "饱和度 ${current.roundToInt()}%，明度 ${(color.value * 100).roundToInt()}%"
            info.addAction(AccessibilityAction.ACTION_SET_PROGRESS)
            if (current > 0) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
            if (current < max) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
        }

        override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
            if (isEnabled) when (action) {
                AccessibilityAction.ACTION_SCROLL_FORWARD.id -> return moveBy(5f, 0f)
                AccessibilityAction.ACTION_SCROLL_BACKWARD.id -> return moveBy(-5f, 0f)
                AccessibilityAction.ACTION_SET_PROGRESS.id -> {
                    val progress = arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,
                        Float.NaN) ?: return false
                    if (!progress.isFinite()) return false
                    return moveTo(progress, color.value)
                }
            }
            return super.performAccessibilityAction(action, arguments)
        }

        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            val moved = when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> moveBy(-1f, 0f)
                KeyEvent.KEYCODE_DPAD_RIGHT -> moveBy(1f, 0f)
                KeyEvent.KEYCODE_DPAD_UP -> !hueStrip && moveBy(0f, .01f)
                KeyEvent.KEYCODE_DPAD_DOWN -> !hueStrip && moveBy(0f, -.01f)
                else -> false
            }
            return moved || super.onKeyDown(keyCode, event)
        }

        private fun moveBy(dx: Float, dy: Float): Boolean {
            val x = if (hueStrip) color.hue else color.saturation * 100f
            return moveTo(x + dx, color.value + dy)
        }

        private fun moveTo(x: Float, value: Float): Boolean {
            val h = color.hue
            val s = color.saturation
            val v = color.value
            val wasValid = color.valid
            if (hueStrip) color.adjust(x, s, v) else color.adjust(h, x / 100f, value)
            if (wasValid && h == color.hue && s == color.saturation && v == color.value) return false
            render()
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
            return true
        }
    }
}
