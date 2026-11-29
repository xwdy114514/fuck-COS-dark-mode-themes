package xwdy.deepseek.test;

import android.content.Context;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 0.5.9-beta24：深色适配已临时从主程序移除（原实现完整备份在
 * 备份/深色适配-20261129，含 Hook.java / SettingsDark.java / MainActivity.java）。
 *
 * 现在模块只负责「第三方主题常驻」：主题商店的按钮层 + 试用层。
 * 深色适配（背景注入、资源蒙层、设置页背景、SystemUI 配色）待重构后另起模块。
 */
public class Hook implements IXposedHookLoadPackage, IXposedHookZygoteInit {

    private static void log(String s) {
        XposedBridge.log("CosNightTheme: " + s);
    }

    @Override
    public void initZygote(IXposedHookZygoteInit.StartupParam param) {
        log("MCTGA loaded");
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        // 只有主题商店需要 hook；其它包一律不注入。
        if ("com.heytap.themestore".equals(lp.packageName)) {
            hookThemeStore(lp.classLoader);
        }
    }

    // ===== 主题商店：按钮层 + 试用层 =====
    private static volatile boolean storeHooked;

    private static void hookThemeStore(ClassLoader cl) {
        if (storeHooked) {
            return;
        }
        storeHooked = true;
        // 1) 按钮层：isCanFreeApply（FreeMoe 的 theme_crack 等效物）
        boolean a1 = false;
        for (String cls : new String[]{"ep.e", "vo.e"}) {
            try {
                Class<?> core = XposedHelpers.findClass(cls, cl);
                XposedBridge.hookAllMethods(core, "A1", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        p.setResult(Boolean.TRUE);
                    }
                });
                log("store: hooked " + cls + "#A1 -> true");
                a1 = true;
                break;
            } catch (Throwable ignored) {
            }
        }
        if (!a1) {
            log("store: isCanFreeApply A1 not found (ep.e/vo.e)");
        }
        // 2) 点应用不走试用
        try {
            Class<?> ap = XposedHelpers.findClass("com.nearme.themespace.base.apply.model.a", cl);
            XposedBridge.hookAllMethods(ap, "q", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    p.setResult(Boolean.FALSE);
                }
            });
            XposedBridge.hookAllMethods(ap, "f", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (p.args != null && p.args.length > 0 && "key_is_trial".equals(p.args[0])) {
                        p.setResult(Boolean.FALSE);
                    }
                }
            });
            log("store: hooked key_is_trial=false");
        } catch (Throwable t) {
            log("store: key_is_trial skip " + t);
        }
        // 3) 不设试用闹钟 / 不做到期恢复
        skipAllMethods(cl, "com.nearme.themespace.trial.t", "p", "store: skip trial alarm");
        skipAllMethods(cl, "com.nearme.themespace.trial.o", "q", "store: skip expire q");
        skipAllMethods(cl, "com.nearme.themespace.trial.o", "r", "store: skip expire r");
        // 4) 到期广播兜底
        try {
            Class<?> recv = XposedHelpers.findClass("com.nearme.themespace.trial.ThemeTrialExpireReceiver", cl);
            XposedHelpers.findAndHookMethod(recv, "onReceive", Context.class, android.content.Intent.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    android.content.Intent it = (android.content.Intent) p.args[1];
                    String action = it == null ? null : it.getAction();
                    if (action != null && action.contains("_TRIAL_EXPIRE")) {
                        p.setResult(null);
                    }
                }
            });
            log("store: hooked trial receiver");
        } catch (Throwable t) {
            log("store: receiver skip " + t);
        }
    }

    private static void skipAllMethods(ClassLoader cl, String clsName, String method, String tag) {
        try {
            Class<?> cls = XposedHelpers.findClass(clsName, cl);
            XposedBridge.hookAllMethods(cls, method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    p.setResult(null);
                }
            });
            log(tag);
        } catch (Throwable t) {
            log(tag + " skip " + t);
        }
    }
}
