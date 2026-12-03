package com.op.aod.enhance.hook

import android.content.Context
import android.content.SharedPreferences
import com.op.aod.enhance.data.AodConfig
import com.op.aod.enhance.data.AodConfigCodec
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicReference

internal object AodConfigReader {
    private data class Binding(val preferences: SharedPreferences, val cache: AodConfigCache)

    private val defaultConfig = AodConfig()
    private val binding = AtomicReference<Binding?>()
    private val observers = CopyOnWriteArraySet<() -> Unit>()
    val readState: String get() = binding.get()?.cache?.state ?: "unknown"

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { preferences, _ ->
        binding.get()?.takeIf { it.preferences === preferences }?.let {
            it.cache.invalidate()
            notifyObservers()
        }
    }

    fun observe(observer: () -> Unit) { observers.add(observer) }
    private fun notifyObservers() { observers.forEach { observer -> runCatching { observer() } } }

    fun bindPrefs(prefs: SharedPreferences, hostPackage: String) {
        val cache = AodConfigCache(System::nanoTime, { load(prefs) }, ::notifyObservers)
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        binding.getAndSet(Binding(prefs, cache))?.preferences?.takeIf { it !== prefs }
            ?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        AodLog.i("CONFIG_BRIDGE", "bound host=$hostPackage remote=true")
    }

    fun read(@Suppress("UNUSED_PARAMETER") context: Context?): AodConfig =
        binding.get()?.cache?.read() ?: defaultConfig

    private fun load(prefs: SharedPreferences): AodConfig? = runCatching {
        val values = prefs.all
        AodConfigCodec.decode(values).also { config ->
            AodLog.d("CONFIG_REFRESH", "keys=${values.size} durationMode=${config.aodDurationMode} customMinutes=${config.aodDurationCustomMinutes} blockSingle=${config.blockSingleClick} blockLowLight=${config.blockLowLightHide}")
        }
    }.onFailure { AodLog.e("CONFIG_PREFS_READ", "read failed", it) }.getOrNull()
}
