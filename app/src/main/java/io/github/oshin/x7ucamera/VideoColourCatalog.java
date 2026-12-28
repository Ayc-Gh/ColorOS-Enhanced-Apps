// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/** A copy of a single verified video group. Its indices never outlive the presenter. */
record VideoColourCatalog(List<String> types, List<Integer> titles, int baseSize) {
    static final String MODE = "commonVideo";
    static final String INDEX = "key_video_filter_index";
    static final String LAST = "key_filter_prev_selected_filterType";
    static final String PREVIOUS = "feature_previous_filter_index";
    static final String PRESET = "key_master_mode_current_preset_index";
    static final String BASE = "/com.oplus.camera_preferences";
    static final String REAR = BASE + "_0";
    static final List<PhotoColors.Color> ITEMS = PhotoColors.COLORS;
    private static final Set<String> EXISTING_VIDEO = Set.of("portra400_normal.bin",
            "positive_normal.bin", "blackandwhite_HC_normal.bin");
    static final Set<String> PALETTE = palette();
    static final Set<String> KEYS;
    static {
        var keys = new HashSet<>(PALETTE);
        // dg.x.x4 writes r9.f.t2 even for commonVideo. It is the rear
        // street-sensing slot, independent of E1 and the in-memory current index.
        keys.addAll(List.of(INDEX, LAST, PREVIOUS, PRESET, StreetCatalog.REMOTE));
        KEYS = Set.copyOf(keys);
    }

    private static Set<String> palette() {
        var keys = new HashSet<String>();
        for (var color : ITEMS) for (var parameter : List.of("intensity", "contrast", "saturation"))
            keys.add("key_palette_" + parameter + "_commonVideo_" + color.item().type() + "_rear");
        return Set.copyOf(keys);
    }

    static boolean rear(Object mode, Object kind, boolean main, boolean front, boolean external) {
        return MODE.equals(mode) && MODE.equals(kind) && main && !front && !external;
    }

    static boolean eligible(String raw, boolean enabled, int reconcile) {
        return !enabled && reconcile <= 0 && ("0".equals(raw) || "false".equalsIgnoreCase(raw));
    }

    static VideoColourCatalog build(Object rows, List<?> base, List<?> names, ToIntFunction<PhotoColors.Color> resolve) {
        return build(rows, base, names, ITEMS, resolve);
    }

    static VideoColourCatalog build(Object rows, List<?> base, List<?> names,
                                    List<PhotoColors.Color> selected, ToIntFunction<PhotoColors.Color> resolve) {
        if (!(rows instanceof List<?> raw) || base == null || names == null || base.isEmpty()
                || base.size() + selected.size() > 101 || !"default".equals(base.get(0))
                || base.size() != names.size() || raw.isEmpty() || base.size() < raw.size()) return null;
        var types = new ArrayList<String>();
        var titles = new ArrayList<Integer>();
        var unique = new HashSet<String>();
        for (int i = 0; i < base.size(); i++) {
            if (!(base.get(i) instanceof String file) || file.isBlank() || !unique.add(file)
                    || !(names.get(i) instanceof Integer id) || id <= 0) return null;
            // The existing RC4 option may append its own named films after the unmodified IPU prefix.
            if (i >= raw.size()) {
                if (!EXISTING_VIDEO.contains(file)) return null;
            } else if (!(raw.get(i) instanceof Map<?, ?> row)
                    || !file.equals(row.get("drawing_item_filter_type"))
                    || !id.equals(row.get("drawing_item_filter_name"))) return null;
            types.add(file);
            titles.add(id);
        }
        for (var color : selected) {
            int id = resolve.applyAsInt(color);
            if (id <= 0 || titles.contains(id) || !unique.add(color.item().type())) return null;
            types.add(color.item().type());
            titles.add(id);
        }
        return new VideoColourCatalog(List.copyOf(types), List.copyOf(titles), base.size());
    }

    boolean matches(List<?> current, List<?> labels) {
        return types.subList(0, baseSize).equals(current) && titles.subList(0, baseSize).equals(labels);
    }

    boolean added(int i) { return i >= baseSize && i < types.size(); }

    static boolean indexPath(String scheme, String authority, String path) {
        return "com.oplus.camera".equals(authority) && ("mmkv".equals(scheme) || "sp".equals(scheme))
                && (BASE.equals(path) || REAR.equals(path));
    }

    static boolean owns(String scheme, String authority, String path, String key,
                        boolean scoped, boolean preset) {
        if (!"com.oplus.camera".equals(authority) || key == null || !KEYS.contains(key)) return false;
        if (PREVIOUS.equals(key)) return scoped && "memory".equals(scheme) && BASE.equals(path);
        if (!"mmkv".equals(scheme) && !"sp".equals(scheme)) return false;
        boolean primary = indexPath(scheme, authority, path);
        if (StreetCatalog.REMOTE.equals(key)) return scoped && REAR.equals(path);
        if (PRESET.equals(key)) return preset && scoped && primary;
        if (INDEX.equals(key) || LAST.equals(key)) return scoped && primary;
        return primary || ("/" + scheme).equals(path);
    }
}
