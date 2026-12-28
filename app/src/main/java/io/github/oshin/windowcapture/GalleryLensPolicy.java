// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

/** Only the stock, localized categories. Never infer a lens from a focal length. */
final class GalleryLensPolicy {
    static final String KEY = Config.GALLERY_LENS_DETAILS;
    private GalleryLensPolicy() {}

    static boolean eligible(String model, String pkg, String process) {
        return CompatibilityPolicy.device(model) && GalleryPolicy.HOST.equals(pkg)
                && GalleryPolicy.HOST.equals(process);
    }

    static boolean supported(int firstApi, boolean nativeGate) {
        return firstApi == 34 && !nativeGate;
    }

    static String resource(String kind) {
        if (kind == null) return null;
        return switch (kind) {
            case "ultra wide" -> "photopage_details_ultra_wide_camera";
            case "wide" -> "photopage_details_wide_camera";
            case "tele" -> "photopage_details_telephoto_camera";
            case "micro" -> "photopage_details_micro_camera";
            case "macro" -> "photopage_details_macro_camera";
            case "front" -> "photopage_details_front_camera";
            case "back" -> "photopage_details_back_camera";
            default -> null;
        };
    }

    static boolean show(String model, CharSequence boundModel, long imageType, long videoType,
                        boolean hidden, boolean placeholderHidden, boolean labelVisible,
                        String expected, CharSequence actual) {
        return hidden && placeholderHidden && labelVisible && imageType != 1001 && videoType != 1002
                && model != null && !model.isBlank() && !"-".equals(model) && boundModel != null
                && model.contentEquals(boundModel) && expected != null && !expected.isBlank()
                && actual != null && expected.contentEquals(actual);
    }
}
