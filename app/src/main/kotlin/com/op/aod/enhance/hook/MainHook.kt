package com.op.aod.enhance.hook

import android.app.Application
import android.app.Instrumentation
import io.github.oshin.windowcapture.HostEnvironment
import android.os.Build
import io.github.oshin.windowcapture.CompatibilityPolicy
import com.op.aod.enhance.data.AodConfigStore
import com.op.aod.enhance.data.RuntimeProtocol
import com.op.aod.enhance.hook.AodDurationController.hookAodDurationControl
import com.op.aod.enhance.hook.AodSettingsHook.hookAodAllDaySupportSettings
import com.op.aod.enhance.hook.BrightnessHook.hookInitBrightnessFix
import com.op.aod.enhance.hook.BrightnessHook.hookRunningBrightnessBoost
import com.op.aod.enhance.hook.LowLightHideHook.hookLowLightAodHide
import com.op.aod.enhance.hook.PanoramicHook.hookPanoramicAllDaySupport
import com.op.aod.enhance.hook.SingleClickBlockHook.hookSingleClickWakeUpBlock
import io.github.libxposed.api.XposedModule

object MainHook {
    @Volatile private var application: Application? = null
    @Volatile private var expectedPackage: String? = null
    val hostAppContext: Application? get() = application ?: expectedPackage
        ?.let { HostEnvironment.applicationFor(it) }
        ?.also { bindHostContext(it, "late-attach") }

    fun install(module:XposedModule,classLoader:ClassLoader,hostPackage:String){
        if (!HostDiagnostics.registry.claimInstallation()) {
            AodLog.i("HOOK_REGISTER", "duplicate package callback ignored host=$hostPackage")
            return
        }
        AodLog.bind(module)
        expectedPackage = hostPackage
        val diagnosticsPreferences = if (Build.VERSION.SDK_INT < 34) runCatching {
            module.getRemotePreferences(RuntimeProtocol.PREFS)
        }.onFailure { AodLog.w("RUNTIME_STATUS", "Legacy request token unavailable", it) }.getOrNull() else null
        HostDiagnostics.bind(hostPackage, diagnosticsPreferences)
        val runtime=HookRuntime(module,classLoader)
        installContextCapture(runtime)
        HostEnvironment.applicationFor(hostPackage)?.let { bindHostContext(it, "already-attached") }
        val context = HostEnvironment.versionContext(hostPackage, application)
        val version=runCatching{context?.packageManager?.getPackageInfo(hostPackage,0)}.getOrNull()
        if(!CompatibilityPolicy.rom(Build.MODEL,Build.VERSION.SDK_INT,Build.DISPLAY)||version==null||!CompatibilityPolicy.candidate(hostPackage,version.longVersionCode,version.versionName)){
            HostDiagnostics.compatibility="unsupported"
            HostDiagnostics.compatibilityReason="系统或息屏组件版本尚未适配，已保留原生行为"
            return
        }
        runCatching {
            AodConfigReader.bindPrefs(module.getRemotePreferences(AodConfigStore.PREFS_NAME),hostPackage)
        }.onFailure {
            HostDiagnostics.compatibility="failed"
            HostDiagnostics.compatibilityReason="息屏配置读取接口不可用，已保留原生行为"
            AodLog.e("CONFIG_BRIDGE", "AOD configuration unavailable", it)
            return
        }
        HostDiagnostics.compatibilityReason=if (CompatibilityPolicy.verifiedRom(Build.DISPLAY)
            && CompatibilityPolicy.host(hostPackage,version.longVersionCode)) "已匹配息屏组件，按功能检查接口"
            else "同系列版本，按息屏功能逐项检查接口"
        HostDiagnostics.compatibility="ready"
        when(hostPackage){
            SYSTEM_UI->{
                runtime.hookWithLog("Brightness.Init"){hookInitBrightnessFix()}
                runtime.hookWithLog("Brightness.Running"){hookRunningBrightnessBoost()}
                runtime.hookWithLog("Duration.NativeTimeout"){hookAodDurationControl()}
                runtime.hookWithLog("Panoramic.AllDay"){hookPanoramicAllDaySupport()}
                runtime.hookWithLog("SingleClick.Block"){hookSingleClickWakeUpBlock()}
                runtime.hookWithLog("LowLight.Block"){hookLowLightAodHide()}
            }
            OPLUS_AOD->runtime.hookWithLog("AodSettings.AllDay"){hookAodAllDaySupportSettings()}
        }
    }

    private fun installContextCapture(runtime:HookRuntime){
        runCatching {
            val method=Instrumentation::class.java.getDeclaredMethod("callApplicationOnCreate",Application::class.java)
            runtime.intercept("aod.context.application-on-create",method){chain->
                val app=chain.getArg(0) as? Application
                if(app!=null&&app.packageName==expectedPackage)bindHostContext(app,"Instrumentation.callApplicationOnCreate")
                chain.proceed()
            }
        }.onFailure{AodLog.w("HOST_CONTEXT","context capture hook unavailable",it)}
    }

    private fun bindHostContext(app: Application, source: String) {
        val first = application == null
        application = app
        HostDiagnostics.attach(app)
        if(first)AodLog.i("HOST_CONTEXT","bound source=$source package=${app.packageName}")
    }

    private inline fun HookRuntime.hookWithLog(name:String,block:HookRuntime.()->Unit){
        feature = name
        HostDiagnostics.registry.begin(name)
        AodLog.i("HOOK_REGISTER","start name=$name")
        runCatching{block()}.onFailure{failure(it.message ?: it.javaClass.simpleName);AodLog.e("HOOK_REGISTER","failed name=$name",it)}
        HostDiagnostics.registry.seal(name)
        val status = HostDiagnostics.registry.snapshot().first { it.name == name }
        AodLog.i("HOOK_REGISTER", "result=${status.state} name=$name paths=${status.paths.size} failures=${status.failures.size} skipped=${status.skipped.size}")
    }

    private const val SYSTEM_UI="com.android.systemui"
    private const val OPLUS_AOD="com.oplus.aod"
}
