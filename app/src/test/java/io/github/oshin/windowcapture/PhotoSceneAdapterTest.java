// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.Set;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class PhotoSceneAdapterTest {
    @Test public void sceneSwitchesOnlyExposeTheirOwnNativeEntry() {
        var nativeMenu = new String[]{PhotoSceneAdapter.NONE, PhotoSceneAdapter.STAGE,
                "key_ai_enhancement_party_template", PhotoSceneAdapter.SUNSET, PhotoSceneAdapter.FIREWORKS};
        var allowed = PhotoSceneAdapter.allowedTemplates(Set.of(Config.CAMERA_SCENE_SUNSET));
        assertArrayEquals(new String[]{PhotoSceneAdapter.NONE, PhotoSceneAdapter.SUNSET},
                PhotoSceneAdapter.filterTemplates(nativeMenu, allowed));
        assertEquals(PhotoSceneAdapter.SUNSET, PhotoSceneAdapter.availableSelection(PhotoSceneAdapter.SUNSET, allowed));
        assertEquals(PhotoSceneAdapter.NONE, PhotoSceneAdapter.availableSelection(PhotoSceneAdapter.STAGE, allowed));
    }

    @Test public void keepingTwoPresetsPreservesNativeOrderAndDoesNotCreateAbsentEntries() {
        var allowed = PhotoSceneAdapter.allowedTemplates(Set.of(Config.CAMERA_SCENE_FIREWORKS, Config.CAMERA_SCENE_STAGE));
        assertArrayEquals(new String[]{PhotoSceneAdapter.NONE, PhotoSceneAdapter.FIREWORKS, PhotoSceneAdapter.STAGE},
                PhotoSceneAdapter.filterTemplates(new String[]{PhotoSceneAdapter.NONE, PhotoSceneAdapter.FIREWORKS,
                        PhotoSceneAdapter.SUNSET, PhotoSceneAdapter.STAGE}, allowed));
        assertArrayEquals(new String[]{PhotoSceneAdapter.NONE},
                PhotoSceneAdapter.filterTemplates(new String[]{PhotoSceneAdapter.NONE}, allowed));
    }
}
