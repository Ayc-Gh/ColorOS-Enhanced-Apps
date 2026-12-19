// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;

/** Boolean queries declared on PHY110. A matching name alone is insufficient. */
enum WindowQuery {
    SUPPORT("FlexibleWindowUtils", "isSupportFlexibleWindow", true,
            "java.lang.String", "java.lang.String", "int"),
    APP_LIST("OplusSplitScreenAppReader", "isInFlexibleTaskBlackList", false,
            "java.lang.String", "java.lang.String"),
    ZOOM_ENABLED("OplusZoomSettingsObserver", "isZoomSwitchOpened", false),
    // ActivityRecord evaluates the area directly. Only Task has an Inner delegate.
    ACTIVITY("ActivityRecord", "supportsSplitScreenWindowingModeInDisplayArea", false,
            "com.android.server.wm.TaskDisplayArea"),
    TASK("Task", "supportsSplitScreenWindowingModeInner", false,
            "com.android.server.wm.TaskDisplayArea"),
    ACTIVITY_SIZE("ActivityRecordExtImpl", "supportsSplitScreenByVendorPolicy", false,
            "com.android.server.wm.ActivityRecord", "boolean"),
    TASK_SIZE("TaskExtImpl", "supportsSplitScreenByVendorPolicy", false,
            "com.android.server.wm.Task", "boolean"),
    SYSTEM_TASK_SIZE("OplusSplitScreenManagerService", "supportsSplitScreenWindowingMode", false,
            "com.android.server.wm.Task");

    static final Set<String> LIST_REQUIRED = Set.of(SUPPORT.path(), APP_LIST.path(), ZOOM_ENABLED.path());
    static final Set<String> SPLIT_REQUIRED = Set.of(ACTIVITY_SIZE.path(), TASK_SIZE.path());

    final String owner, method;
    private final boolean isStatic;
    private final List<String> parameters;

    WindowQuery(String owner, String method, boolean isStatic, String... parameters) {
        this.owner = "com.android.server.wm." + owner;
        this.method = method;
        this.isStatic = isStatic;
        this.parameters = List.of(parameters);
    }

    String path() { return owner + "#" + method; }

    static boolean isTaskInfoWriter(Method method) {
        if (!TASK.owner.equals(method.getDeclaringClass().getName()) || !"fillTaskInfo".equals(method.getName())
                || method.getReturnType() != void.class || Modifier.isStatic(method.getModifiers())
                || Modifier.isAbstract(method.getModifiers()) || method.getParameterCount() != 3) return false;
        Class<?>[] types = method.getParameterTypes();
        return "android.app.TaskInfo".equals(types[0].getName()) && types[1] == boolean.class
                && "com.android.server.wm.TaskDisplayArea".equals(types[2].getName());
    }

    boolean matches(Method candidate) {
        if (!owner.equals(candidate.getDeclaringClass().getName()) || !method.equals(candidate.getName())
                || candidate.getReturnType() != boolean.class
                || Modifier.isStatic(candidate.getModifiers()) != isStatic
                || Modifier.isAbstract(candidate.getModifiers())
                || candidate.getParameterCount() != parameters.size()) return false;
        Class<?>[] types = candidate.getParameterTypes();
        for (int i = 0; i < types.length; i++) {
            if (!parameters.get(i).equals(types[i].getName())) return false;
        }
        return true;
    }
}
