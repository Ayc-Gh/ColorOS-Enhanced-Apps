package com.op.aod.enhance.hook

internal object AodSettingsHook {
    fun HookRuntime.hookAodAllDaySupportSettings() {
        val method=findMethod(SETTINGS_UTILS,"getKeyAodAllDaySupportSettings",
            android.content.Context::class.java, Int::class.javaPrimitiveType!!)
        check(method.returnType == Int::class.javaPrimitiveType && java.lang.reflect.Modifier.isStatic(method.modifiers)) {
            "Unexpected all-day setting signature"
        }
        intercept("aod.settings.all-day",method){chain->
            val original = chain.proceed()
            val cfg=AodConfigReader.read(MainHook.hostAppContext)
            val resultValue=if(cfg.enablePanoramic||cfg.enableSettingsSupport)1 else original
            AodLog.d("AOD_SETTINGS_HOOK","getKeyAodAllDaySupportSettings -> $resultValue enable=${cfg.enableSettingsSupport}")
            resultValue
        }
        AodLog.i("HOOK_REGISTER_DETAIL","AodSettings getKeyAodAllDaySupportSettings registered")
    }
    private const val SETTINGS_UTILS="com.oplus.aod.util.SettingsUtils"
}
