// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * One synchronous OEM codec decision. Only a complete sequence can read the stored index.
 * A nested decision has its own frame. A mismatched call cannot lend its children a permit.
 */
final class VideoBackupScope<S> {
    enum Step { EFFECTS, PRESENTER, FILTER, MODEL, INDEX, KEY, READ, ROOT, GROUP, CHILD }

    @FunctionalInterface interface Call { Object run() throws Throwable; }

    private static final class Frame<S> {
        final S session;
        Step next = Step.EFFECTS;
        boolean granted;
        Integer stored;
        Object panel;
        Frame(S session) { this.session = session; }
    }

    private final ThreadLocal<Frame<S>> active = new ThreadLocal<>();

    boolean active() { return active.get() != null; }

    Object save(S session, Call call) throws Throwable {
        var parent = active.get();
        if (session == null && parent == null) return call.run();
        if (session == null) active.remove();
        else active.set(new Frame<>(session));
        try { return call.run(); }
        finally { if (parent == null) active.remove(); else active.set(parent); }
    }

    // Consume before testing identity. Even an unsuccessful first call exhausts this step.
    Object enter(Step step, Predicate<S> matches, Call call) throws Throwable {
        var frame = active.get();
        if (frame == null) return call.run();
        if (frame.next != step) return save(null, call);
        frame.next = null;
        if (!matches.test(frame.session)) return call.run();
        frame.next = switch (step) {
            case EFFECTS -> Step.PRESENTER;
            case FILTER -> Step.MODEL;
            case MODEL -> Step.INDEX;
            case INDEX -> Step.KEY;
            default -> throw new IllegalArgumentException();
        };
        Object result;
        try { result = call.run(); }
        finally { frame.next = null; }
        // Only after the confirmed stock index and the final g3 result agree on
        // the original image can the OEM reach its shared-panel fallback.
        if (step == Step.FILTER && Integer.valueOf(0).equals(frame.stored) && frame.stored.equals(result))
            frame.next = Step.ROOT;
        return result;
    }

    // Let the OEM obtain its actual presenter and DataKey exactly once.
    Object resolve(Step step, BiPredicate<S, Object> matches, Call call) throws Throwable {
        var frame = active.get();
        if (frame == null) return call.run();
        if (frame.next != step) return save(null, call);
        frame.next = null;
        Object result = call.run();
        if (result != null && matches.test(frame.session, result)) {
            frame.next = switch (step) {
                case PRESENTER -> Step.FILTER;
                case KEY -> Step.READ;
                case ROOT -> {
                    frame.panel = result;
                    yield Step.GROUP;
                }
                default -> throw new IllegalArgumentException();
            };
        }
        return result;
    }

    Object group(Object panel, Call call) throws Throwable {
        var frame = active.get();
        if (frame == null) return call.run();
        if (frame.next != Step.GROUP) return save(null, call);
        frame.next = null;
        if (frame.panel != panel) return call.run();
        frame.next = Step.CHILD;
        try { return call.run(); }
        finally { frame.next = null; }
    }

    // Exclude only the shared menu's filter page from the codec decision.
    // Other children, the real blur preference and the rest of nl still run.
    Object child(BiPredicate<S, Object> filterPage, Call call) throws Throwable {
        var frame = active.get();
        if (frame == null || frame.next != Step.CHILD) return call.run();
        frame.next = null;
        Object result = call.run();
        return Boolean.TRUE.equals(result) && filterPage.test(frame.session, frame.panel) ? Boolean.FALSE : result;
    }

    boolean take(S session) {
        var frame = active.get();
        if (frame == null || frame.next != Step.READ) return false;
        frame.next = null;
        frame.granted = frame.session == session;
        return frame.granted;
    }

    // Called only after a granted integer read has returned normally. Never treat
    // a clamped or newly appended index as a confirmed member of the stock list.
    void confirm(S session, Object result) {
        var frame = active.get();
        if (frame == null || !frame.granted || frame.session != session) return;
        frame.granted = false;
        if (result instanceof Integer value) frame.stored = value;
    }

    boolean confirmed(S session) {
        var frame = active.get();
        return frame != null && frame.session == session && frame.stored != null;
    }

    boolean stockResult(S session, Object result, int size) {
        var frame = active.get();
        return frame != null && frame.session == session && frame.stored != null
                && frame.stored >= 0 && frame.stored < size && frame.stored.equals(result);
    }
}
