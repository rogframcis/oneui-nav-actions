package io.github.vtop.navactions;

import android.os.Handler;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class NavBarHook implements IXposedHookLoadPackage {

    private static final String TAG = "OneUINavActions";
    private static final String SYSTEMUI_PKG = "com.android.systemui";

    private static final String[] KEY_BUTTON_CLASSES = {
        "com.android.systemui.navigationbar.views.buttons.KeyButtonView",
        "com.android.systemui.navigationbar.buttons.KeyButtonView"
    };

    private static final String[] NAV_BAR_CLASSES = {
        "com.android.systemui.navigationbar.views.NavigationBar",
        "com.android.systemui.navigationbar.NavigationBar"
    };

    private static final class ButtonState {
        float downX;
        float downY;
        boolean triggered;
        Runnable pending;
    }

    // Accessed only on SystemUI main thread inside View.onTouchEvent.
    private static final WeakHashMap<View, ButtonState> STATES = new WeakHashMap<>();

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!SYSTEMUI_PKG.equals(lpparam.packageName)) return;
        if (lpparam.processName != null && !SYSTEMUI_PKG.equals(lpparam.processName)) return;

        Class<?> keyBtnCls = findFirstClass(lpparam.classLoader, KEY_BUTTON_CLASSES);
        if (keyBtnCls == null) {
            XposedBridge.log(TAG + ": KeyButtonView not found");
            return;
        }
        hookKeyButtonView(keyBtnCls);

        Class<?> navBarCls = findFirstClass(lpparam.classLoader, NAV_BAR_CLASSES);
        if (navBarCls != null) {
            hookNavigationBar(navBarCls);
        }

        XposedBridge.log(TAG + ": hooked " + keyBtnCls.getName()
            + (navBarCls != null ? (" + " + navBarCls.getName()) : ""));
    }

    private static void hookKeyButtonView(Class<?> keyBtnCls) {
        XposedHelpers.findAndHookMethod(keyBtnCls, "onTouchEvent", MotionEvent.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                View view = (View) param.thisObject;
                MotionEvent ev = (MotionEvent) param.args[0];
                if (view == null || ev == null) return;

                String btn = resolveButton(view);
                if (btn == null) return;

                ButtonState st = STATES.get(view);
                int action = ev.getActionMasked();

                if (action == MotionEvent.ACTION_DOWN) {
                    if (st != null) {
                        cancelPending(view, st);
                        st.triggered = false;
                    }
                    return;
                }

                if (st == null) return;

                if (st.triggered) {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        st.triggered = false;
                        view.setPressed(false);
                    }
                    // Consume all follow-up events of an already-handled long press.
                    param.setResult(Boolean.TRUE);
                    return;
                }

                if (action == MotionEvent.ACTION_MOVE && st.pending != null) {
                    float slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop() * 2.5f;
                    if (Math.abs(ev.getX() - st.downX) > slop || Math.abs(ev.getY() - st.downY) > slop) {
                        cancelPending(view, st);
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    cancelPending(view, st);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                MotionEvent ev = (MotionEvent) param.args[0];
                if (ev == null || ev.getActionMasked() != MotionEvent.ACTION_DOWN) return;

                final View view = (View) param.thisObject;
                final String btn = resolveButton(view);
                if (btn == null) return;

                final Prefs.Config cfg = Prefs.readInHook();
                final String act = cfg.actionFor(btn);
                if (Prefs.ACTION_NONE.equals(act)) return;

                // Cancel native mCheckLongPress so it cannot race with our custom timeout.
                removeNativeLongPress(view);

                ButtonState st = STATES.get(view);
                if (st == null) {
                    st = new ButtonState();
                    STATES.put(view, st);
                }
                cancelPending(view, st);
                st.downX = ev.getX();
                st.downY = ev.getY();
                st.triggered = false;

                final ButtonState stateRef = st;
                Runnable r = () -> {
                    stateRef.pending = null;
                    if (!view.isPressed()) return;
                    if (getBooleanField(view, "mGestureAborted")) return;

                    stateRef.triggered = true;
                    removeNativeLongPress(view);
                    setBooleanField(view, "mLongClicked", true);
                    setBooleanField(view, "mGestureAborted", true);
                    view.setPressed(false);

                    // Cancel the pending ACTION_DOWN key event (including One UI predictive back).
                    int code = getIntField(view, "mCode");
                    if (code != 0) {
                        try {
                            XposedHelpers.callMethod(view, "sendEvent", KeyEvent.ACTION_UP, KeyEvent.FLAG_CANCELED);
                        } catch (Throwable ignored) {}
                    }

                    if (cfg.haptic) {
                        try {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        } catch (Throwable ignored) {}
                    }

                    ActionExecutor.execute(view.getContext(), act, cfg.appFor(btn), cfg);
                };
                st.pending = r;
                view.postDelayed(r, cfg.longPressMs);
            }
        });
    }

    private static void hookNavigationBar(Class<?> navBarCls) {
        // Suppress Samsung Circle-to-Search / Assist long-press ONLY when Home has a custom action.
        try {
            XposedHelpers.findAndHookMethod(navBarCls, "onHomeLongClick", View.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Prefs.Config cfg = Prefs.readInHook();
                    if (!Prefs.ACTION_NONE.equals(cfg.homeAction)) {
                        param.setResult(Boolean.TRUE);
                    }
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(navBarCls, "onHomeTouch", View.class, MotionEvent.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    MotionEvent ev = (MotionEvent) param.args[1];
                    if (ev == null || ev.getActionMasked() != MotionEvent.ACTION_DOWN) return;
                    Prefs.Config cfg = Prefs.readInHook();
                    if (Prefs.ACTION_NONE.equals(cfg.homeAction)) return;
                    try {
                        Handler h = (Handler) XposedHelpers.getObjectField(param.thisObject, "mHandler");
                        Runnable varLong = (Runnable) XposedHelpers.getObjectField(
                            param.thisObject, "mOnVariableDurationHomeLongClick");
                        if (h != null && varLong != null) {
                            h.removeCallbacks(varLong);
                        }
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(navBarCls, "onLongPressNavigationButtons", View.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    View v = (View) param.args[0];
                    String btn = resolveButton(v);
                    if (btn == null) return;
                    Prefs.Config cfg = Prefs.readInHook();
                    if (!Prefs.ACTION_NONE.equals(cfg.actionFor(btn))) {
                        param.setResult(Boolean.TRUE);
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private static String resolveButton(View view) {
        if (view == null) return null;
        int code = getIntField(view, "mCode");
        if (code == KeyEvent.KEYCODE_BACK) return Prefs.BTN_BACK;
        if (code == KeyEvent.KEYCODE_HOME) return Prefs.BTN_HOME;
        if (code == KeyEvent.KEYCODE_APP_SWITCH) return Prefs.BTN_RECENTS;

        int id = view.getId();
        if (id != View.NO_ID) {
            try {
                String name = view.getResources().getResourceEntryName(id);
                if ("back".equals(name)) return Prefs.BTN_BACK;
                if ("home".equals(name)) return Prefs.BTN_HOME;
                if ("recent_apps".equals(name)) return Prefs.BTN_RECENTS;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static void removeNativeLongPress(View view) {
        try {
            Object cb = XposedHelpers.getObjectField(view, "mCheckLongPress");
            if (cb instanceof Runnable) {
                view.removeCallbacks((Runnable) cb);
            }
        } catch (Throwable ignored) {}
    }

    private static void cancelPending(View view, ButtonState st) {
        if (st.pending != null) {
            view.removeCallbacks(st.pending);
            st.pending = null;
        }
    }

    private static int getIntField(Object obj, String field) {
        try {
            return XposedHelpers.getIntField(obj, field);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean getBooleanField(Object obj, String field) {
        try {
            return XposedHelpers.getBooleanField(obj, field);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void setBooleanField(Object obj, String field, boolean value) {
        try {
            XposedHelpers.setBooleanField(obj, field, value);
        } catch (Throwable ignored) {}
    }

    private static Class<?> findFirstClass(ClassLoader cl, String[] names) {
        for (String name : names) {
            try {
                return Class.forName(name, false, cl);
            } catch (Throwable ignored) {}
        }
        return null;
    }
}
