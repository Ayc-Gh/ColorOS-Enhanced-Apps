// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

/** Hardware boundary only. Each scoped host resolves its own interfaces. */
public final class CompatibilityPolicy {
    private CompatibilityPolicy() {}

    public static boolean device(String model) {
        return "PHY110".equals(model);
    }
}
