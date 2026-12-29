// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Edits only existing rear roles in photo_mode. The SDK merges common with one role. */
final class CameraInspirationRegistryPatch {
    private static final String PREFIX = "com.oplus.ocs.camera.configure.ProtobufFeatureConfig$";
    private static final String MODE = "photo_mode";
    private static final Set<String> ROLES = Set.of("rear_main", "rear_sat", "rear_wide",
            "rear_tele", "rear_ultra_tele");
    private static final String[] FIELDS = {"FeatureName", "FeatureKeyName", "FeatureValueRange",
            "FeatureDefaultValue", "EntryType", "FeatureValueType"};
    private static final String[] VALUES = {"com.oplus.camera.feature.ai_composition",
            CameraInspirationPolicy.SETTING, "[on,off]", "off", "main_menu", "string"};

    record Result(Object table, int added, int existing, int conflicts) {
        boolean usable() { return conflicts == 0 && added + existing > 0; }
        boolean moduleOnly() { return added > 0 && existing == 0 && conflicts == 0; }
    }

    private enum Match { MISSING, PRESENT, CONFLICT }

    private static Object get(Object target, String method) throws ReflectiveOperationException {
        return target.getClass().getMethod(method).invoke(target);
    }

    private static void put(Object target, String method, Class<?> type, Object value)
            throws ReflectiveOperationException {
        target.getClass().getMethod(method, type).invoke(target, value);
    }

    private static Object build(Object builder) throws ReflectiveOperationException {
        return get(builder, "build");
    }

    private static String value(Object feature, List<String> pool, int i)
            throws ReflectiveOperationException {
        int index = (Integer) get(feature, "get" + FIELDS[i] + "Index");
        return pool.get(index);
    }

    // Either name or key can already own the slot. Do not repair ambiguous OEM rows.
    private static Match match(Object type, List<String> pool) throws ReflectiveOperationException {
        Match result = Match.MISSING;
        for (Object feature : (List<?>) get(type, "getFeatureListList")) {
            boolean name = VALUES[0].equals(value(feature, pool, 0));
            boolean key = VALUES[1].equals(value(feature, pool, 1));
            if (!name && !key) continue;
            if (!name || !key || result != Match.MISSING) return Match.CONFLICT;
            for (int i = 2; i < VALUES.length; i++) {
                String field = value(feature, pool, i);
                if (i == 4 && List.of(field.split(",")).contains("main_menu")) continue;
                if (!VALUES[i].equals(field)) return Match.CONFLICT;
            }
            result = Match.PRESENT;
        }
        return result;
    }

    private static Object row(Object table, List<String> pool, Class<?> featureClass)
            throws ReflectiveOperationException {
        Object feature = featureClass.getMethod("newBuilder").invoke(null);
        for (int i = 0; i < VALUES.length; i++) {
            int id = pool.indexOf(VALUES[i]);
            if (id < 0) {
                id = pool.size();
                pool.add(VALUES[i]);
                put(table, "addStrPool", String.class, VALUES[i]);
            }
            put(feature, "set" + FIELDS[i] + "Index", int.class, id);
        }
        return build(feature);
    }

    static Result apply(Object table, ClassLoader loader) throws ReflectiveOperationException {
        Object cameras = get(table, "getCameraFeatureTable");
        Object photo = ((Map<?, ?>) get(cameras, "getModeFeatureTablesMap")).get(MODE);
        if (photo == null) throw new IllegalStateException("photo_mode missing");
        List<String> pool = new ArrayList<>();
        for (Object item : (List<?>) get(table, "getStrPoolList")) pool.add((String) item);
        Map<?, ?> types = (Map<?, ?>) get(photo, "getCameraTypeFeatureTablesMap");
        List<Integer> missing = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int existing = 0, conflicts = 0;
        Match common = Match.MISSING;
        for (var entry : types.entrySet()) {
            int id = (Integer) entry.getKey();
            String role = pool.get(id);
            if (!ROLES.contains(role) && !"common".equals(role)) continue;
            if (!seen.add(role)) throw new IllegalStateException("Ambiguous camera role");
            Match match = match(entry.getValue(), pool);
            if ("common".equals(role)) {
                common = match;
            } else {
                switch (match) {
                    case MISSING -> missing.add(id);
                    case PRESENT -> existing++;
                    case CONFLICT -> conflicts++;
                }
            }
        }
        if (common != Match.MISSING) {
            // An inherited entry must not be duplicated or shadowed.
            if (common == Match.CONFLICT || existing + conflicts > 0) return new Result(table, 0, 0, 1);
            return new Result(table, 0, missing.size(), 0);
        }
        // The capability and preference store are shared across camera roles. Avoid
        // mixing a new row with a pre-existing or conflicting owner of the same key.
        if (conflicts > 0 || (existing > 0 && !missing.isEmpty())) {
            return new Result(table, 0, existing, Math.max(1, conflicts));
        }
        if (missing.isEmpty()) return new Result(table, 0, existing, 0);

        Class<?> featureClass = Class.forName(PREFIX + "Feature", false, loader);
        Class<?> typeClass = Class.forName(PREFIX + "CameraTypeFeatureTable", false, loader);
        Class<?> modeClass = Class.forName(PREFIX + "ModeFeatureTable", false, loader);
        Class<?> cameraClass = Class.forName(PREFIX + "CameraFeatureTable", false, loader);
        Object builder = get(table, "toBuilder");
        Object modeBuilder = get(photo, "toBuilder");
        Object feature = row(builder, pool, featureClass);
        var add = modeBuilder.getClass().getMethod("putCameraTypeFeatureTables", int.class, typeClass);
        for (int id : missing) {
            Object type = get(types.get(id), "toBuilder");
            put(type, "addFeatureList", featureClass, feature);
            add.invoke(modeBuilder, id, build(type));
        }
        Object camera = get(cameras, "toBuilder");
        camera.getClass().getMethod("putModeFeatureTables", String.class, modeClass)
                .invoke(camera, MODE, build(modeBuilder));
        put(builder, "setCameraFeatureTable", cameraClass, build(camera));
        return new Result(build(builder), missing.size(), existing, conflicts);
    }
}
