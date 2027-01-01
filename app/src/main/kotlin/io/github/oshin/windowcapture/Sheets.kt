// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import androidx.core.graphics.drawable.toDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.core.widget.doAfterTextChanged

/** The sheet holds a draft. Only an explicit commit can reach either configuration backend. */
internal class Sheet(private val page: SettingsUi, title: String) {
    private val dialog = Dialog(page)
    private val body = page.column()

    init {
        with(page) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            dialog.setCanceledOnTouchOutside(true)
            body.apply {
                val curve = dp(29).toFloat()
                background = GradientDrawable().apply {
                    setColor(getColor(R.color.canvas))
                    cornerRadii = floatArrayOf(curve,curve,curve,curve,0f,0f,0f,0f)
                }
                setPadding(dp(16), dp(11), dp(16), dp(21))
                isFocusableInTouchMode = true
                addView(View(context).apply { background = rounded(getColor(R.color.track), 4) },
                    params(dp(38), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
                addView(label(title, 19f, ink, 600).apply {
                    gravity = Gravity.CENTER
                    isAccessibilityHeading = true
                    pad(0, 14)
                }, params())
            }
            dialog.setContentView(ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(body, FrameLayout.LayoutParams(FILL, WRAP))
            })
            dialog.window?.apply {
                setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
                setGravity(Gravity.BOTTOM)
                setDimAmount(.34f)
            }
        }
    }

    fun show() {
        page.present(dialog)
        val available = page.windowManager.currentWindowMetrics.bounds.width()
        dialog.window?.setLayout(available.coerceAtMost(page.dp(600)), WRAP)
    }

    fun message(text: String) = with(page) {
        body.addView(label(text, 14f, secondary).apply {
            setLineSpacing(dp(3).toFloat(), 1.04f)
            setPadding(dp(9), dp(2), dp(9), dp(13))
        }, params())
    }

    private fun finish(change: () -> Unit) {
        if (!dialog.isShowing || page.isFinishing || page.isDestroyed) return
        dialog.dismiss()
        change()
    }

    fun closeButton(text: String = "知道了") = with(page) {
        body.addView(textButton(text) { dialog.dismiss() }.apply { background = rounded(cardColor, 32) },
            params().apply { topMargin = dp(14) })
    }

    private fun actions(label: String, danger: Boolean = false, confirm: () -> Unit) = with(page) {
        val row = line()
        row.addView(textButton("取消") { dialog.dismiss() }.apply { background = rounded(cardColor, 32) },
            params(0, WRAP, 1f))
        row.addView(textButton(label, Color.WHITE, confirm).apply {
            background = rounded(if (danger) 0xffc33631.toInt() else 0xff176ce6.toInt(), 32)
        }, params(0, WRAP, 1f).apply { marginStart = dp(10) })
        body.addView(row, params().apply { topMargin = dp(11) })
    }

    fun confirm(text: String, label: String, save: () -> Unit) {
        message(text)
        actions(label, true) { finish(save) }
        show()
    }

    fun choices(items: List<String>, selected: Int, save: (Int) -> Unit) = with(page) {
        val block = column().apply {
            background = rounded(cardColor)
            clipToOutline = true
        }
        items.forEachIndexed { index, text ->
            if (index > 0) block.addView(divider(18))
            val row = line().apply {
                minimumHeight = dp(56)
                pad(18, 10)
                addView(label(text), params(0, WRAP, 1f))
                if (index == selected) addView(icon(R.drawable.ic_check, accent), params(dp(21), dp(21)))
                action(text + if (index == selected) "，已选中" else "") { finish { save(index) } }
                isSelected = index == selected
            }
            block.addView(row, params())
        }
        body.addView(block, params())
        closeButton("取消")
        show()
    }

    private fun keyboardSample(style: KeyboardStyle) = with(page) {
        KeyboardBlurPreview(page).apply {
            setStyle(style)
            body.addView(this, params(FILL, dp(135)).apply { bottomMargin = dp(12) })
        }
    }

    fun keyboard(control: KeyboardControl, style: KeyboardStyle, save: (Int?) -> Unit) = with(page) {
        val option = control.option
        val range = control.range
        if (range != null) {
            numberField(control.item, range, style.optional(option)?.toFloat(), null, style, option) { save(it?.toInt()) }
            return@with
        }
        val sample = keyboardSample(style)
        val initial = style.or(option, sample.sampleRgb(option))
        val palette = KeyboardPalette(page, initial) { rgb -> sample.setStyle(style.with(option, rgb)) }
        body.addView(palette.view, params())
        body.addView(textButton(control.defaultLabel) { finish { save(null) } }, params())
        actions("保存") {
            val rgb = palette.selectedRgb()
            if (rgb == null) toast("请输入六位十六进制色号，如 #2378FF")
            else finish { save(rgb) }
        }
        body.requestFocus()
        show()
    }

    fun number(item: Item, range: EditRange, current: Float?, retained: Float? = null,
               save: (Float?) -> Unit) = numberField(item, range, current, retained, null, null, save)

    private fun numberField(item: Item, range: EditRange, current: Float?, retained: Float?,
                            keyboard: KeyboardStyle?, option: KeyboardStyle.Option?,
                            save: (Float?) -> Unit) = with(page) {
        message(range.instruction)
        val seed = current ?: retained ?: range.start
        val preview = keyboard?.let { keyboardSample(it) }
        val editLine = line().apply {
            background = rounded(cardColor, 18)
            pad(17, 2)
        }
        val input = EditText(page).apply {
            contentDescription = item.title
            background = null
            setTextColor(ink)
            setHintTextColor(secondary)
            textSize = 20f
            setSingleLine()
            setSelectAllOnFocus(true)
            inputType = InputType.TYPE_CLASS_NUMBER or if (range.decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
            filters = arrayOf(InputFilter.LengthFilter(16))
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            hint = "跟随系统"
            minimumHeight = dp(56)
            if (current != null || retained != null) setText(range.format(seed))
        }
        editLine.addView(input, params(0, WRAP, 1f))
        editLine.addView(label(range.unit.trim(), 15f, secondary))
        body.addView(editLine, params())
        val error = label("", 13f, getColor(R.color.destructive)).apply {
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            pad(9, 4)
        }
        body.addView(error, params())
        val seek = SeekBar(page).apply {
            contentDescription = item.title + "滑块"
            max = range.stops
            progress = range.progress(seed)
            thumbTintList = ColorStateList.valueOf(getColor(R.color.blue))
            progressTintList = thumbTintList
            minimumHeight = dp(48)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, index: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    input.setText(range.format(range.value(index)))
                    input.setSelection(input.length())
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }
        body.addView(seek, params().apply { topMargin = dp(5) })
        input.doAfterTextChanged { value ->
            error.visibility = View.GONE
            range.parse(value.toString())?.let {
                seek.progress = range.progress(it)
                if (keyboard != null && option != null) preview?.setStyle(keyboard.with(option, it.toInt()))
            }
        }
        if (range != EditRange.MINUTES) {
            body.addView(textButton("跟随系统") { finish { save(null) } }, params())
        }
        val apply: () -> Unit = {
            val raw = input.text.toString().trim()
            val number = range.parse(raw)
            when {
                number != null -> finish { save(number) }
                raw.isEmpty() && retained == null && range != EditRange.MINUTES ->
                    finish { save(null) }
                else -> {
                    error.text = range.instruction
                    error.visibility = View.VISIBLE
                    input.requestFocus()
                }
            }
        }
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) { apply(); true } else false
        }
        actions("保存", confirm = apply)
        body.requestFocus()
        show()
    }
}

internal fun SettingsUi.explain(title: String, text: String) =
    Sheet(this, title).apply { message(text); closeButton(); show() }
