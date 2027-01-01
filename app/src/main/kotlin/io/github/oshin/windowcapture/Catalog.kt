// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import java.util.Locale

/** Labels and navigation are shared by the home screen, search and the actual controls.
 * These identifiers are only for navigation. Persistent keys are owned by the original policies. */
internal enum class Page(val title: String, val keywords: String = "", val parent: Page? = null) {
    WINDOWS("分屏与小窗", "浮窗 自由窗口 多任务"),
    CAPTURE("截图与录屏", "截屏 屏幕录制"),
    AOD("息屏显示", "AOD 熄屏 常亮 亮度"),
    GESTURE("隔空手势", "体感 手势控制"),
    MEMORY("小布记忆", "小布记账 自动记账 微信"),
    KEYBOARD("小布输入法", "键盘 模糊"),
    NETWORK("联网管理", "流量管理 无线网络"),
    SOUND("声音分轨", "人声 伴奏 音效"),
    APPEARANCE("小窗外观", "操作条 阴影 圆角", WINDOWS),
    PRIORITY("优先小窗", "打开方式 跳转", WINDOWS),
    EDGE("贴边小窗", "侧边 停靠", WINDOWS),
    BRIGHTNESS("息屏亮度", "AOD 熄屏亮度", AOD),
    STATUS("运行状态", "LSPosed 模块 作用域 配置服务 框架 连接"),
    ABOUT("关于 CTOOL", "版本 外观 深色模式 许可 GitHub");

    companion object {
        val groups = listOf(listOf(WINDOWS, CAPTURE, AOD, GESTURE), listOf(MEMORY, KEYBOARD), listOf(NETWORK, SOUND))
    }
}

internal enum class Item(val page: Page, val group: String, val title: String, val keywords: String = "") {
    FREE(Page.WINDOWS, "多任务", "放宽小窗应用限制", "小窗名单"),
    SPLIT(Page.WINDOWS, "多任务", "允许更多应用分屏", "分屏尺寸"),
    MULTI(Page.WINDOWS, "多任务", "强制多窗口模式"),
    COUNT(Page.WINDOWS, "大小与数量", "同时开启的小窗数量", "小窗个数 上限"),
    RATIO(Page.WINDOWS, "大小与数量", "小窗高宽比", "比例 宽高比 长宽比"),
    LOG(Page.WINDOWS, "诊断与恢复", "详细日志", "调试"),
    CORNER(Page.APPEARANCE, "尺寸与阴影", "小窗圆角", "圆角半径"),
    FOCUS(Page.APPEARANCE, "尺寸与阴影", "聚焦时阴影", "前景"),
    BLUR(Page.APPEARANCE, "尺寸与阴影", "未聚焦时阴影", "背景 非聚焦 非焦点阴影"),
    BOTTOM(Page.APPEARANCE, "操作控件", "隐藏底部操作条", "把手"),
    TOP(Page.APPEARANCE, "操作控件", "隐藏顶部三个点", "顶部操作条"),
    JUMP(Page.PRIORITY, "启动来源", "应用间跳转", "应用跳转"),
    NOTIFICATION(Page.PRIORITY, "启动来源", "从通知打开", "通知小窗"),
    LAUNCHER(Page.PRIORITY, "启动来源", "从桌面打开", "桌面启动"),
    EXCLUDE(Page.PRIORITY, "例外", "排除系统应用"),
    EDGE_COUNT(Page.EDGE, "贴边管理", "贴边应用数量", "上限"),
    REMEMBER(Page.EDGE, "贴边管理", "记住贴边位置", "贴边恢复"),
    FOREGROUND(Page.EDGE, "贴边管理", "贴边后前台保活"),
    CAPTURE(Page.CAPTURE, "窗口设置", "截图与录屏", "截屏"),
    DURATION(Page.AOD, "显示", "目标显示时长", "超时 常亮 始终显示"),
    MINUTES(Page.AOD, "显示", "自定义分钟数", "时长 定时"),
    PANORAMA(Page.AOD, "全天与唤醒", "全天全景息屏", "全景 全天显示"),
    TAP(Page.AOD, "全天与唤醒", "屏蔽单击唤醒", "单击屏蔽 双击 防误触"),
    LOW_LIGHT(Page.AOD, "全天与唤醒", "低光保持显示", "暗光 夜间"),
    ENTRY(Page.AOD, "高级", "仅显示全天设置入口", "单独显示设置入口"),
    SYNC(Page.AOD, "同步与恢复", "配置同步", "同步状态 重试"),
    DARK(Page.BRIGHTNESS, "初始亮度", "暗光初始亮度", "低亮"),
    LIGHT(Page.BRIGHTNESS, "初始亮度", "亮光初始亮度", "高亮"),
    MULTIPLIER(Page.BRIGHTNESS, "运行亮度", "自动亮度倍率", "倍数"),
    AIR(Page.GESTURE, "手势体感", "显示隔空手势设置"),
    BILL(Page.MEMORY, "自动记账", "补齐微信自动记账选项", "账单 记帐 支持微信自动记账"),
    KEYBOARD(Page.KEYBOARD, "质感模糊", "扩展质感模糊范围", "键盘 毛玻璃"),
    RADIUS(Page.KEYBOARD, "背景与按键", "背景模糊强度", "模糊半径 模糊程度 毛玻璃"),
    MATERIAL(Page.KEYBOARD, "背景与按键", "材质透明度", "玻璃 通透度 背景透明"),
    OPACITY(Page.KEYBOARD, "背景与按键", "按键不透明度", "键帽透明度 按键透明度"),
    HIGHLIGHT(Page.KEYBOARD, "背景与按键", "高光强度", "按键高光 边缘"),
    KEY_SHADOW(Page.KEYBOARD, "背景与按键", "投影强度", "按键阴影 键帽投影"),
    KEYBOARD_BASE(Page.KEYBOARD, "键盘配色", "键盘底色", "背景颜色 调色盘"),
    KEY_COLOR(Page.KEYBOARD, "键盘配色", "按键颜色", "键帽 颜色 调色盘"),
    KEY_PRESSED(Page.KEYBOARD, "键盘配色", "按压颜色", "按下 点击 按键反馈 调色盘"),
    KEY_TEXT(Page.KEYBOARD, "键盘配色", "文字颜色", "按键文字 字母 字体 调色盘"),
    KEY_ICON(Page.KEYBOARD, "键盘配色", "图标颜色", "功能键 按键图标 调色盘"),
    PINYIN(Page.KEYBOARD, "拼音与候选词", "拼音颜色", "拼音串 组合 调色盘"),
    CANDIDATE(Page.KEYBOARD, "拼音与候选词", "候选词颜色", "候选栏 备选词 调色盘"),
    FIRST_CANDIDATE(Page.KEYBOARD, "拼音与候选词", "首候选词颜色", "第一个候选词 首选词 调色盘"),
    POPUP_BACKGROUND(Page.KEYBOARD, "按键气泡", "气泡底色", "显示26键按键气泡 按键弹出 气泡背景色 放大预览 调色盘"),
    POPUP_TEXT(Page.KEYBOARD, "按键气泡", "气泡文字颜色", "显示26键按键气泡 按键弹出 气泡字色 放大预览 调色盘"),
    POPUP_OPACITY(Page.KEYBOARD, "按键气泡", "气泡不透明度", "显示26键按键气泡 按键弹出 气泡透明度 放大预览"),
    APPS(Page.KEYBOARD, "生效范围", "选择应用", "名单 模糊应用"),
    NET(Page.NETWORK, "应用联网", "显示全部可管理应用", "WLAN Wi-Fi WiFi 网络权限 流量 移动数据"),
    AUDIO(Page.SOUND, "应用范围", "扩展声音分轨范围", "分离伴奏 人声 Root")
}

internal object Catalog {
    data class Result(val page: Page, val item: Item?, val title: String, val context: String)
    private data class Record(val result: Result, val terms: String)

    private fun normal(value: String) = value.lowercase(Locale.ROOT)
        .filterNot { it.isWhitespace() || it == '-' || it == '·' }.replace("熄屏", "息屏")

    private val entries = buildList {
        for (page in Page.entries) {
            val path = page.parent?.title ?: "设置首页"
            add(Record(Result(page, null, page.title, path), normal(page.title + " " + page.keywords)))
        }
        for (item in Item.entries) {
            // The category with this exact title is already a direct route.
            if (item.title == item.page.title) continue
            val scope = item.page.title + " › " + item.group
            val aliases = if (item.page == Page.AOD || item.page == Page.BRIGHTNESS) " AOD" else ""
            add(Record(Result(item.page, item, item.title, scope),
                normal(item.title + " " + item.keywords + " " + scope + aliases)))
        }
    }

    fun search(query: String): List<Result> {
        val terms = query.trim().split(Regex("\\s+")).map(::normal).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        val joined = terms.joinToString("")
        return entries.filter { it.terms.contains(joined) || terms.all(it.terms::contains) }
            .map { it.result }.sortedBy {
                val title = normal(it.title)
                when {
                    title == joined -> 0
                    title.contains(joined) && it.item == null -> 1
                    title.contains(joined) -> 2
                    it.item == null -> 3
                    else -> 4
                }
            }
    }
}
