// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.text.InputType;
import android.os.Build;
import androidx.annotation.RequiresApi;
import android.view.inputmethod.EditorInfo;

import java.util.Set;
import java.util.regex.Pattern;

public final class KeyboardBlurPolicy {
    static final String HOST = "com.oplus.keyboard";
    static final int STOCK_RADIUS = 150;
    static final int MIN_RADIUS = 30;
    static final int MAX_RADIUS = 250;
    static final int RADIUS_STEP = 10;
    private static final Pattern PACKAGE_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final Set<String> NATIVE_HOSTS = Set.of(
            "com.android.contacts", "com.android.mms", "com.android.settings", "com.coloros.filemanager",
            "com.heytap.market", "com.heytap.quicksearchbox", "com.heytap.speechassist",
            "com.oplus.aimemory", "com.oplus.tips");
    private static final int ORDINARY_FLAGS = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT | InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE
            | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE;

    static boolean isNativeHost(String packageName) {
        return packageName != null && NATIVE_HOSTS.contains(packageName);
    }

    static boolean isEligibleTarget(String packageName) {
        return packageName != null && PACKAGE_NAME.matcher(packageName).matches()
                && !HOST.equals(packageName) && !BuildConfig.APPLICATION_ID.equals(packageName)
                && !isNativeHost(packageName);
    }

    static int customRadius(Object value) {
        if (value instanceof Integer radius && radius >= MIN_RADIUS && radius <= MAX_RADIUS
                && (radius - MIN_RADIUS) % RADIUS_STEP == 0 && radius != STOCK_RADIUS) return radius;
        return 0;
    }

    /** Older adapters only reported when the module started in the keyboard process. */
    public static boolean needsRestartAfterUpdate(String loadedApk, String installedApk,
            long adapterStartElapsed, long packageUpdateMillis, long nowElapsed, long nowMillis) {
        if (loadedApk != null && !loadedApk.isEmpty()) return !loadedApk.equals(installedApk);
        if (adapterStartElapsed <= 0 || adapterStartElapsed > nowElapsed
                || packageUpdateMillis <= 0 || packageUpdateMillis > nowMillis) return false;
        return nowElapsed - adapterStartElapsed > nowMillis - packageUpdateMillis;
    }

    static String launcherIdentity(String packageName, int uid) {
        return packageName + ":" + uid;
    }

    /** A hidden launcher entry may only match the exact app selected in the manager. */
    static boolean matchesBoundApp(String packageName, int boundUid, Object identities) {
        return boundUid >= 0 && isEligibleTarget(packageName) && identities instanceof Set<?> values
                && values.contains(launcherIdentity(packageName, boundUid));
    }

    static boolean isOrdinaryEditor(int inputType, int imeOptions) {
        return Build.VERSION.SDK_INT >= 37
                ? isOrdinaryEditor37(inputType, imeOptions)
                : isOrdinaryText(inputType, imeOptions);
    }

    @RequiresApi(37)
    static boolean isOrdinaryEditor37(int inputType, int imeOptions) {
        return isOrdinaryText(inputType & ~InputType.TYPE_TEXT_FLAG_ENABLE_TEXT_SUGGESTION_SELECTED, imeOptions);
    }

    // On older platforms the new flag is unknown and must not expand eligibility.
    static boolean isOrdinaryText(int inputType, int imeOptions) {
        if ((imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
                || (inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT
                || (inputType & ~(InputType.TYPE_MASK_CLASS | InputType.TYPE_MASK_VARIATION | ORDINARY_FLAGS)) != 0) {
            return false;
        }
        return switch (inputType & InputType.TYPE_MASK_VARIATION) {
            case InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
                    InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE -> true;
            default -> false;
        };
    }

    private KeyboardBlurPolicy() {}
}
