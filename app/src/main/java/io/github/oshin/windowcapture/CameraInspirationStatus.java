// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import org.json.JSONException;
import org.json.JSONObject;

/** Process-local facts. Do not retain the native table, a view or any recommendation content. */
final class CameraInspirationStatus {
    enum Hint { EMPTY, NETWORK, PORTRAIT }
    private volatile Hint lastHint;
    private volatile boolean startup, ready, failed, prepared, moduleOnly;
    private volatile boolean queried, early, answered, drawn, populated;
    private int added, existing, conflicts;
    private boolean initialized;

    void start(boolean selected) { startup = selected; }
    boolean startup() { return startup; }
    void installed() { ready = true; }
    boolean enabled() { return startup && ready && !failed; }

    // The OEM initializer may perform a nested support lookup before returning.
    void preparing(CameraInspirationRegistryPatch.Result result) {
        // A replay of our own table has existing rows only. Once redirected, never
        // send a late write from that process to disk, even after an initialization error.
        if (result.moduleOnly()) moduleOnly = true;
        prepared = result.usable();
    }

    synchronized void accepted(CameraInspirationRegistryPatch.Result result) {
        initialized = true;
        if (moduleOnly && added > 0 && added == result.existing() && result.usable()) return;
        added = result.added();
        existing = result.existing();
        conflicts = result.conflicts();
    }

    void fail() { failed = true; }
    boolean isolated() { return moduleOnly; }

    boolean answer(Object key) {
        if (!enabled() || !CameraInspirationPolicy.SUPPORT.equals(key)) return false;
        queried = true;
        if (!prepared) {
            early = true;
            return false;
        }
        answered = true;
        return true;
    }

    void hint(Hint value) { if (enabled() && prepared) lastHint = value; }
    boolean buttonDrawn() { if (enabled() && prepared) drawn = true; return drawn; }
    boolean listPopulated() { if (enabled() && prepared) populated = true; return populated; }

    synchronized JSONObject report(Boolean requested) throws JSONException {
        boolean active = enabled();
        boolean button = initialized && active && drawn;
        Hint hint = lastHint;
        return new JSONObject()
                .put("enabled", active).put("expanded", button)
                .put("inspirationRequested", requested == null ? JSONObject.NULL : requested)
                .put("inspirationStartup", startup)
                .put("inspirationReady", ready && !failed)
                .put("inspirationFailed", failed)
                .put("inspirationInitialized", initialized)
                .put("inspirationAdded", added)
                .put("inspirationExisting", existing)
                .put("inspirationConflicts", conflicts)
                .put("inspirationQuery", queried)
                .put("inspirationEarlyQuery", early)
                .put("inspirationAnswered", answered)
                .put("inspirationButtonDrawn", button)
                .put("inspirationHint", initialized && active && hint != null ? hint.name() : "")
                .put("inspirationList", initialized && active && populated);
    }
}
