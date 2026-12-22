// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SearchView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import com.op.aod.enhance.ui.RuntimeStatusActivity;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Lets users opt individual launcher apps into the keyboard's native background blur. */
public final class KeyboardBlurSettingsActivity extends Activity {
    private static final String VISUAL_BLUR = "system_material_blur_enable";
    private ScrollView scroll;
    private boolean saving;
    private final Runnable observer = () -> {
        if (!saving && !isFinishing() && !isDestroyed()) render();
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SettingsBridge.observe(observer);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    @Override protected void onDestroy() {
        SettingsBridge.unobserve(observer);
        super.onDestroy();
    }

    private void render() {
        int offset = scroll == null ? 0 : scroll.getScrollY();
        ScrollView page = new ScrollView(this);
        scroll = page;
        page.setBackgroundColor(UiKit.BG);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int horizontal = UiKit.dp(this, 20);
        body.setPadding(horizontal, UiKit.dp(this, 16), horizontal, UiKit.dp(this, 28));
        page.addView(body);

        UiKit.header(this, body, "小布输入法", "为指定应用启用原生质感模糊");
        body.addView(UiKit.status(this, SettingsBridge.status));
        SharedPreferences preferences = SettingsBridge.prefs;
        boolean available = preferences != null && !saving;
        boolean enabled = preferences != null && preferences.getBoolean(Config.KEYBOARD_BLUR_ENABLED, false);
        body.addView(UiKit.section(this, "质感模糊"));
        body.addView(UiKit.toggle(this, "扩展质感模糊范围", "应用列表仅影响普通文本输入框。原生适配的应用保持系统行为。",
                enabled, available, on -> save(editor -> editor.putBoolean(Config.KEYBOARD_BLUR_ENABLED, on))));
        int radius = preferences == null ? 0 : KeyboardBlurPolicy.customRadius(
                preferences.getAll().get(Config.KEYBOARD_BLUR_RADIUS));
        Button intensity = UiKit.button(this, "模糊程度 · " + radiusLabel(radius), false);
        intensity.setEnabled(available);
        intensity.setOnClickListener(view -> pickRadius(radius));
        body.addView(intensity);
        Button choose = UiKit.button(this, "选择应用", false);
        choose.setEnabled(available);
        choose.setOnClickListener(view -> pickApps());
        body.addView(choose);
        if (preferences != null) {
            Set<String> selected = selectedApps(preferences);
            body.addView(UiKit.note(this, selected.isEmpty() ? "尚未选择应用" : "已选择 " + selected.size() + " 个应用"));
            if (!selected.isEmpty() && !preferences.contains(Config.KEYBOARD_BLUR_IDENTITIES)) {
                body.addView(UiKit.note(this, "旧名单尚未记录应用身份。请打开「选择应用」，确认名单后点「保存」。"));
            }
        }

        body.addView(UiKit.section(this, "生效条件"));
        body.addView(UiKit.note(this, keyboardVersion() + "\n" + visualBlurStatus()
                + "\n使用内置皮肤，并让昼夜配色跟随系统。保存后收起键盘，再点进普通文本输入框。"
                + "\n覆盖安装模块后，请打开下方运行状态，检查小布输入法是否需要重新启动。"));
        if (!SettingsBridge.scope.contains(KeyboardBlurPolicy.HOST)) {
            body.addView(UiKit.note(this, "首次使用请在 LSPosed 勾选“小布输入法”，然后重启手机。"));
        }
        Button runtime = UiKit.button(this, "查看功能运行状态", false);
        runtime.setOnClickListener(view -> startActivity(new Intent(this, RuntimeStatusActivity.class)
                .putExtra("section", "keyboard")));
        body.addView(runtime);
        setContentView(page);
        UiKit.applyBars(this, page);
        page.post(() -> page.scrollTo(0, offset));
    }

    private void pickRadius(int current) {
        int minimum = KeyboardBlurPolicy.MIN_RADIUS;
        int step = KeyboardBlurPolicy.RADIUS_STEP;
        int stock = (KeyboardBlurPolicy.STOCK_RADIUS - minimum) / step;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int horizontal = UiKit.dp(this, 24);
        content.setPadding(horizontal, UiKit.dp(this, 10), horizontal, UiKit.dp(this, 8));
        KeyboardBlurPreview preview = new KeyboardBlurPreview(this);
        if (current != 0) preview.setRadius(current);
        int previewHeight = Math.max(96, Math.min(148, getResources().getConfiguration().screenHeightDp / 4));
        LinearLayout.LayoutParams previewPosition = new LinearLayout.LayoutParams(-1, UiKit.dp(this, previewHeight));
        previewPosition.bottomMargin = UiKit.dp(this, 14);
        content.addView(preview, previewPosition);
        TextView value = UiKit.text(this, radiusLabel(current), 22, true);
        content.addView(value);
        SeekBar bar = new SeekBar(this);
        bar.setContentDescription("模糊半径");
        bar.setMax((KeyboardBlurPolicy.MAX_RADIUS - minimum) / step);
        bar.setProgress(current == 0 ? stock : (current - minimum) / step);
        bar.setStateDescription(radiusLabel(current));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar control, int progress, boolean fromUser) {
                int radius = minimum + progress * step;
                preview.setRadius(radius);
                String label = radiusLabel(KeyboardBlurPolicy.customRadius(radius));
                value.setText(label);
                control.setStateDescription(label);
            }

            @Override public void onStartTrackingTouch(SeekBar control) {}
            @Override public void onStopTrackingTouch(SeekBar control) {}
        });
        content.addView(bar, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 48)));
        content.addView(UiKit.note(this, "仅用于已选应用的普通文本输入框。"));
        ScrollView scrollContent = new ScrollView(this);
        scrollContent.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("模糊程度").setView(scrollContent)
                .setNeutralButton("恢复默认", null).setNegativeButton("取消", null)
                .setPositiveButton("保存", (ignored, which) -> {
                    int chosen = KeyboardBlurPolicy.customRadius(minimum + bar.getProgress() * step);
                    if (chosen != current) save(editor -> {
                        if (chosen == 0) editor.remove(Config.KEYBOARD_BLUR_RADIUS);
                        else editor.putInt(Config.KEYBOARD_BLUR_RADIUS, chosen);
                    });
                }).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> bar.setProgress(stock));
    }

    private static String radiusLabel(int radius) {
        return radius == 0 ? "系统默认" : radius + " px";
    }

    private void pickApps() {
        SharedPreferences preferences = SettingsBridge.prefs;
        if (preferences == null || saving) return;
        Set<String> selected = selectedApps(preferences);
        List<AppChoice> apps = new ArrayList<>(launcherApps());
        Set<String> eligible = new HashSet<>();
        for (AppChoice app : apps) eligible.add(app.packageName());
        selected.stream().filter(name -> !eligible.contains(name)).sorted().forEach(name ->
                apps.add(new AppChoice(name, applicationLabel(name), null)));
        Set<String> pending = new HashSet<>(selected);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setFocusableInTouchMode(true);
        int inset = UiKit.dp(this, 20);
        content.setPadding(inset, 0, inset, 0);

        SearchView search = new SearchView(this);
        search.setIconifiedByDefault(false);
        search.setQueryHint("搜索应用名称或包名");
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        content.addView(search, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout actions = new LinearLayout(this);
        Button selectAll = UiKit.button(this, "全选", false);
        Button restore = UiKit.button(this, "恢复默认", false);
        selectAll.setBackground(UiKit.rounded(UiKit.BG, UiKit.dp(this, 14)));
        restore.setBackground(UiKit.rounded(UiKit.BG, UiKit.dp(this, 14)));
        actions.addView(selectAll, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams restorePosition = new LinearLayout.LayoutParams(0, -2, 1);
        restorePosition.setMarginStart(UiKit.dp(this, 8));
        actions.addView(restore, restorePosition);
        content.addView(actions);

        TextView count = UiKit.note(this, "");
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(count);

        FrameLayout listArea = new FrameLayout(this);
        listArea.setMinimumHeight(UiKit.dp(this, 84));
        ListView list = new ListView(this);
        list.setDivider(null);
        listArea.addView(list, new FrameLayout.LayoutParams(-1, -1));
        TextView empty = UiKit.note(this, "");
        empty.setGravity(Gravity.CENTER);
        listArea.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        content.addView(listArea, new LinearLayout.LayoutParams(-1, 0, 1));

        AppPickerAdapter adapter = new AppPickerAdapter(apps, pending);
        list.setAdapter(adapter);
        list.setEmptyView(empty);

        Runnable updateActions = () -> {
            String summary = "已选 " + pending.size() + " 个 · 可选 " + eligible.size() + " 个";
            count.setText(pending.isEmpty() ? summary + "\n默认仅保留系统原生范围" : summary);
            selectAll.setEnabled(!pending.containsAll(eligible));
            restore.setEnabled(!pending.isEmpty());
            selectAll.setAlpha(selectAll.isEnabled() ? 1f : .45f);
            restore.setAlpha(restore.isEnabled() ? 1f : .45f);
        };
        updateActions.run();
        empty.setText("没有可选的桌面应用");
        list.setOnItemClickListener((parent, row, position, id) -> {
            String name = adapter.getItem(position).packageName();
            boolean checked = pending.add(name);
            if (!checked) pending.remove(name);
            ((CheckedTextView) row).setChecked(checked);
            updateActions.run();
        });
        selectAll.setOnClickListener(view -> {
            pending.addAll(eligible);
            adapter.notifyDataSetChanged();
            updateActions.run();
        });
        restore.setOnClickListener(view -> {
            pending.clear();
            adapter.notifyDataSetChanged();
            updateActions.run();
        });
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override public boolean onQueryTextSubmit(String query) {
                search.clearFocus();
                return true;
            }

            @Override public boolean onQueryTextChange(String query) {
                adapter.filter(query);
                empty.setText(query.isBlank() ? "没有可选的桌面应用" : "没有匹配的应用");
                list.setSelection(0);
                return true;
            }
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("选择启用质感模糊的应用")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (ignored, which) -> {
                    Set<String> identities = apps.stream()
                            .filter(a -> a.info() != null && pending.contains(a.packageName()))
                            .map(a -> KeyboardBlurPolicy.launcherIdentity(a.packageName(), a.info().uid))
                            .collect(Collectors.toUnmodifiableSet());
                    if (!pending.equals(selected) || !identities.equals(
                            preferences.getStringSet(Config.KEYBOARD_BLUR_IDENTITIES, Set.of()))) {
                        Set<String> updated = Set.copyOf(pending);
                        save(editor -> {
                            if (updated.isEmpty()) editor.remove(Config.KEYBOARD_BLUR_PACKAGES);
                            else editor.putStringSet(Config.KEYBOARD_BLUR_PACKAGES, updated);
                            if (identities.isEmpty()) editor.remove(Config.KEYBOARD_BLUR_IDENTITIES);
                            else editor.putStringSet(Config.KEYBOARD_BLUR_IDENTITIES, identities);
                        });
                    }
                }).create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        content.requestFocus();
        dialog.show();
    }

    private List<AppChoice> launcherApps() {
        PackageManager manager = getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, AppChoice> choices = new HashMap<>();
        for (ResolveInfo result : manager.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0))) {
            ActivityInfo activity = result.activityInfo;
            ApplicationInfo app = activity == null ? null : activity.applicationInfo;
            if (app == null || !activity.enabled || !activity.exported || !app.enabled
                    || !Process.isApplicationUid(app.uid) || (app.flags & ApplicationInfo.FLAG_SUSPENDED) != 0
                    || !KeyboardBlurPolicy.isEligibleTarget(app.packageName) || choices.containsKey(app.packageName)) continue;
            choices.put(app.packageName, new AppChoice(app.packageName, app.loadLabel(manager).toString(), app));
        }
        return choices.values().stream()
                .sorted(Comparator.comparing(AppChoice::label, Collator.getInstance()).thenComparing(AppChoice::packageName))
                .collect(Collectors.toList());
    }

    private static Set<String> selectedApps(SharedPreferences preferences) {
        return Set.copyOf(preferences.getStringSet(Config.KEYBOARD_BLUR_PACKAGES, Set.of()));
    }

    private String applicationLabel(String packageName) {
        PackageManager manager = getPackageManager();
        try {
            return manager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
                    .loadLabel(manager).toString();
        } catch (PackageManager.NameNotFoundException exception) {
            return packageName;
        }
    }

    private String keyboardVersion() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(KeyboardBlurPolicy.HOST, PackageManager.PackageInfoFlags.of(0));
            String versionName = info.versionName == null ? "" : " " + info.versionName;
            String installed = "小布输入法" + versionName + "（" + info.getLongVersionCode() + "）";
            if (CompatibilityPolicy.candidate(KeyboardBlurPolicy.HOST, info.getLongVersionCode(), info.versionName)) return installed;
            return installed + "\n当前版本尚未适配。";
        } catch (PackageManager.NameNotFoundException exception) {
            return "无法查询小布输入法。请确认已安装，并检查模块的应用列表访问权限。";
        }
    }

    private String visualBlurStatus() {
        try {
            int value = Settings.System.getInt(getContentResolver(), VISUAL_BLUR);
            return value == 1 ? "系统视觉模糊已开启。" : "请先开启 ColorOS 的系统视觉模糊。";
        } catch (Settings.SettingNotFoundException | SecurityException exception) {
            return "无法读取系统视觉模糊状态，请在 ColorOS 设置中确认。";
        }
    }

    private void save(Consumer<SharedPreferences.Editor> change) {
        if (saving || SettingsBridge.prefs == null) return;
        saving = true;
        render();
        SettingsBridge.save(change, ok -> {
            saving = false;
            if (isFinishing() || isDestroyed()) return;
            if (!ok) Toast.makeText(this, "保存失败，请检查配置连接", Toast.LENGTH_SHORT).show();
            render();
        });
    }

    private record AppChoice(String packageName, String label, ApplicationInfo info) {}

    private final class AppPickerAdapter extends BaseAdapter {
        private final List<AppChoice> apps;
        private final Set<String> checked;
        private List<AppChoice> visible;

        AppPickerAdapter(List<AppChoice> apps, Set<String> checked) {
            this.apps = apps;
            this.checked = checked;
            this.visible = apps;
        }

        void filter(String query) {
            String needle = query.strip().toLowerCase(Locale.ROOT);
            visible = needle.isEmpty() ? apps : apps.stream().filter(app ->
                    app.label().toLowerCase(Locale.ROOT).contains(needle)
                            || app.packageName().toLowerCase(Locale.ROOT).contains(needle)).collect(Collectors.toList());
            notifyDataSetChanged();
        }

        @Override public int getCount() { return visible.size(); }
        @Override public AppChoice getItem(int position) { return visible.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            CheckedTextView row;
            if (convertView instanceof CheckedTextView reusable) {
                row = reusable;
            } else {
                row = (CheckedTextView) getLayoutInflater().inflate(android.R.layout.simple_list_item_multiple_choice,
                        parent, false);
                row.setSingleLine(false);
                row.setMaxLines(2);
                row.setEllipsize(TextUtils.TruncateAt.END);
                row.setTextSize(15);
                row.setTextColor(UiKit.INK);
                row.setMinHeight(UiKit.dp(row.getContext(), 56));
                row.setPaddingRelative(0, UiKit.dp(row.getContext(), 7), 0, UiKit.dp(row.getContext(), 7));
                row.setCompoundDrawablePadding(UiKit.dp(row.getContext(), 12));
            }
            AppChoice app = getItem(position);
            String label = app.label().replace('\n', ' ').replace('\r', ' ');
            String detail = app.packageName() + (app.info() == null ? " · 桌面入口不可用" : "");
            SpannableString text = new SpannableString(label + "\n" + detail);
            int detailStart = label.length() + 1;
            text.setSpan(new RelativeSizeSpan(.82f), detailStart, text.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new ForegroundColorSpan(UiKit.MUTED), detailStart, text.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            row.setText(text);
            PackageManager manager = getPackageManager();
            Drawable icon = app.info() == null ? manager.getDefaultActivityIcon() : app.info().loadIcon(manager);
            int iconSize = UiKit.dp(row.getContext(), 32);
            icon.setBounds(0, 0, iconSize, iconSize);
            row.setCompoundDrawablesRelative(icon, null, null, null);
            row.setChecked(checked.contains(app.packageName()));
            return row;
        }
    }
}
