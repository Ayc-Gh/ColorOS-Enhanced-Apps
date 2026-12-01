package com.op.aod.enhance

import android.app.Application
import com.op.aod.enhance.data.AodConfigStore
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.atomic.AtomicReference

open class AodApplication : Application(), XposedServiceHelper.OnServiceListener {
    override fun onServiceBind(service: XposedService) {
        serviceRef.set(service)
        AodConfigStore.onXposedServiceBound(this, service)
    }

    override fun onServiceDied(service: XposedService) {
        if (serviceRef.compareAndSet(service, null)) {
            AodConfigStore.onXposedServiceDied()
        }
    }

    companion object {
        private val serviceRef = AtomicReference<XposedService?>(null)
        internal fun service(): XposedService? = serviceRef.get()
    }
}
