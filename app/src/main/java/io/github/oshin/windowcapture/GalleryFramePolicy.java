// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.List;

/** Only the three native Inspiration cards in the tested Gallery version. */
final class GalleryFramePolicy {
    static final String KEY = Config.GALLERY_FRAME_COLOR;
    private static final String ID = "realme_brand_imprint_inspirationPhoto_";
    private GalleryFramePolicy() {}

    static boolean eligible(String model, String pkg, String process) {
        return CompatibilityPolicy.device(model) && GalleryPolicy.HOST.equals(pkg)
                && GalleryPolicy.HOST.equals(process);
    }

    static boolean supported(String version, long code) {
        return code == 17031014L && "17.31.14".equals(version);
    }

    static boolean template(Object id) {
        return (ID + "1").equals(id) || (ID + "2").equals(id) || (ID + "3").equals(id);
    }

    static boolean source(Object edit, String invoker, boolean photoPage, boolean fromPhoto,
                          boolean creation, boolean camera, Object fromCamera) {
        return "oplus.normal".equals(edit) && "gallery".equals(invoker)
                && (photoPage || fromPhoto) && !creation && !camera && Boolean.FALSE.equals(fromCamera);
    }

    static boolean still(Object mime, int type, long flags, boolean video, boolean live,
                         boolean hdr, boolean ultra) {
        return mime instanceof String s && "image/jpeg".equalsIgnoreCase(s)
                && type == 1 && flags != -1L && !video && !live && !hdr && !ultra;
    }

    // These are the editor's background choices, not sampled output pixels.
    record Background(int type, String color, String path, boolean sampling) {
        boolean original() {
            if (sampling) return false;
            return type == 2 || type == 0 && ("#FFFFFF".equals(color)
                    || "#1E1E1E".equals(color) || "#000000".equals(color));
        }

        boolean sampled() {
            return type == 0 && sampling && "#EEEEEE".equals(color);
        }
    }

    static boolean protect(Object bound, Object editor, Object id, Object previousId, Object currentId,
                           boolean camera, Background previous, Background current) {
        return !camera && bound != null && bound == editor && template(id)
                && id.equals(previousId) && id.equals(currentId)
                && previous != null && previous.original() && current != null && current.sampled();
    }

    /** Never modify the editor's list or replace an unfamiliar palette. */
    record Palette(Object white, Object black, Object blur, Object absorb) {
        Palette {
            if (white == null || black == null || blur == null || absorb == null
                    || white == black || white == blur || black == blur
                    || white == absorb || black == absorb || blur == absorb)
                throw new IllegalArgumentException("Unexpected background palette");
        }

        List<?> extend(Object id, Object selected, Object source) {
            if (!template(id) || !(source instanceof List<?> choices) || choices.size() != 3
                    || choices.get(0) != white || choices.get(1) != black || choices.get(2) != blur
                    || (selected != white && selected != black && selected != blur && selected != absorb))
                return null;
            return List.of(white, black, blur, absorb);
        }
    }
}
