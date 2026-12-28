// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/** Validate the two local OEM assets before using a filter. Never change the published IPU group. */
final class PhotoColors {
    private PhotoColors() {}

    record Color(StreetCatalog.Item item, String rgb, String ms, int msBytes) {
        Color(StreetCatalog.Item item, String rgb, String ms) {
            this(item, rgb, ms, 98480);
        }
        boolean matches(File directory) {
            try {
                return exact(new File(directory, "filters_lut/" + item.type()), 131072, rgb)
                        && exact(new File(directory, "meishe_lut/" + item.type()), msBytes, ms);
            } catch (IOException | NoSuchAlgorithmException | RuntimeException unavailable) {
                return false;
            }
        }
    }

    static final List<Color> COLORS = List.of(
            new Color(new StreetCatalog.Item(71, "red-red.cube.rgb.bin", "video_filter_red"),
                    "ccc0e432e2c99ea530d4c1e3277832e784d7e0ad694898cc8f1d4ec94c7576cc",
                    "8d097778624695b03ddef2de3134138e3d6672d73cd393d55f964c33ecfc2627"),
            new Color(new StreetCatalog.Item(72, "tree-green.cube.rgb.bin", "video_filter_green"),
                    "5e35d46ecd10e00478b5d2686197bef1e11a57e4b0cbef9fed08a9d37ef2972b",
                    "834879525e05dadaa41ecbbf406d5b9acad618e0a69defb7f3e89e146210a349"),
            new Color(new StreetCatalog.Item(73, "sky-blue.cube.rgb.bin", "video_filter_blue"),
                    "d972b5e95efbca7bf524f7a9f0bc9fa5c3eaa70da69067f5ac8401c75d44554b",
                    "228f1e09b73cff2234196aa20ae83bd5c6e3b9ca0133e851bc62317b2efcfff2"));

    private static boolean exact(File file, int size, String expected)
            throws IOException, NoSuchAlgorithmException {
        if (!file.isFile() || !file.canRead() || file.length() != size) return false;
        var digest = MessageDigest.getInstance("SHA-256");
        byte[] block = new byte[8192];
        try (var input = new FileInputStream(file)) {
            for (int left = size; left > 0;) {
                int n = input.read(block, 0, Math.min(left, block.length));
                if (n <= 0) return false;
                digest.update(block, 0, n);
                left -= n;
            }
            if (input.read() != -1) return false;
        }
        byte[] actual = digest.digest();
        for (int i = 0; i < actual.length; i++) {
            if ((actual[i] & 255) != Integer.parseInt(expected.substring(i * 2, i * 2 + 2), 16)) return false;
        }
        return true;
    }

    // Start with a validated original photo group, optionally extended by RC2.
    // Preflight the entire delta so a full catalog cannot partially displace RC2.
    static StreetCatalog append(StreetCatalog base, ToIntFunction<Color> checkedTitle) {
        if (base == null) return null;
        var types = new ArrayList<>(base.types());
        var titles = new ArrayList<>(base.titles());
        for (Color color : COLORS) {
            if (types.contains(color.item.type())) continue;
            int title = checkedTitle.applyAsInt(color);
            if (title <= 0 || titles.contains(title)) continue;
            if (types.size() > StreetCatalog.MAX_INDEX) return base;
            titles.add(title);
            types.add(color.item.type());
        }
        return types.size() == base.types().size() ? base
                : new StreetCatalog(List.copyOf(types), List.copyOf(titles), base.originalSize());
    }
}
