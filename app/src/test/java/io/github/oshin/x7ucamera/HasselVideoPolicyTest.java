// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import static io.github.oshin.x7ucamera.HasselVideoPolicy.*;
import static org.junit.Assert.*;

public class HasselVideoPolicyTest {
    // Synthetic shapes only. Do not add user templates or media to the project.
    private static JSONObject element(int id, String type) throws JSONException {
        return new JSONObject().put("id", id).put("content", new JSONObject().put("type", type));
    }

    private static JSONObject style(boolean first) throws JSONException {
        JSONArray elements = new JSONArray();
        JSONObject logo = element(first ? 2 : 5, "image");
        logo.getJSONObject("content").put("width", first ? 19 : 97.02)
                .put("height", first ? 13.82 : 11.583);
        elements.put(logo);
        int[] ids = first ? new int[]{3,7,9,29,10,12,13,15,16,18,19} : new int[]{3,7,9,11};
        for (int id : ids) {
            JSONObject node = element(id, "text");
            node.getJSONObject("content").put("textSource", id == 3 ? 0 : first && id != 19 ? 1 : -1);
            node.put("paint", new JSONObject().put("textSize", id == 3 ? 11 : first ? 9 : 10)
                    .put("fontType", id == 3 ? 1 : 0).put("font", "example.ttf"));
            elements.put(node);
        }
        JSONObject outer = element(1, "elements").put("elements", elements);
        JSONObject map = new JSONObject().put("direction", 4).put("width", -1)
                .put("height", first ? 56 : 36)
                .put("composite", new JSONObject().put("textSize", 2).put("position", 3))
                .put("elements", new JSONArray().put(outer))
                .put("extra", new JSONObject().put("retained", true).put("value", JSONObject.NULL));
        return new JSONObject().put("styleId", first ? FIRST : SECOND).put("baseImageSize", 360)
                .put("bitmaps", new JSONArray().put(map));
    }

    private static JSONObject map(JSONObject source) throws JSONException {
        return source.getJSONArray("bitmaps").getJSONObject(0);
    }

    private static JSONArray elements(JSONObject bitmap) throws JSONException {
        return bitmap.getJSONArray("elements").getJSONObject(0).getJSONArray("elements");
    }

    private static JSONObject paint(JSONObject bitmap, int index) throws JSONException {
        return elements(bitmap).getJSONObject(index).getJSONObject("paint");
    }

    private static Decision decision(JSONObject source) throws JSONException {
        return inspect(false, source.getString("styleId"), source, map(source));
    }

    @Test public void acceptsOnlyHasselVideoOutsideEditorSettingsExportsAndTestPaths() throws Exception {
        for (boolean first : new boolean[]{true, false}) {
            JSONObject source = style(first);
            String id = first ? FIRST : SECOND;
            for (int m = 0; m < 64; m++) {
                assertEquals(m == 0, accepts(id, "HASSELBLAD", (m & 1) != 0, (m & 2) != 0,
                        (m & 4) != 0, (m & 8) != 0, (m & 16) != 0, (m & 32) != 0, source));
            }
            assertFalse(accepts(id, "NONE", false, false, false, false, false, false, source));
            assertFalse(accepts(id, null, false, false, false, false, false, false, source));
            assertFalse(accepts(id, "HASSELBLAD", false, false, false, false, false, false, null));
            assertFalse(accepts(first ? SECOND : FIRST, "HASSELBLAD", false, false, false,
                    false, false, false, source));
        }
    }

    @Test public void firstStyleOnlyChangesPaintSizes() throws Exception {
        JSONObject source = style(true);
        String before = source.toString();
        JSONObject copy = decision(source).replacement();
        assertNotNull(copy);
        assertNotSame(map(source), copy);
        assertEquals(14, paint(copy, 1).getInt("textSize"));
        for (int i = 2; i < elements(copy).length(); i++)
            assertEquals(10, paint(copy, i).getInt("textSize"));
        assertEquals(19, elements(copy).getJSONObject(0).getJSONObject("content").getInt("width"));
        assertEquals(2, copy.getJSONObject("composite").getInt("textSize"));
        assertEquals(3, copy.getJSONObject("composite").getInt("position"));
        assertEquals(before, source.toString());
    }

    @Test public void secondStylePreservesAuxiliaryTextAndScalesLogoExactlyOnce() throws Exception {
        JSONObject source = style(false);
        String before = source.toString();
        for (int pass = 0; pass < 2; pass++) {
            JSONObject copy = decision(source).replacement();
            assertEquals(12, paint(copy, 1).getInt("textSize"));
            for (int i = 2; i < elements(copy).length(); i++)
                assertEquals(10, paint(copy, i).getInt("textSize"));
            JSONObject logo = elements(copy).getJSONObject(0).getJSONObject("content");
            assertEquals(105.84, logo.getDouble("width"), 0.0001);
            assertEquals(12.636, logo.getDouble("height"), 0.0001);
            assertEquals(2, copy.getJSONObject("composite").getInt("textSize"));
            assertEquals(before, source.toString());
        }
    }

    @Test public void editsMadeByRendererCannotReachOriginalNestedFields() throws Exception {
        JSONObject source = style(true);
        String before = source.toString();
        JSONObject copy = decision(source).replacement();
        copy.getJSONObject("composite").put("position", 0);
        copy.getJSONObject("extra").put("retained", false);
        assertTrue(copy.getJSONObject("extra").isNull("value"));
        paint(copy, 1).put("textSize", -50);
        elements(copy).put(element(17, "shape"));
        assertEquals(before, source.toString());
    }

    @Test public void unknownVendorTemplatesCannotBorrowAValidLayout() throws Exception {
        for (String id : new String[]{"hassel_style_1", "video_hassel_text_style_3",
                "video_hassel_text_style_1_beta", "hassel_style_xpan_1", "other", ""}) {
            JSONObject source = style(true).put("styleId", id);
            assertFalse(accepts(id, "HASSELBLAD", false, false, false, false, false, false, source));
            assertNull(decision(source).replacement());
        }
    }

    @Test public void currentNativeExtraLargeAndOtherSizesRemainUntouched() throws Exception {
        for (Object size : new Object[]{0, 1, 3, 4, -1, 2.1, "2", JSONObject.NULL, true}) {
            JSONObject source = style(false);
            map(source).getJSONObject("composite").put("textSize", size);
            assertEquals(Stage.SIZE, decision(source).stage());
            assertNull(decision(source).replacement());
        }
    }

    @Test public void stillPhotosUnknownStylesAndDetachedObjectsStayOriginal() throws Exception {
        JSONObject source = style(true);
        assertNull(inspect(true, FIRST, source, map(source)).replacement());
        assertNull(inspect(false, SECOND, source, map(source)).replacement());
        assertNull(inspect(false, FIRST, source, map(style(true))).replacement());
        assertNull(inspect(false, FIRST, null, map(source)).replacement());
        for (String id : new String[]{"hassel_text_style_1", FIRST + "_extra", "video_color_style_1"}) {
            source.put("styleId", id);
            assertNull(decision(source).replacement());
        }
    }

    @Test public void noFontResolutionOrOnlineFallback() throws Exception {
        for (Object type : new Object[]{2, "1", -1, JSONObject.NULL}) {
            JSONObject source = style(true);
            paint(map(source), 1).put("fontType", type);
            assertEquals(Stage.FONT, decision(source).stage());
            assertNull(decision(source).replacement());
        }
        JSONObject source = style(false);
        paint(map(source), 1).put("font", "https://invalid.example/test");
        assertNull(decision(source).replacement());
    }

    @Test public void partialDuplicateOrUnexpectedMasksCannotPartiallyApply() throws Exception {
        JSONObject partial = style(true);
        elements(map(partial)).remove(2);
        assertNull(decision(partial).replacement());
        JSONObject duplicate = style(false);
        elements(map(duplicate)).put(elements(map(duplicate)).getJSONObject(1));
        assertNull(decision(duplicate).replacement());
        JSONObject multiple = style(false);
        multiple.getJSONArray("bitmaps").put(map(multiple));
        assertNull(decision(multiple).replacement());
        JSONObject wrong = style(false);
        map(wrong).put("direction", 0);
        assertNull(decision(wrong).replacement());
    }

    @Test public void unexpectedSizesAndIdsRemainUntouched() throws Exception {
        JSONObject source = style(false);
        elements(map(source)).getJSONObject(0).getJSONObject("content").put("width", 88.2);
        assertNull(decision(source).replacement());
        JSONObject changed = style(true);
        paint(map(changed), 1).put("textSize", 14);
        assertNull(decision(changed).replacement());
        JSONObject mixed = style(true);
        elements(map(mixed)).getJSONObject(1).put("id", 35);
        assertNull(decision(mixed).replacement());
    }

    @Test public void malformedOrCyclicDataIsBoundedBeforeRendering() throws Exception {
        JSONObject source = style(false);
        JSONObject map = map(source);
        map.put("cycle", new JSONArray().put(map));
        assertThrows(JSONException.class, () -> decision(source));
        assertEquals(11, paint(map, 1).getInt("textSize"));
        JSONObject nested = style(true);
        JSONArray list = elements(map(nested));
        list.put(element(1,"elements").put("elements", list));
        assertEquals(Stage.LAYOUT, decision(nested).stage());
    }
}
