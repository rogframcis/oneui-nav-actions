package io.github.vtop.navactions;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class MainActivity extends Activity {

    private Prefs.PrefsHandle mHandle;
    private SharedPreferences mPrefs;
    private boolean mActive;
    private boolean mDark;
    private boolean mBinding;

    private TextView mBackSummary;
    private TextView mHomeSummary;
    private TextView mRecentsSummary;
    private TextView mWhitelistSummary;
    private TextView mDurationLabel;
    private SeekBar mDurationBar;
    private Switch mSwHaptic;
    private Switch mSwToast;
    private Switch mSwRemoveRecents;
    private Switch mSwSkipFg;

    private List<AppEntry> mLaunchableApps;
    private final Map<String, String> mLabelCache = new HashMap<>();

    private static final class AppEntry {
        final String pkg;
        final String label;
        AppEntry(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        mDark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;

        mHandle = Prefs.openWritable(this);
        mPrefs = mHandle.sp;
        mActive = mHandle.active;

        // Ensure defaults exist on disk and are world-readable so XSharedPreferences reads cleanly immediately.
        if (!mPrefs.contains(Prefs.KEY_BACK_ACTION)) {
            writeDefaults();
        } else {
            mHandle.ensureReadable();
        }

        buildUi();
        refreshViews();
    }

    private void buildUi() {
        int bgColor = mDark ? 0xFF000000 : 0xFFF4F5F7;
        int cardBg = mDark ? 0xFF17171A : 0xFFFFFFFF;
        int titleColor = mDark ? 0xFFF2F2F7 : 0xFF111111;
        int subColor = mDark ? 0xFF9E9EA8 : 0xFF666670;
        int dividerColor = mDark ? 0xFF28282E : 0xFFEAEAEF;

        Window win = getWindow();
        win.setDecorFitsSystemWindows(false);
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bgColor);
        scroll.setFillViewport(true);

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        final int pad = dp(16);
        root.setPadding(pad, dp(16), pad, dp(28));
        scroll.addView(root);

        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets ins = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            root.setPadding(pad + ins.left, dp(12) + ins.top, pad + ins.right, dp(28) + ins.bottom);
            return insets;
        });

        // Clean One UI-style header
        TextView header = new TextView(this);
        header.setText("导航键动作");
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setTextColor(titleColor);
        header.setPadding(dp(4), dp(4), dp(4), dp(14));
        root.addView(header);

        // Status banner
        LinearLayout statusCard = makeCard(mActive
            ? (mDark ? 0xFF102A1C : 0xFFE7F6EC)
            : (mDark ? 0xFF2E1E10 : 0xFFFFF3E0));
        TextView statusTitle = new TextView(this);
        statusTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        statusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        statusTitle.setTextColor(mActive
            ? (mDark ? 0xFF5CE08A : 0xFF137333)
            : (mDark ? 0xFFFFB74D : 0xFFB25E00));
        statusTitle.setText(mActive
            ? "● LSPosed 模块已激活（修改实时生效，无需重启）"
            : "○ 未检测到 LSPosed 激活");
        statusCard.addView(statusTitle);

        TextView statusSub = new TextView(this);
        statusSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        statusSub.setTextColor(subColor);
        statusSub.setPadding(0, dp(4), 0, 0);
        statusSub.setText(mActive
            ? "作用域：仅 com.android.systemui · 0 常驻后台进程 · 0 无障碍服务"
            : "请在 LSPosed 中启用本模块，勾选「系统界面 (com.android.systemui)」并重启系统界面。");
        statusCard.addView(statusSub);
        root.addView(statusCard, cardLp(0));

        // Section 1: Three nav keys
        root.addView(makeSectionHeader("三大金刚键长按动作", subColor));
        LinearLayout keysCard = makeCard(cardBg);
        mBackSummary = addActionRow(keysCard, "长按 返回键", titleColor, subColor, v -> showActionPicker(Prefs.BTN_BACK, "长按 返回键"));
        keysCard.addView(makeDivider(dividerColor));
        mHomeSummary = addActionRow(keysCard, "长按 主页键", titleColor, subColor, v -> showActionPicker(Prefs.BTN_HOME, "长按 主页键"));
        keysCard.addView(makeDivider(dividerColor));
        mRecentsSummary = addActionRow(keysCard, "长按 任务键", titleColor, subColor, v -> showActionPicker(Prefs.BTN_RECENTS, "长按 任务键"));
        root.addView(keysCard, cardLp(dp(6)));

        // Section 2: Clean background whitelist
        root.addView(makeSectionHeader("后台清理策略", subColor));
        LinearLayout cleanCard = makeCard(cardBg);
        mWhitelistSummary = addActionRow(cleanCard, "清理白名单（受保护不被强杀）", titleColor, subColor, v -> showWhitelistPicker());
        cleanCard.addView(makeDivider(dividerColor));
        mSwSkipFg = addSwitchRow(cleanCard, "清后台时跳过当前前台应用", "避免把正在使用的应用一起关闭", titleColor, subColor,
            (btn, checked) -> { if (!mBinding) mHandle.save(mPrefs.edit().putBoolean(Prefs.KEY_CLEAN_SKIP_FG, checked)); });
        cleanCard.addView(makeDivider(dividerColor));
        mSwRemoveRecents = addSwitchRow(cleanCard, "强杀时同步移除最近任务卡片", "强杀前台或清理后台后自动清除卡片", titleColor, subColor,
            (btn, checked) -> { if (!mBinding) mHandle.save(mPrefs.edit().putBoolean(Prefs.KEY_REMOVE_RECENTS, checked)); });
        root.addView(cleanCard, cardLp(dp(6)));

        // Section 3: Trigger feel & feedback
        root.addView(makeSectionHeader("触发手感与反馈", subColor));
        LinearLayout feelCard = makeCard(cardBg);

        LinearLayout durBox = new LinearLayout(this);
        durBox.setOrientation(LinearLayout.VERTICAL);
        durBox.setPadding(0, dp(4), 0, dp(6));
        mDurationLabel = new TextView(this);
        mDurationLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mDurationLabel.setTextColor(titleColor);
        durBox.addView(mDurationLabel);

        mDurationBar = new SeekBar(this);
        mDurationBar.setMax(11); // 250ms + progress*50ms => 250..800ms
        mDurationBar.setPadding(0, dp(8), 0, dp(2));
        mDurationBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int ms = 250 + progress * 50;
                mDurationLabel.setText("长按触发时长：" + ms + " ms");
                if (fromUser) {
                    mHandle.save(mPrefs.edit().putInt(Prefs.KEY_LONG_PRESS_MS, ms));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        durBox.addView(mDurationBar);
        feelCard.addView(durBox);

        feelCard.addView(makeDivider(dividerColor));
        mSwHaptic = addSwitchRow(feelCard, "触发震动反馈", "达到长按阈值触发动作时轻震提示", titleColor, subColor,
            (btn, checked) -> { if (!mBinding) mHandle.save(mPrefs.edit().putBoolean(Prefs.KEY_HAPTIC, checked)); });
        feelCard.addView(makeDivider(dividerColor));
        mSwToast = addSwitchRow(feelCard, "显示结果提示 (Toast)", "强杀或清后台后弹出简短提示", titleColor, subColor,
            (btn, checked) -> { if (!mBinding) mHandle.save(mPrefs.edit().putBoolean(Prefs.KEY_SHOW_TOAST, checked)); });
        root.addView(feelCard, cardLp(dp(6)));

        // Reset button
        Button resetBtn = new Button(this);
        resetBtn.setText("恢复默认配置");
        resetBtn.setAllCaps(false);
        resetBtn.setTextColor(mDark ? 0xFFFF6B6B : 0xFFD93025);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(cardBg);
        btnBg.setCornerRadius(dp(16));
        resetBtn.setBackground(btnBg);
        resetBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle("恢复默认配置")
            .setMessage("确定将三键动作、触发时长和白名单重置为默认值吗？")
            .setPositiveButton("重置", (d, w) -> {
                writeDefaults();
                refreshViews();
                Toast.makeText(this, "已恢复默认配置", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("取消", null)
            .show());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        rlp.topMargin = dp(18);
        root.addView(resetBtn, rlp);

        setContentView(scroll);
        scroll.requestApplyInsets();
        WindowInsetsController ctrl = win.getInsetsController();
        if (ctrl != null) {
            int lightFlags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            ctrl.setSystemBarsAppearance(mDark ? 0 : lightFlags, lightFlags);
        }
    }

    private void writeDefaults() {
        mHandle.save(mPrefs.edit()
            .putString(Prefs.KEY_BACK_ACTION, Prefs.DEFAULT_BACK_ACTION)
            .putString(Prefs.KEY_BACK_APP, "")
            .putString(Prefs.KEY_HOME_ACTION, Prefs.DEFAULT_HOME_ACTION)
            .putString(Prefs.KEY_HOME_APP, "")
            .putString(Prefs.KEY_RECENTS_ACTION, Prefs.DEFAULT_RECENTS_ACTION)
            .putString(Prefs.KEY_RECENTS_APP, "")
            .putInt(Prefs.KEY_LONG_PRESS_MS, Prefs.DEFAULT_LONG_PRESS_MS)
            .putBoolean(Prefs.KEY_HAPTIC, true)
            .putBoolean(Prefs.KEY_SHOW_TOAST, true)
            .putBoolean(Prefs.KEY_REMOVE_RECENTS, true)
            .putBoolean(Prefs.KEY_CLEAN_SKIP_FG, true)
            .putStringSet(Prefs.KEY_WHITELIST, new HashSet<>(Prefs.DEFAULT_WHITELIST)));
    }

    private void refreshViews() {
        mBinding = true;
        try {
            Prefs.Config cfg = Prefs.Config.from(mPrefs);
            mBackSummary.setText(describeAction(cfg.backAction, cfg.backApp));
            mHomeSummary.setText(describeAction(cfg.homeAction, cfg.homeApp));
            mRecentsSummary.setText(describeAction(cfg.recentsAction, cfg.recentsApp));
            mWhitelistSummary.setText("已保护 " + cfg.whitelist.size() + " 个应用（系统/桌面/输入法已自动保护）");

            int progress = Math.max(0, Math.min(11, (cfg.longPressMs - 250) / 50));
            mDurationBar.setProgress(progress);
            mDurationLabel.setText("长按触发时长：" + (250 + progress * 50) + " ms");

            mSwHaptic.setChecked(cfg.haptic);
            mSwToast.setChecked(cfg.showToast);
            mSwRemoveRecents.setChecked(cfg.removeRecents);
            mSwSkipFg.setChecked(cfg.cleanSkipFg);
        } finally {
            mBinding = false;
        }
    }

    private String describeAction(String action, String pkg) {
        if (Prefs.ACTION_LAUNCH_APP.equals(action)) {
            if (pkg == null || pkg.isEmpty()) return "打开指定应用（未选择）";
            return "打开应用：" + resolveLabel(pkg) + " (" + pkg + ")";
        }
        return Prefs.labelForAction(action);
    }

    private String resolveLabel(String pkg) {
        String cached = mLabelCache.get(pkg);
        if (cached != null) return cached;
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            String label = cs != null ? cs.toString() : pkg;
            mLabelCache.put(pkg, label);
            return label;
        } catch (Throwable ignored) {
            return pkg;
        }
    }

    private void showActionPicker(final String btn, final String title) {
        String cur = mPrefs.getString(Prefs.actionKey(btn), Prefs.defaultAction(btn));
        int checked = 0;
        for (int i = 0; i < Prefs.ACTION_VALUES.length; i++) {
            if (Prefs.ACTION_VALUES[i].equals(cur)) {
                checked = i;
                break;
            }
        }
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(Prefs.ACTION_LABELS, checked, (dialog, which) -> {
                String chosen = Prefs.ACTION_VALUES[which];
                dialog.dismiss();
                if (Prefs.ACTION_LAUNCH_APP.equals(chosen)) {
                    showAppPicker(btn, title);
                } else {
                    mHandle.save(mPrefs.edit().putString(Prefs.actionKey(btn), chosen));
                    refreshViews();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private void showAppPicker(final String btn, final String title) {
        ensureAppsLoaded(() -> {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(16), dp(8), dp(16), dp(8));

            EditText search = new EditText(this);
            search.setHint("搜索应用名或包名…");
            search.setSingleLine(true);
            box.addView(search);

            ListView lv = new ListView(this);
            final List<AppEntry> filtered = new ArrayList<>(mLaunchableApps);
            final ArrayAdapter<AppEntry> adapter = new ArrayAdapter<AppEntry>(this, android.R.layout.simple_list_item_2, android.R.id.text1, filtered) {
                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    View v = super.getView(position, convertView, parent);
                    AppEntry e = filtered.get(position);
                    ((TextView) v.findViewById(android.R.id.text1)).setText(e.label);
                    TextView t2 = v.findViewById(android.R.id.text2);
                    t2.setText(e.pkg);
                    t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    return v;
                }
            };
            lv.setAdapter(adapter);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(360));
            box.addView(lv, lp);

            AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(title + " → 选择应用")
                .setView(box)
                .setNegativeButton("取消", null)
                .create();

            lv.setOnItemClickListener((p, v, pos, id) -> {
                AppEntry e = filtered.get(pos);
                mHandle.save(mPrefs.edit()
                    .putString(Prefs.actionKey(btn), Prefs.ACTION_LAUNCH_APP)
                    .putString(Prefs.appKey(btn), e.pkg));
                dlg.dismiss();
                refreshViews();
            });

            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                    String q = s.toString().trim().toLowerCase(Locale.ROOT);
                    filtered.clear();
                    for (AppEntry e : mLaunchableApps) {
                        if (q.isEmpty() || e.label.toLowerCase(Locale.ROOT).contains(q)
                            || e.pkg.toLowerCase(Locale.ROOT).contains(q)) {
                            filtered.add(e);
                        }
                    }
                    adapter.notifyDataSetChanged();
                }
                @Override public void afterTextChanged(Editable s) {}
            });

            dlg.show();
        });
    }

    private void showWhitelistPicker() {
        ensureAppsLoaded(() -> {
            final Set<String> selected = new HashSet<>(Prefs.Config.from(mPrefs).whitelist);
            final List<AppEntry> sorted = new ArrayList<>(mLaunchableApps);
            Collections.sort(sorted, (a, b) -> {
                boolean sa = selected.contains(a.pkg);
                boolean sb = selected.contains(b.pkg);
                if (sa != sb) return sa ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            });

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(16), dp(8), dp(16), dp(8));

            EditText search = new EditText(this);
            search.setHint("搜索应用加入或移出白名单…");
            search.setSingleLine(true);
            box.addView(search);

            ListView lv = new ListView(this);
            final List<AppEntry> filtered = new ArrayList<>(sorted);
            final ArrayAdapter<AppEntry> adapter = new ArrayAdapter<AppEntry>(this, 0, filtered) {
                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    LinearLayout row;
                    CheckBox cb;
                    TextView t1, t2;
                    if (convertView == null) {
                        row = new LinearLayout(MainActivity.this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(dp(4), dp(8), dp(4), dp(8));
                        cb = new CheckBox(MainActivity.this);
                        cb.setFocusable(false);
                        cb.setClickable(false);
                        row.addView(cb);
                        LinearLayout col = new LinearLayout(MainActivity.this);
                        col.setOrientation(LinearLayout.VERTICAL);
                        col.setPadding(dp(8), 0, 0, 0);
                        t1 = new TextView(MainActivity.this);
                        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                        t2 = new TextView(MainActivity.this);
                        t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                        t2.setTextColor(mDark ? 0xFF9E9EA8 : 0xFF666670);
                        col.addView(t1);
                        col.addView(t2);
                        row.addView(col);
                        row.setTag(new Object[]{cb, t1, t2});
                    } else {
                        row = (LinearLayout) convertView;
                        Object[] h = (Object[]) row.getTag();
                        cb = (CheckBox) h[0];
                        t1 = (TextView) h[1];
                        t2 = (TextView) h[2];
                    }
                    AppEntry e = filtered.get(position);
                    cb.setChecked(selected.contains(e.pkg));
                    t1.setText(e.label);
                    t2.setText(e.pkg);
                    return row;
                }
            };
            lv.setAdapter(adapter);
            box.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(360)));

            lv.setOnItemClickListener((p, v, pos, id) -> {
                AppEntry e = filtered.get(pos);
                if (!selected.add(e.pkg)) selected.remove(e.pkg);
                adapter.notifyDataSetChanged();
            });

            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                    String q = s.toString().trim().toLowerCase(Locale.ROOT);
                    filtered.clear();
                    for (AppEntry e : sorted) {
                        if (q.isEmpty() || e.label.toLowerCase(Locale.ROOT).contains(q)
                            || e.pkg.toLowerCase(Locale.ROOT).contains(q)) {
                            filtered.add(e);
                        }
                    }
                    adapter.notifyDataSetChanged();
                }
                @Override public void afterTextChanged(Editable s) {}
            });

            new AlertDialog.Builder(this)
                .setTitle("清理白名单")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    mHandle.save(mPrefs.edit().putStringSet(Prefs.KEY_WHITELIST, new HashSet<>(selected)));
                    refreshViews();
                })
                .setNegativeButton("取消", null)
                .show();
        });
    }

    private void ensureAppsLoaded(final Runnable onReady) {
        if (mLaunchableApps != null) {
            onReady.run();
            return;
        }
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> ris = pm.queryIntentActivities(main, 0);
            Map<String, String> uniq = new HashMap<>();
            if (ris != null) {
                for (ResolveInfo ri : ris) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (pkg == null || uniq.containsKey(pkg)) continue;
                    CharSequence l = ri.loadLabel(pm);
                    String label = (l != null && l.length() > 0) ? l.toString() : pkg;
                    uniq.put(pkg, label);
                    mLabelCache.put(pkg, label);
                }
            }
            List<AppEntry> list = new ArrayList<>(uniq.size());
            for (Map.Entry<String, String> e : uniq.entrySet()) {
                list.add(new AppEntry(e.getKey(), e.getValue()));
            }
            Collections.sort(list, (a, b) -> a.label.compareToIgnoreCase(b.label));
            mLaunchableApps = list;
            runOnUiThread(onReady);
        }).start();
    }

    private LinearLayout makeCard(int bgColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(18));
        card.setBackground(gd);
        return card;
    }

    private LinearLayout.LayoutParams cardLp(int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        return lp;
    }

    private TextView makeSectionHeader(String text, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTextColor(color);
        tv.setPadding(dp(8), dp(16), dp(8), dp(2));
        return tv;
    }

    private View makeDivider(int color) {
        View v = new View(this);
        v.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    private TextView addActionRow(LinearLayout parent, String title, int titleColor, int subColor, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));
        row.setClickable(true);
        row.setFocusable(true);
        TypedValue out = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true);
        row.setBackgroundResource(out.resourceId);
        row.setOnClickListener(onClick);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTextColor(titleColor);
        row.addView(t);

        TextView sub = new TextView(this);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setTextColor(subColor);
        sub.setPadding(0, dp(2), 0, 0);
        row.addView(sub);

        parent.addView(row);
        return sub;
    }

    private Switch addSwitchRow(LinearLayout parent, String title, String summary, int titleColor, int subColor,
                                Switch.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = dp(12);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTextColor(titleColor);
        textCol.addView(t);

        TextView s = new TextView(this);
        s.setText(summary);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        s.setTextColor(subColor);
        s.setPadding(0, dp(2), 0, 0);
        textCol.addView(s);

        Switch sw = new Switch(this);
        sw.setOnCheckedChangeListener(listener);
        row.addView(textCol, tlp);
        row.addView(sw);
        row.setOnClickListener(v -> sw.toggle());
        parent.addView(row);
        return sw;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
