// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class GalleryFrameDefaultsTest {
    private static final String ID = "realme_brand_imprint_inspirationPhoto_";
    private static final class Bus {}
    private static class VM { Bus b = new Bus(); }
    private static final class Controller extends VM { boolean y; State u, s; }
    private static final class Apply {
        final Controller a = new Controller();
        Object invoke(Object value) { return value; }
    }
    private static final class State {
        final Info k = new Info();
        State(Style style) { k.c = style; }
    }
    private static final class Info { Style c; }
    private static final class Fill {
        int backgroundType;
        String color, backgroundPath;
        boolean needSelectColor;
        Fill(int type, String color, String path, boolean sampling) {
            this.backgroundType = type;
            this.color = color;
            this.backgroundPath = path;
            this.needSelectColor = sampling;
        }
    }
    private static final class ConfigCopy {
        String styleId, backgroundPath, backgroundColor;
        int backgroundType;
        List<?> bitmapUserConfigs;
    }
    private static final class Style {
        String styleId;
        Fill background;
        Style(String id, Fill f) { styleId = id; background = f; }
        ConfigCopy exportWatermarkStyleUserConfig() {
            ConfigCopy c = new ConfigCopy();
            c.styleId = styleId;
            c.backgroundType = background.backgroundType;
            c.backgroundColor = background.color;
            c.backgroundPath = background.backgroundPath;
            c.bitmapUserConfigs = List.of(new Object());
            return c;
        }
    }
    private static GalleryFrameDefaults resolve(Class<?> config) throws ReflectiveOperationException {
        return new GalleryFrameDefaults(Apply.class, Controller.class, VM.class, Bus.class, State.class,
                Info.class, Style.class, Fill.class, config);
    }
    private final GalleryFrameDefaults api;
    public GalleryFrameDefaultsTest() throws Exception { api = resolve(ConfigCopy.class); }

    private static Apply editor(String id, Fill initial) {
        Apply action = new Apply();
        action.a.u = new State(new Style(id, initial));
        action.a.s = new State(new Style(id, new Fill(0, "#EEEEEE", null, true)));
        return action;
    }
    @Test public void allTemplatesRestoreThePreviousPreferenceOnly() throws Exception {
        for (int i = 1; i <= 3; i++) {
            String id = ID + i;
            for (Fill fill : List.of(new Fill(0, "#FFFFFF", null, false), new Fill(0, "#000000", "", false),
                    new Fill(0, "#1E1E1E", null, false), new Fill(2, "#EEEEEE", "original", false))) {
                Apply app = editor(id, fill);
                Style actual = app.a.s.k.c;
                assertTrue(api.initial(app.a.u, id));
                assertFalse(api.initial(app.a.s, id));
                var action = api.plan(app, app.a.b, id);
                assertNotNull(action);
                ConfigCopy saved = actual.exportWatermarkStyleUserConfig();
                var copy = (ConfigCopy) api.preserve(action, actual, saved);
                assertNotSame(saved, copy);
                assertSame(saved.bitmapUserConfigs, copy.bitmapUserConfigs);
                assertEquals(fill.color, copy.backgroundColor);
                assertEquals(fill.backgroundType, copy.backgroundType);
                assertEquals(fill.backgroundPath, copy.backgroundPath);
                assertEquals(id, copy.styleId);
                assertEquals("#EEEEEE", saved.backgroundColor);
                assertEquals(0, saved.backgroundType);
                assertNull(saved.backgroundPath);
                assertTrue(actual.background.needSelectColor);
                assertEquals("#EEEEEE", actual.background.color);
                assertSame(fill, app.a.u.k.c.background);
            }
        }
    }
    @Test public void cameraDifferentEditorTemplateAndUnknownInputNeverMatch() throws Exception {
        String id = ID + 1;
        Apply app = editor(id, new Fill(0, "#FFFFFF", null, false));
        Bus b = app.a.b;
        assertNull(api.plan(app, null, id));
        assertNull(api.plan(app, new Bus(), id));
        assertNull(api.plan(app, b, ID + 2));
        app.a.y = true;
        assertNull(api.plan(app, b, id));
        app.a.y = false;
        app.a.s.k.c.styleId = ID + 3;
        assertNull(api.plan(app, b, id));
        app.a.s.k.c.styleId = id;
        app.a.u.k.c.styleId = "other";
        assertNull(api.plan(app, b, id));
        app.a.u.k.c.styleId = id;
        for (Fill f : Arrays.asList(null, new Fill(0, "#EEEEEE", null, false),
                new Fill(0, "#FFFFFF", null, true), new Fill(1, "#FFFFFF", null, false))) {
            app.a.u.k.c.background = f;
            assertNull(api.plan(app, b, id));
        }
        app.a.u = app.a.s;
        assertNull(api.plan(app, b, id));
        app.a.u = null;
        assertNull(api.plan(app, b, id));
        Apply unrelated = editor("other", new Fill(0, "#FFFFFF", null, false));
        assertNull(api.plan(unrelated, unrelated.a.b, "other"));
    }
    @Test public void noChangeOnNativeReselectionOrObsoleteCallbacks() throws Exception {
        String id = ID + 1;
        Apply app = editor(id, new Fill(0, "#FFFFFF", null, false));
        Style s = app.a.s.k.c;
        ConfigCopy saved = s.exportWatermarkStyleUserConfig();
        var plan = api.plan(app, app.a.b, id);
        assertSame(saved, api.preserve(null, s, saved));
        assertSame(saved, api.preserve(plan, new Style(id, s.background), saved));
        assertNull(api.preserve(plan, s, null));
        saved.styleId = ID + 3;
        assertSame(saved, api.preserve(plan, s, saved));
        saved.styleId = id;
        saved.backgroundPath = "changed";
        assertSame(saved, api.preserve(plan, s, saved));
        saved.backgroundPath = null;
        for (Fill other : List.of(new Fill(0, "#FFFFFF", null, false),
                new Fill(0, "#1E1E1E", null, false), new Fill(2, "#EEEEEE", null, false),
                new Fill(0, "#EEEEEE", null, false), new Fill(0, "#123456", null, true))) {
            s.background = other;
            assertNull(api.plan(app, app.a.b, id));
            assertSame(saved, api.preserve(plan, s, saved));
        }
    }
    @Test public void photoPageAndFormatChecksAreIndependent() {
        assertTrue(GalleryFramePolicy.source("oplus.normal", "gallery", true, false, false, false, false));
        for (Object edit : Arrays.asList(null, "", "oplus.normal", "oplus.camera"))
            for (String caller : Arrays.asList(null, "gallery", "gallery_from_camera", "file"))
                for (Object cam : Arrays.asList(null, false, true, "false"))
                    for (int mask = 0; mask < 16; mask++) {
                        boolean yes = "oplus.normal".equals(edit) && "gallery".equals(caller)
                                && Boolean.FALSE.equals(cam) && mask >= 1 && mask <= 3;
                        assertEquals(yes, GalleryFramePolicy.source(edit, caller, (mask & 1) != 0,
                                (mask & 2) != 0, (mask & 4) != 0, (mask & 8) != 0, cam));
                    }
        for (Object mime : Arrays.asList(null, "image/jpeg", "image/jpg", "video/mp4", "image/heif", "image/gif"))
            for (int type = -1; type <= 3; type++)
                for (long flags : new long[]{-1, 0, 1})
                    for (int mask = 0; mask < 16; mask++)
                        assertEquals("image/jpeg".equals(mime) && type == 1 && flags != -1 && mask == 0,
                                GalleryFramePolicy.still(mime, type, flags, (mask & 1) != 0, (mask & 2) != 0,
                                        (mask & 4) != 0, (mask & 8) != 0));
    }
}
