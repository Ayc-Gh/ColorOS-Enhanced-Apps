// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

/** Three nested stock calls must agree on the same thread. No media or views are retained. */
final class GalleryReversePolicy {
    static final String KEY = Config.GALLERY_VIDEO_REVERSE;
    static final String FEATURE = "is_support_reverse";
    private final ThreadLocal<Frame> stack = new ThreadLocal<>();
    private volatile Session active;

    static final class Session {
        volatile boolean queried;
        volatile Boolean nativeSupport;
        volatile boolean expanded;
    }

    private static final class Frame {
        final Session owner;
        final boolean lookup;
        boolean consumed;
        Boolean nativeSupport;

        Frame(Session owner, boolean lookup) {
            this.owner = owner;
            this.lookup = lookup;
        }
    }

    @FunctionalInterface
    interface Original {
        Object call() throws Throwable;
    }

    static boolean eligible(String model, String pkg, String process) {
        return CompatibilityPolicy.device(model) && GalleryPolicy.HOST.equals(pkg)
                && GalleryPolicy.HOST.equals(process);
    }

    synchronized void enable(boolean on) {
        if (!on) active = null;
        else if (active == null) active = new Session();
    }

    Session status() { return active; }

    private Object scoped(Frame next, Original original) throws Throwable {
        Frame before = stack.get();
        stack.set(next);
        try {
            return original.call();
        } finally {
            if (before == null) stack.remove();
            else stack.set(before);
        }
    }

    Object trim(Original original) throws Throwable {
        Session owner = active;
        return owner == null ? original.call() : scoped(new Frame(owner, false), original);
    }

    boolean inTrim() {
        return active != null && stack.get() != null;
    }

    Object flag(Object mask, Object key, Object fallback, Original original) throws Throwable {
        Frame parent = stack.get();
        if (parent == null) return original.call();
        if (parent.owner != active || parent.lookup || !Integer.valueOf(6).equals(mask)
                || !FEATURE.equals(key) || !Boolean.FALSE.equals(fallback)) {
            // Suspend the outer lookup even inside a reentrant unrelated config request.
            return scoped(null, original);
        }
        Frame query = new Frame(parent.owner, true);
        Object result = scoped(query, original);
        if (query.owner == active && result instanceof Boolean accepted) {
            query.owner.nativeSupport = query.nativeSupport;
            query.owner.queried = true;
            query.owner.expanded = accepted && query.consumed
                    && Boolean.FALSE.equals(query.nativeSupport);
        }
        // Never convert a missing service, a rejected request, or its fallback to true.
        return result;
    }

    Object getter(Original original) throws Throwable {
        Frame frame = stack.get();
        if (frame == null || !frame.lookup || frame.consumed || frame.owner != active)
            return original.call();
        frame.consumed = true;
        Object result = original.call();
        if (frame.owner == active && result instanceof Boolean stock) {
            frame.nativeSupport = stock;
            if (!stock) return Boolean.TRUE;
        }
        return result;
    }
}
