// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.regex.Pattern;

public final class KeyboardBlurPolicy {
    static final String HOST = "com.oplus.keyboard";
    static final int STOCK_RADIUS = 150;
    static final int MIN_RADIUS = 1;
    static final int MAX_RADIUS = 500;
    static final int RADIUS_STEP = 1;
    private static final Pattern PACKAGE_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final Set<String> NATIVE_HOSTS = Set.of(
            "com.android.contacts", "com.android.mms", "com.android.settings", "com.coloros.filemanager",
            "com.heytap.market", "com.heytap.quicksearchbox", "com.heytap.speechassist",
            "com.oplus.aimemory", "com.oplus.tips");
    private static final int ORDINARY_FLAGS = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT | InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE
            | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE;

    static Field requireField(Class<?> owner, String name, boolean isStatic, Class<?>... types)
            throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        if (Modifier.isStatic(field.getModifiers()) == isStatic) {
            for (Class<?> type : types) {
                if (field.getType() != type) continue;
                field.setAccessible(true);
                return field;
            }
        }
        throw new NoSuchFieldException(owner.getName() + "." + name);
    }

    // getDeclaredMethod alone does not check return type, receiver or invocability.
    static Method requireMethod(Class<?> owner, String name, boolean isStatic, Class<?> result,
                                Class<?>... parameters) throws NoSuchMethodException {
        Method method = owner.getDeclaredMethod(name, parameters);
        int flags = method.getModifiers();
        if (method.getReturnType() != result || Modifier.isStatic(flags) != isStatic
                || !Modifier.isPublic(flags) || Modifier.isAbstract(flags)) {
            throw new NoSuchMethodException(owner.getName() + "." + name);
        }
        return method;
    }

    static boolean isNativeHost(String packageName) {
        return packageName != null && NATIVE_HOSTS.contains(packageName);
    }

    static boolean isEligibleTarget(String packageName) {
        return packageName != null && PACKAGE_NAME.matcher(packageName).matches()
                && !HOST.equals(packageName) && !BuildConfig.APPLICATION_ID.equals(packageName)
                && !isNativeHost(packageName);
    }

    static int customRadius(Object value) {
        return KeyboardStyle.Option.BLUR.read(value);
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

    // Resolve once on the running framework. An absent or repurposed bit remains ineligible.
    private static final int SUGGESTION_FLAG = suggestionFlag(InputType.class);

    static int suggestionFlag(Class<?> inputType) {
        try {
            Field flag = inputType.getField("TYPE_TEXT_FLAG_ENABLE_TEXT_SUGGESTION_SELECTED");
            if (flag.getType() == int.class && Modifier.isStatic(flag.getModifiers())
                    && Modifier.isFinal(flag.getModifiers()) && flag.getInt(null) == 0x00200000)
                return 0x00200000;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
            // Unknown flags must not expand the set of ordinary editors.
        }
        return 0;
    }

    /** Recognize Chrome's address and page editors for styling only. Never change EditorInfo. */
    static boolean supportsAppearance(String packageName, int inputType, int imeOptions) {
        if ("com.android.chrome".equals(packageName)
                && (inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT) {
            int variation = inputType & InputType.TYPE_MASK_VARIATION;
            if (variation == InputType.TYPE_TEXT_VARIATION_URI
                    || variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT) {
                // Chrome marks both as NO_SUGGESTIONS. Ignore that flag only for this
                // visual decision. The normal flag and private-mode checks still apply.
                inputType &= ~(InputType.TYPE_MASK_VARIATION | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            }
        }
        return isOrdinaryEditor(inputType, imeOptions);
    }

    static boolean matchesAppearance(String originalPackage, String currentPackage,
            int inputType, int imeOptions) {
        return originalPackage != null && originalPackage.equals(currentPackage)
                && supportsAppearance(currentPackage, inputType, imeOptions);
    }

    static boolean isOrdinaryEditor(int inputType, int imeOptions) {
        return isOrdinaryText(inputType & ~SUGGESTION_FLAG, imeOptions);
    }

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
