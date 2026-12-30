// SPDX-License-Identifier: AGPL-3.0-or-later
package com.op.aod.enhance.ui

import android.os.Bundle
import com.op.aod.enhance.data.AodConfig
import com.op.aod.enhance.data.AodConfigStore as Store
import com.op.aod.enhance.data.AodSyncIssue
import com.op.aod.enhance.data.AodSyncState
import io.github.oshin.windowcapture.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

internal abstract class NativeSettingsActivity : SettingsScreen() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        jobs.launch { Store.config.drop(1).collect { refreshPage() } }
        jobs.launch { Store.syncStatus.drop(1).collect { refreshPage() } }
    }

    override fun onStart() {
        Store.read(this)
        super.onStart()
    }

    protected fun update(change: (AodConfig) -> AodConfig) {
        if (!Store.update(this, change)) toast("本次修改未保存，请重试")
        refreshPage()
    }

    protected fun deliveryNotice() {
        val status = Store.syncStatus.value
        if (status.state == AodSyncState.PENDING && prefs == null) {
            notice("等待框架同步", "息屏设置暂存于本机，连接后再同步。", R.drawable.ic_clock)
        } else if (status.state == AodSyncState.FAILED) {
            val message = if (status.issue == AodSyncIssue.LOCAL_SAVE) "本次修改未保存，请重新操作。"
                else "请在息屏显示的「配置同步」中重试。"
            notice("配置需要确认", message, R.drawable.ic_about)
        }
    }

    protected fun syncStatus() {
        val status = Store.syncStatus.value
        val label = when (status.state) {
            AodSyncState.SYNCED -> "已同步"
            AodSyncState.PENDING -> if (status.hasPendingChanges) "待同步" else "等待连接"
            AodSyncState.FAILED -> if (status.issue == AodSyncIssue.LOCAL_SAVE) "保存失败" else "同步失败"
        }
        val message = when (status.state) {
            AodSyncState.SYNCED -> "配置已写入框架。实际加载与运行结果请在运行状态中查看。"
            AodSyncState.PENDING -> if (status.hasPendingChanges) "本机设置已保留，连接框架后可同步。"
                else "等待框架连接。暂时离线时，修改会保存在本机。"
            AodSyncState.FAILED -> when (status.issue) {
                AodSyncIssue.LOCAL_SAVE -> if (status.hasPendingChanges) "本次修改未保存，可重试同步之前的设置。"
                    else "本次修改未保存，请重新操作。"
                AodSyncIssue.LOCAL_BACKUP -> "本机备份失败，请重试。"
                else -> if (status.hasPendingChanges) "同步失败，本机设置已保留。" else "同步失败，请重试。"
            }
        }
        row(Item.SYNC.title, value = label, item = Item.SYNC, leading = icon(R.drawable.ic_status),
            valueColor = getColor(if (status.state == AodSyncState.SYNCED) R.color.good else R.color.caution)) {
            if (status.state == AodSyncState.SYNCED ||
                (status.issue == AodSyncIssue.LOCAL_SAVE && !status.hasPendingChanges)) {
                explain("配置同步", message)
            } else {
                Store.retry(this)
                val after = Store.syncStatus.value
                if (after == status) toast(message)
                refreshPage()
            }
        }
    }
}
