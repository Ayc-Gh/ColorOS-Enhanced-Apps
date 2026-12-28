// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.util.Iterator;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Pixel-only expansion for the two stock Hasselblad video overlays. Never edits a host object. */
final class HasselVideoPolicy {
    static final String FIRST = "video_hassel_text_style_1";
    static final String SECOND = "video_hassel_text_style_2";
    enum Stage { OTHER, SIZE, LAYOUT, FONT, ELIGIBLE }
    record Decision(Stage stage, JSONObject replacement) {}
    private static final Decision OTHER = new Decision(Stage.OTHER, null);
    private static final Decision SIZE = new Decision(Stage.SIZE, null);
    private static final Decision LAYOUT = new Decision(Stage.LAYOUT, null);
    private static final Decision FONT = new Decision(Stage.FONT, null);
    private static final int FIRST_TEXT = (1 << 3) | (1 << 7) | (1 << 9) | (1 << 10) | (1 << 12)
            | (1 << 13) | (1 << 15) | (1 << 16) | (1 << 18) | (1 << 19) | (1 << 29);
    private static final int SECOND_TEXT = (1 << 3) | (1 << 7) | (1 << 9) | (1 << 11);

    private HasselVideoPolicy() {}

    static boolean accepts(String style, String brand, boolean capture, boolean gallery,
                           boolean visual, boolean settings, boolean export, boolean testPath,
                           JSONObject source) {
        return !(capture || gallery || visual || settings || export || testPath)
                && "HASSELBLAD".equals(brand) && (FIRST.equals(style) || SECOND.equals(style))
                && source != null && style.equals(source.opt("styleId"));
    }

    static Decision inspect(boolean capture, String style, JSONObject source, JSONObject bitmap) throws JSONException {
        boolean first = FIRST.equals(style);
        if (capture || (!first && !SECOND.equals(style)) || source == null || bitmap == null
                || !style.equals(source.opt("styleId"))) return OTHER;
        JSONArray maps = source.optJSONArray("bitmaps");
        if (maps == null || maps.length() != 1 || maps.opt(0) != bitmap
                || !number(source, "baseImageSize", 360) || !number(bitmap, "direction", 4)
                || !number(bitmap, "width", -1) || !number(bitmap, "height", first ? 56 : 36))
            return LAYOUT;
        JSONObject composite = bitmap.optJSONObject("composite");
        if (composite == null || !number(composite, "textSize", 2)) return SIZE;
        Shape shape = new Shape(first);
        if (!shape.visit(bitmap.optJSONArray("elements"), 0, false) || !shape.complete()) return LAYOUT;
        if (!shape.local) return FONT;
        JSONObject copy = (JSONObject) new CopyBudget().copy(bitmap, 0);
        Shape target = new Shape(first);
        if (!target.visit(copy.optJSONArray("elements"), 0, true) || !target.complete() || !target.local)
            return LAYOUT;
        // composite.textSize goes into extension metadata. Only paint and logo sizes affect the draw.
        return new Decision(Stage.ELIGIBLE, copy);
    }

    private static boolean number(JSONObject obj, String name, int expected) {
        return obj.opt(name) instanceof Number n && n.doubleValue() == expected;
    }

    private static boolean near(JSONObject obj, String name, float expected) {
        return obj.opt(name) instanceof Number n && Math.abs(n.doubleValue() - expected) < 0.001;
    }

    private static final class Shape {
        final boolean first;
        final int allowed;
        int count, seen;
        boolean logo;
        boolean local = true;

        Shape(boolean first) {
            this.first = first;
            allowed = first ? FIRST_TEXT : SECOND_TEXT;
        }

        boolean complete() { return seen == allowed && logo; }

        boolean visit(JSONArray list, int depth, boolean apply) throws JSONException {
            if (list == null || depth > 8 || list.length() > 64) return false;
            for (int i = 0; i < list.length(); ++i) {
                if (++count > 64) return false;
                JSONObject node = list.optJSONObject(i);
                if (node == null || !(node.opt("id") instanceof Number idValue)) return false;
                int id = idValue.intValue();
                if (idValue.doubleValue() != id) return false;
                JSONObject content = node.optJSONObject("content");
                if (content == null || !(content.opt("type") instanceof String type)) return false;
                if ("elements".equals(type)) {
                    if (!visit(node.optJSONArray("elements"), depth + 1, apply)) return false;
                } else if ("text".equals(type)) {
                    if (id < 0 || id > 30 || (allowed & (1 << id)) == 0 || (seen & (1 << id)) != 0)
                        return false;
                    seen |= 1 << id;
                    boolean primary = id == 3;
                    int textSource = primary ? 0 : first && id != 19 ? 1 : -1;
                    JSONObject paint = node.optJSONObject("paint");
                    if (!number(content, "textSource", textSource) || paint == null
                            || !number(paint, "textSize", primary ? 11 : first ? 9 : 10)) return false;
                    // Never resolve paths or open resources. Unresolved online markers stay stock.
                    if (!(number(paint, "fontType", 0) || number(paint, "fontType", 1))
                            || !(paint.opt("font") instanceof String font) || font.isEmpty()
                            || font.contains("://")) local = false;
                    // Gallery WatermarkStyleOperatorImpl.a(2,3), including C and D corrections.
                    if (apply) paint.put("textSize", primary ? first ? 14 : 12 : 10);
                } else if ("image".equals(type)) {
                    if (logo || id != (first ? 2 : 5)) return false;
                    logo = true;
                    if (!first) {
                        if (!near(content, "width", 88.2f * 1.1f)
                                || !near(content, "height", 10.53f * 1.1f)) return false;
                        if (apply) {
                            content.put("width", (Object) (88.2f * 1.2f));
                            content.put("height", (Object) (10.53f * 1.2f));
                        }
                    }
                } else if (!"space".equals(type) && !"shape".equals(type)) return false;
            }
            return true;
        }
    }

    /** Preserve unknown fields without serializing user text or URIs. */
    private static final class CopyBudget {
        int remaining = 4096;
        Object copy(Object value, int depth) throws JSONException {
            if (depth > 24 || --remaining < 0) throw new JSONException("Overlay complexity");
            if (value instanceof JSONObject obj) {
                if (obj.length() > remaining) throw new JSONException("Object size");
                JSONObject out = new JSONObject();
                for (Iterator<String> keys = obj.keys(); keys.hasNext();) {
                    String name = keys.next();
                    out.put(name, copy(obj.get(name), depth + 1));
                }
                return out;
            }
            if (value instanceof JSONArray array) {
                if (array.length() > remaining) throw new JSONException("Array size");
                JSONArray out = new JSONArray();
                for (int i = 0; i < array.length(); i++) out.put(copy(array.get(i), depth + 1));
                return out;
            }
            if (value == JSONObject.NULL || value instanceof Boolean || value instanceof String
                    || value instanceof Number) return value;
            throw new JSONException("Unexpected overlay value");
        }
    }
}
