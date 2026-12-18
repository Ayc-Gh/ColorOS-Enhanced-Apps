// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class KeyboardBlurPolicyTest {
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
        assertTrue(KeyboardBlurPolicy.isOrdinaryEditor37(inputType, EditorInfo.IME_ACTION_SEARCH));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor37(inputType,
                EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor37(inputType | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                EditorInfo.IME_ACTION_SEARCH));
    }

    @Test public void pre37RejectsUnknownSuggestionBit() {
        int input = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_ENABLE_TEXT_SUGGESTION_SELECTED;
        assertFalse(KeyboardBlurPolicy.isOrdinaryText(input, 0));
        assertTrue(KeyboardBlurPolicy.isOrdinaryEditor37(input, 0));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor37(input | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0));
        assertFalse(KeyboardBlurPolicy.isOrdinaryEditor37(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_TEXT_FLAG_ENABLE_TEXT_SUGGESTION_SELECTED, 0));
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
        for (int radius : List.of(30, 90, 140, 160, 220, 250)) {
            assertEquals(radius, KeyboardBlurPolicy.customRadius(radius));
        }
    }

    @Test public void preservesNativeRadiusForDefaultOrInvalidPreferences() {
        assertEquals(0, KeyboardBlurPolicy.customRadius(null));
        for (Object value : List.of(0, 150, 29, 31, 151, 251, -10,
                Integer.MAX_VALUE, Integer.MIN_VALUE, "90", 90L, 90.0, true)) {
            assertEquals(String.valueOf(value), 0, KeyboardBlurPolicy.customRadius(value));
        }
    }
}
