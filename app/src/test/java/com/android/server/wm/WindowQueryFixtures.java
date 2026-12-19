// SPDX-License-Identifier: AGPL-3.0-or-later
package com.android.server.wm;

// Test-only type shapes. No framework code is included.
class FlexibleWindowUtils {
    static boolean isSupportFlexibleWindow(String pkg, String component, int user) { return false; }
    static boolean isSupportFlexibleWindow(String pkg, String component) { return false; }
    boolean isSupportFlexibleWindow(String pkg, String component, long user) { return false; }
}
class OplusSplitScreenAppReader {
    boolean isInFlexibleTaskBlackList(String pkg, String component) { return false; }
    static boolean isInFlexibleTaskBlackList(String pkg, Object component) { return false; }
}
class OplusZoomSettingsObserver {
    boolean isZoomSwitchOpened() { return false; }
    Boolean isZoomSwitchOpened(int id) { return false; }
}
class ActivityRecord {
    boolean supportsSplitScreenWindowingModeInDisplayArea(TaskDisplayArea area) { return false; }
    boolean supportsSplitScreenWindowingModeInDisplayArea(Object other) { return false; }
}
class Task {
    void fillTaskInfo(android.app.TaskInfo info, boolean strip, TaskDisplayArea area) {}
    void fillTaskInfo(android.app.TaskInfo info, boolean strip) {}
    static void fillTaskInfo(Object info, boolean strip, TaskDisplayArea area) {}
    private boolean supportsSplitScreenWindowingModeInner(TaskDisplayArea area) { return false; }
    boolean supportsSplitScreenWindowingModeInDisplayArea(TaskDisplayArea area) { return false; }
}
class TaskDisplayArea {}
class ActivityRecordExtImpl {
    boolean supportsSplitScreenByVendorPolicy(ActivityRecord target, boolean enabled) { return false; }
}
class TaskExtImpl {
    boolean supportsSplitScreenByVendorPolicy(Task target, boolean enabled) { return false; }
    boolean supportsSplitScreenByVendorPolicy(Task target, Boolean other) { return false; }
}
class OplusSplitScreenManagerService {
    private boolean supportsSplitScreenWindowingMode(Task task) { return false; }
}
