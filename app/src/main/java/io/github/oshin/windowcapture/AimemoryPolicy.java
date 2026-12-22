// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

final class AimemoryPolicy {
    static final String HOST="com.oplus.gleanerservice", WECHAT="com.tencent.mm", SCENE="flashNotes_autoPayment";
    static final String REVISION="verified-ocr-2";
    private static final long WECHAT_8_0_79=3182L, WECHAT_8_0_80_3202=3202L, WECHAT_8_0_80_3204=3204L, WECHAT_8_0_80_3220=3220L;
    private static final java.util.Set<String> PAGES=java.util.Set.of(
        "com.tencent.mm.framework.app.UIPageFragmentActivity",
        "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
        "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
        "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
        "com.tencent.mm.plugin.remittance.mobile.ui.MobileRemitResultUI",
        "com.tencent.mm.plugin.lite.ui.WxaLiteAppTransparentLiteUI",
        "com.tencent.mm.plugin.lite.ui.WxaLiteAppPayTransparentLiteUI",
        "com.tencent.mm.plugin.lite.ui.WxaLiteAppLiteUI");
    private AimemoryPolicy(){}
    static boolean supported(long host,long wechat){
        return CompatibilityPolicy.host(HOST,host) && knownWechat(wechat);
    }
    private static boolean knownWechat(long wechat){
        return wechat==WECHAT_8_0_79 || wechat==WECHAT_8_0_80_3202
                || wechat==WECHAT_8_0_80_3204 || wechat==WECHAT_8_0_80_3220;
    }
    static boolean candidate(long host,String hostName,long wechat,String wechatName){
        if (!CompatibilityPolicy.candidate(HOST,host,hostName) || wechatName==null) return false;
        if (wechat==WECHAT_8_0_79) return "8.0.79".equals(wechatName);
        if (knownWechat(wechat)) return "8.0.80".equals(wechatName);
        return wechat>WECHAT_8_0_80_3204 && wechat<4000
                && wechatName.matches("8\\.0\\.(8[0-9]|9[0-9]|[1-9][0-9]{2})");
    }
    static boolean candidatePage(long host,String hostName,long wechat,String wechatName,String page,
                                 java.util.function.Predicate<String> declared){
        if(!candidate(host,hostName,wechat,wechatName)||!paymentPage(page))return false;
        return wechat==WECHAT_8_0_80_3220 || declared.test(page);
    }
    static boolean supportedPage(long host,long wechat,String page,java.util.function.Predicate<String> declared){
        if(!supported(host,wechat)||!paymentPage(page))return false;
        // 3202, 3204 and 3220 all report 8.0.80. Keep the legacy exception specific to build 3220.
        return wechat==WECHAT_8_0_80_3220||declared.test(page);
    }
    static boolean paymentPage(String page){return page!=null&&PAGES.contains(page);}
    static boolean usesOcr(String page){return paymentPage(page)&&(page.startsWith("com.tencent.mm.plugin.lite.ui.")||page.equals("com.tencent.mm.framework.app.UIPageFragmentActivity"));}
    static String pageKind(String page){return !paymentPage(page)?"other":page.contains("MMWebViewUI")?"detail":usesOcr(page)?"result":page.contains("luckymoney")?"redpacket":"transfer";}
    static boolean repairable(String scene,String app,String page,String ext){
        return SCENE.equals(scene)&&app!=null&&app.endsWith("-"+WECHAT)&&paymentPage(page)&&"-1".equals(ext);
    }
    static String metadata(String page){
        if(page==null||!PAGES.contains(page))throw new IllegalArgumentException("Unknown payment page");
        // A saved native per-app choice takes precedence over this disabled default.
        String rule=usesOcr(page)?",\"paymentPageRule\":{\"pageType\":\"complete\",\"subPageType\":\"paymentComplete\",\"viewType\":\"native\",\"isUseViewExtract\":0,\"isUseOcr\":1,\"maxRetryTimes\":20,\"retryDTMillis\":1000,\"extractMethod\":0}":"";
        return "{\"sceneName\":\""+SCENE+"\",\"hostVersion\":\"16.5.0\",\"ruleVersion\":1,\"switchOpen\":false,\"subType\":"+(page.contains("MMWebViewUI")?2:1)+",\"appSubTitleResName\":\"recognize_success_pages\""+rule+"}";
    }
}
