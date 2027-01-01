// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.KeyboardStyle.Option.*;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.view.View;

/** Local illustration only. Never reads a real keyboard buffer, editor or suggestion. */
final class KeyboardBlurPreview extends View {
    private static final String[] ROWS = {"QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RenderNode soft = new RenderNode("KeyboardPreviewBlur");
    private final Path popup = popupPath();
    private final boolean dark;
    private KeyboardStyle style = KeyboardStyle.DEFAULT;

    KeyboardBlurPreview(Context context) {
        super(context);
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        var frame = new android.graphics.drawable.GradientDrawable();
        frame.setColor(dark ? 0xff182131 : 0xffe9edf6);
        frame.setCornerRadius(15 * getResources().getDisplayMetrics().density);
        setBackground(frame);
        setClipToOutline(true);
        setContentDescription("键盘外观示意图，Y 键展示按压和弹出气泡效果");
    }

    void setStyle(KeyboardStyle value) {
        boolean radiusChanged = value.get(BLUR) != style.get(BLUR);
        style = value;
        if (radiusChanged && getHeight() > 0) updateBlur();
        invalidate();
    }

    int sampleRgb(KeyboardStyle.Option option) {
        return switch (option) {
            case BASE -> dark ? 0x0d0d0d : 0xe1e1e1;
            case KEY -> dark ? 0x424852 : 0xffffff;
            case PRESSED -> dark ? 0x747b87 : 0xb6bfcd;
            case POPUP_BACKGROUND -> style.or(PRESSED, dark ? 0x606875 : 0xffffff);
            case POPUP_TEXT -> style.or(TEXT, sampleRgb(TEXT));
            case FIRST -> dark ? 0x83baff : 0x005cc5;
            case ICON, PINYIN -> dark ? 0xcedeef : 0x3b475c;
            default -> dark ? 0xf6f8fb : 0x142036;
        };
    }

    private int color(KeyboardStyle.Option option, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | style.or(option, sampleRgb(option));
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (width == 0 || height == 0) return;
        soft.setPosition(0, 0, width, height);
        Canvas recording = soft.beginRecording();
        backdrop(recording);
        soft.endRecording();
        updateBlur();
    }

    private void updateBlur() {
        float px = style.or(BLUR, KeyboardBlurPolicy.STOCK_RADIUS);
        float scaled = getHeight() * .32f * px / KeyboardBlurPolicy.MAX_RADIUS;
        soft.setRenderEffect(scaled <= 0f ? null :
                RenderEffect.createBlurEffect(scaled, scaled, Shader.TileMode.CLAMP));
    }

    private void backdrop(Canvas canvas) {
        int saved = canvas.save();
        canvas.scale(getWidth() / 328f, getHeight() / 144f);
        canvas.drawColor(dark ? 0xff192338 : 0xffedf3fd);
        paint.setColor(dark ? 0xff3a345e : 0xff8975ec);
        canvas.drawCircle(62, 40, 66, paint);
        paint.setColor(dark ? 0xff20576a : 0xff81d4ce);
        canvas.drawCircle(294, 68, 97, paint);
        paint.setColor(dark ? 0xff643e59 : 0xffffab99);
        canvas.drawCircle(132, 103, 43, paint);
        paint.setColor(dark ? 0xff373e70 : 0xff81aff5);
        canvas.drawRoundRect(139, 19, 228, 60, 12, 12, paint);
        canvas.restoreToCount(saved);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (canvas.isHardwareAccelerated()) canvas.drawRenderNode(soft);
        else backdrop(canvas);
        canvas.drawColor(color(BASE, KeyboardStyle.alpha(100 - style.or(MATERIAL, dark ? 40 : 20))));
        int saved = canvas.save();
        canvas.scale(getWidth() / 328f, getHeight() / 144f);
        paint.setTextAlign(Paint.Align.LEFT);
        text(canvas, "ni hao", 15, 14, 10, PINYIN);
        text(canvas, "你好", 15, 33, 14, FIRST);
        text(canvas, "你", 74, 33, 14, CANDIDATE);
        text(canvas, "拟好", 116, 33, 14, CANDIDATE);
        text(canvas, "你还", 232, 33, 14, CANDIDATE);
        paint.setColor(color(ICON, 255));
        paint.setStrokeWidth(1.7f);
        canvas.drawLine(294, 25, 300, 30, paint);
        canvas.drawLine(300, 30, 306, 25, paint);
        paint.setTextAlign(Paint.Align.CENTER);
        for (int row = 0; row < ROWS.length; row++) {
            String letters = ROWS[row];
            float x = (328 - (letters.length() * 31 - 4)) / 2f;
            float y = 43 + row * 33;
            for (int i = 0; i < letters.length(); i++, x += 31) {
                key(canvas, x, y, letters.charAt(i) == 'Y');
                paint.setColor(color(TEXT, 255));
                paint.setTextSize(12);
                canvas.drawText(letters, i, i + 1, x + 13.5f, y + 18f, paint);
            }
        }
        key(canvas, 11, 109, false);
        key(canvas, 290, 109, false);
        text(canvas, "↑", 24.5f, 127, 17, ICON);
        paint.setColor(color(ICON, 255));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.3f);
        canvas.drawRoundRect(296, 117, 311, 128, 3, 3, paint);
        canvas.drawLine(301, 120, 306, 125, paint);
        canvas.drawLine(306, 120, 301, 125, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(style.popupFill(0xff000000 | sampleRgb(POPUP_BACKGROUND)));
        canvas.drawPath(popup, paint);
        text(canvas, "Y", 179.5f, 27, 21, POPUP_TEXT);
        canvas.restoreToCount(saved);
    }

    // One filled path keeps the neck and cap equally translucent.
    private static Path popupPath() {
        Path p = new Path();
        p.moveTo(169, 3);
        p.lineTo(190, 3);
        p.quadTo(199, 3, 199, 12);
        p.lineTo(199, 26);
        p.quadTo(199, 35, 190, 35);
        p.lineTo(186, 35);
        p.lineTo(179.5f, 42);
        p.lineTo(173, 35);
        p.lineTo(169, 35);
        p.quadTo(160, 35, 160, 26);
        p.lineTo(160, 12);
        p.quadTo(160, 3, 169, 3);
        p.close();
        return p;
    }

    private void text(Canvas c, String value, float x, float y, float size, KeyboardStyle.Option role) {
        paint.setTextSize(size);
        paint.setColor(color(role, 255));
        c.drawText(value, x, y, paint);
    }

    private void key(Canvas c, float left, float top, boolean pressed) {
        int shadow = Math.min(255, style.or(SHADOW, 100) * 31 / 100);
        int highlight = Math.min(255, style.or(HIGHLIGHT, 100) * (dark ? 28 : 92) / 100);
        paint.setColor(Color.argb(shadow, 0, 0, 0));
        c.drawRoundRect(left, top + 1.5f, left + 27, top + 28.5f, 5, 5, paint);
        int alpha = KeyboardStyle.alpha(style.or(OPACITY, pressed ? 95 : 80));
        paint.setColor(color(pressed ? PRESSED : KEY, alpha));
        c.drawRoundRect(left, top, left + 27, top + 27, 5, 5, paint);
        paint.setColor(Color.argb(highlight, 255, 255, 255));
        paint.setStrokeWidth(1);
        c.drawLine(left + 4, top + .5f, left + 23, top + .5f, paint);
    }
}
