// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

/** Obfuscated camera members change even when the version code remains 60000. */
public enum CameraProfile {
    ORIGINAL("7.006.191","9eed439a83d6f4e9e666619626cd5371cc31da7db31a05138f35745cc8c2aa97"),
    CURRENT("7.006.432","857edbdde6e62b2a554f13ac48ba48f7149c87895aa3a18286174c022c5094d1");

    public final String version;
    private final String digest;

    CameraProfile(String version, String digest) {
        this.version = version;
        this.digest = digest;
    }

    public static CameraProfile named(String version) {
        for (CameraProfile profile : values()) if (profile.version.equals(version)) return profile;
        return null;
    }

    /** Only exact APKs may alter capture session parameters, surfaces or shutter timing. */
    public static CameraProfile verified(String digest) {
        for (CameraProfile profile : values()) if (profile.digest.equals(digest)) return profile;
        return null;
    }

    /** 7.006.432 also opens ordinary rear Photo via QuickCaptureMode on camera 0. */
    boolean supportsOrdinaryLive(String mode, int camera, String type, int stream, String streamType) {
        if (!"common".equals(mode)) return false;
        if ("rear_sat".equals(type) || "rear_sat".equals(streamType)) return true;
        return this == CURRENT && camera == 0 && stream == 0
                && "rear_main".equals(type) && "rear_main".equals(streamType);
    }

    public String pick(String original, String current) {
        return this == CURRENT ? current : original;
    }
}
