package com.op.aod.enhance.hook

import android.os.SystemClock
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object SingleClickBlockHook {
    private const val DOUBLE_CLICK_SLEEP="com.oplus.systemui.keyguard.gesture.OplusDoubleClickSleep"
    private const val DOUBLE_CLICK_LISTENER="$DOUBLE_CLICK_SLEEP\$OnDoubleClickListener"
    private const val PANORAMIC_GESTURE =
        "com.oplus.systemui.aod.scene.PanoramicAodGestureController\$PanoramicAodGestureCallback"

    fun HookRuntime.hookSingleClickWakeUpBlock(){
        val targets=arrayOf(
            "com.oplus.systemui.aod.scene.AodViewSingleClickWakeUpHolder\$AodSingleClickWakeUpCallback" to "NormalAod",
            "com.oplus.systemui.aod.scene.PanoramicAodSingleClickWakeUpController\$PanoramicAodSingleClickWakeUpCallback" to "PanoramicAod",
            PANORAMIC_GESTURE to "PanoramicGesture",
            "com.oplus.systemui.aod.display.OplusWakeUpController\$AodSingleClickWakeUpCallback" to "WakeUpController",
        )
        var callbacks = 0
        for((cls,label) in targets) {
            val resolution = runCatching { findClass(cls) }.exceptionOrNull()
            if (resolution is ClassNotFoundException) {
                skipped("$label: 当前系统未提供此版本入口")
                AodLog.i("HOOK_REGISTER_DETAIL", "SingleClick $label skipped: class absent on this system")
            } else if (resolution != null) {
                failure("$label: 入口解析失败")
                AodLog.e("HOOK_REGISTER_DETAIL", "SingleClick $label class resolution failed", resolution)
            } else if (registerClickHook(cls,label)) callbacks++
        }
        if (callbacks == 0) failure("没有可用的黑屏单击回调，需适配此系统")
        runCatching{
            val method=findMethod(DOUBLE_CLICK_LISTENER,"onSingleTapConfirmed")
            // This listener also handles interactive lock-screen input. Use the
            // same state query as processPanoramicWakeup when the host exposes it.
            val noninteractive = runCatching {
                findClass(DOUBLE_CLICK_SLEEP).getMethod("isNoninteractive").takeIf {
                    Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType
                }
            }.getOrNull()
            intercept("aod.single-click.confirmed",method){chain->
                val block = AodConfigReader.read(MainHook.hostAppContext).blockSingleClick
                if (shouldBlockConfirmed(block, noninteractive)) false else chain.proceed()
            }
        }.onFailure{failure("单击确认入口不可用");AodLog.e("HOOK_REGISTER_DETAIL","SingleClick confirmed unavailable",it)}
    }

    internal fun shouldBlockConfirmed(block: Boolean, noninteractive: Method?): Boolean {
        if (!block) return false
        // Older hosts lack the separate query. Retain their existing single-tap policy.
        return noninteractive == null || runCatching { noninteractive.invoke(null) as Boolean }.getOrDefault(true)
    }

    private fun HookRuntime.registerClickHook(targetClass:String,label:String): Boolean {
        val gate=DoubleTapGate()
        return runCatching{
            val method = if (targetClass == PANORAMIC_GESTURE) {
                // SystemUI 179902 handles onDoubleClick and onSwipeUp separately.
                // Match only the single tap callback, never the general wake path.
                val event = findClass("com.android.systemui.keyguard.OplusBlackScreenGestureEvent")
                findMethod(targetClass, "onClick", event).also {
                    check(it.returnType == Void.TYPE) { "Unexpected panoramic single tap callback" }
                }
            } else findMethod(targetClass, "onClick")
            intercept("aod.single-click.$label",method){chain->
                if(!AodConfigReader.read(MainHook.hostAppContext).blockSingleClick){gate.reset();return@intercept chain.proceed()}
                if(gate.shouldAllow(SystemClock.elapsedRealtime()))chain.proceed() else null
            }
        }.onFailure{failure("$label: ${it.javaClass.simpleName}");AodLog.e("HOOK_REGISTER_DETAIL","SingleClick $label unavailable",it)}.isSuccess
    }
}
