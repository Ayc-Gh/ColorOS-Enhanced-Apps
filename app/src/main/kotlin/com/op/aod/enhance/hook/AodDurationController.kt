package com.op.aod.enhance.hook

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.net.toUri
import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.op.aod.enhance.data.AodConfigContract
import java.lang.reflect.Method
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * Controls the ColorOS panoramic AOD energy-saving UI hide and native timeout.
 *
 * The native timeout is identified from device traces as:
 * AODDisplayUtil.requestScreenState(OFF, 100, "Panoramic-Aod-Show").
 * Other screen-state requests and proximity, schedule or user-disable hides
 * are passed through unchanged.
 */
internal object AodDurationController {
    private const val DOZE_SERVICE = "com.android.systemui.doze.DozeService"
    private const val AOD_DISPLAY_UTIL = "com.oplus.systemui.aod.display.AODDisplayUtil"
    private const val PANORAMIC_CONTROLLER = "com.oplus.systemui.aod.controller.PanoramicAodController"
    // ColorOS preserves exact timing for its native AOD alarm action. A private
    // data URI keeps this operation distinct: native action-only receiver
    // filters do not match intents carrying our custom data scheme.
    private const val alarmAction = "com.android.systemui.aod.HIDE_TIME"
    private const val alarmScheme = "coloros-aod-duration"
    private val alarmToken = UUID.randomUUID().toString()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionSeq = AtomicLong(0L)
    private val replayGuard = ThreadLocal.withInitial { false }
    private val stateLock = Any()

    private class Session(val timing: AodDurationSession) {
        var pendingOff: NativeOffRequest? = null
        var pendingHide: NativeHideRequest? = null
        val replayAtMs get() = timing.replayAtMs(pendingOff != null, pendingHide != null)
    }
    @Volatile private var session: Session? = null
    @Volatile private var alarmManager: AlarmManager? = null
    @Volatile private var alarmIntent: PendingIntent? = null
    @Volatile private var alarmReceiver: BroadcastReceiver? = null
    @Volatile private var alarmContext: Application? = null
    @Volatile private var fallbackRunnable: Runnable? = null

    fun HookRuntime.hookAodDurationControl() {
        installLifecycleHooks()
        installEnergySavingHideInterceptor()
        installNativeTimeoutInterceptor()
    }

    private fun HookRuntime.installEnergySavingHideInterceptor() {
        runCatching {
            val method = findMethod(PANORAMIC_CONTROLLER, "onEnergySavingNotifyHide")
            val hideMethod = findClass(PANORAMIC_CONTROLLER).getDeclaredMethod("hideClock", Integer.TYPE).apply { isAccessible = true }
            intercept("aod.duration.panoramic-energy-hide", method) { chain ->
                if (replayGuard.get() == true) return@intercept chain.proceed()
                val current = session ?: return@intercept chain.proceed()
                // Without a SHOW template, let the host check visibility and mode
                // first. Only its actual hideClock(3) can then arm a finite replay.
                if (synchronized(stateLock) { current.timing.targetMs != null && current.pendingOff == null }) {
                    return@intercept chain.proceed()
                }
                val receiver = chain.getThisObject() ?: return@intercept chain.proceed()
                if (!deferHide(current, NativeHideRequest(receiver, hideMethod), reason = 3)) {
                    endSession("native UI hide allowed", hidden = true, expected = current)
                    return@intercept chain.proceed()
                }
                null
            }
            // The minute update can independently hide with reason 12 after
            // isDisplayModeAllowUpdateClock rejects the native energy-saving
            // quota. Other reasons (proximity, schedule, user switch) pass.
            intercept("aod.duration.panoramic-clock-hide", hideMethod) { chain ->
                if (replayGuard.get() == true) return@intercept chain.proceed()
                val current = session ?: return@intercept chain.proceed()
                val receiver = chain.getThisObject() ?: return@intercept chain.proceed()
                val reason = chain.getArg(0) as? Int
                if (!deferHide(current, NativeHideRequest(receiver, hideMethod), reason)) {
                    endSession("native UI hide allowed reason=$reason", hidden = true, expected = current, hideReason = reason)
                    return@intercept chain.proceed()
                }
                null
            }
        }.onFailure { failure("全景自动隐藏入口不完整"); AodLog.e("DURATION_HOOK", "Panoramic energy-saving hide unavailable", it) }
    }

    private fun deferHide(current: Session, request: NativeHideRequest, reason: Int?): Boolean = synchronized(stateLock) {
        val timing = current.timing
        val elapsed = elapsedMs(current)
        if (session !== current || !AodDurationPolicy.shouldDeferClockHide(
                reason, timing.visible, timing.mode, elapsed, timing.targetMs,
            )) return@synchronized false
        current.pendingHide = request
        // A native UI hide can arrive even if we missed the earlier physical SHOW.
        scheduleReplayIfNeeded(current)
        AodLog.i("AOD_UI_HIDE_DEFER", "session=${timing.id} reason=$reason elapsedMs=$elapsed targetMs=${timing.targetMs}")
        true
    }

    private fun HookRuntime.installLifecycleHooks() {
        val clazz = findClass(DOZE_SERVICE)

        runCatching {
            val method = clazz.getDeclaredMethod("onDreamingStarted").apply { isAccessible = true }
            intercept("aod.duration.session-start", method) { chain ->
                val result = chain.proceed()
                beginSession()
                result
            }
        }.onSuccess {
            AodLog.i("DURATION_HOOK", "DozeService.onDreamingStarted registered")
        }.onFailure {
            failure("息屏会话开始入口不可用")
            AodLog.e("DURATION_HOOK", "DozeService.onDreamingStarted unavailable", it)
        }

        runCatching {
            val method = clazz.getDeclaredMethod("onDreamingStopped").apply { isAccessible = true }
            intercept("aod.duration.session-stop", method) { chain ->
                endSession("DozeService.onDreamingStopped")
                chain.proceed()
            }
        }.onSuccess {
            AodLog.i("DURATION_HOOK", "DozeService.onDreamingStopped registered")
        }.onFailure {
            failure("息屏会话结束入口不可用")
            AodLog.e("DURATION_HOOK", "DozeService.onDreamingStopped unavailable", it)
        }

        runCatching {
            val method = findMethod(clazz, "onWakeUp")
            intercept("aod.duration.wakeup", method) { chain ->
                val current = session
                AodLog.i(
                    "AOD_SESSION_WAKE",
                    "session=${current?.timing?.id ?: 0L} elapsedMs=${elapsedMs(current)} action=pass-through",
                )
                endSession("DreamService.onWakeUp", expected = current)
                chain.proceed()
            }
        }.onFailure {
            AodLog.w("DURATION_HOOK", "DozeService.onWakeUp unavailable", it)
        }
    }

    private fun HookRuntime.installNativeTimeoutInterceptor() {
        val clazz = findClass(AOD_DISPLAY_UTIL)
        val method = clazz.getDeclaredMethod(
            "requestScreenState",
            Integer.TYPE,
            Integer.TYPE,
            String::class.java,
        ).apply { isAccessible = true }

        intercept("aod.duration.native-panoramic-timeout", method) { chain ->
            if (replayGuard.get() == true) {
                return@intercept chain.proceed()
            }

            val state = chain.getArg(0) as? Int ?: return@intercept chain.proceed()
            val delayMs = chain.getArg(1) as? Int ?: return@intercept chain.proceed()
            val reason = chain.getArg(2) as? String
            val current = session ?: return@intercept chain.proceed()
            val timing = current.timing
            val id = timing.id
            val elapsed = elapsedMs(current)
            if (timing.phase == AodDurationSession.Phase.PROXIMITY_HIDDEN) {
                synchronized(stateLock) {
                    if (session === current && timing.resumeOnNativeShow(state, reason, SystemClock.elapsedRealtime())) {
                        AodLog.i("AOD_SESSION_RESUME", "session=$id after=proximity elapsedMs=$elapsed targetMs=${timing.targetMs}")
                    }
                }
            }
            if (reason == AodDurationPolicy.NATIVE_TIMEOUT_REASON) {
                AodLog.d("AOD_NATIVE_REQUEST", "session=$id active=${timing.visible} state=$state delayMs=$delayMs reason=$reason elapsedMs=$elapsed")
            }

            if (!timing.visible) {
                return@intercept chain.proceed()
            }

            val mode = timing.mode
            val target = timing.targetMs
            // All-day ColorOS may never emit the ordinary OFF timeout. The
            // native panoramic SHOW request gives us a receiver and a safe
            // matching OFF template, so finite modes always get a deadline.
            if (AodDurationPolicy.shouldArmDeadline(state, reason, target)) {
                chain.getThisObject()?.let { receiver ->
                    synchronized(stateLock) {
                        if (session === current && timing.visible && current.pendingOff == null) {
                            current.pendingOff = NativeOffRequest(
                                receiver, method, android.view.Display.STATE_OFF, 100, AodDurationPolicy.NATIVE_TIMEOUT_REASON,
                            )
                            scheduleReplayIfNeeded(current)
                        }
                    }
                }
            }
            val shouldIntercept = AodDurationPolicy.shouldInterceptNativeTimeout(
                state = state,
                reason = reason,
                mode = mode,
                visible = timing.visible,
                elapsedMs = elapsed,
                targetMs = target,
            )

            if (!shouldIntercept) {
                if (state == android.view.Display.STATE_OFF && reason == AodDurationPolicy.NATIVE_TIMEOUT_REASON) {
                    AodLog.i(
                        "AOD_NATIVE_TIMEOUT_PASS",
                        "session=$id mode=${modeName(mode)} elapsedMs=$elapsed targetMs=$target delayMs=$delayMs",
                    )
                }
                return@intercept chain.proceed()
            }

            val receiver = chain.getThisObject() ?: return@intercept chain.proceed()
            val deferred = synchronized(stateLock) {
                if (session !== current || !timing.visible) return@synchronized false
                if (current.pendingOff == null) {
                    current.pendingOff = NativeOffRequest(
                        receiver = receiver,
                        method = method,
                        state = state,
                        delayMs = delayMs,
                        reason = reason ?: AodDurationPolicy.NATIVE_TIMEOUT_REASON,
                    )
                }
                scheduleReplayIfNeeded(current)
                true
            }
            if (!deferred) return@intercept chain.proceed()

            if (mode == AodConfigContract.DURATION_MODE_ALWAYS) {
                AodLog.i(
                    "AOD_NATIVE_TIMEOUT_INTERCEPT",
                    "session=$id mode=always elapsedMs=$elapsed action=hold-indefinitely nativeDelayMs=$delayMs",
                )
                return@intercept null
            }

            val remaining = ((target ?: 0L) - elapsed).coerceAtLeast(0L)
            AodLog.i(
                "AOD_NATIVE_TIMEOUT_INTERCEPT",
                "session=$id mode=${modeName(mode)} elapsedMs=$elapsed targetMs=$target remainingMs=$remaining nativeDelayMs=$delayMs",
            )
            null
        }

        AodLog.i(
            "DURATION_HOOK",
            "AODDisplayUtil.requestScreenState(int,int,String) registered reason=${AodDurationPolicy.NATIVE_TIMEOUT_REASON}",
        )
    }

    private fun beginSession() {
        val cfg = AodConfigReader.read(MainHook.hostAppContext)
        val current = synchronized(stateLock) {
            cancelReplayAlarm()
            session?.timing?.end()
            Session(AodDurationSession(
                sessionSeq.incrementAndGet(), SystemClock.elapsedRealtime(),
                cfg.aodDurationMode, cfg.aodDurationCustomMinutes,
            )).also { session = it }
        }
        val timing = current.timing
        AodLog.i("AOD_SESSION_START", "session=${timing.id} mode=${modeName(timing.mode)} targetMs=${timing.targetMs}")
    }

    private fun endSession(
        reason: String,
        hidden: Boolean = false,
        expected: Session? = session,
        hideReason: Int? = null,
    ) = synchronized(stateLock) {
        val current = expected ?: return@synchronized
        if (session !== current) return@synchronized
        val wasActive = current.timing.visible
        if (hidden) current.timing.allowHide(hideReason) else current.timing.end()
        cancelReplayAlarm()
        current.pendingOff = null
        current.pendingHide = null
        val tag = if (current.timing.phase == AodDurationSession.Phase.PROXIMITY_HIDDEN) "AOD_SESSION_PAUSE" else "AOD_SESSION_END"
        if (wasActive) AodLog.i(tag, "session=${current.timing.id} elapsedMs=${elapsedMs(current)} reason=$reason")
    }

    /** Called with [stateLock] held after saving a request for this session. */
    private fun scheduleReplayIfNeeded(current: Session) {
        val timing = current.timing
        val triggerAt = current.replayAtMs ?: return
        if (alarmIntent != null || fallbackRunnable != null) return

        val expectedSession = timing.id
        val remainingMs = (triggerAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        val context = MainHook.hostAppContext
        val alarm = runCatching { context?.getSystemService(AlarmManager::class.java) }.getOrNull()

        if (alarm != null && context != null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == alarmAction && intent.data?.host == alarmToken &&
                        intent.data?.lastPathSegment == expectedSession.toString()) {
                        replayNativeOff(expectedSession, "idle-allowed-alarm")
                    }
                }
            }
            alarmManager = alarm
            alarmContext = context
            alarmReceiver = receiver
            val scheduled = runCatching {
                val filter = IntentFilter(alarmAction).apply {
                    addDataScheme(alarmScheme)
                    addDataAuthority(alarmToken, null)
                }
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                val operation = PendingIntent.getBroadcast(
                    context, expectedSession.toInt(), Intent(alarmAction).setPackage(context.packageName)
                        .setData("$alarmScheme://$alarmToken/$expectedSession".toUri()),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                alarmIntent = operation
                scheduleHostAlarm(alarm, triggerAt, operation)
            }.onFailure {
                AodLog.w("AOD_DEADLINE_SCHEDULE", "exact alarm failed; using handler fallback", it)
            }.isSuccess

            if (scheduled) {
                AodLog.i(
                    "AOD_DEADLINE_SCHEDULE",
                    "session=$expectedSession source=idle-allowed-alarm remainingMs=$remainingMs triggerElapsed=$triggerAt",
                )
                return
            }

            cancelReplayAlarm()
        }

        val fallback = Runnable { replayNativeOff(expectedSession, "handler-fallback") }
        fallbackRunnable = fallback
        mainHandler.postDelayed(fallback, remainingMs)
        AodLog.i(
            "AOD_DEADLINE_SCHEDULE",
            "session=$expectedSession source=handler-fallback remainingMs=$remainingMs",
        )
    }

    // The permission belongs to the injected SystemUI host, so check it at runtime.
    @SuppressLint("MissingPermission")
    private fun scheduleHostAlarm(alarm: AlarmManager, triggerAt: Long, operation: PendingIntent) {
        if (!alarm.canScheduleExactAlarms()) throw SecurityException("Exact alarm scheduling is unavailable for this host")
        alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, operation)
    }

    private fun replayNativeOff(expectedSession: Long, source: String) {
        val (current, request, hide) = synchronized(stateLock) {
            val current = session ?: return
            if (current.replayAtMs == null || !current.timing.claimReplay(expectedSession)) return
            Triple(current, current.pendingOff, current.pendingHide)
        }
        val elapsed = current.timing.elapsedMs(SystemClock.elapsedRealtime())
        AodLog.i(
            "AOD_DEADLINE_REACHED",
            "session=$expectedSession elapsedMs=$elapsed source=$source",
        )

        replayGuard.set(true)
        try {
            // Hiding the rendered panoramic UI is a separate operation from
            // switching the physical display OFF. Replay its native timeout
            // callback first, so ColorOS performs its normal fade and cleanup.
            if (session !== current || !current.timing.visible) return
            if (hide != null && runCatching {
                AodLog.i("AOD_UI_HIDE_REPLAY", "session=$expectedSession elapsedMs=$elapsed")
                hide.method.invoke(hide.receiver, 3)
            }.onFailure { AodLog.w("AOD_UI_HIDE_REPLAY", "native hide failed; fallback available=${request != null}", it) }.isSuccess) return

            if (request == null || session !== current || !current.timing.visible) return
            AodLog.i(
                "AOD_NATIVE_OFF_REPLAY",
                "session=$expectedSession state=${request.state} delayMs=${request.delayMs} reason=${request.reason}",
            )
            request.method.invoke(
                request.receiver,
                request.state,
                request.delayMs,
                request.reason,
            )
        } catch (t: Throwable) {
            AodLog.e("AOD_NATIVE_OFF_REPLAY", "replay failed", t)
        } finally {
            replayGuard.set(false)
            endSession("deadline replay complete", hidden = true, expected = current)
        }
    }

    private fun cancelReplayAlarm() = synchronized(stateLock) {
        alarmIntent?.let { operation ->
            runCatching { alarmManager?.cancel(operation) }
            runCatching { operation.cancel() }
        }
        alarmIntent = null
        alarmManager = null
        alarmReceiver?.let { receiver -> runCatching { alarmContext?.unregisterReceiver(receiver) } }
        alarmReceiver = null
        alarmContext = null
        fallbackRunnable?.let(mainHandler::removeCallbacks)
        fallbackRunnable = null
    }

    private fun elapsedMs(current: Session?): Long =
        current?.timing?.elapsedMs(SystemClock.elapsedRealtime()) ?: -1L

    private fun modeName(mode: Int): String = when (mode) {
        AodConfigContract.DURATION_MODE_SYSTEM -> "system"
        AodConfigContract.DURATION_MODE_30_SECONDS -> "30s"
        AodConfigContract.DURATION_MODE_1_MINUTE -> "1m"
        AodConfigContract.DURATION_MODE_5_MINUTES -> "5m"
        AodConfigContract.DURATION_MODE_10_MINUTES -> "10m"
        AodConfigContract.DURATION_MODE_30_MINUTES -> "30m"
        AodConfigContract.DURATION_MODE_60_MINUTES -> "60m"
        AodConfigContract.DURATION_MODE_ALWAYS -> "always"
        AodConfigContract.DURATION_MODE_CUSTOM -> "custom"
        else -> "unknown($mode)"
    }

    private data class NativeOffRequest(
        val receiver: Any,
        val method: Method,
        val state: Int,
        val delayMs: Int,
        val reason: String,
    )

    private data class NativeHideRequest(val receiver: Any, val method: Method)
}
