// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import io.github.libxposed.api.XposedModule;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Advances the pending stock night recovery after fresh rear-main High Pixel metadata clears it. */
final class PhotoHighPixelNightRecovery {
    private static final String TAG = "X7u50mpTrace";
    private static final long STOCK_NIGHT_CHECK_WINDOW_MS = 264;
    private static final int AUTO_NIGHT_CLOSE_REASON = 2;
    private static final int ACTIVE_PRESENTER_STAGE = 5;

    private PhotoHighPixelNightRecovery() { }

    static void install(XposedModule module, ClassLoader loader, BooleanSupplier available) {
        var warned = new AtomicBoolean();
        try {
            var presenter = Class.forName("gh.c2", false, loader);
            var high = Class.forName("im.e0", false, loader);
            var cameraTypes = Class.forName("bb.r", false, loader);
            var schedule = presenter.getDeclaredMethod("D3");
            var detected = presenter.getDeclaredMethod("g3");
            var conflict = presenter.getDeclaredMethod("h3");
            var handlerMethod = presenter.getMethod("getHandler");
            var cameraId = high.getMethod("i1");
            var cameraType = cameraTypes.getMethod("c", int.class);
            var mode = presenter.getField("a");
            var stage = presenter.getField("d1");
            var reason = presenter.getField("b1");
            var firstMetadata = presenter.getField("Q0");
            var session = presenter.getField("p1");
            var task = presenter.getField("k2");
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
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            warn(warned, error);
        }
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
