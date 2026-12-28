// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.ToIntFunction;

/** One native photo group. The two catalogs are private views of the same OEM list. */
final class DirectorPhotos {
    private static final int WAITING = 0, ACTIVE = 1, RETIRED = 2;
    static final List<PhotoColors.Color> FILTERS = List.of(
            new PhotoColors.Color(new StreetCatalog.Item(59, "jw_surprise.CUBE.rgb.bin", "camera_filter_jangwen_surprise"),
                    "8c29eb710c8b86b74c225ecb218fd6ef69a78d62e5a708c17a973f2856e15dc1",
                    "a300ad84b824e069205688eb6b2b65ccae1ef5bb86e35182911fc8ef638788fa"),
            new PhotoColors.Color(new StreetCatalog.Item(60, "jw_sun.CUBE.rgb.bin", "camera_filter_jangwen_sun"),
                    "1a8f8134fac38d2faef3ea6c1552ba6941384aa0e71fd8c401834c10201f58a4",
                    "3b32284cc53a6557d8f86edcb81a9ea751bbe7aceac4ec4f2646f97c555c9d8a"),
            new PhotoColors.Color(new StreetCatalog.Item(61, "drjw1994.bin", "camera_filter_jangwen_brilliant"),
                    "277946777f576972b02ea3e8311e1a655b493c273a14143db09b402ca412682b",
                    "d2f4043081732fbec2649b3596f29033584c15d2ca03b9e8b820ac4da8def009"),
            // The OEM ships a 17-point Meishe table for this style and a 32-point camera table.
            new PhotoColors.Color(new StreetCatalog.Item(62, "drjw2010.bin", "camera_filter_jangwen_BW"),
                    "98710e312b415f79fea431e9ec42dd967632afb352dbbdfeed3881b212ed31a8",
                    "74b199cf1432acae2d418480ea666c809d6d5a7c9cec7b2b7346ce2b47bc5b13", 14855));

    record Tag(boolean present, String raw, boolean effective) {
        boolean zero() { return present && "0".equals(raw) && !effective; }
        boolean one() { return present && "1".equals(raw) && effective; }
        boolean modern() { return zero() || (!present && raw == null && !effective); }
    }

    record Reading(Tag product, Tag rus, Tag older, String preference) {
        boolean eligible() {
            // CameraManager.V1 leaves the SDK value alone on a successful null read.
            return product.zero() && rus.one() && older.modern()
                    && (preference == null || "on".equals(preference));
        }
    }

    interface Source {
        boolean ready();
        Reading read() throws ReflectiveOperationException;
    }

    /** Only previously published indices are quarantined. A normal list refresh releases valid slots. */
    static final class Offsets {
        private final Map<Integer, String> issued = new ConcurrentHashMap<>();

        void supersede(DirectorPhotos old) {
            old.retire();
            if (old.wasLive()) {
                var types = old.extended.types();
                for (int i = old.first; i < types.size(); i++) issued.put(i, types.get(i));
            }
        }

        boolean empty() { return issued.isEmpty(); }
        boolean contains(int index) { return issued.containsKey(index); }
        boolean stale(int index, StreetCatalog selected) {
            String previous = issued.get(index);
            return previous != null && (selected == null || index >= selected.types().size()
                    || !previous.equals(selected.types().get(index)));
        }

        void bound(StreetCatalog selected) {
            if (!empty()) issued.keySet().removeIf(i -> i < selected.types().size());
        }
    }

    private final Source source;
    private final AtomicInteger phase = new AtomicInteger(WAITING);
    private volatile boolean published;
    final StreetCatalog extended;
    final int first;

    private DirectorPhotos(Source source, StreetCatalog extended) {
        this.source = source;
        this.extended = extended;
        first = extended.types().size() - FILTERS.size();
    }

    static boolean occupied(List<?> list) {
        for (var filter : FILTERS) if (list.contains(filter.item().type())) return true;
        return false;
    }

    static DirectorPhotos prepare(StreetCatalog base, Source source, ToIntFunction<PhotoColors.Color> validate) {
        if (source == null || base == null || occupied(base.types())
                || base.types().size() + FILTERS.size() > StreetCatalog.MAX_INDEX + 1) return null;
        var types = new ArrayList<>(base.types());
        var names = new ArrayList<>(base.titles());
        for (var color : FILTERS) {
            int title = validate.applyAsInt(color);
            if (title <= 0 || names.contains(title)) return null;
            types.add(color.item().type());
            names.add(title);
        }
        return new DirectorPhotos(source, new StreetCatalog(List.copyOf(types), List.copyOf(names), base.originalSize()));
    }

    boolean live() {
        if (retired()) return false;
        try {
            if (!source.ready()) {
                if (phase.get() == ACTIVE) retire();
                return false;
            }
            Reading before = source.read();
            if (!before.eligible() || !before.equals(source.read()) || !source.ready()) {
                retire();
                return false;
            }
            phase.compareAndSet(WAITING, ACTIVE);
            if (phase.get() != ACTIVE) return false;
            published = true;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            retire();
            return false;
        }
    }

    void retire() { phase.set(RETIRED); }
    boolean wasLive() { return published; }
    boolean retired() { return phase.get() == RETIRED; }
    boolean index(int index) { return index >= first && index < extended.types().size(); }

    static StreetCatalog.Item paletteOwner(String key) {
        if (key == null || !key.startsWith("key_palette_")) return null;
        for (var filter : FILTERS) {
            var item = filter.item();
            for (var field : List.of("intensity", "contrast", "saturation"))
                if (item.palette(field).equals(key)) return item;
        }
        return null;
    }

    static boolean type(Object type) {
        if (!(type instanceof String value)) return false;
        for (var filter : FILTERS) {
            String path = filter.item().type();
            if (value.equals(path) || value.startsWith(path + ",")) return true;
        }
        return false;
    }
}
