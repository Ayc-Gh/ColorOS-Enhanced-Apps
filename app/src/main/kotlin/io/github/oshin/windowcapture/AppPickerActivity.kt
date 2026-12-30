// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import kotlinx.coroutines.*
import java.text.Collator

/** Pending names are private to this screen. Cancel, Back and a failed save leave the list intact. */
internal class AppPickerActivity : SettingsUi() {
    private data class Choice(val name: String, val label: String, val info: ApplicationInfo?)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val observer = Runnable { updateActions() }
    private val draft = mutableSetOf<String>()
    private val adapter = AppList()
    private lateinit var count: TextView
    private lateinit var all: TextView
    private lateinit var reset: TextView
    private lateinit var save: TextView
    private lateinit var empty: TextView
    private lateinit var list: ListView
    private lateinit var initial: Set<String>
    private lateinit var initialIdentities: Set<String>
    private var source: SharedPreferences? = null
    private var query = ""
    private var choices = emptyList<Choice>()
    private var filteredNames = emptySet<String>()
    private var loading = true
    private var saving = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        title = Item.APPS.title
        source = SettingsBridge.prefs
        val snapshot = runCatching { source?.all }.getOrNull()
        if (snapshot == null) {
            toast("配置服务未连接，应用名单保持原样")
            finish()
            return
        }
        initial = state?.getStringArrayList("initial")?.toSet() ?: names(snapshot, Config.KEYBOARD_BLUR_PACKAGES)
        initialIdentities = state?.getStringArrayList("ids")?.toSet() ?: names(snapshot, Config.KEYBOARD_BLUR_IDENTITIES)
        draft.addAll(state?.getStringArrayList("draft") ?: initial)
        query = state?.getString("query").orEmpty()
        val page = column().apply {
            isFocusableInTouchMode = true
            setPadding(dp(16), 0, dp(16), dp(12))
        }
        val bar = line().apply { minimumHeight = dp(58) }
        val cancel = textButton("取消") { finish() }
        bar.addView(cancel, params(dp(66)))
        bar.addView(label(title, 19f, ink, 600).apply { gravity = Gravity.CENTER }, params(0, WRAP, 1f))
        save = textButton("保存") { commit() }
        bar.addView(save, params(dp(66)))
        page.addView(bar, params())
        val (search, _) = searchBar("搜索应用名称或包名", query) { query = it; filter() }
        page.addView(search, params())
        count = label("", 15f).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        all = textButton("全选") {
            if (draft.containsAll(filteredNames)) draft.removeAll(filteredNames)
            else draft.addAll(filteredNames)
            adapter.notifyDataSetChanged()
            updateActions()
        }
        page.addView(line().apply {
            setPaddingRelative(dp(10), 0, 0, 0)
            addView(count, params(0, WRAP, 1f))
            addView(all)
        }, params())
        val frame = FrameLayout(this).apply { background = rounded(cardColor); clipToOutline = true }
        list = ListView(this).apply {
            divider = null
            setAdapter(this@AppPickerActivity.adapter)
            setOnItemClickListener { _, _, position, _ ->
                if (saving) return@setOnItemClickListener
                val name = this@AppPickerActivity.adapter.getItem(position).name
                if (!draft.add(name)) draft.remove(name)
                this@AppPickerActivity.adapter.notifyDataSetChanged()
                updateActions()
            }
        }
        empty = label("正在读取应用列表…", 14f, secondary).apply { gravity = Gravity.CENTER }
        frame.addView(list, FrameLayout.LayoutParams(FILL, FILL))
        frame.addView(empty, FrameLayout.LayoutParams(FILL, FILL))
        list.emptyView = empty
        page.addView(frame, params(FILL, 0, 1f))
        reset = textButton("恢复默认", getColor(R.color.destructive)) {
            draft.clear()
            adapter.notifyDataSetChanged()
            updateActions()
        }.apply { background = rounded(cardColor) }
        page.addView(reset, params().apply { topMargin = dp(12) })
        page.addView(label("全选只作用于当前列表。恢复默认仅保留原生范围，保存后生效。", 12.5f, secondary).apply {
            pad(9, 8)
        }, params())
        mount(page)
        page.requestFocus()
        SettingsBridge.observe(observer)
        updateActions()
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { launcherApps() } }
            if (result.isFailure) {
                empty.text = "无法读取应用列表，请检查访问权限后重试。"
                count.text = "原名单保持不变"
                return@launch
            }
            choices = result.getOrThrow()
            loading = false
            filter()
            list.setSelectionFromTop(state?.getInt("position") ?: 0, state?.getInt("top") ?: 0)
            updateActions()
        }
    }

    private fun names(snapshot: Map<String, *>, key: String) =
        (snapshot[key] as? Set<*>)?.filterIsInstance<String>()?.toSet().orEmpty()

    private fun launcherApps(): List<Choice> {
        val pm = packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val valid = linkedMapOf<String, Choice>()
        for (result in pm.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0))) {
            val activity = result.activityInfo ?: continue
            val app = activity.applicationInfo ?: continue
            val name = app.packageName
            if (!activity.enabled || !activity.exported || !app.enabled || !Process.isApplicationUid(app.uid) ||
                app.flags and ApplicationInfo.FLAG_SUSPENDED != 0 ||
                !KeyboardBlurPolicy.isEligibleTarget(name) || name in valid) continue
            valid[name] = Choice(name, app.loadLabel(pm).toString(), app)
        }
        val collator = Collator.getInstance()
        val ordered = valid.values.sortedWith(compareBy<Choice, String>(collator) { it.label }.thenBy { it.name })
        // Display old unavailable entries, but never grant them a new launcher identity.
        return ordered + (initial - valid.keys).sorted().map { name ->
            val title = runCatching { pm.getApplicationInfo(name, PackageManager.ApplicationInfoFlags.of(0))
                .loadLabel(pm).toString() }.getOrDefault(name)
            Choice(name, title, null)
        }
    }

    private fun filter() {
        if (loading) return
        val word = query.trim()
        adapter.visible = if (word.isEmpty()) choices else choices.filter {
            it.name.contains(word, true) || it.label.contains(word, true)
        }
        empty.text = if (word.isEmpty()) "没有可选的桌面应用" else "没有找到相关应用"
        adapter.notifyDataSetChanged()
        filteredNames = adapter.visible.filter { it.info != null }.mapTo(mutableSetOf()) { it.name }
        list.setSelection(0)
        updateActions()
    }

    private fun updateActions() {
        val ready = source === SettingsBridge.prefs && !loading && !saving
        count.text = if (source !== SettingsBridge.prefs) "连接已变化，请返回后重新打开"
            else "已选 ${draft.size} 个"
        val complete = filteredNames.isNotEmpty() && draft.containsAll(filteredNames)
        val action = if (complete) "取消全选" else "全选"
        all.text = action
        all.contentDescription = action
        all.isEnabled = ready && filteredNames.isNotEmpty()
        reset.isEnabled = ready && draft.isNotEmpty()
        save.isEnabled = ready
        for (button in listOf(all, reset, save)) button.alpha = if (button.isEnabled) 1f else .42f
    }

    private fun commit() {
        if (!save.isEnabled) return
        val snapshot = runCatching { SettingsBridge.prefs?.all }.getOrNull()
        if (source !== SettingsBridge.prefs || snapshot == null ||
            names(snapshot, Config.KEYBOARD_BLUR_PACKAGES) != initial ||
            names(snapshot, Config.KEYBOARD_BLUR_IDENTITIES) != initialIdentities) {
            toast("名单已变化，请返回后重新确认")
            return
        }
        val selected = draft.toSet()
        val ids = choices.mapNotNull { app ->
            app.info?.takeIf { app.name in selected }?.let { KeyboardBlurPolicy.launcherIdentity(app.name, it.uid) }
        }.toSet()
        if (selected == initial && ids == initialIdentities) {
            finish()
            return
        }
        saving = true
        updateActions()
        SettingsBridge.save({ editor ->
            if (selected.isEmpty()) editor.remove(Config.KEYBOARD_BLUR_PACKAGES)
            else editor.putStringSet(Config.KEYBOARD_BLUR_PACKAGES, selected)
            if (ids.isEmpty()) editor.remove(Config.KEYBOARD_BLUR_IDENTITIES)
            else editor.putStringSet(Config.KEYBOARD_BLUR_IDENTITIES, ids)
        }) { ok ->
            if (!isFinishing && !isDestroyed) {
                saving = false
                if (ok) finish() else {
                    toast("保存失败，请检查配置连接")
                    updateActions()
                }
            }
        }
    }

    override fun onSaveInstanceState(state: Bundle) {
        if (::list.isInitialized) {
            state.putString("query", query)
            state.putStringArrayList("draft", ArrayList(draft))
            state.putStringArrayList("initial", ArrayList(initial))
            state.putStringArrayList("ids", ArrayList(initialIdentities))
            state.putInt("position", list.firstVisiblePosition)
            state.putInt("top", list.getChildAt(0)?.top ?: 0)
        }
        super.onSaveInstanceState(state)
    }

    override fun onDestroy() {
        SettingsBridge.unobserve(observer)
        scope.cancel()
        super.onDestroy()
    }

    private inner class AppList : BaseAdapter() {
        var visible = emptyList<Choice>()
        private val icons = LruCache<String, Drawable>(48)
        override fun getCount() = visible.size
        override fun getItem(position: Int) = visible[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val holder = old?.tag as? Holder ?: Holder()
            val item = getItem(position)
            holder.name.text = item.label
            holder.detail.text = if (item.info == null) getString(R.string.app_unavailable, item.name) else item.name
            holder.divider.visibility = if (position + 1 == count) View.GONE else View.VISIBLE
            holder.icon.tag = item.name
            val cached = icons.get(item.name)
            holder.icon.setImageDrawable(cached ?: packageManager.defaultActivityIcon)
            if (cached == null && item.info != null) scope.launch {
                val icon = withContext(Dispatchers.IO) { runCatching { item.info.loadIcon(packageManager) }.getOrNull() }
                if (icon != null) {
                    icons.put(item.name, icon)
                    if (holder.icon.tag == item.name) holder.icon.setImageDrawable(icon)
                }
            }
            val checked = item.name in draft
            holder.tick.visibility = if (checked) View.VISIBLE else View.INVISIBLE
            holder.check.background = rounded(if (checked) getColor(R.color.blue) else cardColor, 7).apply {
                if (!checked) setStroke(dp(1), getColor(R.color.arrow))
            }
            holder.root.contentDescription = "${item.label}，${item.name}，" + if (checked) "已选择" else "未选择"
            return holder.root
        }
    }

    private inner class Holder {
        val name = label("").apply { maxLines = 2 }
        val detail = label("", 12.5f, secondary)
        val icon = ImageView(this@AppPickerActivity)
        val tick = icon(R.drawable.ic_check, android.graphics.Color.WHITE)
        val check = FrameLayout(this@AppPickerActivity).apply {
            pad(2, 2)
            addView(tick, FrameLayout.LayoutParams(FILL, FILL))
        }
        val divider = divider(66)
        val root = column().apply {
            tag = this@Holder
            val row = line().apply {
                minimumHeight = dp(68)
                pad(16, 10)
                addView(icon, params(dp(34), dp(34)))
                addView(column().apply {
                    addView(name)
                    addView(detail, params().apply { topMargin = dp(3) })
                }, params(0, WRAP, 1f).apply { marginStart = dp(14); marginEnd = dp(10) })
                addView(check, params(dp(22), dp(22)))
            }
            addView(row, params())
            addView(divider)
        }
    }
}
