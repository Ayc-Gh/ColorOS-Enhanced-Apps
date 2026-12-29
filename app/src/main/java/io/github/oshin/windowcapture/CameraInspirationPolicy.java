// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

/** Only the cloud recommendation capability. Native real-scene support is never overridden. */
public final class CameraInspirationPolicy {
    public static final String HOST = "com.oplus.camera";
    public static final String KEY = Config.CAMERA_INSPIRATION;
    static final String SUPPORT = "com.oplus.feature.aicomposition.inspiration.support";
    static final String SETTING = "key_ai_composition";

    private CameraInspirationPolicy() {}

    static boolean ownsSetting(String key, String scheme, String authority, String path) {
        if (!HOST.equals(authority) || !("mmkv".equals(scheme) || "sp".equals(scheme))) return false;
        if (SETTING.equals(key)) return "/com.oplus.camera_preferences_0".equals(path);
        return "ai_composition_last_mode".equals(key) && "/com.oplus.camera_preferences".equals(path);
    }

    public static String hint(org.json.JSONObject c) {
        return switch (c.optString("inspirationHint")) {
            case "EMPTY" -> "相机请求显示“当前画面暂无灵感推荐”。仅凭此提示无法判断原因。";
            case "NETWORK" -> "相机请求显示“加载灵感推荐失败，请检查网络设置”。";
            case "PORTRAIT" -> "相机请求显示“未识别到人像”提示。";
            default -> "";
        };
    }

    public static String describe(org.json.JSONObject c, Boolean saved) {
        if (!(c.opt("inspirationStartup") instanceof Boolean startup))
            return "相机尚未报告新版灵感推荐状态，请重新启动相机进程。";
        if (!(c.opt("inspirationRequested") instanceof Boolean requested))
            return "暂时读不到相机的灵感推荐设置，请检查模块连接。";
        if ((saved != null && saved != requested.booleanValue()) || startup != requested.booleanValue()) {
            boolean target = saved != null ? saved : requested;
            return "灵感推荐已选择" + (target ? "开启" : "关闭") + "，请在保存拍摄内容后重新启动相机进程。";
        }
        if (!startup) return "云端灵感推荐解锁已关闭。";
        if (c.optBoolean("inspirationFailed") || !c.optBoolean("inspirationReady"))
            return "灵感推荐接口或配置初始化失败，请关闭解锁并重新启动相机进程。";
        if (!c.optBoolean("inspirationInitialized"))
            return "灵感推荐已选择开启，尚未确认相机功能表。";
        int added = c.optInt("inspirationAdded"), existing = c.optInt("inspirationExisting");
        if (c.optInt("inspirationConflicts") > 0) return "灵感推荐的原厂配置不一致，已保留原配置。";
        if (added + existing == 0) return "未找到适配的后摄拍照配置，已保留原配置。";
        String registry = added > 0 ? "已补齐 " + added + " 个后摄角色的灵感配置。" : "原厂已有灵感配置。";
        if (c.optBoolean("inspirationList")) return registry + "本次相机进程已载入可用的推荐图卡。";
        if (c.optBoolean("inspirationButtonDrawn")) return registry + "本次已绘制构图按钮，尚未确认推荐列表。";
        if (c.optBoolean("inspirationAnswered")) return registry + "已响应支持查询，尚未确认按钮显示。";
        if (c.optBoolean("inspirationEarlyQuery")) return registry + "查询早于功能表，尚未确认生效。";
        return registry + "尚未确认原厂入口。";
    }
}
