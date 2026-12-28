// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.lang.ref.WeakReference;

/** Observe OEM preview setup before allowing its matching presenter to consume a result. */
final class RearPalmGate {
    static final String PRODUCT = "com.oplus.support.rear.gesture_shutter";
    static final String SWITCH = "pref_camera_gesture_shutter_key";

    @FunctionalInterface interface Next {
        Object run() throws Throwable;
    }

    private static final class Preview {
        final long ticket;
        final Object presenter, mode;
        boolean inCheck, inSupport, seen, changed, requested;
        Preview(long ticket, Object presenter, Object mode) {
            this.ticket = ticket;
            this.presenter = presenter;
            this.mode = mode;
        }
    }

    private final ThreadLocal<Preview> preview = new ThreadLocal<>();
    private final ThreadLocal<Long> consuming = new ThreadLocal<>();
    private WeakReference<Object> owner = new WeakReference<>(null);
    private WeakReference<Object> boundMode = new WeakReference<>(null);
    private long epoch;
    private volatile String state = "pending";

    String state() { return state; }

    synchronized void clear() {
        epoch++;
        owner.clear();
        boundMode.clear();
        // The status page is usually opened after camera pause. This is history only.
        if ("configured".equals(state)) state = "previous";
    }

    synchronized void disable() {
        clear();
        state = "unavailable";
    }

    private synchronized long begin() {
        clear();
        return epoch;
    }

    private synchronized void finish(long ticket, Preview attempt) {
        if (epoch != ticket || "unavailable".equals(state)) return;
        if (attempt.requested && attempt.changed) {
            owner = new WeakReference<>(attempt.presenter);
            boundMode = new WeakReference<>(attempt.mode);
            state = "configured";
        } else if (attempt.requested) {
            state = "stock";
        } else if (attempt.seen) {
            state = "rejected";
        }
    }

    private synchronized Long active(Object presenter, Object mode) {
        return presenter != null && mode != null && owner.get() == presenter && boundMode.get() == mode ? Long.valueOf(epoch) : null;
    }

    // The supplied mode is null unless every host-side guard matched.
    Object preview(Object presenter, Object mode, Next original) throws Throwable {
        long ticket = begin();
        Preview parent = preview.get();
        Preview attempt = presenter == null || mode == null || parent != null ? null : new Preview(ticket, presenter, mode);
        if (attempt == null) preview.remove();
        else preview.set(attempt);
        try {
            Object result = original.run();
            if (attempt != null) finish(ticket, attempt);
            return result;
        } finally {
            if (parent == null) preview.remove();
            else preview.set(parent);
        }
    }

    Object check(Object presenter, Next original) throws Throwable {
        Preview attempt = preview.get();
        if (attempt == null) return original.run();
        boolean outer = attempt.inCheck;
        attempt.inCheck = !outer && presenter == attempt.presenter;
        try {
            Object result = original.run();
            if (attempt.inCheck) attempt.requested = Boolean.TRUE.equals(result);
            return result;
        } finally {
            attempt.inCheck = outer;
        }
    }

    Object support(Object mode, Object key, Next original) throws Throwable {
        Preview attempt = preview.get();
        if (attempt == null) return original.run();
        boolean outer = attempt.inSupport;
        attempt.inSupport = !outer && attempt.inCheck && mode == attempt.mode && SWITCH.equals(key);
        try {
            return original.run();
        } finally {
            attempt.inSupport = outer;
        }
    }

    Object consume(Object presenter, Object mode, Next original) throws Throwable {
        Long parent = consuming.get();
        Long ticket = parent == null ? active(presenter, mode) : null;
        if (ticket == null) consuming.remove();
        else consuming.set(ticket);
        try {
            return original.run();
        } finally {
            if (parent == null) consuming.remove();
            else consuming.set(parent);
        }
    }

    // Always consult the stock method first. It owns its cache and all other conditions.
    Object answer(Object key, Object original) {
        if (!PRODUCT.equals(key) || !(original instanceof Boolean stock)
                || "unavailable".equals(state)) return original;
        return answerProduct(stock);
    }

    private synchronized boolean answerProduct(boolean stock) {
        Preview attempt = preview.get();
        if (attempt != null && attempt.ticket == epoch && attempt.inCheck && attempt.inSupport && !attempt.seen) {
            attempt.seen = true;
            attempt.changed = !stock;
            return true;
        }
        Long ticket = consuming.get();
        if (!stock && ticket != null && ticket == epoch && "configured".equals(state)) {
            consuming.remove();
            return true;
        }
        return stock;
    }
}
