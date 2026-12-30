// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.KeyboardStyle.Option.*;

import android.content.res.Resources;
import android.graphics.BlendMode;
import android.graphics.BlendModeColorFilter;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;

/** All transforms apply to a private copy or to the duration of one OEM draw. */
final class KeyboardDrawing {
    private KeyboardDrawing() {}

    static int material(int original, KeyboardStyle style) {
        int rgb = KeyboardStyle.rgb(original, style.get(BASE));
        return !style.has(MATERIAL) ? rgb :
                (KeyboardStyle.alpha(100 - style.get(MATERIAL)) << 24) | (rgb & KeyboardStyle.RGB);
    }

    static final class TextTint implements AutoCloseable {
        private final Paint paint;
        private final ColorFilter original;
        TextTint(Paint paint, ColorFilter tint) {
            this.paint = paint;
            original = paint.getColorFilter();
            paint.setColorFilter(tint);
        }
        @Override public void close() { paint.setColorFilter(original); }
    }

    static ColorFilter tint(int rgb) {
        return new BlendModeColorFilter(rgb | 0xff000000, BlendMode.SRC_IN);
    }

    static Paint shadowLayer(int percentage) {
        ColorMatrix scale = new ColorMatrix();
        scale.setScale(1, 1, 1, percentage / 100f);
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(scale));
        return paint;
    }

    static Drawable copy(Drawable source, Resources resources) {
        if (source instanceof Animatable || source.getConstantState() == null) return null;
        Drawable fresh = source.getConstantState().newDrawable(resources);
        if (fresh == null || source == fresh || source.getClass() != fresh.getClass()
                || fresh.mutate() != fresh) return null;
        fresh.setLayoutDirection(source.getLayoutDirection());
        fresh.setLevel(source.getLevel());
        fresh.setState(source.getState().clone());
        fresh.setAlpha(source.getAlpha());
        return fresh;
    }

    // The second layer, when present, supplies the OEM pressed feedback.
    private static GradientDrawable face(Drawable drawable) {
        if (drawable.getClass() == LayerDrawable.class) {
            LayerDrawable layers = (LayerDrawable) drawable;
            if (layers.getNumberOfLayers() != 2 || !solid(layers.getDrawable(1))) return null;
            drawable = layers.getDrawable(0);
        }
        return solid(drawable) ? (GradientDrawable) drawable : null;
    }

    private static boolean solid(Drawable value) {
        return value != null && value.getClass() == GradientDrawable.class
                && ((GradientDrawable) value).getShape() == GradientDrawable.RECTANGLE
                && ((GradientDrawable) value).getColors() == null
                && ((GradientDrawable) value).getColor() != null
                && !((GradientDrawable) value).getColor().isStateful();
    }

    static Drawable cap(Drawable original, Resources resources, KeyboardStyle style, boolean pressed) {
        int color = style.keyColor(pressed);
        if (!style.has(OPACITY) && color == KeyboardStyle.NATIVE) return null;
        GradientDrawable source = face(original);
        if (source == null) return null;
        Drawable result = copy(original, resources);
        GradientDrawable target = result == null ? null : face(result);
        if (target == null || target == source) return null;
        int fill = KeyboardStyle.rgb(source.getColor().getDefaultColor(), color);
        // In the dark theme some native pressed faces differ only by fill alpha.
        // Preserve those ratios unless the user explicitly replaces this face's RGB too.
        if (style.has(OPACITY) && color != KeyboardStyle.NATIVE) fill |= 0xff000000;
        target.setColor(fill);
        return result;
    }
}
