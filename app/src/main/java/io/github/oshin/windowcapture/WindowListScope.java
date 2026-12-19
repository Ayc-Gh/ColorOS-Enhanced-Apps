// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.Objects;
import java.util.Set;

/** Narrow the exception to one native package/component check on the calling thread. */
final class WindowListScope {
    interface Query { Object run() throws Throwable; }
    private static final Set<String> SYSTEM_UI = Set.of("android", "com.android.systemui",
            "com.android.settings", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.cellbroadcastreceiver.module", "com.android.packageinstaller");

    private static final class Request {
        final String pkg, component;
        boolean reading, switchSeen, switchOn;
        Request(String pkg, String component) { this.pkg = pkg; this.component = component; }
    }
    private final ThreadLocal<Request> current = new ThreadLocal<>();

    private static boolean accepts(String pkg, String component, int user) {
        if (user < 0 || pkg == null || pkg.isBlank() || pkg.indexOf('/') >= 0
                || SYSTEM_UI.contains(pkg) || LaunchPolicy.isLauncher(pkg)) return false;
        if (component == null || component.isEmpty()) return true;
        int slash = component.indexOf('/');
        return slash < 0 || (slash == pkg.length() && component.startsWith(pkg)
                && component.length() > slash + 1 && component.lastIndexOf('/') == slash);
    }

    Object support(boolean enabled, String pkg, String component, int user, Query original) throws Throwable {
        Request previous = current.get();
        if (enabled && accepts(pkg, component, user)) current.set(new Request(pkg, component));
        else current.remove();
        try {
            // The native caller rejects hidden apps and device policy exclusions first.
            return original.run();
        } finally {
            if (previous == null) current.remove();
            else current.set(previous);
        }
    }

    void observeSwitch(Object value) {
        Request request = current.get();
        if (request != null && request.reading) {
            request.switchOn = !request.switchSeen && Boolean.TRUE.equals(value);
            request.switchSeen = true;
        }
    }

    Object check(String pkg, String component, Query original, Runnable onApplied) throws Throwable {
        Request request = current.get();
        if (request == null) return original.run();
        if (request.reading || !request.pkg.equals(pkg) || !Objects.equals(request.component, component)) {
            current.remove();
            try { return original.run(); }
            finally { current.set(request); }
        }
        request.reading = true;
        try {
            Object blocked = original.run();
            // This reader also returns true when the system switch is off.
            // Require the actual switch result from this exact call, never a cached value.
            if (Boolean.TRUE.equals(blocked) && request.switchOn) {
                onApplied.run();
                return false;
            }
            return blocked;
        } finally {
            request.switchSeen = false;
            request.switchOn = false;
            request.reading = false;
        }
    }
}
