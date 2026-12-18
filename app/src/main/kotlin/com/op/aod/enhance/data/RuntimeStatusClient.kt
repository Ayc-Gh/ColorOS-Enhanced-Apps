package com.op.aod.enhance.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.op.aod.enhance.AodApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.UUID
import io.github.oshin.windowcapture.BuildConfig
import io.github.oshin.windowcapture.RuntimeReportIndex

internal class RuntimeStatusClient(context: Context,private val hosts:List<String> = RuntimeProtocol.hosts) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val mutableReports = MutableStateFlow<Map<String, JSONObject>>(emptyMap())
    val reports = mutableReports.asStateFlow()
    private val mutableMessage = MutableStateFlow("尚未检查")
    val message = mutableMessage.asStateFlow()
    private var nonce: String? = null
    private var listening = false
    private val processReports = RuntimeReportIndex<JSONObject>()
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != RuntimeProtocol.REPLY || nonce == null || intent.getStringExtra(RuntimeProtocol.NONCE) != nonce) return
            val host = intent.getStringExtra("host") ?: return
            if (host !in hosts) return
            if (Build.VERSION.SDK_INT >= 34 && sentFromUid != runCatching { app.packageManager.getPackageUid(host, 0) }.getOrNull()) return
            val data = runCatching { JSONObject(intent.getStringExtra("payload") ?: "") }.getOrNull() ?: return
            if (data.optString("host") != host) return
            val identity = RuntimeReportIndex.Identity(host, data.optString("process", host), data.optInt("pid", 0), data.optLong("startedAt", 0), data.optLong("sampledAt", 0), data.optInt("code", 0))
            val selected = processReports.accept(identity, data, BuildConfig.VERSION_CODE, host.takeIf { it in RuntimeProtocol.hosts })
            // Copy before adding aggregate metadata; individual process snapshots remain intact.
            val aggregate = JSONObject(selected.toString()).put("respondingProcesses", processReports.processCount(host))
            mutableReports.value = mutableReports.value + (host to aggregate)
        }
    }
    fun start() {
        if (!listening) { app.registerReceiver(receiver, IntentFilter(RuntimeProtocol.REPLY), Context.RECEIVER_EXPORTED); listening = true }
        refresh()
    }
    fun stop() {
        nonce = null; handler.removeCallbacksAndMessages(null)
        if (listening) { app.unregisterReceiver(receiver); listening = false }
    }
    fun refresh() {
        if (!listening) return
        handler.removeCallbacksAndMessages(null); mutableReports.value = emptyMap(); processReports.clear(); nonce = null
        val token = UUID.randomUUID().toString()
        if (Build.VERSION.SDK_INT < 34) {
            val service = AodApplication.service()
            if (service == null) { mutableMessage.value = "等待配置服务连接，请稍后点刷新"; return }
            val saved = runCatching {
                storeLegacyRequest(service.getRemotePreferences(RuntimeProtocol.PREFS), token)
            }.getOrDefault(false)
            if (!saved) { mutableMessage.value = "检查请求未能保存，请重新连接配置服务"; return }
        }
        nonce = token; mutableMessage.value = "正在检查…"
        fun query() { hosts.forEach { RuntimeProtocol.send(app, Intent(RuntimeProtocol.QUERY).setPackage(it).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(RuntimeProtocol.NONCE, token)) } }
        query()
        // Android 13 uses a framework preference capability in place of sender
        // identity. Retry that same request once to allow cache delivery to settle.
        if (Build.VERSION.SDK_INT < 34) handler.postDelayed({ if (nonce == token) query() }, 600)
        handler.postDelayed({ mutableMessage.value = "检查完成；未收到回复的进程保持未知状态" }, 4000)
    }
}

// Android 13 must not broadcast a request after a failed remote write.
// KTX edit(commit = true) returns Unit, discarding the Boolean result.
@android.annotation.SuppressLint("UseKtx")
internal fun storeLegacyRequest(preferences: SharedPreferences, token: String): Boolean =
    preferences.edit().putString(RuntimeProtocol.NONCE, token).commit()
