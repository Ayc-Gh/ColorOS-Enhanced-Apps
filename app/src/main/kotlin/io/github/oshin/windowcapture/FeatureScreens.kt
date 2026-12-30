// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.TextView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class CaptureSettingsActivity : SettingsScreen() {
    override fun content() {
        header(Page.CAPTURE.title)
        section(Item.CAPTURE.group)
        setting(Item.CAPTURE, Config.CAPTURE, "仅适用于可调整的普通窗口。",
            beforeOff = { CaptureStop.stopInFramework(this) })
        hint("结束录屏和投屏后再更改。关闭时会请求系统框架立即停止，已有窗口可能需要重新打开。重新启用需要重启手机。")
        section("运行与恢复")
        statusLink("capture")
        hint("受保护的视频和应用主动隐藏的内容仍由系统与应用处理。读数不一致时，请重启并核对隐私保护状态，再展示敏感内容。")
        connectionHint("system")
    }
}

internal class GestureSettingsActivity : SettingsScreen() {
    override fun content() {
        header(Page.GESTURE.title)
        section(Item.AIR.group)
        setting(Item.AIR, Config.AIR_GESTURE, "具体手势由系统识别和管理。")
        hint("开关修改后重新进入隔空手势设置。若菜单仍未更新，可在应用信息中强行停止「手势体感」后再打开。")
        section("系统设置")
        row("打开隔空手势设置", external = true) {
            if (!saving) external(
                Intent("com.oplus.action.AONGestureMenuActivity").setPackage(AirGesturePolicy.PACKAGE),
                "无法直接打开，请到设置 → 辅助与关怀 → 手势体感 → 隔空手势",
            )
        }
        row("查看手势体感应用信息", external = true) {
            if (!saving) external(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", AirGesturePolicy.PACKAGE, null)))
        }
        section("运行与恢复")
        statusLink("gesture")
        hint("在「设置 → 辅助与关怀 → 手势体感」中查看隔空手势。教学与识别由系统提供。")
        connectionHint(AirGesturePolicy.PACKAGE)
    }
}

internal class AimemorySettingsActivity : SettingsScreen() {
    override fun content() {
        header(Page.MEMORY.title)
        section(Item.BILL.group)
        setting(Item.BILL, Config.AIMEMORY_WECHAT_BILL, "只补充系统缺少的微信页面规则。")
        hint("在小布记忆的「设置 → 自动记账」打开总开关和微信。若没有微信选项，请在运行状态中检查记忆服务是否适配。")
        section("运行与恢复")
        statusLink("memory")
        hint("实际记账结果以系统账单为准。关闭后恢复原有应用列表，已保存的账单会保留。")
        connectionHint(AimemoryPolicy.HOST)
    }
}

internal class NetworkSettingsActivity : SettingsScreen() {
    override fun content() {
        header(Page.NETWORK.title)
        section(Item.NET.group)
        setting(Item.NET, NetworkPolicy.KEY, "在系统联网设置中显示 WLAN 和移动数据选项。")
        hint("重新进入系统联网设置后更新列表。关闭只恢复原有显示，不会删除已设的联网规则。")
        section("系统设置")
        row("打开系统流量管理", external = true) {
            external(Intent("android.settings.DATA_USAGE_SETTINGS").setPackage(NetworkPolicy.HOST))
        }
        section("运行与恢复")
        statusLink("network")
        hint("共享身份的应用使用同一份联网规则。系统核心服务与企业管理策略保持原样。")
        connectionHint(NetworkPolicy.HOST)
    }
}

internal class SoundSettingsActivity : SettingsScreen() {
    private var status: TextView? = null
    private var poll: Job? = null

    override fun content() {
        header(Page.SOUND.title)
        section(Item.AUDIO.group)
        setting(Item.AUDIO, SoundPolicy.KEY, "让更多应用使用系统人声与伴奏调节。需要 Root 权限。",
            afterOff = { SoundController.stop(applicationContext) })
        hint("停用或更换模块前，先关闭该项并确认已恢复系统原生应用范围。")
        section("系统设置")
        row("打开系统声音设置", external = true) { external(Intent(Settings.ACTION_SOUND_SETTINGS)) }
        section("运行与恢复")
        status = note(SoundController.state(this))
        hint("重新打开系统分轨面板后查看效果。设备支持情况及与空间音效的兼容性由系统判断。")
        connectionHint(SoundPolicy.HOST, "com.oplus.atlas")
    }

    override fun onResume() {
        super.onResume()
        poll = jobs.launch {
            while (isActive) {
                status?.text = SoundController.state(applicationContext)
                delay(2000)
            }
        }
    }

    override fun onPause() {
        poll?.cancel()
        super.onPause()
    }
}
