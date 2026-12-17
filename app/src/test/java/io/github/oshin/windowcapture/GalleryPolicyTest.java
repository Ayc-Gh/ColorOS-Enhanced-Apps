package io.github.oshin.windowcapture;
import org.junit.Test;
import static org.junit.Assert.*;
public class GalleryPolicyTest {
    @Test public void releaseSpecificEditorAndNativeSettingsRemainSeparate(){
        assertTrue(CompatibilityPolicy.host(GalleryPolicy.HOST,17010066L));
        assertTrue(CompatibilityPolicy.host(GalleryPolicy.HOST,17024084L));
        assertFalse(CompatibilityPolicy.host(GalleryPolicy.HOST,17024083L));
        assertFalse(CompatibilityPolicy.host(GalleryPolicy.HOST,17024085L));
        assertFalse(CompatibilityPolicy.host("com.oplus.camera",17024084L));
        assertTrue(GalleryPolicy.menuOverride(true,true,GalleryPolicy.FEATURE,false));
        assertFalse(GalleryPolicy.menuOverride(false,true,GalleryPolicy.FEATURE,false));
        assertFalse(GalleryPolicy.menuOverride(true,false,GalleryPolicy.FEATURE,false));
        assertFalse(GalleryPolicy.menuOverride(true,true,GalleryPolicy.FEATURE,true));
        assertFalse(GalleryPolicy.menuOverride(true,true,"authorize_cloud_editor",false));
    }
    @Test public void onlyMissingRetouchCapabilityCanBeExpanded(){
        assertTrue(GalleryPolicy.unlock(true,"feature_is_support_ai_retouch",false));
        assertFalse(GalleryPolicy.unlock(false,"feature_is_support_ai_retouch",false));
        assertFalse(GalleryPolicy.unlock(true,"feature_is_support_ai_retouch",true));
        for(String key:new String[]{null,"feature_ai_retouch","feature_is_support_ai_retouch_quota_exhausted_hint","authorize_cloud_editor","feature_is_support_ai_composition"})
            assertFalse(GalleryPolicy.unlock(true,key,false));
    }
}
