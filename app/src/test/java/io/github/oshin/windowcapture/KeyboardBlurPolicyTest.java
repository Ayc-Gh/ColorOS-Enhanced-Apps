// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class KeyboardBlurPolicyTest {
    private abstract static class SampleIme {
        private static String service;
        private Object renderer;
        public static void apply(String editor, boolean flag) {}
        public boolean enabled() { return true; }
        public abstract void draw();
        private void hidden() {}
    }

    @Test public void erasedFieldsAreOnlyAcceptedForExplicitRendererSlots() throws Exception {
        Class<?> ime = SampleIme.class;
        assertEquals(ime.getDeclaredField("service"),
                KeyboardBlurPolicy.requireField(ime, "service", true, String.class));
        assertEquals(ime.getDeclaredField("renderer"),
                KeyboardBlurPolicy.requireField(ime, "renderer", false, Object.class, String.class));
        assertThrows(NoSuchFieldException.class, () ->
                KeyboardBlurPolicy.requireField(ime, "renderer", false, String.class));
        assertThrows(NoSuchFieldException.class, () ->
                KeyboardBlurPolicy.requireField(ime, "service", false, String.class));
    }

    @Test public void keyboardMethodsRequireExactReceiverReturnAndParameters() throws Exception {
        Class<?> ime = SampleIme.class;
        assertEquals(ime.getDeclaredMethod("apply", String.class, boolean.class),
                KeyboardBlurPolicy.requireMethod(ime, "apply", true, void.class, String.class, boolean.class));
        assertEquals(ime.getDeclaredMethod("enabled"),
                KeyboardBlurPolicy.requireMethod(ime, "enabled", false, boolean.class));
        assertThrows(NoSuchMethodException.class, () ->
                KeyboardBlurPolicy.requireMethod(ime, "apply", false, void.class, String.class, boolean.class));
        assertThrows(NoSuchMethodException.class, () ->
                KeyboardBlurPolicy.requireMethod(ime, "apply", true, void.class, String.class));
        assertThrows(NoSuchMethodException.class, () ->
                KeyboardBlurPolicy.requireMethod(ime, "enabled", false, void.class));
        assertThrows(NoSuchMethodException.class, () ->
                KeyboardBlurPolicy.requireMethod(ime, "enabled", true, boolean.class));
    }

    @Test public void abstractOrHiddenKeyboardMethodsAreNotUsable() {
        for (String name : new String[]{"draw", "hidden", "missing"}) {
            assertThrows(NoSuchMethodException.class, () ->
                    KeyboardBlurPolicy.requireMethod(SampleIme.class, name, false, void.class));
        }
    }

    @Test public void hiddenLauncherRequiresTheExactSelectedPackageAndBoundUid() {
        String pkg = "local.x7u.probe";
        var identities = java.util.Set.of(KeyboardBlurPolicy.launcherIdentity(pkg,10479));
        assertTrue(KeyboardBlurPolicy.matchesBoundApp(pkg,10479,identities));
        assertFalse(KeyboardBlurPolicy.matchesBoundApp(pkg,10480,identities));
        assertFalse(KeyboardBlurPolicy.matchesBoundApp(pkg,110479,identities));
        assertFalse(KeyboardBlurPolicy.matchesBoundApp("local.x7u.other",10479,identities));
        assertFalse(KeyboardBlurPolicy.matchesBoundApp(pkg,10479,null));
        assertFalse(KeyboardBlurPolicy.matchesBoundApp(pkg,10479,java.util.Set.of(pkg)));
        assertFalse(KeyboardBlurPolicy.matchesBoundApp("com.android.settings",10479,
                java.util.Set.of("com.android.settings:10479")));
    }
    @Test public void detectsReplacementAtTheSameModuleVersion() {
        assertTrue(KeyboardBlurPolicy.needsRestartAfterUpdate("/old/base.apk", "/new/base.apk", 0, 0, 0, 0));
        assertFalse(KeyboardBlurPolicy.needsRestartAfterUpdate("/new/base.apk", "/new/base.apk", 100, 950, 300, 1000));
    }

    @Test public void checksLoadTimeForReportsFromOlderKeyboards() {
        assertTrue(KeyboardBlurPolicy.needsRestartAfterUpdate("", "/new/base.apk", 100, 950, 300, 1000));
        assertFalse(KeyboardBlurPolicy.needsRestartAfterUpdate(null, "/new/base.apk", 275, 950, 300, 1000));
        assertFalse(KeyboardBlurPolicy.needsRestartAfterUpdate(null, "/new/base.apk", 0, 950, 300, 1000));
        assertFalse(KeyboardBlurPolicy.needsRestartAfterUpdate(null, "/new/base.apk", 100, 1200, 300, 1000));
    }

    @Test public void preservesNativeAndModulePackages() {
        assertTrue(KeyboardBlurPolicy.isEligibleTarget("com.tencent.mm"));
        for (String nativeHost : List.of("com.android.contacts", "com.android.mms", "com.android.settings",
                "com.coloros.filemanager", "com.heytap.market", "com.heytap.quicksearchbox",
                "com.heytap.speechassist", "com.oplus.aimemory", "com.oplus.tips")) {
            assertTrue(nativeHost, KeyboardBlurPolicy.isNativeHost(nativeHost));
            assertFalse(nativeHost, KeyboardBlurPolicy.isEligibleTarget(nativeHost));
        }
        assertFalse(KeyboardBlurPolicy.isEligibleTarget(KeyboardBlurPolicy.HOST));
        assertFalse(KeyboardBlurPolicy.isEligibleTarget(BuildConfig.APPLICATION_ID));
        assertFalse(KeyboardBlurPolicy.isEligibleTarget(null));
        assertFalse(KeyboardBlurPolicy.isEligibleTarget("com.native/*"));
        assertFalse(KeyboardBlurPolicy.isEligibleTarget("com..example"));
    }

    @Test public void allowsOrdinaryChatAndEditorFields() {
        assertTrue(KeyboardBlurPolicy.isOrdinaryEditor(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH));
        assertTrue(KeyboardBlurPolicy.isOrdinaryEditor(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_SEND));
        assertTrue(KeyboardBlurPolicy.isOrdinaryEditor(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE
                | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT, EditorInfo.IME_ACTION_NONE));
    }

    @Test public void allowsSuggestionSelectionWithoutRelaxingPrivateFieldChecks() {
        int inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_ENABLE_TEXT_SUGGESTION_SELECTED;
        assertTrue(KeyboardBlurPolicy.isOrdinaryEditor(inputType, EditorInfo.IME_ACTION_SEARCH));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(inputType,
                EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(inputType | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                EditorInfo.IME_ACTION_SEARCH));
    }

    public static final class WrongFlag {
        public static final int TYPE_TEXT_FLAG_ENABLE_TEXT_SUGGESTION_SELECTED = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
    }

    @Test public void missingOrRepurposedSuggestionFlagIsNotMasked() {
        assertEquals(0, KeyboardBlurPolicy.suggestionFlag(Object.class));
        assertEquals(0, KeyboardBlurPolicy.suggestionFlag(WrongFlag.class));
        assertEquals(InputType.TYPE_TEXT_FLAG_ENABLE_TEXT_SUGGESTION_SELECTED, KeyboardBlurPolicy.suggestionFlag(InputType.class));
    }

    @Test public void onlyRecognizedSuggestionBitsAreIgnored() {
        int input = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_ENABLE_TEXT_SUGGESTION_SELECTED;
        assertFalse(KeyboardBlurPolicy.isOrdinaryText(input, 0));
        assertTrue(KeyboardBlurPolicy.isOrdinaryEditor(input, 0));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(input | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_TEXT_FLAG_ENABLE_TEXT_SUGGESTION_SELECTED, 0));
    }

    @Test public void chromeAddressAndWebSearchAcceptObservedEditorFlags() {
        // PHY110 / Chrome 159. Address bar (GO) and page search (SEARCH), respectively.
        String chrome = "com.android.chrome";
        assertTrue(KeyboardBlurPolicy.isEligibleTarget(chrome));
        assertTrue(KeyboardBlurPolicy.supportsAppearance(chrome, 0x280011, 0x12000002));
        assertTrue(KeyboardBlurPolicy.supportsAppearance(chrome, 0x2a80a1, 0x12000003));
        for (int variation : List.of(InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT)) {
            int text = InputType.TYPE_CLASS_TEXT | variation;
            assertTrue(KeyboardBlurPolicy.supportsAppearance(chrome, text, EditorInfo.IME_ACTION_DONE));
            assertTrue(KeyboardBlurPolicy.supportsAppearance(chrome,
                    text | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_SEARCH));
        }
    }

    @Test public void browserEditorExceptionIsSpecificToChromeAndTwoTextVariations() {
        for (int type : List.of(0x280011, 0x2a80a1)) {
            assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(type, EditorInfo.IME_ACTION_GO));
            for (String other : List.of("com.android.chrome.test", "com.example.app", "com.android.settings"))
                assertFalse(KeyboardBlurPolicy.supportsAppearance(other, type, EditorInfo.IME_ACTION_GO));
            assertFalse(KeyboardBlurPolicy.supportsAppearance(null, type, EditorInfo.IME_ACTION_GO));
        }
        int noSuggestions = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        assertFalse(KeyboardBlurPolicy.supportsAppearance("com.android.chrome", noSuggestions, 0));
        for (String name : List.of("com.android.chrome", "com.example.app"))
            assertTrue(KeyboardBlurPolicy.supportsAppearance(name,
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, EditorInfo.IME_ACTION_SEND));
    }

    @Test public void chromeAppearanceStillRejectsPrivateUnknownAndNonTextEditors() {
        String chrome = "com.android.chrome";
        for (int type : List.of(0x280011, 0x2a80a1)) {
            assertFalse(KeyboardBlurPolicy.supportsAppearance(chrome, type,
                    EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
            assertFalse(KeyboardBlurPolicy.supportsAppearance(chrome, type | 0x80000000, EditorInfo.IME_ACTION_GO));
        }
        for (int variation : List.of(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)) {
            int type = InputType.TYPE_CLASS_TEXT | variation;
            assertFalse(KeyboardBlurPolicy.supportsAppearance(chrome, type, 0));
            assertFalse(KeyboardBlurPolicy.supportsAppearance(chrome, type | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0));
        }
        assertFalse(KeyboardBlurPolicy.supportsAppearance(chrome, InputType.TYPE_NULL, 0));
        assertFalse(KeyboardBlurPolicy.supportsAppearance(chrome,
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0));
    }

    @Test public void reusedEditorCannotCarryAppearanceIntoAnotherApp() {
        String chrome = "com.android.chrome";
        String other = "com.example.other";
        int plain = InputType.TYPE_CLASS_TEXT;
        assertTrue(KeyboardBlurPolicy.supportsAppearance(other, plain, 0));
        assertFalse(KeyboardBlurPolicy.matchesAppearance(chrome, other, plain, 0));
        assertFalse(KeyboardBlurPolicy.matchesAppearance(other, chrome, 0x280011, 0x12000002));
        assertFalse(KeyboardBlurPolicy.matchesAppearance(chrome, null, plain, 0));
        assertFalse(KeyboardBlurPolicy.matchesAppearance(null, null, plain, 0));
        assertTrue(KeyboardBlurPolicy.matchesAppearance(other, new String(other), plain, 0));
    }

    @Test public void reusedChromeEditorChecksItsCurrentTypeAndOptions() {
        String chrome = "com.android.chrome";
        assertTrue(KeyboardBlurPolicy.matchesAppearance(chrome, chrome, 0x280011, 0x12000002));
        assertTrue(KeyboardBlurPolicy.matchesAppearance(chrome, chrome, 0x2a80a1, 0x12000003));
        assertFalse(KeyboardBlurPolicy.matchesAppearance(chrome, chrome, 0x2800e1, 0x12000003));
        assertFalse(KeyboardBlurPolicy.matchesAppearance(chrome, chrome, 0x2a80a1,
                0x12000003 | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
        assertFalse(KeyboardBlurPolicy.matchesAppearance(chrome, chrome, InputType.TYPE_CLASS_NUMBER, 0));
    }

    @Test public void declinesPasswordUnknownAndPrivateFields() {
        for (int variation : List.of(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)) {
            assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(InputType.TYPE_CLASS_TEXT | variation, 0));
        }
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(InputType.TYPE_NULL, 0));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
    }

    @Test public void acceptsCustomRadiusInSupportedIncrements() {
        for (int radius : List.of(1, 29, 30, 90, 140, 150, 151, 160, 220, 250, 251, 500)) {
            assertEquals(radius, KeyboardBlurPolicy.customRadius(radius));
        }
    }

    @Test public void preservesNativeRadiusForDefaultOrInvalidPreferences() {
        assertEquals(KeyboardStyle.NATIVE, KeyboardBlurPolicy.customRadius(null));
        for (Object value : List.of(-1, 0, 501, -10,
                Integer.MAX_VALUE, Integer.MIN_VALUE, "90", 90L, 90.0, true)) {
            assertEquals(String.valueOf(value), KeyboardStyle.NATIVE, KeyboardBlurPolicy.customRadius(value));
        }
    }
}
