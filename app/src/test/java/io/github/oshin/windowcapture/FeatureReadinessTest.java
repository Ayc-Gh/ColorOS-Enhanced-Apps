package io.github.oshin.windowcapture;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class FeatureReadinessTest {
    @Test public void missingAlternativeIsNotARequiredFailure(){assertTrue(FeatureReadiness.ready(Map.of("primary",true,"oldVersion",false),Set.of("primary")));}
    @Test public void partialInstallationCannotChangeBehavior(){assertFalse(FeatureReadiness.ready(Map.of("primary",false,"optional",true),Set.of("primary")));assertFalse(FeatureReadiness.ready(Map.of(),Set.of()));}

    private static final String LEGACY = "com.android.server.wm.WindowSurfaceController#setSecure";
    private static Map<String,Boolean> modernPaths() {
        var paths = new HashMap<String,Boolean>();
        for(String name : FeatureReadiness.CAPTURE_REQUIRED) paths.put(name, true);
        paths.put("com.android.server.wm.WindowState#setSecureLocked", true);
        paths.put("com.android.server.wm.Task#setSecure", true);
        paths.put(LEGACY, false);
        return paths;
    }

    @Test public void classifiesOnlyTheAbsentCompatibilityClass() {
        var paths=modernPaths();
        var missing=FeatureReadiness.Issue.CLASS_ABSENT;
        assertTrue(FeatureReadiness.legacyNotApplicable("Window.Capture",37,LEGACY,missing,paths));
        assertFalse(FeatureReadiness.legacyNotApplicable("Window.Layout",37,LEGACY,missing,paths));
        assertFalse(FeatureReadiness.legacyNotApplicable("Window.Capture",36,LEGACY,missing,paths));
        assertFalse(FeatureReadiness.legacyNotApplicable("Window.Capture",38,LEGACY,missing,paths));
        assertFalse(FeatureReadiness.legacyNotApplicable("Window.Capture",37,"Other",missing,paths));
        paths.put(LEGACY,true);
        assertFalse(FeatureReadiness.legacyNotApplicable("Window.Capture",37,LEGACY,missing,paths));
    }

    @Test public void doesNotHideSignatureOrHookFailures() {
        var paths=modernPaths();
        for (var issue:FeatureReadiness.Issue.values()) {
            if(issue==FeatureReadiness.Issue.CLASS_ABSENT)continue;
            assertFalse(issue.name(), FeatureReadiness.legacyNotApplicable("Window.Capture",37,LEGACY,issue,paths));
        }
    }

    @Test public void allFiveModernPathsRequiredForCompatibilityDecision() {
        var paths=modernPaths();
        for(String name:paths.keySet()){
            if(name.equals(LEGACY))continue;
            var failed=new HashMap<>(paths);
            failed.put(name,false);
            assertFalse(name,FeatureReadiness.legacyNotApplicable("Window.Capture",37,LEGACY,
                    FeatureReadiness.Issue.CLASS_ABSENT,failed));
            assertEquals(!FeatureReadiness.CAPTURE_REQUIRED.contains(name),
                    FeatureReadiness.ready(failed,FeatureReadiness.CAPTURE_REQUIRED));
        }
    }
}
