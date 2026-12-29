// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import io.github.oshin.windowcapture.CameraProfile;
import java.util.Set;

/** The only repository fragments a successfully installed option may redirect. */
final class CameraSessionKeys {
    static final String CENTER = "pref_assist_center_indicator";
    static final String VIDEO_EV = "pref_global_exposure_compensation_key_commonVideo";
    static final String PORTRAIT_EV = "pref_global_exposure_compensation_key_portrait";
    static final String HIGH_PIXEL_EV = "pref_global_exposure_compensation_key_highPixel";
    static final Set<String> LEGACY = Set.of(CENTER, VIDEO_EV, PORTRAIT_EV, HIGH_PIXEL_EV);
    static final String DEFAULTS_COPIED = "pref_master_video_default_lut_copied";
    static final String RECORD_EFFECT = "pref_log_video_record_effect_switch";
    static final String MONITOR_STATE = "pref_log_video_monitor_state";
    static final String LUT_MODE = "pref_log_lut_video_key";
    private static final String GLOBAL_EV = "pref_camera_global_ev_key";
    private static final String FORMAT = "pref_master_video_format_key";
    private static final String LOG = "pref_log_video_key";
    private static final String TONE = "pref_master_video_log_tone_mode";
    private static final String LAST_TONE = "pref_master_video_last_lut_tone_mode";

    // Format, size and frame rate are restored together by the professional video menu.
    private static final Set<String> VIDEO_SIZE = Set.of(FORMAT, LOG,
            "pref_master_video_fps_key", "pref_master_video_size_key",
            "pref_master_video_size_and_fps", "pref_master_video_eis_key",
            "pref_lasted_master_video_fps", "pref_lasted_master_video_size",
            "pref_master_video_fps_restore_key", "pref_master_video_size_restore_key");
    private static final Set<String> LUT = Set.of(FORMAT, LOG, TONE, LAST_TONE,
            "pref_master_video_custom_lut_name", "pref_master_video_last_custom_lut_name",
            MONITOR_STATE, LUT_MODE, RECORD_EFFECT, DEFAULTS_COPIED);
    private static final Set<String> PRESETS = Set.of(FORMAT, LOG, TONE, LAST_TONE, MONITOR_STATE, LUT_MODE);

    private CameraSessionKeys() {}

    static boolean accepts(Set<String> active, String scheme, String authority, String key) {
        return "com.oplus.camera".equals(authority) && ("sp".equals(scheme) || "mmkv".equals(scheme))
                && key != null && active.contains(key);
    }

    static boolean isVideoFormat(String key) { return FORMAT.equals(key) || LOG.equals(key); }

    // Shared reads only. A video filter can attach its own read path when it is installed.
    static boolean needsReadHook(Set<CameraOption> requested) {
        for (var option : requested) {
            if (option == CameraOption.LOCK_LENS || option == CameraOption.LOCK_WB
                    || option == CameraOption.LUT || !java.util.Collections.disjoint(LEGACY, forOption(option))) return true;
        }
        return false;
    }

    static Set<String> forOption(CameraOption option) {
        // Planning needs only emptiness and legacy membership. Activation uses the resolved layout.
        return forOption(option, CameraProfile.BASE);
    }

    static Set<String> forOption(CameraOption option, CameraProfile layout) {
        return switch (option) {
            case FILM, NIGHT, GPU, REAR_PALM, HASSEL_BLUR, HASSEL_XL -> Set.of();
            case VIDEO_COLORS, DIRECTOR_VIDEO -> VideoColourCatalog.KEYS;
            case STREET, PHOTO_COLORS, DIRECTOR -> StreetCatalog.KEYS;
            case LOCK_LENS -> Set.of(VideoSwitchSession.LENS);
            case LOCK_WB -> Set.of(VideoSwitchSession.WB);
            case EV_VIDEO -> Set.of(GLOBAL_EV, VIDEO_EV);
            case EV_PORTRAIT -> Set.of(GLOBAL_EV, PORTRAIT_EV);
            case EV_HIGH_PIXEL -> Set.of(GLOBAL_EV, HIGH_PIXEL_EV);
            case CENTER -> Set.of(CENTER);
            case TIME_LAPSE -> Set.of("pref_fast_video_size_key");
            case BITRATE -> Set.of("pre_camera_video_bitrate");
            // QUICK remaps the menu key in masterVideo. Leave the photo preference with the host.
            case MONITOR -> Set.of(layout.pick("pref_pro_histogram_key", "pref_master_video_histogram_key"),
                    "key_waveform_histogram_switch_tip");
            case FPS24, OPEN_GATE -> VIDEO_SIZE;
            case LUT -> LUT;
            case PRESETS -> PRESETS;
        };
    }
}
