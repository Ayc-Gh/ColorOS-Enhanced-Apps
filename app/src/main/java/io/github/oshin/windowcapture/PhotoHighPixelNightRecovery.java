// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import io.github.oshin.x7ucamera.CameraModule;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Advances the pending stock night recovery after fresh rear-main High Pixel metadata clears it. */
final class PhotoHighPixelNightRecovery {
    private static final String TAG = "X7u50mpTrace";
    private static final long STOCK_NIGHT_CHECK_WINDOW_MS = 264;
    private static final int AUTO_NIGHT_CLOSE_REASON = 2;
    private static final int ACTIVE_PRESENTER_STAGE = 5;

    private PhotoHighPixelNightRecovery() { }

    static void install(CameraModule module, ClassLoader loader, BooleanSupplier available) {
        var warned = new AtomicBoolean();
        try {
            CameraProfile.resolve(api -> prepare(api, module, loader, available, warned)).install();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            warn(warned, error);
        }
    }

    private static CameraProfile.Installation prepare(CameraProfile api, CameraModule module,
            ClassLoader loader, BooleanSupplier available, AtomicBoolean warned) throws ReflectiveOperationException {
        var presenter = Class.forName(api.pick("gh.c2", "jh.q1"), false, loader);
        var high = Class.forName(api.pick("im.e0", "im.h0"), false, loader);
        var cameraTypes = Class.forName(api.pick("bb.r", "fb.t"), false, loader);
        var schedule = presenter.getDeclaredMethod("D3");
        var detected = presenter.getDeclaredMethod(api.pick("g3", "j3"));
        var conflict = presenter.getDeclaredMethod("h3");
        var handlerMethod = presenter.getMethod("getHandler");
        var cameraId = high.getMethod(api.pick("i1", "getCameraId"));
        var cameraType = cameraTypes.getMethod("c", int.class);
        var mode = presenter.getField("a");
        var stage = presenter.getField(api.pick("d1", "e1"));
        var reason = presenter.getField(api.pick("b1", "c1"));
        var firstMetadata = presenter.getField(api.pick("Q0", "R0"));
        var session = presenter.getField(api.pick("p1", "q1"));
        var task = presenter.getField(api.pick("k2", "l2"));
        InterfaceProbe.method(schedule, false, void.class);
        InterfaceProbe.method(detected, false, boolean.class);
        InterfaceProbe.method(conflict, false, boolean.class);
        InterfaceProbe.method(cameraId, false, int.class);
        InterfaceProbe.method(cameraType, true, String.class);
        InterfaceProbe.field(stage, false, int.class);
        InterfaceProbe.field(reason, false, int.class);
        InterfaceProbe.field(firstMetadata, false, long.class);
        if (!mode.getType().isAssignableFrom(high) || session.getType().isPrimitive()
                || !Handler.class.isAssignableFrom(handlerMethod.getReturnType())
                || !Runnable.class.isAssignableFrom(task.getType()))
            throw new NoSuchFieldException("Unexpected night recovery state");
        return () -> {
            module.deoptimize(schedule);
            module.hook(schedule).intercept(chain -> {
                Object result = chain.proceed();
                if (!available.getAsBoolean()) return result;
                Object owner = chain.getThisObject();
                Candidate candidate;
                try {
                    Object currentMode = mode.get(owner);
                    long first = firstMetadata.getLong(owner);
                    if (!high.isInstance(currentMode) || !fresh(first)
                            || stage.getInt(owner) != ACTIVE_PRESENTER_STAGE
                            || reason.getInt(owner) != AUTO_NIGHT_CLOSE_REASON || session.get(owner) != null
                            || !Boolean.FALSE.equals(detected.invoke(owner)) || !Boolean.FALSE.equals(conflict.invoke(owner))
                            || !"rear_main".equals(cameraType.invoke(null, cameraId.invoke(currentMode)))) {
                        return result;
                    }
                    var handler = (Handler) handlerMethod.invoke(owner);
                    var runnable = (Runnable) task.get(owner);
                    if (handler == null || runnable == null || !handler.hasCallbacks(runnable)) return result;
                    candidate = new Candidate(currentMode, first, handler, runnable);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    warn(warned, error);
                    return result;
                }
                Runnable advance = () -> {
                    if (!available.getAsBoolean()) return;
                    try {
                        if (mode.get(owner) != candidate.mode || firstMetadata.getLong(owner) != candidate.first
                                || !fresh(candidate.first) || stage.getInt(owner) != ACTIVE_PRESENTER_STAGE
                                || reason.getInt(owner) != AUTO_NIGHT_CLOSE_REASON || session.get(owner) != null
                                || !Boolean.FALSE.equals(detected.invoke(owner)) || !Boolean.FALSE.equals(conflict.invoke(owner))
                                || !"rear_main".equals(cameraType.invoke(null, cameraId.invoke(candidate.mode)))
                                || !candidate.handler.hasCallbacks(candidate.task)) return;

                        // Removing and executing on the native looper prevents racing the original callback.
                        candidate.handler.removeCallbacks(candidate.task);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                        warn(warned, error);
                        return;
                    }
                    Log.i(TAG, "advanced native night recovery metadataMs=" + candidate.first
                            + " elapsedNs=" + SystemClock.elapsedRealtimeNanos());
                    candidate.task.run();
                };
                try {
                    // Preserve the native callback's queue boundary even when D3 is already on its looper.
                    candidate.handler.post(advance);
                } catch (RuntimeException | LinkageError error) {
                    warn(warned, error);
                }
                return result;
            });
            Log.i(TAG, "50 MP native night recovery candidate installed");
        };
    }

    private static boolean fresh(long first) {
        long age = SystemClock.elapsedRealtime() - first;
        return first > 0 && age >= 0 && age < STOCK_NIGHT_CHECK_WINDOW_MS;
    }

    private static void warn(AtomicBoolean warned, Throwable error) {
        if (warned.compareAndSet(false, true)) Log.w(TAG, "Native night recovery promotion unavailable", error);
    }

    private record Candidate(Object mode, long first, Handler handler, Runnable task) { }
}
