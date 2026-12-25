// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import io.github.oshin.x7ucamera.CameraModule;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

/** Holds one foreground stock shutter click while the current mode restores Live Photo. */
final class PhotoHighPixelShutterDeferral {
    private static final String TAG = "X7u50mpTrace";
    private static final long ENTRY_LIMIT_MS = 750;
    private static final long MAX_HOLD_MS = 480;
    private static final long CHECK_INTERVAL_MS = 24;
    private static final int NIGHT_REASON = 2;
    private static final int PRESENTER_RUNNING = 5;
    private static final int PREVIEW_RUNNING = 4;
    private static final int MODE_ENTERED = 3;

    private final Stock stock;
    private final BooleanSupplier available;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Entry entry;
    private Pending pending;
    private boolean forwarding;
    private boolean warned;

    private PhotoHighPixelShutterDeferral(Stock stock, BooleanSupplier available) {
        this.stock = stock;
        this.available = available;
    }

    static void install(CameraModule module, ClassLoader loader, BooleanSupplier available) {
        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            var gate = new PhotoHighPixelShutterDeferral(CameraProfile.resolve(api -> new Stock(loader, api)), available);
            var stock = gate.stock;
            for (Method method : new Method[]{stock.switchMode, stock.pause, stock.click}) module.deoptimize(method);
            hooks.add(module.hook(stock.switchMode).intercept(chain -> {
                Object result = chain.proceed();
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    gate.modeChanged(chain.getThisObject(), chain.getArg(0));
                }
                return result;
            }));
            hooks.add(module.hook(stock.pause).intercept(chain -> {
                if (Looper.myLooper() == Looper.getMainLooper()) gate.invalidate("presenter-paused");
                return chain.proceed();
            }));
            hooks.add(module.hook(stock.click).intercept(chain -> {
                if (Looper.myLooper() == Looper.getMainLooper() && !gate.forwarding
                        && chain.getThisObject() instanceof View button && gate.accept(button)) return true;
                return chain.proceed();
            }));
            Log.i(TAG, "50 MP shutter deferral installed");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            for (var hook : hooks) {
                try {
                    hook.unhook();
                } catch (RuntimeException | LinkageError cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            Log.w(TAG, "50 MP shutter deferral unavailable", error);
        }
    }

    private void modeChanged(Object presenter, Object event) {
        invalidate("mode-changed");
        if (!available.getAsBoolean()) return;
        try {
            if (stock.switchStage.getInt(event) != MODE_ENTERED) return;
            Object mode = stock.mode.get(presenter);
            if (stock.reason.getInt(presenter) == NIGHT_REASON && stock.rearMain(mode)) {
                entry = new Entry(presenter, mode, SystemClock.elapsedRealtime(), stock.lastBuffer.getLong(presenter));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            warn(error);
        }
    }

    private boolean accept(View button) {
        if (!stock.mainButton.isInstance(button)) return false;
        if (pending != null) return pending.button == button;
        if (!available.getAsBoolean()) return false;
        Entry current = entry;
        long now = SystemClock.elapsedRealtime();
        if (current == null || now - current.entered > ENTRY_LIMIT_MS || !usable(button) || !button.isEnabled()) {
            return false;
        }
        try {
            if (!stock.sameCaptureTarget(button, current) || stock.longPressing.getBoolean(button)
                    || !stock.mayRestoreLive(current) || stock.liveReady(current, now)) return false;
            var observer = button.getViewTreeObserver();
            if (!observer.isAlive()) return false;
            Pending hold = new Pending(button, observer, current, now);
            pending = hold;
            button.addOnAttachStateChangeListener(hold);
            observer.addOnWindowFocusChangeListener(hold);
            if (!main.post(hold)) {
                hold.cancel("not-queued");
                return false;
            }
            Log.i(TAG, "deferred one stock shutter click elapsedMs=" + now);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (pending != null) pending.cancel("state-unavailable");
            warn(error);
            return false;
        }
    }

    private void invalidate(String reason) {
        entry = null;
        if (pending != null) pending.cancel(reason);
    }

    private static boolean usable(View button) {
        return button.isAttachedToWindow() && button.isShown() && button.hasWindowFocus();
    }

    private void warn(Throwable error) {
        if (!warned) {
            warned = true;
            Log.w(TAG, "Could not read the 50 MP shutter state", error);
        }
    }

    private final class Pending implements Runnable, View.OnAttachStateChangeListener,
            ViewTreeObserver.OnWindowFocusChangeListener {
        private final View button;
        private final ViewTreeObserver observer;
        private final Entry acceptedEntry;
        private final long acceptedAt;

        Pending(View button, ViewTreeObserver observer, Entry acceptedEntry, long acceptedAt) {
            this.button = button;
            this.observer = observer;
            this.acceptedEntry = acceptedEntry;
            this.acceptedAt = acceptedAt;
        }

        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) { cancel("shutter-detached"); }
        @Override public void onWindowFocusChanged(boolean focused) {
            if (!focused) cancel("window-focus-lost");
        }

        @Override public void run() {
            if (pending != this) return;
            try {
                if (entry != acceptedEntry || !usable(button) || !stock.sameCaptureTarget(button, acceptedEntry)
                        || stock.longPressing.getBoolean(button)) {
                    cancel("camera-state-changed");
                    return;
                }
                long now = SystemClock.elapsedRealtime();
                long elapsed = now - acceptedAt;
                if (elapsed < MAX_HOLD_MS
                        && (!button.isEnabled() || shouldWaitForLive(now))
                        && main.postDelayed(this, Math.min(CHECK_INTERVAL_MS, MAX_HOLD_MS - elapsed))) {
                    return;
                }
                if (!button.isEnabled()) {
                    cancel("shutter-disabled");
                    return;
                }
                clear();
                forwarding = true;
                try {
                    Log.i(TAG, "running one stock shutter click waitMs=" + elapsed
                            + " deadline=" + (elapsed >= MAX_HOLD_MS));
                    button.performClick();
                } finally {
                    forwarding = false;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                cancel("state-unavailable");
                warn(error);
            }
        }

        private boolean shouldWaitForLive(long now) {
            if (!available.getAsBoolean()) return false;
            try {
                return stock.mayRestoreLive(acceptedEntry) && !stock.liveReady(acceptedEntry, now);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                warn(error);
                return false;
            }
        }

        private void cancel(String reason) {
            if (pending != this) return;
            clear();
            Log.i(TAG, "cancelled deferred stock shutter click reason=" + reason);
        }

        private void clear() {
            pending = null;
            main.removeCallbacks(this);
            button.removeOnAttachStateChangeListener(this);
            if (observer.isAlive()) observer.removeOnWindowFocusChangeListener(this);
        }
    }

    private record Entry(Object presenter, Object mode, long entered, long priorBuffer) { }

    private static final class Stock {
        final Class<?> mainButton, highPixel, listener;
        final Method click, switchMode, pause, night, conflict, livePreference, cameraId, cameraType, modes, moreVisible;
        final Field switchStage, mode, stage, previewStage, reason, firstMetadata, enabled, caching, session, lastBuffer;
        final Field latestAps, apsLive, apsLock, longPressing, callback, callbackOwner, primary, controller, modeState, activeMode;

        Stock(ClassLoader loader, CameraProfile api) throws ReflectiveOperationException {
            var shutter = Class.forName("com.oplus.camera.control.ShutterButton", false, loader);
            mainButton = Class.forName("com.oplus.camera.control.MainShutterButton", false, loader);
            highPixel = Class.forName(api.pick("im.e0", "im.h0"), false, loader);
            listener = Class.forName(api.pick("mp.k0$g", "mp.g0$g"), false, loader);
            var controls = Class.forName(api.pick("mp.k0", "mp.g0"), false, loader);
            var uiController = Class.forName(api.pick("com.oplus.camera.b7", "com.oplus.camera.u6"), false, loader);
            var presenter = Class.forName(api.pick("gh.c2", "jh.q1"), false, loader);
            var event = Class.forName("com.oplus.camera.protocal.event.message.modeProtocol.EventMessageModeSwitcherStage", false, loader);
            var types = Class.forName(api.pick("bb.r", "fb.t"), false, loader);
            click = shutter.getMethod("performClick");
            switchMode = presenter.getMethod(api.pick("R1", "V1"), event);
            pause = presenter.getMethod(api.pick("T1", "X1"), boolean.class);
            switchStage = event.getField("b");
            mode = presenter.getField("a");
            stage = presenter.getField(api.pick("d1", "e1"));
            previewStage = presenter.getField(api.pick("c1", "d1"));
            reason = presenter.getField(api.pick("b1", "c1"));
            firstMetadata = presenter.getField(api.pick("Q0", "R0"));
            enabled = presenter.getField("M");
            caching = presenter.getField("P");
            session = presenter.getField(api.pick("p1", "q1"));
            lastBuffer = presenter.getField(api.pick("X1", "Y1"));
            night = presenter.getMethod(api.pick("g3", "j3"));
            conflict = presenter.getMethod("h3");
            livePreference = presenter.getMethod("p3");
            cameraId = highPixel.getMethod(api.pick("i1", "getCameraId"));
            cameraType = types.getMethod("c", int.class);
            latestAps = highPixel.getField(api.pick("d1", "c1"));
            apsLock = highPixel.getField("o");
            apsLive = latestAps.getType().getField("T0");
            longPressing = shutter.getField(api.pick("F0", "G0"));
            callback = shutter.getField(api.pick("D0", "E0"));
            callbackOwner = reflectedField(listener, "a");
            primary = controls.getField(api.pick("B0", "F0"));
            controller = controls.getField(api.pick("C", "L"));
            moreVisible = controls.getMethod(api.pick("i6", "k6"));
            modes = uiController.getMethod(api.pick("c0", "d0"));
            modeState = reflectedField(modes.getReturnType(), "a");
            activeMode = reflectedField(modeState.getType(), "a");
            InterfaceProbe.method(switchMode, false, void.class);
            InterfaceProbe.method(pause, false, void.class);
            InterfaceProbe.method(cameraId, false, int.class);
            InterfaceProbe.method(cameraType, true, String.class);
            if (switchStage.getType() != int.class || stage.getType() != int.class
                    || previewStage.getType() != int.class || reason.getType() != int.class
                    || firstMetadata.getType() != long.class || lastBuffer.getType() != long.class
                    || enabled.getType() != boolean.class || caching.getType() != boolean.class
                    || session.getType().isPrimitive() || apsLive.getType() != int.class
                    || longPressing.getType() != boolean.class || click.getReturnType() != boolean.class
                    || moreVisible.getReturnType() != boolean.class || night.getReturnType() != boolean.class
                    || conflict.getReturnType() != boolean.class || livePreference.getReturnType() != boolean.class
                    || !activeMode.getType().isAssignableFrom(highPixel)
                    || !callback.getType().isAssignableFrom(listener))
                throw new NoSuchMethodException("Unexpected stock shutter state");
        }

        boolean rearMain(Object currentMode) throws ReflectiveOperationException {
            return highPixel.isInstance(currentMode) && "rear_main".equals(cameraType.invoke(null, cameraId.invoke(currentMode)));
        }

        boolean sameCaptureTarget(View button, Entry entry) throws ReflectiveOperationException {
            Object presenter = entry.presenter;
            return mode.get(presenter) == entry.mode && modeFor(button) == entry.mode
                    && stage.getInt(presenter) == PRESENTER_RUNNING && rearMain(entry.mode);
        }

        boolean mayRestoreLive(Entry entry) throws ReflectiveOperationException {
            int currentReason = reason.getInt(entry.presenter);
            return currentReason == NIGHT_REASON
                    || (currentReason == 0 && Boolean.TRUE.equals(livePreference.invoke(null)));
        }

        boolean liveReady(Entry entry, long now) throws ReflectiveOperationException {
            Object presenter = entry.presenter;
            long metadata = firstMetadata.getLong(presenter);
            if (metadata < entry.entered || metadata > now || previewStage.getInt(presenter) != PREVIEW_RUNNING
                    || reason.getInt(presenter) != 0 || !Boolean.TRUE.equals(livePreference.invoke(null))
                    || !Boolean.FALSE.equals(night.invoke(presenter)) || !Boolean.FALSE.equals(conflict.invoke(presenter))
                    || !enabled.getBoolean(presenter) || !caching.getBoolean(presenter) || session.get(presenter) == null
                    || lastBuffer.getLong(presenter) <= entry.priorBuffer) return false;
            synchronized (apsLock.get(entry.mode)) {
                Object aps = latestAps.get(entry.mode);
                return aps != null && apsLive.getInt(aps) == 1;
            }
        }

        private Object modeFor(View button) throws ReflectiveOperationException {
            Object delegate = callback.get(button);
            if (!listener.isInstance(delegate)) return null;
            Object controls = callbackOwner.get(delegate);
            if (controls == null || primary.get(controls) != button || Boolean.TRUE.equals(moreVisible.invoke(controls))) {
                return null;
            }
            Object list = modes.invoke(controller.get(controls));
            Object selected = list == null ? null : modeState.get(list);
            return selected == null ? null : activeMode.get(selected);
        }

        private static Field reflectedField(Class<?> owner, String name) throws ReflectiveOperationException {
            var field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        }
    }
}
