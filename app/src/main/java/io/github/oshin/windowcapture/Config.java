// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

public final class Config {
    private Config() {}
    public static final String PREFS="window_capture";
    public static final String UNLOCK="unlock_flexible", SPLIT="unlock_split", MULTI="force_multi_mode";
    public static final String RATIO="custom_ratio", COUNT="window_count";
    public static final String EDGE_COUNT="edge_count";
    public static final String CORNER="corner", SHADOW_FOCUS="shadow_focus", SHADOW_BLUR="shadow_blur";
    public static final String JUMP="jump", NOTIFICATION="notification", LAUNCHER="launcher";
    public static final String EXCLUDE_SYSTEM="exclude_system";
    public static final String HIDE_BOTTOM="hide_bottom", HIDE_TOP="hide_top", REMEMBER="remember", FOREGROUND="foreground";
    public static final String CAPTURE="capture", LOG="log";
    public static final String AIR_GESTURE="air_gesture_entries";
    public static final String AIMEMORY_WECHAT_BILL="aimemory_wechat_bill";
    public static final String GALLERY_AI_RETOUCH="gallery_ai_retouch";
    public static final String GALLERY_VIDEO_REVERSE="gallery_video_reverse";
    public static final String GALLERY_LENS_DETAILS="gallery_lens_details";
    public static final String GALLERY_FRAME_COLOR="phy110_gallery_inspiration_background";
    public static final String CAMERA_INSPIRATION="camera_inspiration_recommendation";
    public static final String CAMERA_LOG="camera_log_video";
    public static final String CAMERA_FILTERS="camera_missing_filters";
    public static final String CAMERA_X7U_ENHANCEMENTS="camera_x7u_enhancements";
    public static final String CAMERA_NORMAL_LIVE_UHD="camera_normal_live_uhd";
    public static final String CAMERA_HIGH_PIXEL_LIVE="camera_high_pixel_live";
    public static final String CAMERA_HASSELBLAD_STATIC="camera_hasselblad_static";
    public static final String CAMERA_SCENE_STAGE="camera_scene_stage";
    public static final String CAMERA_SCENE_SUNSET="camera_scene_sunset";
    public static final String CAMERA_SCENE_FIREWORKS="camera_scene_fireworks";
    public static final java.util.List<String> CAMERA_PHOTO_KEYS=java.util.List.of(
            CAMERA_NORMAL_LIVE_UHD, CAMERA_HIGH_PIXEL_LIVE, CAMERA_HASSELBLAD_STATIC,
            CAMERA_SCENE_STAGE, CAMERA_SCENE_SUNSET, CAMERA_SCENE_FIREWORKS);
    public static final String KEYBOARD_BLUR_ENABLED="keyboard_blur_enabled";
    public static final String KEYBOARD_BLUR_PACKAGES="keyboard_blur_packages";
    public static final String KEYBOARD_BLUR_IDENTITIES="keyboard_blur_launcher_uids";
    public static final String KEYBOARD_BLUR_RADIUS="keyboard_blur_radius";
    public static final int MAX_COUNT=10;
    public static final int MAX_EDGE_COUNT=5;
    public static final String[] WINDOW_KEYS={UNLOCK,SPLIT,MULTI,RATIO,COUNT,EDGE_COUNT,CORNER,SHADOW_FOCUS,SHADOW_BLUR,JUMP,NOTIFICATION,LAUNCHER,EXCLUDE_SYSTEM,HIDE_BOTTOM,HIDE_TOP,REMEMBER,FOREGROUND};
}
