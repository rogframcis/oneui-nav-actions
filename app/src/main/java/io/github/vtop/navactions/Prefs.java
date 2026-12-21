package io.github.vtop.navactions;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

public final class Prefs {

    public static final String MODULE_PACKAGE = "io.github.vtop.navactions";
    public static final String PREFS_NAME = "nav_actions";

    public static final String BTN_BACK = "back";
    public static final String BTN_HOME = "home";
    public static final String BTN_RECENTS = "recents";

    public static final String ACTION_NONE = "none";
    public static final String ACTION_FORCE_STOP = "force_stop";
    public static final String ACTION_CLEAN_BG = "clean_bg";
    public static final String ACTION_LAUNCH_APP = "launch_app";
    public static final String ACTION_LOCK_SCREEN = "lock_screen";
    public static final String ACTION_LAST_APP = "last_app";
    public static final String ACTION_TOGGLE_TORCH = "toggle_torch";
    public static final String ACTION_EXPAND_NOTIF = "expand_notif";

    public static final String[] ACTION_VALUES = {
        ACTION_NONE,
        ACTION_FORCE_STOP,
        ACTION_CLEAN_BG,
        ACTION_LAUNCH_APP,
        ACTION_LOCK_SCREEN,
        ACTION_LAST_APP,
        ACTION_TOGGLE_TORCH,
        ACTION_EXPAND_NOTIF
    };

    public static final String[] ACTION_LABELS = {
        "系统默认（不拦截）",
        "强制停止当前前台应用",
        "一键强制清理后台应用",
        "打开指定应用…",
        "一键锁屏",
        "切换上一个应用",
        "开关手电筒",
        "展开通知栏"
    };

    public static final String KEY_BACK_ACTION = "action_back";
    public static final String KEY_BACK_APP = "app_back";
    public static final String KEY_HOME_ACTION = "action_home";
    public static final String KEY_HOME_APP = "app_home";
    public static final String KEY_RECENTS_ACTION = "action_recents";
    public static final String KEY_RECENTS_APP = "app_recents";

    public static final String KEY_LONG_PRESS_MS = "long_press_ms";
    public static final String KEY_HAPTIC = "haptic";
    public static final String KEY_SHOW_TOAST = "show_toast";
    public static final String KEY_REMOVE_RECENTS = "remove_recents";
    public static final String KEY_CLEAN_SKIP_FG = "clean_skip_fg";
    public static final String KEY_WHITELIST = "clean_whitelist";

    public static final String DEFAULT_BACK_ACTION = ACTION_FORCE_STOP;
    public static final String DEFAULT_HOME_ACTION = ACTION_NONE;
    public static final String DEFAULT_RECENTS_ACTION = ACTION_CLEAN_BG;
    public static final int DEFAULT_LONG_PRESS_MS = 400;

    public static final Set<String> DEFAULT_WHITELIST = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "com.follow.clash",
        "com.github.metacubex.clash.meta",
        "com.tencent.mm",
        "com.tencent.mobileqq",
        "com.samsung.android.app.watchmanager"
    )));

    public static String actionKey(String btn) {
        if (BTN_BACK.equals(btn)) return KEY_BACK_ACTION;
        if (BTN_HOME.equals(btn)) return KEY_HOME_ACTION;
        return KEY_RECENTS_ACTION;
    }

    public static String appKey(String btn) {
        if (BTN_BACK.equals(btn)) return KEY_BACK_APP;
        if (BTN_HOME.equals(btn)) return KEY_HOME_APP;
        return KEY_RECENTS_APP;
    }

    public static String defaultAction(String btn) {
        if (BTN_BACK.equals(btn)) return DEFAULT_BACK_ACTION;
        if (BTN_HOME.equals(btn)) return DEFAULT_HOME_ACTION;
        return DEFAULT_RECENTS_ACTION;
    }

    public static String labelForAction(String action) {
        for (int i = 0; i < ACTION_VALUES.length; i++) {
            if (ACTION_VALUES[i].equals(action)) return ACTION_LABELS[i];
        }
        return ACTION_LABELS[0];
    }

    public static final class Config {
        public final String backAction;
        public final String backApp;
        public final String homeAction;
        public final String homeApp;
        public final String recentsAction;
        public final String recentsApp;
        public final int longPressMs;
        public final boolean haptic;
        public final boolean showToast;
        public final boolean removeRecents;
        public final boolean cleanSkipFg;
        public final Set<String> whitelist;

        Config(String backAction, String backApp,
               String homeAction, String homeApp,
               String recentsAction, String recentsApp,
               int longPressMs, boolean haptic, boolean showToast,
               boolean removeRecents, boolean cleanSkipFg, Set<String> whitelist) {
            this.backAction = backAction;
            this.backApp = backApp;
            this.homeAction = homeAction;
            this.homeApp = homeApp;
            this.recentsAction = recentsAction;
            this.recentsApp = recentsApp;
            this.longPressMs = Math.max(200, Math.min(1200, longPressMs));
            this.haptic = haptic;
            this.showToast = showToast;
            this.removeRecents = removeRecents;
            this.cleanSkipFg = cleanSkipFg;
            this.whitelist = whitelist;
        }

        public String actionFor(String btn) {
            if (BTN_BACK.equals(btn)) return backAction;
            if (BTN_HOME.equals(btn)) return homeAction;
            if (BTN_RECENTS.equals(btn)) return recentsAction;
            return ACTION_NONE;
        }

        public String appFor(String btn) {
            if (BTN_BACK.equals(btn)) return backApp;
            if (BTN_HOME.equals(btn)) return homeApp;
            if (BTN_RECENTS.equals(btn)) return recentsApp;
            return "";
        }

        public static Config defaults() {
            return new Config(
                DEFAULT_BACK_ACTION, "",
                DEFAULT_HOME_ACTION, "",
                DEFAULT_RECENTS_ACTION, "",
                DEFAULT_LONG_PRESS_MS, true, true, true, true,
                new HashSet<>(DEFAULT_WHITELIST)
            );
        }

        public static Config from(SharedPreferences sp) {
            Set<String> wl = sp.getStringSet(KEY_WHITELIST, null);
            Set<String> wlCopy = (wl != null) ? new HashSet<>(wl) : new HashSet<>(DEFAULT_WHITELIST);
            return new Config(
                sp.getString(KEY_BACK_ACTION, DEFAULT_BACK_ACTION),
                sp.getString(KEY_BACK_APP, ""),
                sp.getString(KEY_HOME_ACTION, DEFAULT_HOME_ACTION),
                sp.getString(KEY_HOME_APP, ""),
                sp.getString(KEY_RECENTS_ACTION, DEFAULT_RECENTS_ACTION),
                sp.getString(KEY_RECENTS_APP, ""),
                sp.getInt(KEY_LONG_PRESS_MS, DEFAULT_LONG_PRESS_MS),
                sp.getBoolean(KEY_HAPTIC, true),
                sp.getBoolean(KEY_SHOW_TOAST, true),
                sp.getBoolean(KEY_REMOVE_RECENTS, true),
                sp.getBoolean(KEY_CLEAN_SKIP_FG, true),
                wlCopy
            );
        }
    }

    private static volatile XSharedPreferences sXPrefs;
    private static volatile Config sCached = Config.defaults();

    public static Config readInHook() {
        try {
            XSharedPreferences xp = sXPrefs;
            if (xp == null) {
                xp = new XSharedPreferences(MODULE_PACKAGE, PREFS_NAME);
                sXPrefs = xp;
                File f = xp.getFile();
                boolean readable = f != null && f.canRead();
                if (readable) {
                    xp.reload();
                    sCached = Config.from(xp);
                }
                XposedBridge.log("OneUINavActions: prefs=" + (f != null ? f.getAbsolutePath() : "null")
                    + " canRead=" + readable
                    + " back=" + sCached.backAction
                    + " home=" + sCached.homeAction
                    + " recents=" + sCached.recentsAction);
                return sCached;
            }
            if (xp.hasFileChanged()) {
                xp.reload();
                if (xp.getFile() != null && xp.getFile().canRead()) {
                    sCached = Config.from(xp);
                }
            }
        } catch (Throwable ignored) {
        }
        return sCached;
    }

    public static final class PrefsHandle {
        public final SharedPreferences sp;
        public final boolean active;
        public final boolean needsChmod;
        public final File prefsFile;

        PrefsHandle(SharedPreferences sp, boolean active, boolean needsChmod, File prefsFile) {
            this.sp = sp;
            this.active = active;
            this.needsChmod = needsChmod;
            this.prefsFile = prefsFile;
        }

        public void save(SharedPreferences.Editor editor) {
            if (!needsChmod) {
                editor.apply();
            } else {
                editor.commit();
                ensureReadable();
            }
        }

        public void ensureReadable() {
            if (prefsFile == null) return;
            try {
                if (prefsFile.exists()) {
                    prefsFile.setReadable(true, false);
                }
                File parent = prefsFile.getParentFile();
                if (parent != null && parent.exists()) {
                    parent.setReadable(true, false);
                    parent.setExecutable(true, false);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    @SuppressWarnings("deprecation")
    public static PrefsHandle openWritable(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
            File f = resolvePrefsFile(ctx, sp);
            return new PrefsHandle(sp, true, false, f);
        } catch (SecurityException e) {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            File f = resolvePrefsFile(ctx, sp);
            boolean redirected = (f != null && f.getAbsolutePath().startsWith("/data/misc/"));
            return new PrefsHandle(sp, redirected, redirected, f);
        }
    }

    private static File resolvePrefsFile(Context ctx, SharedPreferences sp) {
        if (sp != null) {
            try {
                Field f = sp.getClass().getDeclaredField("mFile");
                f.setAccessible(true);
                Object val = f.get(sp);
                if (val instanceof File) return (File) val;
            } catch (Throwable ignored) {
            }
        }
        Context base = ctx;
        while (base instanceof ContextWrapper) {
            Context next = ((ContextWrapper) base).getBaseContext();
            if (next == null || next == base) break;
            base = next;
        }
        if (base != null) {
            try {
                Method m = base.getClass().getDeclaredMethod("getSharedPreferencesPath", String.class);
                m.setAccessible(true);
                Object val = m.invoke(base, PREFS_NAME);
                if (val instanceof File) return (File) val;
            } catch (Throwable ignored) {
            }
            try {
                Method m = base.getClass().getDeclaredMethod("getPreferencesDir");
                m.setAccessible(true);
                Object val = m.invoke(base);
                if (val instanceof File) return new File((File) val, PREFS_NAME + ".xml");
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private Prefs() {}
}
