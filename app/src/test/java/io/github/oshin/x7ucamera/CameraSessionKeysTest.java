// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.x7ucamera.CameraOption.*;
import static org.junit.Assert.*;

import io.github.oshin.windowcapture.CameraProfile;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class CameraSessionKeysTest {
    @Test public void onlyActivatedFragmentsOfCameraPreferencesAreEligible() {
        var selected = CameraSessionKeys.forOption(EV_VIDEO);
        String camera = "com.oplus.camera";
        assertTrue(CameraSessionKeys.accepts(selected, "sp", camera, CameraSessionKeys.VIDEO_EV));
        assertTrue(CameraSessionKeys.accepts(selected, "mmkv", camera, CameraSessionKeys.VIDEO_EV));
        assertFalse(CameraSessionKeys.accepts(selected, "sp", camera, CameraSessionKeys.PORTRAIT_EV));
        assertFalse(CameraSessionKeys.accepts(selected, "sp", camera, CameraSessionKeys.CENTER));
        assertFalse(CameraSessionKeys.accepts(selected, "sp", camera, null));
        assertFalse(CameraSessionKeys.accepts(selected, "sp", "other", CameraSessionKeys.VIDEO_EV));
        assertFalse(CameraSessionKeys.accepts(selected, "content", camera, CameraSessionKeys.VIDEO_EV));
        assertFalse(CameraSessionKeys.accepts(Set.of(), "sp", camera, CameraSessionKeys.VIDEO_EV));
        assertFalse(CameraSessionKeys.isVideoFormat(CameraSessionKeys.VIDEO_EV));
        assertTrue(CameraSessionKeys.isVideoFormat("pref_log_video_key"));
        assertTrue(CameraSessionKeys.isVideoFormat("pref_master_video_format_key"));
    }

    @Test public void readHookOnlyForOptionsWithAnAlternateReadPath() {
        for (var option : CameraOption.values()) {
            boolean expected = Set.of(CENTER, EV_VIDEO, EV_PORTRAIT, EV_HIGH_PIXEL, LUT, LOCK_LENS, LOCK_WB).contains(option);
            assertEquals(expected, CameraSessionKeys.needsReadHook(Set.of(option)));
        }
    }

    @Test public void everyLegacyKeyHasExactlyOneOwner() {
        var legacy = Set.of("pref_assist_center_indicator",
                "pref_global_exposure_compensation_key_commonVideo",
                "pref_global_exposure_compensation_key_portrait",
                "pref_global_exposure_compensation_key_highPixel");
        assertEquals(legacy, CameraSessionKeys.LEGACY);
        for (var option : CameraOption.values()) {
            var keys = new HashSet<>(CameraSessionKeys.forOption(option));
            keys.retainAll(legacy);
            var expected = switch (option) {
                case EV_VIDEO -> Set.of("pref_global_exposure_compensation_key_commonVideo");
                case EV_PORTRAIT -> Set.of("pref_global_exposure_compensation_key_portrait");
                case EV_HIGH_PIXEL -> Set.of("pref_global_exposure_compensation_key_highPixel");
                case CENTER -> Set.of("pref_assist_center_indicator");
                default -> Set.of();
            };
            assertEquals(expected, keys);
        }
    }

    @Test public void monitorFollowsTheResolvedStorageLayout() {
        var quick = CameraSessionKeys.forOption(MONITOR, CameraProfile.QUICK);
        assertEquals(Set.of("pref_master_video_histogram_key", "key_waveform_histogram_switch_tip"), quick);
        assertEquals(CameraSessionKeys.forOption(MONITOR), CameraSessionKeys.forOption(MONITOR, CameraProfile.BASE));
        assertFalse(CameraSessionKeys.accepts(quick, "sp", "com.oplus.camera", "pref_pro_histogram_key"));
        assertFalse(CameraSessionKeys.accepts(quick, "memory", "com.oplus.camera", "key_monitor_assist_mode"));
        for (var option : CameraOption.values()) {
            if (option != MONITOR) {
                assertEquals(CameraSessionKeys.forOption(option), CameraSessionKeys.forOption(option, CameraProfile.QUICK));
            }
        }
    }

    @Test public void monitorBuffersOnlyTheActiveHostKeyAndItsTip() {
        String camera = "com.oplus.camera";
        String video = "pref_master_video_histogram_key";
        String photo = "pref_pro_histogram_key";
        for (var layout : CameraProfile.values()) {
            var selected = CameraSessionKeys.forOption(MONITOR, layout);
            var current = layout == CameraProfile.QUICK ? video : photo;
            var other = layout == CameraProfile.QUICK ? photo : video;
            for (String scheme : Set.of("sp", "mmkv")) {
                assertTrue(CameraSessionKeys.accepts(selected, scheme, camera, current));
                assertTrue(CameraSessionKeys.accepts(selected, scheme, camera, "key_waveform_histogram_switch_tip"));
                assertFalse(CameraSessionKeys.accepts(selected, scheme, camera, other));
                assertFalse(CameraSessionKeys.accepts(selected, scheme, camera, "key_monitor_assist_mode"));
                assertFalse(CameraSessionKeys.accepts(selected, scheme, camera, CameraSessionKeys.MONITOR_STATE));
                assertFalse(CameraSessionKeys.accepts(selected, scheme, "other", current));
                assertFalse(CameraSessionKeys.accepts(Set.of(), scheme, camera, current));
            }
            assertFalse(CameraSessionKeys.accepts(selected, "memory", camera, current));
        }
    }

    @Test public void independentOptionsOwnOnlyTheirSettings() {
        assertEquals(Set.of("pref_video_lock_lens_key"), CameraSessionKeys.forOption(LOCK_LENS));
        assertEquals(Set.of("pref_video_lock_wb_key"), CameraSessionKeys.forOption(LOCK_WB));
        assertEquals(Set.of("pre_camera_video_bitrate"), CameraSessionKeys.forOption(BITRATE));
        assertEquals(Set.of("pref_fast_video_size_key"), CameraSessionKeys.forOption(TIME_LAPSE));
        assertEquals(Set.of("pref_pro_histogram_key", "key_waveform_histogram_switch_tip"),
                CameraSessionKeys.forOption(MONITOR));
        assertTrue(CameraSessionKeys.forOption(FILM).isEmpty());
        assertTrue(CameraSessionKeys.forOption(NIGHT).isEmpty());
        assertTrue(CameraSessionKeys.forOption(GPU).isEmpty());
        assertTrue(CameraSessionKeys.forOption(REAR_PALM).isEmpty());
        assertNull(REAR_PALM.nativeFlag());
        assertTrue(CameraSessionKeys.forOption(HASSEL_BLUR).isEmpty());
        assertNull(HASSEL_BLUR.nativeFlag());
        assertTrue(CameraSessionKeys.forOption(HASSEL_XL).isEmpty());
        assertNull(HASSEL_XL.nativeFlag());
        assertFalse(CameraSessionKeys.forOption(PRESETS).contains("pref_master_video_custom_lut_name"));
        assertFalse(CameraSessionKeys.forOption(PRESETS).contains(CameraSessionKeys.RECORD_EFFECT));
        assertFalse(CameraSessionKeys.forOption(PRESETS).contains(CameraSessionKeys.DEFAULTS_COPIED));
        assertTrue(CameraSessionKeys.forOption(LUT).containsAll(CameraSessionKeys.forOption(PRESETS)));
    }

    @Test public void sizeAndRateRestoreTogetherAndShareOnlyFormatWithLogPreview() {
        var video = CameraSessionKeys.forOption(OPEN_GATE);
        assertEquals(video, CameraSessionKeys.forOption(FPS24));
        assertTrue(video.containsAll(Set.of("pref_master_video_size_key", "pref_master_video_fps_key",
                "pref_master_video_size_and_fps", "pref_master_video_fps_restore_key",
                "pref_master_video_size_restore_key")));
        var overlap = new HashSet<>(video);
        overlap.retainAll(CameraSessionKeys.forOption(LUT));
        assertEquals(Set.of("pref_master_video_format_key", "pref_log_video_key"), overlap);
    }

    @Test public void combinedOptionsKeepTheOldNarrowSetOfConfigurationQueries() {
        var flags = new HashSet<String>();
        for (var option : CameraOption.values()) if (option.bundled() && option.nativeFlag() != null) flags.add(option.nativeFlag());
        assertEquals(Set.of("com.oplus.nightmode.support.more.lens.focal",
                "com.oplus.feature.monitor.assist.support",
                "com.oplus.feature.fast.video.resolution.switch",
                "com.oplus.camera.video.bitrate.increase.support",
                "com.oplus.video.global.ev.support",
                "com.oplus.portrait.global.ev.support",
                "com.oplus.high_pixel.global.ev.support",
                "com.oplus.feature.assist.center.indicator.support",
                "com.oplus.feature.master.video.24fps.support"), flags);
    }
}
