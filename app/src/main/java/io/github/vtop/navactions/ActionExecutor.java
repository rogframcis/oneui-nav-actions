package io.github.vtop.navactions;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import de.robv.android.xposed.XposedBridge;

public final class ActionExecutor {

    private static final String TAG = "OneUINavActions";

    // Zero idle threads: worker spawns on demand and exits after 15s idle.
    private static final ThreadPoolExecutor WORKER;
    static {
        WORKER = new ThreadPoolExecutor(
            0, 1, 15L, TimeUnit.SECONDS, new LinkedBlockingQueue<>()
        );
        WORKER.allowCoreThreadTimeOut(true);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Toast sLastToast;

    // Never force-stop even when explicitly requested on foreground.
    private static final Set<String> FG_CRITICAL_PROTECTED = new HashSet<>(Arrays.asList(
        "android",
        "com.android.systemui",
        "com.google.android.systemui",
        "com.android.phone",
        "com.sec.android.app.launcher",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher"
    ));

    // Additional system/root-essential packages skipped during background cleanup.
    private static final Set<String> BG_EXTRA_PROTECTED = new HashSet<>(Arrays.asList(
        "com.android.bluetooth",
        "com.android.nfc",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        Prefs.MODULE_PACKAGE,
        "me.weishu.kernelsu",
        "org.frknkrc44.hma_oss",
        "io.github.xiaotong6666.fusehide"
    ));

    private static volatile boolean sTorchOn = false;
    private static volatile boolean sTorchCallbackRegistered = false;

    public static void execute(final Context ctx, final String action, final String targetApp, final Prefs.Config cfg) {
        if (ctx == null || action == null || Prefs.ACTION_NONE.equals(action)) return;
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        WORKER.execute(() -> {
            try {
                switch (action) {
                    case Prefs.ACTION_FORCE_STOP:
                        forceStopForeground(appCtx, cfg);
                        break;
                    case Prefs.ACTION_CLEAN_BG:
                        cleanBackground(appCtx, cfg);
                        break;
                    case Prefs.ACTION_LAUNCH_APP:
                        launchApp(appCtx, targetApp, cfg);
                        break;
                    case Prefs.ACTION_LOCK_SCREEN:
                        lockScreen(appCtx);
                        break;
                    case Prefs.ACTION_LAST_APP:
                        switchLastApp(appCtx, cfg);
                        break;
                    case Prefs.ACTION_TOGGLE_TORCH:
                        toggleFlashlight(appCtx, cfg);
                        break;
                    case Prefs.ACTION_EXPAND_NOTIF:
                        expandNotifications(appCtx);
                        break;
                    default:
                        break;
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": action=" + action + " failed: " + t);
            }
        });
    }

    private static void forceStopForeground(Context ctx, Prefs.Config cfg) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;

        Set<String> protectedPkgs = buildCriticalProtected(ctx);
        String fgPkg = null;
        int fgTaskId = -1;

        @SuppressWarnings("deprecation")
        List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(5);
        if (tasks != null) {
            for (ActivityManager.RunningTaskInfo t : tasks) {
                ComponentName cn = t.topActivity != null ? t.topActivity : t.baseActivity;
                if (cn == null) continue;
                String pkg = cn.getPackageName();
                if (pkg == null) continue;
                if (protectedPkgs.contains(pkg)) {
                    // Foreground itself is launcher or systemui -> nothing to force stop.
                    fgPkg = null;
                    break;
                }
                fgPkg = pkg;
                fgTaskId = t.taskId;
                break;
            }
        }

        if (fgPkg == null) {
            if (cfg.showToast) toast(ctx, "当前无须强杀的前台应用");
            return;
        }

        forceStopPkg(am, fgPkg);
        if (cfg.removeRecents) {
            if (fgTaskId >= 0) {
                removeTask(fgTaskId);
            } else {
                removeRecentTaskByPkg(am, fgPkg);
            }
        }
        if (cfg.showToast) {
            toast(ctx, "已强杀：" + getAppLabel(ctx, fgPkg));
        }
    }

    private static void cleanBackground(Context ctx, Prefs.Config cfg) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        PackageManager pm = ctx.getPackageManager();
        if (am == null || pm == null) return;

        Set<String> protectedPkgs = buildBgProtected(ctx);
        if (cfg.whitelist != null) {
            protectedPkgs.addAll(cfg.whitelist);
        }

        String fgPkg = null;
        if (cfg.cleanSkipFg) {
            fgPkg = getForegroundPackage(am);
            if (fgPkg != null) protectedPkgs.add(fgPkg);
        }

        Map<String, List<Integer>> recentTaskIds = new HashMap<>();
        @SuppressWarnings("deprecation")
        List<ActivityManager.RecentTaskInfo> recents = am.getRecentTasks(50, ActivityManager.RECENT_IGNORE_UNAVAILABLE);
        if (recents != null) {
            for (ActivityManager.RecentTaskInfo rt : recents) {
                if (rt == null || rt.baseIntent == null) continue;
                ComponentName cn = rt.baseIntent.getComponent();
                String pkg = cn != null ? cn.getPackageName() : rt.baseIntent.getPackage();
                if (pkg == null || protectedPkgs.contains(pkg)) continue;
                if (rt.baseIntent.hasCategory(Intent.CATEGORY_HOME)) continue;
                int tid = rt.persistentId >= 0 ? rt.persistentId : rt.id;
                List<Integer> ids = recentTaskIds.get(pkg);
                if (ids == null) {
                    ids = new java.util.ArrayList<>(2);
                    recentTaskIds.put(pkg, ids);
                }
                if (tid >= 0) ids.add(tid);
            }
        }

        Set<String> targets = new HashSet<>(recentTaskIds.keySet());

        List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
        if (procs != null) {
            for (ActivityManager.RunningAppProcessInfo p : procs) {
                if (p == null || p.pkgList == null) continue;
                for (String pkg : p.pkgList) {
                    if (pkg == null || protectedPkgs.contains(pkg) || targets.contains(pkg)) continue;
                    if (isUserThirdPartyApp(pm, pkg)) {
                        targets.add(pkg);
                    }
                }
            }
        }

        int killed = 0;
        for (String pkg : targets) {
            if (forceStopPkg(am, pkg)) {
                killed++;
            }
            if (cfg.removeRecents) {
                List<Integer> tids = recentTaskIds.get(pkg);
                if (tids != null) {
                    for (int tid : tids) {
                        removeTask(tid);
                    }
                }
            }
        }

        if (cfg.showToast) {
            toast(ctx, killed > 0 ? ("已强制清理 " + killed + " 个后台应用") : "后台已清理干净");
        }
    }

    private static void launchApp(Context ctx, String pkg, Prefs.Config cfg) {
        if (pkg == null || pkg.isEmpty()) {
            if (cfg.showToast) toast(ctx, "请先在设置中选择要打开的应用");
            return;
        }
        PackageManager pm = ctx.getPackageManager();
        Intent intent = pm.getLaunchIntentForPackage(pkg);
        if (intent == null) {
            if (cfg.showToast) toast(ctx, "无法启动应用：" + pkg);
            return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            Method m = Context.class.getMethod("startActivityAsUser", Intent.class, UserHandle.class);
            UserHandle current = (UserHandle) UserHandle.class.getField("CURRENT").get(null);
            m.invoke(ctx, intent, current);
        } catch (Throwable t) {
            ctx.startActivity(intent);
        }
    }

    private static void lockScreen(Context ctx) {
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        if (pm == null) return;
        long now = SystemClock.uptimeMillis();
        try {
            Method m = PowerManager.class.getMethod("goToSleep", long.class);
            m.invoke(pm, now);
            return;
        } catch (Throwable ignored) {}
        try {
            Method m = PowerManager.class.getMethod("goToSleep", long.class, int.class, int.class);
            m.invoke(pm, now, 0, 0);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": goToSleep failed: " + t);
        }
    }

    private static void switchLastApp(Context ctx, Prefs.Config cfg) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        Set<String> core = buildCriticalProtected(ctx);
        String fg = getForegroundPackage(am);
        @SuppressWarnings("deprecation")
        List<ActivityManager.RecentTaskInfo> recents = am.getRecentTasks(12, ActivityManager.RECENT_IGNORE_UNAVAILABLE);
        if (recents == null) return;
        for (ActivityManager.RecentTaskInfo rt : recents) {
            if (rt == null || rt.baseIntent == null) continue;
            if (rt.baseIntent.hasCategory(Intent.CATEGORY_HOME)) continue;
            ComponentName cn = rt.baseIntent.getComponent();
            String pkg = cn != null ? cn.getPackageName() : rt.baseIntent.getPackage();
            if (pkg == null || pkg.equals(fg) || core.contains(pkg)) continue;
            int tid = rt.persistentId >= 0 ? rt.persistentId : rt.id;
            if (tid >= 0) {
                try {
                    am.moveTaskToFront(tid, 0);
                    return;
                } catch (Throwable ignored) {}
            }
            launchApp(ctx, pkg, cfg);
            return;
        }
        if (cfg.showToast) toast(ctx, "没有可切换的上一个应用");
    }

    private static void toggleFlashlight(Context ctx, Prefs.Config cfg) {
        CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
        if (cm == null) return;
        try {
            String targetId = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Boolean hasFlash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(hasFlash) && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    targetId = id;
                    break;
                }
            }
            if (targetId == null) return;
            if (!sTorchCallbackRegistered) {
                sTorchCallbackRegistered = true;
                final String camId = targetId;
                cm.registerTorchCallback(new CameraManager.TorchCallback() {
                    @Override
                    public void onTorchModeChanged(String cameraId, boolean enabled) {
                        if (camId.equals(cameraId)) sTorchOn = enabled;
                    }
                }, MAIN);
            }
            boolean next = !sTorchOn;
            cm.setTorchMode(targetId, next);
            sTorchOn = next;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": toggleFlashlight failed: " + t);
        }
    }

    private static void expandNotifications(Context ctx) {
        MAIN.post(() -> {
            try {
                Object sbm = ctx.getSystemService("statusbar");
                if (sbm != null) {
                    sbm.getClass().getMethod("expandNotificationsPanel").invoke(sbm);
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": expandNotifications failed: " + t);
            }
        });
    }

    private static boolean forceStopPkg(ActivityManager am, String pkg) {
        boolean ok = false;
        try {
            Method m = ActivityManager.class.getMethod("forceStopPackage", String.class);
            m.invoke(am, pkg);
            ok = true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": forceStopPackage(" + pkg + ") failed: " + t);
        }
        try {
            am.killBackgroundProcesses(pkg);
        } catch (Throwable ignored) {}
        return ok;
    }

    private static boolean removeTask(int taskId) {
        if (taskId < 0) return false;
        try {
            Class<?> atm = Class.forName("android.app.ActivityTaskManager");
            Object svc = atm.getMethod("getService").invoke(null);
            if (svc != null) {
                svc.getClass().getMethod("removeTask", int.class).invoke(svc, taskId);
                return true;
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": removeTask(" + taskId + ") failed: " + t);
        }
        return false;
    }

    private static void removeRecentTaskByPkg(ActivityManager am, String pkg) {
        try {
            @SuppressWarnings("deprecation")
            List<ActivityManager.RecentTaskInfo> recents = am.getRecentTasks(20, 0);
            if (recents == null) return;
            for (ActivityManager.RecentTaskInfo rt : recents) {
                if (rt == null || rt.baseIntent == null) continue;
                ComponentName cn = rt.baseIntent.getComponent();
                String p = cn != null ? cn.getPackageName() : rt.baseIntent.getPackage();
                if (pkg.equals(p)) {
                    int tid = rt.persistentId >= 0 ? rt.persistentId : rt.id;
                    removeTask(tid);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static String getForegroundPackage(ActivityManager am) {
        try {
            @SuppressWarnings("deprecation")
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(2);
            if (tasks != null && !tasks.isEmpty()) {
                ComponentName cn = tasks.get(0).topActivity != null
                    ? tasks.get(0).topActivity : tasks.get(0).baseActivity;
                if (cn != null) return cn.getPackageName();
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Set<String> buildCriticalProtected(Context ctx) {
        Set<String> set = new HashSet<>(FG_CRITICAL_PROTECTED);
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                set.add(ri.activityInfo.packageName);
            }
        } catch (Throwable ignored) {}
        try {
            String ime = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime != null && ime.contains("/")) {
                set.add(ime.substring(0, ime.indexOf('/')));
            }
        } catch (Throwable ignored) {}
        return set;
    }

    private static Set<String> buildBgProtected(Context ctx) {
        Set<String> set = buildCriticalProtected(ctx);
        set.addAll(BG_EXTRA_PROTECTED);
        return set;
    }

    private static boolean isUserThirdPartyApp(PackageManager pm, String pkg) {
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String getAppLabel(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            if (cs != null && cs.length() > 0) return cs.toString();
        } catch (Throwable ignored) {}
        return pkg;
    }

    private static void toast(final Context ctx, final String msg) {
        MAIN.post(() -> {
            try {
                if (sLastToast != null) sLastToast.cancel();
                sLastToast = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT);
                sLastToast.show();
            } catch (Throwable ignored) {}
        });
    }

    private ActionExecutor() {}
}
