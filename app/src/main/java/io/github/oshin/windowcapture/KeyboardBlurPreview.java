// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.view.View;

/** Shows a sample keyboard over a fixed backdrop at the selected blur strength. */
final class KeyboardBlurPreview extends View {
    private static final float WIDTH = 320f;
    private static final float HEIGHT = 148f;
    private static final float KEYBOARD_TOP = 68f;
    private static final String[] KEY_ROWS = {"QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path keyboardMask = new Path();
    private final RenderNode scene = new RenderNode("KeyboardPreviewScene");
    private final RenderNode blurredScene = new RenderNode("KeyboardPreviewBlur");
    private int radius = KeyboardBlurPolicy.STOCK_RADIUS;

    KeyboardBlurPreview(Context context) {
        super(context);
        var frame = new android.graphics.drawable.GradientDrawable();
        frame.setColor(0xFFEAF0F8);
        frame.setCornerRadius(14 * getResources().getDisplayMetrics().density);
        setBackground(frame);
        setClipToOutline(true);
        setContentDescription("键盘背景模糊预览");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void setRadius(int radius) {
        if (this.radius == radius) return;
        this.radius = radius;
        updateBlur();
        invalidate();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (width == 0 || height == 0) return;
        scene.setPosition(0, 0, width, height);
        Canvas recording = scene.beginRecording();
        drawScene(recording);
        scene.endRecording();

        blurredScene.setPosition(0, 0, width, height);
        recording = blurredScene.beginRecording();
        recording.drawRenderNode(scene);
        blurredScene.endRecording();
        updateBlur();

        float corner = 12 * getResources().getDisplayMetrics().density;
        keyboardMask.reset();
        keyboardMask.addRoundRect(new RectF(0, height * KEYBOARD_TOP / HEIGHT, width, height + corner),
                corner, corner, Path.Direction.CW);
    }

    private void updateBlur() {
        if (getHeight() == 0) return;
        // Scale the blur to the sample dimensions so weaker and stronger settings stay distinguishable.
        float scaled = getHeight() * .20f * radius / KeyboardBlurPolicy.MAX_RADIUS;
        blurredScene.setRenderEffect(RenderEffect.createBlurEffect(scaled, scaled, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        boolean hardware = canvas.isHardwareAccelerated();
        if (hardware) canvas.drawRenderNode(scene);
        else drawScene(canvas);

        int save = canvas.save();
        canvas.clipPath(keyboardMask);
        if (hardware) canvas.drawRenderNode(blurredScene);
        canvas.scale(getWidth() / WIDTH, getHeight() / HEIGHT);
        paint.setColor(0x66727F9C);
        canvas.drawRect(0, KEYBOARD_TOP, WIDTH, HEIGHT, paint);
        drawKeys(canvas);
        canvas.restoreToCount(save);
    }

    private void drawScene(Canvas canvas) {
        int save = canvas.save();
        canvas.scale(getWidth() / WIDTH, getHeight() / HEIGHT);
        paint.setColor(0xFFEAF0F8);
        canvas.drawRect(0, 0, WIDTH, HEIGHT, paint);
        round(canvas, 12, 10, 308, 41, 8, 0xFFFCFDFF);
        dot(canvas, 28, 25.5f, 8, 0xFF7D83E9);
        round(canvas, 42, 19, 105, 23, 2, 0xFF405175);
        round(canvas, 42, 28, 87, 32, 2, 0xFFA5B1C7);
        dot(canvas, 289, 25.5f, 4, 0xFF9FACCA);

        round(canvas, 12, 47, 191, 137, 9, 0xFF54439A);
        round(canvas, 20, 55, 181, 78, 5, 0xFF6960C5);
        round(canvas, 28, 62, 100, 66, 2, 0xFFDFDFFF);
        round(canvas, 28, 70, 79, 73, 1.5f, 0xFFAFA8F0);
        dot(canvas, 46, 99, 16, 0xFFFFB88D);
        dot(canvas, 80, 116, 14, 0xFFF483A4);
        round(canvas, 107, 91, 177, 120, 6, 0xFF78BAFF);

        round(canvas, 200, 47, 308, 137, 9, 0xFFFDFEFF);
        round(canvas, 208, 55, 300, 94, 6, 0xFF86DBC9);
        dot(canvas, 278, 68, 8, 0xFFFFDD9F);
        round(canvas, 217, 76, 261, 90, 5, 0xFF349B87);
        round(canvas, 209, 105, 289, 110, 2.5f, 0xFF7485A6);
        round(canvas, 209, 117, 264, 122, 2.5f, 0xFFB0BFD7);
        canvas.restoreToCount(save);
    }

    private void drawKeys(Canvas canvas) {
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(8);
        final float keySpacing = 26;
        for (int row = 0; row < KEY_ROWS.length; row++) {
            String keys = KEY_ROWS[row];
            float x = (WIDTH - (keys.length() * keySpacing - 4)) / 2;
            float y = 83 + row * 19;
            for (int index = 0; index < keys.length(); index++, x += keySpacing) {
                round(canvas, x, y, x + 22, y + 15, 4, 0xAAF5F7FF);
                paint.setColor(0xFF25334F);
                canvas.drawText(keys, index, index + 1, x + 11, y + 10.5f, paint);
            }
        }
    }

    private void round(Canvas canvas, float left, float top, float right, float bottom, float radius, int color) {
        paint.setColor(color);
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint);
    }

    private void dot(Canvas canvas, float x, float y, float radius, int color) {
        paint.setColor(color);
        canvas.drawCircle(x, y, radius, paint);
    }
}
