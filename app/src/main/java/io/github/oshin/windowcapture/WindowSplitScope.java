// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

/** Tie a size decision to the exact ActivityRecord or Task currently being queried. */
final class WindowSplitScope {
    interface Query { Object run() throws Throwable; }
    static boolean isPhoneCanvasRequest(int displayId, int launchScenario) {
        return displayId == 0 && launchScenario == 2;
    }
    record CanvasActivity(String packageName, String className, int uid) {
        boolean matches(CanvasActivity other) {
            return packageName != null && !packageName.isEmpty() && className != null && !className.isEmpty()
                    && uid >= 0 && equals(other);
        }
    }
    static boolean canvasTask(int requestedId, int actualId, int activityType,
                              CanvasActivity requested, CanvasActivity actual) {
        return actualId >= 0 && (requestedId == -1 || requestedId == actualId)
                && activityType == 1 && requested != null && requested.matches(actual);
    }
    private final ThreadLocal<Object> currentTarget = new ThreadLocal<>();

    boolean canRelax(Object target, Object resizeResult) {
        return target != null && Boolean.FALSE.equals(resizeResult) && target == currentTarget.get();
    }

    Object query(boolean standard, Object target, Object displayArea, Query original) throws Throwable {
        Object previous = currentTarget.get();
        if (standard && target != null && displayArea != null) currentTarget.set(target);
        else currentTarget.remove();
        try {
            return original.run();
        } finally {
            if (previous == null) currentTarget.remove();
            else currentTarget.set(previous);
        }
    }
}
