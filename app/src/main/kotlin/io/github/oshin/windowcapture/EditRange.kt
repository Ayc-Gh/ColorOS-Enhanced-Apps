// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import com.op.aod.enhance.data.AodInputValidation
import java.math.BigDecimal
import kotlin.math.roundToInt

/** Slider steps are for convenient selection. Valid manually entered decimals keep their precision. */
internal enum class EditRange(val min: Float, val max: Float, val step: Float, val unit: String,
                              val start: Float, val help: String = "") {
    COUNT(1f, Config.MAX_COUNT.toFloat(), 1f, " 个", 3f),
    RATIO(.25f, 3f, .01f, "", 2f, "高度除以宽度。设为 2 时，高度是宽度的两倍。"),
    EDGE(1f, Config.MAX_EDGE_COUNT.toFloat(), 1f, " 个", 3f),
    CORNER(0f, 300f, 1f, " px", 60f),
    SHADOW(0f, 300f, 1f, " px", 18f),
    UNFOCUSED(0f, 300f, 1f, " px", 8f),
    LEVEL(0f, 255f, 1f, "", 80f),
    MULTIPLIER(1f, 2f, .1f, "×", 1.6f),
    RADIUS(KeyboardBlurPolicy.MIN_RADIUS.toFloat(), KeyboardBlurPolicy.MAX_RADIUS.toFloat(),
        KeyboardBlurPolicy.RADIUS_STEP.toFloat(), " px", KeyboardBlurPolicy.STOCK_RADIUS.toFloat(),
        "原厂为 150 px。过大可能增加绘制开销，实际强度取决于系统。"),
    MATERIAL(0f, 100f, 1f, "%", 50f, "0% 为不透明，100% 为完全透明。模糊强度单独调节。"),
    OPACITY(0f, 100f, 1f, "%", 80f, "0% 隐藏键帽底色，文字和图标保留。"),
    HIGHLIGHT(0f, 500f, 1f, "%", 100f, "100% 为原厂高光，0% 关闭。过高时亮线可能饱和。"),
    KEY_SHADOW(0f, 500f, 1f, "%", 100f, "100% 为原厂强度，0% 关闭投影。"),
    POPUP_OPACITY(0f, 100f, 1f, "%", 100f, "只调节气泡底色。0% 时仍显示文字，保留原厂阴影。"),
    MINUTES(1f, 1440f, 1f, " 分钟", 5f);

    val decimal get() = step < 1f
    val stops get() = ((max - min) / step).roundToInt()
    val instruction get() = "请输入 ${format(min)} 至 ${format(max)} 的" +
        (if (decimal) "数值。" else "整数。") + help

    fun parse(raw: String): Float? {
        val text = raw.trim().replace(',', '.').replace('٫', '.')
        if (!text.matches(Regex("[0-9]*[.]?[0-9]+"))) return null
        return when (this) {
            MULTIPLIER -> AodInputValidation.multiplier(text)
            LEVEL -> AodInputValidation.brightness(text)?.toFloat()
            MINUTES -> AodInputValidation.durationMinutes(text)?.toFloat()
            RATIO -> text.toFloatOrNull()?.takeIf { it.isFinite() && it in min..max }
            else -> text.toIntOrNull()?.toFloat()?.takeIf { it in min..max && (it - min) % step == 0f }
        }
    }

    fun format(value: Float) = BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
    fun display(value: Float?) = if (value == null) "跟随系统" else format(value) + unit
    fun progress(value: Float) = ((value - min) / step).roundToInt().coerceIn(0, stops)
    fun value(index: Int): Float = (min.toString().toBigDecimal() +
        step.toString().toBigDecimal() * index.coerceIn(0, stops).toBigDecimal()).toFloat()
}
