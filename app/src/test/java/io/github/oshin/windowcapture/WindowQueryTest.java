// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import org.junit.Test;
import static org.junit.Assert.*;

public class WindowQueryTest {
    @Test public void matchesOnlyOneDeclaredSignaturePerPath() throws Exception {
        var paths = new HashSet<String>();
        for (WindowQuery query : WindowQuery.values()) {
            var owner = Class.forName(query.owner);
            assertEquals(query.path(), 1, Arrays.stream(owner.getDeclaredMethods()).filter(query::matches).count());
            assertTrue(paths.add(query.path()));
        }
    }

    @Test public void taskInnerAndActivityAreaAreDifferentQueries() throws Exception {
        assertEquals("com.android.server.wm.ActivityRecord#supportsSplitScreenWindowingModeInDisplayArea",
                WindowQuery.ACTIVITY.path());
        assertEquals("com.android.server.wm.Task#supportsSplitScreenWindowingModeInner",
                WindowQuery.TASK.path());
        for (var other : Class.forName(WindowQuery.TASK.owner).getDeclaredMethods())
            assertFalse(WindowQuery.ACTIVITY.matches(other));
    }

    @Test public void limitsDeoptimizationToTheThreeArgumentTaskInfoWriter() throws Exception {
        var matches = Arrays.stream(Class.forName(WindowQuery.TASK.owner).getDeclaredMethods())
                .filter(WindowQuery::isTaskInfoWriter).toList();
        assertEquals(1, matches.size());
        assertEquals("fillTaskInfo", matches.get(0).getName());
        assertEquals("android.app.TaskInfo", matches.get(0).getParameterTypes()[0].getName());
        assertEquals(3, matches.get(0).getParameterCount());
    }

    @Test public void missingGuardKeepsTheWholeListDecisionNative() {
        var paths = new HashMap<String, Boolean>();
        for (WindowQuery q : new WindowQuery[]{WindowQuery.SUPPORT, WindowQuery.APP_LIST, WindowQuery.ZOOM_ENABLED})
            paths.put(q.path(), true);
        assertEquals(paths.keySet(), WindowQuery.LIST_REQUIRED);
        assertTrue(FeatureReadiness.ready(paths, WindowQuery.LIST_REQUIRED));
        for (String missing : WindowQuery.LIST_REQUIRED) {
            var failed = new HashMap<>(paths);
            failed.put(missing, false);
            assertFalse(FeatureReadiness.ready(failed, WindowQuery.LIST_REQUIRED));
            failed.remove(missing);
            assertFalse(FeatureReadiness.ready(failed, WindowQuery.LIST_REQUIRED));
        }
    }
}
