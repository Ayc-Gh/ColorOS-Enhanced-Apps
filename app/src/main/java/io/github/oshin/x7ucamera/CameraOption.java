// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.content.SharedPreferences;
import io.github.oshin.windowcapture.Config;

/**
 * Stable setting keys and protocol identifiers. Neither depends on the enum's runtime name.
 * The old master switch is opt-in. A missing child inherits its old inclusion in the bundle.
 */
public enum CameraOption {
    FILM("film", "film", "大师胶片",
            "在后摄大师模式中补充和光、浓郁、反差黑白等胶片风格。普通照片滤镜另选。"),
    NIGHT("night", "night", "夜景 28 / 35 mm",
            "为夜景增加主摄等效焦段选择。普通照片的 300 mm 仍由原厂「镜头焦段」控制。"),
    EV_PORTRAIT("evPortrait", "ev_portrait", "人像全局曝光",
            "在人像模式调节全局曝光补偿。本次调整仅在当前相机进程内保留。"),
    EV_HIGH_PIXEL("evHighPixel", "ev_high_pixel", "高像素全局曝光",
            "在高像素模式调节全局曝光补偿。本次调整仅在当前相机进程内保留。"),
    EV_VIDEO("evVideo", "ev_video", "普通录像全局曝光",
            "在普通录像中调节全局曝光补偿。本次调整仅在当前相机进程内保留。"),
    CENTER("center", "center", "录像中心指示",
            "可在构图辅助中选择取景中心标记。本次选择仅在当前相机进程内保留。"),
    TIME_LAPSE("timeLapse", "time_lapse", "4K 延时摄影",
            "在延时摄影中提供分辨率选择，实际可用规格由相机决定。"),
    BITRATE("bitrate", "bitrate", "录像高质量码率",
            "在视频设置中提供高质量码率档。选用后可能增加文件大小。"),
    FPS24("fps24", "fps24", "专业视频 24 帧",
            "在专业视频中提供 24 帧选项。4∶3 仍限后摄 SDR 30 帧。"),
    OPEN_GATE("openGate", "open_gate", "专业视频 4∶3",
            "「片门全开」为后摄 1920×1440、SDR 30 帧。切换到 Log 或 HDR 时回到 1080p。"),
    MONITOR("monitor", "monitor", "波形与直方图",
            "在专业视频的监看菜单中提供曝光波形和直方图。无需导入 LUT。"),
    LUT("lut", "lut", "自定义 LUT 导入与监看",
            "需能进入专业视频 Log。导入 .cube 后可预览效果，重启相机后需重新导入。仅监看时保留原生录像。"),
    PRESETS("presets", "presets", "Log 监看兼容预置",
            "需能进入专业视频 Log。原厂 SDR 或 HDR 监看文件不可读时提供兼容预置，未经本机色彩校准。可单独使用。"),
    GPU("gpu", "gpu", "GPU 录制效果直出",
            "依赖「自定义 LUT 导入与监看」。后摄 1080p 30 帧 Log 选中自定义 LUT 后，在相机内开启直出可录制 8 位 HEVC。",
            LUT),
    LOCK_LENS("lockLens", "lock_lens", "录像锁定镜头",
            "在原厂相机设置中恢复「锁定镜头」。进入录像设置后自行打开，减少录制中自动换镜。"),
    LOCK_WB("lockWb", "lock_wb", "录像锁定白平衡",
            "在原厂相机设置中恢复「锁定白平衡」。使用原厂开录与停止逻辑，不强制设置色温。"),
    STREET("street", "street_filters", "普通照片使用街拍滤镜",
            "在后摄「照片」的风格列表补齐本机街拍滤镜。使用原厂效果，不改前摄和录像。开启期间，后摄普通照片选用的所有滤镜（包括原有款式）只在本次相机进程内保留。"),
    REAR_PALM("rearPalm", "rear_palm", "后摄手掌拍照（实验）",
            "在相机「辅助快门」中开启手势拍照。仅扩展到后摄普通照片。已确认识别请求，举掌倒计时待实拍验证。相机原有的手势开关会保留你的选择。"),
    HASSEL_BLUR("hasselBlur", "hassel_blur", "哈苏画框虚化背景（实验）",
            "在普通「照片」中选用原厂哈苏画框 1–4 的黑底，改用照片虚化填充。快速预览可能仍为黑底。白底、实况和十位色保持原样。"),
    HASSEL_XL("hasselXl", "hassel_video_xl", "哈苏视频水印特大字号（实验）",
            "在原厂视频水印中选择哈苏文字样式 1 或 2，将字号设为「大」。绘制时使用特大字号，设置页仍显示「大」。需要原厂样式和字体已就绪。"),
    PHOTO_COLORS("photoColors", "photo_colors", "照片三色保留（实验）",
            "在后摄「照片」的滤镜列表末尾选择赤红、森绿或天蓝。保留相近颜色，其余颜色转灰。已验证预览，保存效果待确认。开启后，后摄普通照片的滤镜选择仅在当前相机进程内保留。"),
    VIDEO_COLORS("videoColors", "video_colors", "录像三色保留（实验）",
            "在后摄「视频」的滤镜列表末尾选择赤红、森绿或天蓝。建议使用 1080p 30 帧。按原厂规则，选择后可能退出 4K、60 帧、杜比或超级防抖。切换模式后滤镜选择会重置，录像文件效果待确认。"),
    DIRECTOR("directorPhotos", "director_photos", "姜文照片滤镜（实验）",
            "在后摄「照片」的滤镜列表末尾选择姜文「惊喜」「太阳」「灿烂」「黑白」。保存效果待确认。只在原厂策略允许时添加。开启期间，后摄普通照片的滤镜选择仅在当前相机进程内保留。"),
    DIRECTOR_VIDEO("directorVideo", "director_video", "姜文录像滤镜（实验）",
            "在后摄「视频」中选择姜文「惊喜」「太阳」「灿烂」「黑白」。建议使用 1080p 30 帧。原厂可能切换画质、防抖或帧率，滤镜选择只在本次模式内保留。录像文件效果待确认。");

    private final String id;
    private final String key;
    private final String title;
    private final String summary;
    private final CameraOption dependency;

    CameraOption(String id, String suffix, String title, String summary) {
        this(id, suffix, title, summary, null);
    }

    CameraOption(String id, String suffix, String title, String summary, CameraOption dependency) {
        this.id = id;
        this.key = "camera_x7u_" + suffix;
        this.title = title;
        this.summary = summary;
        this.dependency = dependency;
    }

    public String id() { return id; }
    public String key() { return key; }
    public String title() { return title; }
    public String summary() { return summary; }
    public CameraOption dependency() { return dependency; }

    /** Only the original set inherits 13.0.9's master. New OEM switches require explicit opt-in. */
    public boolean bundled() {
        return switch (this) {
            case FILM, NIGHT, EV_PORTRAIT, EV_HIGH_PIXEL, EV_VIDEO, CENTER, TIME_LAPSE, BITRATE,
                    FPS24, OPEN_GATE, MONITOR, LUT, PRESETS, GPU -> true;
            default -> false;
        };
    }

    String nativeFlag() {
        return switch (this) {
            case LOCK_LENS -> "com.oplus.video.lock.lens.support";
            case LOCK_WB -> "com.oplus.video.lock.wb.support";
            case NIGHT -> "com.oplus.nightmode.support.more.lens.focal";
            case EV_PORTRAIT -> "com.oplus.portrait.global.ev.support";
            case EV_HIGH_PIXEL -> "com.oplus.high_pixel.global.ev.support";
            case EV_VIDEO -> "com.oplus.video.global.ev.support";
            case CENTER -> "com.oplus.feature.assist.center.indicator.support";
            case TIME_LAPSE -> "com.oplus.feature.fast.video.resolution.switch";
            case BITRATE -> "com.oplus.camera.video.bitrate.increase.support";
            case FPS24 -> "com.oplus.feature.master.video.24fps.support";
            case MONITOR -> "com.oplus.feature.monitor.assist.support";
            case FILM, OPEN_GATE, LUT, PRESETS, GPU, STREET, REAR_PALM, HASSEL_BLUR, HASSEL_XL, PHOTO_COLORS, VIDEO_COLORS, DIRECTOR, DIRECTOR_VIDEO -> null;
        };
    }

    public boolean selected(SharedPreferences prefs) {
        return Boolean.TRUE.equals(readForStatus(prefs, key, bundled()));
    }

    /** A request with an unsatisfied dependency remains visible, never auto-enables its parent. */
    public boolean requested(SharedPreferences prefs) {
        return Boolean.TRUE.equals(requestedForStatus(prefs, masterForStatus(prefs)));
    }

    /** Read the master once per report. A failed read must not be reported as "off". */
    public static Boolean masterForStatus(SharedPreferences prefs) {
        return readForStatus(prefs, Config.CAMERA_X7U_ENHANCEMENTS, false);
    }

    public Boolean requestedForStatus(SharedPreferences prefs, Boolean master) {
        if (!bundled()) return readForStatus(prefs, key, false);
        if (!Boolean.TRUE.equals(master)) return master;
        return readForStatus(prefs, key, true);
    }

    private static Boolean readForStatus(SharedPreferences prefs, String key, boolean fallback) {
        if (prefs == null) return null;
        try {
            return prefs.getBoolean(key, fallback);
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
}
