// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

/** A process-local, one-way stop. No broadcast can turn the feature on. */
final class CaptureSafety {
    static final String STOP = BuildConfig.APPLICATION_ID + ".STOP_CAPTURE_ENHANCEMENT";
    private volatile boolean stopped;

    void stopFromManager(int senderUid, int expectedUid) {
        if (expectedUid > 0 && senderUid == expectedUid) stopped = true;
    }

    boolean stopped() { return stopped; }
}
