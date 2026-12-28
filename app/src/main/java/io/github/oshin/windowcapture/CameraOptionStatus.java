// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import io.github.oshin.x7ucamera.CameraOption;
import java.util.Map;

/** A stored request, a live host preference and a successfully installed interface are separate. */
public final class CameraOptionStatus {
    public static final String LOADED = "接口已加载";
    private CameraOptionStatus() {}

    /** Only acknowledge a complete group for Director. Other catalogs can fill a subset. */
    public static int addedFilters(CameraOption option, String state) {
        if (state == null || state.length() != 7 || !state.startsWith("added:")) return 0;
        int count = state.charAt(6) - '0';
        if (count < 1) return 0;
        return switch (option) {
            case DIRECTOR, DIRECTOR_VIDEO -> count == 4 ? count : 0;
            case STREET -> count <= 7 ? count : 0;
            case PHOTO_COLORS, VIDEO_COLORS -> count <= 3 ? count : 0;
            default -> 0;
        };
    }

    public static Boolean savedMaster(Map<String, ?> saved) {
        if (saved == null) return null;
        if (!saved.containsKey(Config.CAMERA_X7U_ENHANCEMENTS)) return false;
        Object value = saved.get(Config.CAMERA_X7U_ENHANCEMENTS);
        return value instanceof Boolean b ? b : null;
    }

    /** A known request wins. Missing reads cannot by themselves mean that everything was disabled. */
    public static Boolean combine(Boolean requests, Boolean next) {
        if (Boolean.TRUE.equals(requests) || Boolean.TRUE.equals(next)) return true;
        if (requests == null || next == null) return null;
        return false;
    }

    public static String startupSummary(Boolean anyRequested, String startup) {
        if (anyRequested == null) return "相机增强的当前选择未知，请稍后刷新。";
        return switch (startup == null ? "" : startup) {
            case "off" -> anyRequested ? "相机增强已开启，请重开相机" : "组合增强与独立项均已关闭";
            case "empty" -> anyRequested ? "进程启动时没有预选分项" : "组合增强与独立项均已关闭";
            case "ready" -> anyRequested ? "启动时所选接口均已加载，成片效果以实拍为准" : "已取消所有选择，结束相机进程并重开后恢复";
            case "partial" -> "部分分项未加载，详见下方说明";
            case "unsupported_device" -> "设备型号不匹配，保持原厂处理";
            case "failed" -> "所选相机增强未能加载";
            default -> "尚未收到相机增强的启动状态";
        };
    }

    public static Boolean desired(Map<String, ?> saved, CameraOption option) {
        if (saved == null) return null;
        if (!option.bundled()) {
            if (!saved.containsKey(option.key())) return false;
            return saved.get(option.key()) instanceof Boolean value ? value : null;
        }
        Boolean master = savedMaster(saved);
        if (master == null) return null;
        if (!saved.containsKey(option.key())) return master;
        Object child = saved.get(option.key());
        if (!(child instanceof Boolean selected)) return null;
        return master && selected;
    }

    public static String reason(String state) {
        return switch (state == null ? "" : state) {
            case "requires:lut" -> "需要已启用且可用的自定义 LUT";
            case "requires:preview" -> "缺少 Log 预览接口";
            case "requires:storage" -> "缺少相机设置接口";
            case "requires:native" -> "缺少原生开关接口";
            case "unavailable" -> "接口不匹配，保留原厂处理";
            default -> "没有可确认的接口状态";
        };
    }

    public static String describe(Boolean stored, Boolean live, Boolean startup, String state) {
        if (startup == null) return "相机未报告启动选择";
        if (live == null) return "未读到相机当前偏好";
        if (stored != null && !stored.equals(live)) return "已保存的选择与相机读值不一致，请重开相机";
        if (!live.equals(startup)) {
            if (live) return "等待重开相机后加载";
            return "ready".equals(state) ? "本次仍已加载，重开相机后关闭" : "已取消选择";
        }
        if (!startup) return "off".equals(state) ? "" : "未选择，接口状态异常，请重开相机";
        if ("ready".equals(state)) return LOADED;
        return reason(state);
    }
}
