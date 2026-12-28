// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.util.Objects;

/**
 * Per-process decision for one OEM configuration key. The camera still owns the switch and
 * every capture request. Do not replace its preference store when the OEM already enables it.
 */
final class NativeOptionGate {
    private final Runnable isolate;
    private volatile String state = "pending";

    NativeOptionGate(Runnable isolate) { this.isolate = Objects.requireNonNull(isolate); }

    synchronized boolean answer(boolean original) {
        if ("pending".equals(state)) {
            if (original) state = "stock";
            else {
                try {
                    isolate.run();
                    state = "exposed";
                } catch (RuntimeException | LinkageError failure) {
                    state = "unavailable";
                }
            }
        }
        return original || "exposed".equals(state);
    }

    synchronized void decline() {
        if ("pending".equals(state)) state = "unavailable";
    }

    String state() { return state; }
}
