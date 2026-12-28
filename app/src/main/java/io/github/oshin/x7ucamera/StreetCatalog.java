// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Photo and street groups are OEM data. Never edit either, nor rely on their index order. */
record StreetCatalog(List<String> types, List<Integer> titles, int originalSize) {
    static final String INDEX = "key_filter_index";
    static final String REMOTE = "key_street_filter_remote_sensing_index";
    static final String PREVIOUS = "key_filter_prev_selected_filterType";
    static final Set<String> KEYS = Set.of(INDEX, REMOTE, PREVIOUS);
    private static final String BASE = "/com.oplus.camera_preferences";
    private static final String REAR = BASE + "_0";
    static final int MAX_INDEX = 100;

    record Item(int code, String type, String label) {
        String intensity() { return "key_palette_intensity_common_" + type + "_rear"; }
    }

    static final List<Item> ITEMS = List.of(
            new Item(81, "OPLUSR0604.cube.rgb.bin", "street_filter_jie_pai"),
            new Item(82, "DL_L_B6.cube.rgb.bin", "street_filter_guang_ying"),
            new Item(83, "Martin.cube.rgb.bin", "street_filter_90s_pop"),
            new Item(84, "Cold.cube.rgb.bin", "street_filter_refresh"),
            new Item(85, "Texture-70.cube.rgb.bin", "street_filter_playback"),
            new Item(86, "White.cube.rgb.bin", "street_filter_silent"),
            new Item(87, "DL_D_G4.cube.rgb.bin", "street_filter_xi_ju"));

    interface Assets {
        boolean valid(Item item, int id);
    }

    static StreetCatalog original(List<?> photo, List<?> names) {
        if (!validGroup(photo, names) || !"default".equals(photo.get(0))) return null;
        List<String> types = new ArrayList<>();
        List<Integer> titles = new ArrayList<>();
        for (int i = 0; i < photo.size(); i++) {
            types.add((String) photo.get(i));
            titles.add((Integer) names.get(i));
        }
        return new StreetCatalog(List.copyOf(types), List.copyOf(titles), photo.size());
    }

    static StreetCatalog merge(List<?> photo, List<?> photoNames, List<?> street,
                               List<?> streetNames, Assets supported) {
        if (!validGroup(photo, photoNames) || !validGroup(street, streetNames)
                || !"default".equals(photo.get(0))) return null;
        List<String> types = new ArrayList<>();
        List<Integer> titles = new ArrayList<>();
        for (int i = 0; i < photo.size(); i++) {
            types.add((String) photo.get(i));
            titles.add((Integer) photoNames.get(i));
        }
        for (Item item : ITEMS) {
            int idx = street.indexOf(item.type);
            if (idx < 0 || types.contains(item.type)) continue;
            int title = (Integer) streetNames.get(idx);
            if (titles.contains(title) || !supported.valid(item, title)) continue;
            if (types.size() > MAX_INDEX) return null;
            types.add(item.type);
            titles.add(title);
        }
        return new StreetCatalog(List.copyOf(types), List.copyOf(titles), photo.size());
    }

    private static boolean validGroup(List<?> types, List<?> titles) {
        if (types == null || titles == null || types.isEmpty() || types.size() > MAX_INDEX + 1
                || types.size() != titles.size()) return false;
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < types.size(); i++) {
            if (!(types.get(i) instanceof String type) || type.isBlank() || !seen.add(type)
                    || !(titles.get(i) instanceof Integer id) || id <= 0) return false;
        }
        return true;
    }

    int count() { return types.size() - originalSize; }

    boolean added(Object type) {
        return type instanceof String name && types.indexOf(name) >= originalSize;
    }

    // Android's DataKey constructor uses the scheme as the store name for derived
    // strengths. Never widen the index or previous-type keys to these extra paths.
    boolean intensity(String key) {
        if (key == null || !key.startsWith("key_palette_intensity_common_")) return false;
        for (var item : ITEMS) if (added(item.type) && item.intensity().equals(key)) return true;
        for (var color : PhotoColors.COLORS) {
            Item item = color.item();
            if (added(item.type) && item.intensity().equals(key)) return true;
        }
        return false;
    }

    boolean owns(String scheme, String authority, String path, String key, Object value, boolean inPhoto) {
        if (!inPhoto || count() == 0 || !"com.oplus.camera".equals(authority)
                || !("mmkv".equals(scheme) || "sp".equals(scheme)) || key == null) return false;
        if (INDEX.equals(key) || REMOTE.equals(key)) {
            // A swipe writes intermediate indices, including native indices, before its final
            // destination is known. Keep the whole ordinary rear-photo selection in memory.
            return REAR.equals(path) && value instanceof Integer i && i >= 0 && i < types.size();
        }
        if (PREVIOUS.equals(key)) return (REAR.equals(path) || BASE.equals(path)) && added(value);
        return value instanceof Integer && intensity(key) && (("/" + scheme).equals(path)
                || REAR.equals(path) || BASE.equals(path));
    }
}
