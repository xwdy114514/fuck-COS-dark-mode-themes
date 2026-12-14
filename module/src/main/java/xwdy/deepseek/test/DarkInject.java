package xwdy.deepseek.test;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;

import java.io.File;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * DarkInject 原型：把主题包里的夜间资源按资源名注入目标应用的 Resources 层。
 *
 * 不做 DecorView 贴图、不清子 View 背景；
 * 主题包 /data/theme/<pkg> 里的 res/drawable-night-* 与目标应用同名资源一一对应。
 */
public final class DarkInject implements IXposedHookLoadPackage {

    private static final String TAG = "MCTGA-Dark";
    private static final String PKG = "com.android.settings";

    private static volatile Pack sPack;
    private static File sOwnFile;
    private static long sCfgStamp = -1;
    private static final java.util.WeakHashMap<android.app.Activity, Integer> PASSES = new java.util.WeakHashMap<android.app.Activity, Integer>();

    /** 主题一变（/data/theme/config 的 mtime 变了）就把本进程里所有旧主题的缓存丢掉。 */
    private static synchronized void ensureFresh() {
        try {
            File cfg = new File("/data/theme/config");
            long t = cfg.lastModified();
            if (t == sCfgStamp) return;
            sCfgStamp = t;
            CACHE.clear();
            for (Pack p : OTHERS.values()) {
                try { if (p != null) p.zip.close(); } catch (Throwable ignored) { }
            }
            OTHERS.clear();
            Pack old = sPack;
            sPack = null;
            try { if (old != null) old.zip.close(); } catch (Throwable ignored) { }
            if (sOwnFile != null && sOwnFile.isFile() && sOwnFile.length() > 1024) {
                sPack = new Pack(sOwnFile);
            }
            log("theme changed -> reload " + (sOwnFile == null ? "-" : sOwnFile.getName()));
        } catch (Throwable t) {
            log("ensureFresh fail " + t);
        }
    }

    private static final Map<String, Drawable> CACHE = new HashMap<String, Drawable>();

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        String pkg = lp.packageName;
        File f = new File("/data/theme/" + pkg);
        if (!f.exists() || f.length() < 1024) {
            // 跨包兜底：设置子页（wirelesssettings 等）没有自己的主题包，复用设置的主题素材
            f = new File("/data/theme/com.android.settings");
        }
        if (!f.exists() || f.length() < 1024) {
            log("no theme pack for " + pkg);
            return;
        }
        log("loading pack " + f.getName() + " for " + pkg);
        try {
            sPack = new Pack(f);
            sOwnFile = f;
            sCfgStamp = new File("/data/theme/config").lastModified();
        } catch (Throwable t) {
            log("pack open fail " + t);
            return;
        }
        log("pack ready: " + f.getName() + " drawables=" + sPack.names.size());
        hookDrawables();  // 资源级兜底：夜间用主题 zip 里的 drawable-night-* 顶替
        if ("com.oplus.pantanal.ums".equals(pkg)) hookCardBg();
        hookWindowBg();   // 窗口兜底：主题 night 图贴 DecorView
        // hookThemeZip();  // 原型 B：夜间路径映射（已证实该入口不被调用）
        if ("com.android.systemui".equals(pkg)) {
            hookSystemUiDayColor(lp.classLoader);
            hookThemeZipForce(lp.classLoader);
        }
        hookForceNight();  // 仅在系统夜间时强制应用 night，解决“夜间插画 + 日间黑字”
        hookZipDiag();
        ThemeApiDump.dump(pkg);
    }

    /**
     * 强制应用以 night 配置运行：系统资源层会自然走 -night 路径，
     * 主题引擎（OplusThemeZipFile）也会收到 drawable-night-* 的请求。
     * 不改主题引擎、不改资源内容，兼容性最好。
     */
    private static int sCfgLog;

    /** 0.5.7 的做法：把 /data/theme/<pkg> 的 zip 强制挂到目标包资源上，主题的 colors.xml 才会生效（控制中心磁贴配色）。 */
    private static void hookThemeZipForce(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                    "android.content.res.OplusThemeResourcesPackage", cl, "getThemeResources",
                    "android.content.res.IResourcesImplExt", String.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                Object res = p.getResult();
                                if (res == null) return;
                                String pkg = (String) p.args[1];
                                Object newZip = XposedHelpers.callStaticMethod(
                                        XposedHelpers.findClass("android.content.res.OplusThemeZipFile", cl),
                                        "getThemeZipFile", "/data/theme/", pkg, p.args[0]);
                                if (newZip != null) {
                                    XposedHelpers.setObjectField(res, "mPackageZipFile", newZip);
                                    XposedHelpers.setBooleanField(res, "mHasValue", true);
                                    XposedHelpers.setBooleanField(res, "mHasDrawable", true);
                                    log("forced zip " + pkg);
                                }
                            } catch (Throwable t) {
                                log("force fail " + t);
                            }
                        }
                    });
            log("theme zip force hooked");
        } catch (Throwable t) {
            log("force hook fail " + t);
        }
    }

    private static int sScrimColorId = -1;
    private static int sBlurColorId = -1;
    private static int sTileBgActiveId = -1;
    private static int sBrightCheckedId = -1;
    private static int sTileIconInactiveId = -1;
    private static int sTintNormalId = -1;
    private static int sGreenTintId = -1;

    /** SystemUI 配色修正：日间修控制中心黑底；夜间修快捷开关（磁贴）配色，让它们用主题紫。 */
    private static void hookSystemUiDayColor(ClassLoader cl) {
        try {
            XC_MethodHook h = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object res = p.thisObject;
                        if (sScrimColorId == -1) {
                            sScrimColorId = idOf(res, "notification_scrim_bg_mask_color");
                            sBlurColorId = idOf(res, "notification_material_blur_bg");
                            sTileBgActiveId = idOf(res, "status_bar_qs_tile_bg_color_active");
                            sBrightCheckedId = idOf(res, "status_bar_qs_brightness_toggle_checked_bg_color");
                            sTileIconInactiveId = idOf(res, "status_bar_qs_tile_icon_color_inactive");
                            sTintNormalId = idOf(res, "couixxxTintControlNormal");
                            sGreenTintId = idOf(res, "couiGreenTintControlNormal");
                            log("sysui color ids scrim=" + sScrimColorId + " tile=" + sTileBgActiveId);
                        }
                        if (p.args == null || p.args.length == 0) return;
                        int id = ((Integer) p.args[0]).intValue();
                        if (id == 0) return;
                        if (isNight()) return;
                        if (id == sScrimColorId) {
                            p.setResult(Integer.valueOf(0x66F2F2F2));  // 半透明，让模糊底透出来
                        } else if (id == sBlurColorId) {
                            p.setResult(Integer.valueOf(0x99FFFFFF));
                        }
                    } catch (Throwable ignored) {
                    }
                }
            };
            XposedHelpers.findAndHookMethod("android.content.res.Resources", cl, "getColor", int.class, h);
            XposedHelpers.findAndHookMethod("android.content.res.Resources", cl, "getColor", int.class,
                    "android.content.res.Resources$Theme", h);
            log("sysui day color hooked");
        } catch (Throwable t) {
            log("sysui day color hook fail " + t);
        }
    }

    private static int idOf(Object res, String name) {
        try {
            return ((Integer) XposedHelpers.callMethod(res, "getIdentifier",
                    name, "color", "com.android.systemui")).intValue();
        } catch (Throwable t) {
            return 0;
        }
    }

    private static void hookForceNight() {
        try {
            // 不再 hook updateConfiguration / getConfiguration / isNightModeActive：
            // 在 getConfiguration 里调 isNight() 会递归（栈溢出，设置打不开），已删。
            try {
                XposedHelpers.findAndHookMethod(android.app.Application.class, "onCreate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        forceNight(((android.app.Application) p.thisObject).getResources());
                    }
                });
                XposedHelpers.findAndHookMethod(android.app.Activity.class, "onCreate",
                        android.os.Bundle.class, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam p) {
                                android.app.Activity act = (android.app.Activity) p.thisObject;
                                forceNight(act.getResources());
                                applyWindowBg(act);
                            }
                        });
                log("force night at create hooked");
            } catch (Throwable t) {
                log("force night at create fail " + t);
            }
            log("force night hooked");
        } catch (Throwable t) {
            log("force night fail " + t);
        }
    }

    private static int sZipLog;

    /** 诊断：夜间时主题引擎有没有被请求 drawable-night 的背景/工具栏资源。 */
    private static void hookZipDiag() {
        try {
            Class<?> zip = XposedHelpers.findClass("android.content.res.OplusThemeZipFile", null);
            XposedBridge.hookAllMethods(zip, "getInputStream", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Object[] a = p.args;
                        if (a == null) return;
                        String path = null;
                        for (int i = 0; i < a.length; i++) {
                            if (a[i] instanceof String) {
                                path = (String) a[i];
                                break;
                            }
                        }
                        if (path == null) return;
                        if (!path.contains("window_background") && !path.contains("toolbar")
                                && !path.contains("appbar") && !path.contains("statusbar")) {
                            return;
                        }
                        if (sZipLog < 40) {
                            sZipLog++;
                            log("zip req " + path);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            try {
                Class<?> tr = XposedHelpers.findClass("android.content.res.OplusThemeResources", null);
                XposedBridge.hookAllMethods(tr, "getThemeFileStream", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (sZipLog < 60) {
                            sZipLog++;
                            log("res stream args=" + java.util.Arrays.toString(p.args));
                        }
                    }
                });
                log("themeResources hooked");
            } catch (Throwable t) {
                log("themeResources hook fail " + t);
            }
            log("zip diag hooked");
        } catch (Throwable t) {
            log("zip diag fail " + t);
        }
    }

    private static void forceNight(Resources res) {
        try {
            if (res == null) return;
            if (!isNight()) return;  // 系统日间时不动，避免白字压日间插画
            android.content.res.Configuration c =
                    new android.content.res.Configuration(res.getConfiguration());
            int before = c.uiMode;
            c.uiMode = (c.uiMode & ~android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    | android.content.res.Configuration.UI_MODE_NIGHT_YES;
            res.updateConfiguration(c, res.getDisplayMetrics());
            if (sCfgLog < 10) {
                sCfgLog++;
                log("forceNight uiMode 0x" + Integer.toHexString(before)
                        + " -> 0x" + Integer.toHexString(c.uiMode));
            }
        } catch (Throwable t) {
            if (sCfgLog < 12) {
                sCfgLog++;
                log("forceNight fail " + t);
            }
        }
    }

    private static boolean isNight() {
        try {
            int m = Resources.getSystem().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return m == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 夜间路径映射：系统主题引擎按 res/drawable-xxhdpi/xxx 取资源时，
     * 如果主题包有同名 res/drawable-night-xxhdpi/xxx，就改用 night 那份。
     * 这样暗色仍然走系统主题机制，只是选 night 目录。
     */
    private static void hookThemeZip() {
        try {
            Class<?> zip = XposedHelpers.findClass("android.content.res.OplusThemeZipFile", null);
            XposedBridge.hookAllMethods(zip, "getInputStream", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (!isNight()) return;
                        Object[] a = p.args;
                        if (a == null || a.length < 2) return;
                        Object idx = a[0];
                        Object po = a[1];
                        if (!(po instanceof String)) return;
                        String path = (String) po;
                        if (!path.contains("/drawable-") || path.contains("-night")) return;
                        String np = path.replaceFirst("/(drawable)-([a-z]+dpi)/", "/$1-night-$2/");
                        if (np.equals(path)) return;
                        Object r = XposedHelpers.callMethod(p.thisObject, "getInputStream", idx, np);
                        if (r != null) {
                            p.setResult(r);
                            log("night hit " + np);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            log("theme zip hooked");
        } catch (Throwable t) {
            log("theme zip hook fail " + t);
        }
    }

    /** OPPO AI 的卡片是列表项，挂载后再按尺寸清底：只清大块卡片，不动开关/徽标。 */
    private static void hookCardBg() {
        try {
            XposedHelpers.findAndHookMethod(android.view.View.class, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    final android.view.View v = (android.view.View) p.thisObject;
                    v.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                int w = v.getWidth(), h = v.getHeight();
                                android.util.DisplayMetrics dm = v.getResources().getDisplayMetrics();
                                if (w <= 0 || h <= 0) return;
                                if (v.getClass().getSimpleName().contains("DecorView")) return;
                                if (v.getParent() == null) return;
                                if (w < dm.widthPixels * 0.8f || h < dm.density * 100) return;
                                if (v.getBackground() != null) {
                                    v.setBackground(null);
                                    logA("card clear " + v.getClass().getSimpleName() + " " + w + "x" + h);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                }
            });
            log("card bg hooked");
        } catch (Throwable t) {
            log("card bg hook fail " + t);
        }
    }

    private static void hookWindowBg() {
        int ok = 0;
        ok += hookAct("onResume");
        ok += hookAct("onPostResume");
        // performResume 在 Android 17(API 37) 已不存在，单独 try 避免把前面两个 hook 的日志和后续都打断
        ok += hookAct("performResume");
        log("window bg hooked (" + ok + ")");
    }

    /** 单独包一层：某个方法在本 ROM 不存在时只影响它自己。 */
    private static int hookAct(String name) {
        try {
            XposedHelpers.findAndHookMethod(android.app.Activity.class, name, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    applyWindowBg((android.app.Activity) p.thisObject);
                }
            });
            return 1;
        } catch (Throwable t) {
            log("hook " + name + " skip: " + t);
            return 0;
        }
    }

    /** 临时素材白名单：这些包自身的窗口图接近纯黑，先统一借设置包的 window_bg_dark（作者要求临时代用）。 */
    private static final java.util.HashSet<String> TMP_BG_PKGS = new java.util.HashSet<String>();
    static {
        TMP_BG_PKGS.add("com.coloros.filemanager");
        TMP_BG_PKGS.add("com.coloros.calendar");
        TMP_BG_PKGS.add("com.android.contacts");
        TMP_BG_PKGS.add("com.heytap.health");
    }

    /** 白名单包：优先用本包自己的 window_bg_dark_<pkg>（已塞进主题包），没有就借设置那张。 */
    /** 每个包用自己主题包里的素材：夜间 window_bg_dark_<pkg>，日间 window_bg_light_<pkg>。 */
    private static Drawable tempWindowBg(android.content.res.Resources res, String pkg) {
        boolean night = isNight();
        String key = (night ? "window_bg_dark_" : "window_bg_light_") + pkg.replace('.', '_');
        try {
            Pack own = new Pack(new File("/data/theme/" + pkg));
            java.util.Map<String, String> tbl = night ? own.names : own.dayNames;
            String e = tbl.get(key);
            if (e != null) {
                Drawable d = own.drawable(res, "wbg_own_" + (night ? "n" : "d"), e);
                if (d != null) {
                    log("own bg " + pkg + " " + e);
                    return d;
                }
            }
        } catch (Throwable ignored) {
        }
        if (!night) return null;
        try {
            Pack sp = new Pack(new File("/data/theme/com.android.settings"));
            String e = "res/drawable-night-xxhdpi/window_bg_dark_com_android_settings.png";
            log("temp bg borrow settings for " + pkg);
            return sp.drawable(res, "wbg_forced", e);
        } catch (Throwable t) {
            log("temp bg fail " + t);
            return null;
        }
    }

    private static void applyWindowBg(android.app.Activity act) {
        logA("wbg enter " + (act == null ? "null" : act.getClass().getSimpleName()) + " night=" + isNight());
        try {
            ensureFresh();
            if (act == null) return;
            Pack pack = sPack;
            if (pack == null) { logA("wbg pack null"); return; }
            android.view.Window w = act.getWindow();
            if (w == null) { logA("wbg window null"); return; }
            Drawable forced = tempWindowBg(act.getResources(), act.getPackageName());
            if (forced != null) {
                android.view.View dvf = w.getDecorView();
                clearPlainBg(dvf, 40);
                dvf.setBackground(forced);
                final android.app.Activity fa = act;
                Integer pn = PASSES.get(fa);
                final int cnt = pn == null ? 0 : pn;
                if (cnt < 2) {
                    PASSES.put(fa, cnt + 1);
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                if (!fa.isFinishing()) applyWindowBg(fa);
                            } catch (Throwable ignored) {
                            }
                        }
                    }, cnt == 0 ? 400 : 1100);
                }
                logA("wbg forced act=" + act.getClass().getSimpleName() + " pass=" + cnt);
                return;
            }
            if (!isNight()) return;
            Drawable raw = packBgRaw(act.getResources(), pack, act.getPackageName());
            if (raw != null) {
                w.getDecorView().setBackground(raw);
                clearContentIfNeeded(act);
                logA("wbg raw act=" + act.getClass().getSimpleName());
                dumpTree(act, 0);
                return;
            }
            if (!isNight()) return;
            Drawable testBg = testWindowBg(act.getResources());
            if (testBg != null) {
                w.getDecorView().setBackground(testBg);
                clearContentIfNeeded(act);
                logA("wbg test act=" + act.getClass().getSimpleName());
                dumpTree(act, 0);
                return;
            }
            if (!isNight()) return;
            Drawable named = packWindowBg(act.getResources(), pack, act.getPackageName());
            if (named != null) {
                w.getDecorView().setBackground(named);
                clearContentIfNeeded(act);
                logA("wbg theme act=" + act.getClass().getSimpleName());
                dumpTree(act, 0);
                return;
            }
            if (!isNight()) return;
            String entry = pack.firstWindowBg();
            Pack srcPack = pack;
            boolean dayFallback = false;
            if (entry == null) {
                // 临时素材：本包没有夜间窗口图时，借同一主题里设置包的 window_bg_dark（作者认可先用着）
                try {
                    Pack sp = new Pack(new File("/data/theme/com.android.settings"));
                    String e2 = "res/drawable-night-xxhdpi/window_bg_dark_com_android_settings.png";
                    if (sp.drawable(act.getResources(), "window", e2) != null) {
                        srcPack = sp;
                        entry = e2;
                    }
                } catch (Throwable ignored) {
                }
                // 还不行就借其它包的夜间窗口图（同一套主题）
                if (entry == null) {
                    Pack o = otherWithNightWindow();
                    if (o != null) {
                        srcPack = o;
                        entry = o.firstWindowBg();
                    }
                }
                // 最后退回本包日间图 + 压暗
                if (entry == null) {
                    entry = pack.firstDayWindowBg();
                    dayFallback = entry != null;
                }
            }
            if (entry == null) return;
            Drawable d = srcPack.drawable(act.getResources(), "window", entry);
            if (d == null) return;
            w.getDecorView().setBackground(d);
                clearContentIfNeeded(act);
            logA("wbg set " + entry + " act=" + act.getClass().getSimpleName());
            if (sNameLog < 90) {
                sNameLog++;
                log("window bg apply " + entry + (dayFallback ? " (day+dark)" : " (night)")
                        + " act=" + act.getClass().getSimpleName());
            }
        } catch (Throwable t) {
            if (sNameLog < 95) {
                sNameLog++;
                log("window bg fail " + t);
            }
        }
    }

    /** 夜间没有 night 素材时的兜底：日间图 + 半透明黑，压住浅色底以保住白字对比度。 */
    private static Drawable darken(Drawable base) {
        if (base == null) return null;
        try {
            android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(
                    new Drawable[]{base, new android.graphics.drawable.ColorDrawable(0xA6000000)});
            return l;
        } catch (Throwable t) {
            return base;
        }
    }

    /** 显示与亮度页的亮/暗模式预览示意图：主题通常只提供日间版。 */
    private static boolean isSketch(String n) {
        return n.contains("sketch") || n.contains("color_mode_preview")
                || n.contains("mode_preview") || n.endsWith("_preview");
    }

    private static boolean isCardBg(String n) {
        return n.contains("list_preference_bg") || n.contains("card_background")
                || n.equals("settings_card_bg_color") || n.equals("coui_color_card_background");
    }

    // ===== 跨包兜底：本包变体没有夜间图时，借用其它包的同名夜间素材（同一套主题，风格一致） =====
    private static final Map<String, Pack> OTHERS = new HashMap<String, Pack>();
    private static Pack other(String name) {
        if (OTHERS.containsKey(name)) return OTHERS.get(name);
        Pack p = null;
        try {
            File f = new File("/data/theme/" + name);
            if (f.isFile() && f.length() > 1024 && !name.startsWith("applying")) p = new Pack(f);
        } catch (Throwable ignored) {
            p = null;
        }
        OTHERS.put(name, p);
        return p;
    }

    private static Object[] nightFromOthers(String resName) {
        String[] all = new File("/data/theme").list();
        if (all == null) return null;
        for (String n : all) {
            if (n == null || n.startsWith("applying")) continue;
            Pack p = other(n);
            if (p == null || p == sPack) continue;
            String e = p.names.get(resName);
            if (e != null) return new Object[]{p, e};
        }
        return null;
    }

    private static Pack otherWithNightWindow() {
        String[] all = new File("/data/theme").list();
        if (all == null) return null;
        for (String n : all) {
            if (n == null || n.startsWith("applying")) continue;
            Pack p = other(n);
            if (p != null && p != sPack && p.firstWindowBg() != null) return p;
        }
        return null;
    }

    private static int sInjectLog;
    private static int sNameLog;

    private static void hookDrawables() {
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    ensureFresh();
                    Object r = p.getResult();
                    if (!(r instanceof Drawable)) return;
                    if (!(p.thisObject instanceof Resources)) return;
                    Resources res = (Resources) p.thisObject;
                    int id = extractId(p.args);
                    if (id == 0) return;
                    String name;
                    try {
                        name = res.getResourceEntryName(id);
                    } catch (Throwable t) {
                        return;
                    }
                    if (name == null || name.isEmpty()) return;
                    if (isNight() && isCardBg(name)) {
                        // 主题只给了浅色 list/card 底，夜间没有 night 版，补一个半透明深色
                        p.setResult(new android.graphics.drawable.ColorDrawable(0x33000000));
                        if (sNameLog < 100) {
                            sNameLog++;
                            log("card bg dark " + name);
                        }
                        return;
                    }
                    Pack pack = sPack;
                    if (pack == null) return;
                    Pack srcPack = pack;
                    String entry = pack.names.get(name);
                    boolean dayFallback = false;
                    if (entry == null && pack.isWindowBgName(name)) {
                        entry = pack.firstWindowBg();
                    }
                    if (entry == null && isNight()) {
                        Object[] hit = nightFromOthers(name);
                        if (hit != null) {
                            srcPack = (Pack) hit[0];
                            entry = (String) hit[1];
                        }
                    }
                    if (entry == null && isNight() && pack.isWindowBgName(name)) {
                        // 纯浅色主题没有夜间图：窗口背景改用日间图 + 深色蒙层
                        entry = pack.dayNames.get(name);
                        if (entry == null) entry = pack.firstDayWindowBg();
                        dayFallback = entry != null;
                    }
                    if (sNameLog < 80 && (name.contains("background") || name.contains("card")
                            || name.contains("window") || name.endsWith("_bg"))) {
                        sNameLog++;
                        log("drawable req " + name + " entry=" + (entry == null ? "-" : entry));
                    }
                    // 预览示意图（显示与亮度页的亮/暗模式卡片）：主题常只给日间版，
                    // 夜间直接用日间图会过亮刺眼，这里日间图 + 深色蒙层兜底。
                    if (entry == null && isNight() && isSketch(name)) {
                        String dayEntry = pack.dayNames.get(name);
                        boolean fb = dayEntry != null;
                        if (dayEntry == null && pack.isWindowBgName(name)) dayEntry = pack.firstDayWindowBg();
                        if (dayEntry != null) {
                            Drawable sd = pack.drawable(res, name, dayEntry);
                            if (sd != null) {
                                p.setResult(darken(sd));
                                if (sInjectLog < 40) {
                                    sInjectLog++;
                                    log("sketch dark " + name + " <- " + dayEntry);
                                }
                                return;
                            }
                        }
                    }
                    if (entry == null) return;
                    if (!isNight()) return;
                    Drawable d = srcPack.drawable(res, name, entry);
                    if (d != null) {
                        if (dayFallback) d = darken(d);
                        p.setResult(d);
                        if (sInjectLog < 40) {
                            sInjectLog++;
                            log("night inject " + name + " <- " + entry + (dayFallback ? " (day+dark)" : ""));
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        try {
            XposedBridge.hookAllMethods(Resources.class, "loadDrawable", hook);
            XposedBridge.hookAllMethods(Resources.class, "getDrawable", hook);
            XposedBridge.hookAllMethods(Resources.class, "getDrawableForDensity", hook);
            log("hooked Resources drawables");
        } catch (Throwable t) {
            log("hook fail " + t);
        }
    }

    private static int extractId(Object[] args) {
        if (args == null) return 0;
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a instanceof TypedValue) {
                int id = ((TypedValue) a).resourceId;
                if (id != 0) return id;
            } else if (a instanceof Integer) {
                int v = ((Integer) a).intValue();
                if (v != 0) return v;
            }
        }
        return 0;
    }

    private static android.view.View findByIdName(android.view.View v, String name) {
        if (v == null) return null;
        try {
            int id = v.getId();
            if (id != 0 && name.equals(v.getResources().getResourceEntryName(id))) {
                return v;
            }
        } catch (Throwable ignored) {
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View r = findByIdName(g.getChildAt(i), name);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static void dumpView(android.view.View v, int depth) {
        if (v == null || depth > 5) return;
        String id = "-";
        try {
            int vid = v.getId();
            if (vid != 0) id = v.getResources().getResourceEntryName(vid);
        } catch (Throwable ignored) {
        }
        String extra = "";
        try {
            android.graphics.drawable.Drawable bg = v.getBackground();
            extra = " bg=" + (bg == null ? "null" : bg.getClass().getSimpleName());
        } catch (Throwable ignored) {
        }
        log("V" + depth + " " + v.getClass().getSimpleName() + " id=" + id + extra);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                dumpView(g.getChildAt(i), depth + 1);
            }
        }
    }

    private static void logA(String s) { try { XposedBridge.log("DarkInject: " + s); } catch (Throwable ignored) { } }

    /** 页面自己的不透明底色会盖住贴图：只清 depth<=2 的纯色底。 */
    // 测试期：直接读本机图，测完改成主题包里的 window_bg_dark_<pkg>
    static final String TEST_BG_PATH = "/storage/emulated/0/window_bg_dark.9.png";
    private static Drawable sTestBg;
    private static long sTestStamp = -1;

    private static Drawable testWindowBg(Resources res) {
        try {
            File f = new File(TEST_BG_PATH);
            if (!f.isFile() || f.length() < 1024) return null;
            long t = f.lastModified();
            if (sTestBg != null && t == sTestStamp) return sTestBg;
            Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath());
            if (bm == null) return null;
            BitmapDrawable d = new BitmapDrawable(res, bm);
            d.setGravity(android.view.Gravity.FILL);
            sTestBg = d;
            sTestStamp = t;
            return d;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 直接扫主题包 zip 找 window_bg_dark[_<包名>] 的条目，绕开资源名索引。 */
    private static Drawable packBgRaw(Resources res, Pack p, String pkg) {
        try {
            if (p == null) return null;
            String want = "window_bg_dark_" + pkg.replace('.', '_');
            String hit = null;
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = p.zip.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (!n.contains(want)) continue;
                if (n.contains("night")) { hit = n; break; }
                if (hit == null) hit = n;
            }
            if (hit == null) {
                en = p.zip.entries();
                while (en.hasMoreElements()) {
                    String n = en.nextElement().getName();
                    if (!n.contains("window_bg_dark")) continue;
                    if (n.contains("night")) { hit = n; break; }
                    if (hit == null) hit = n;
                }
            }
            if (hit == null) return null;
            java.util.zip.ZipEntry ze = p.zip.getEntry(hit);
            if (ze == null) return null;
            java.io.InputStream in = p.zip.getInputStream(ze);
            android.graphics.Bitmap bm = BitmapFactory.decodeStream(in);
            in.close();
            if (bm == null) return null;
            BitmapDrawable d = new BitmapDrawable(res, bm);
            d.setGravity(android.view.Gravity.FILL);
            return d;
        } catch (Throwable t) {
            return null;
        }
    }


    private static int sDumpCount;

    private static void dumpTree(android.app.Activity act, int unused) {
        try {
            if (sDumpCount > 120) return;
            android.view.Window w = act.getWindow();
            if (w == null) return;
            android.view.View content = w.getDecorView().findViewById(android.R.id.content);
            if (content == null) return;
            logA("tree " + act.getClass().getSimpleName());
            dumpView(content, 0);
        } catch (Throwable ignored) {
        }
    }

    private static void clearContentIfNeeded(android.app.Activity act) {
        try {
            String p = act.getPackageName();
            // 设置和无线设置已经表现正常，不动它们，避免破坏卡片层次
            if ("com.oplus.wirelesssettings".equals(p)) return;
            boolean home = act.getClass().getSimpleName().contains("Homepage");
            // OPPO AI 那页的卡片是不透明圆角底，要清得更深
            if ("com.oplus.pantanal.ums".equals(p)) {
                android.view.Window pw = act.getWindow();
                if (pw != null) clearContentBg(pw.getDecorView(), 15);
                return;
            }
            if (!isNight()) return;
            // 清理深度：首页类也清到 6 层，其它清到 14 层（文件管理/健康的内容层更深）
            int depth = home ? 6 : 14;
            android.view.Window w = act.getWindow();
            if (w == null) { logA("wbg window null"); return; }
            if (w != null) clearContentBg(w.getDecorView(), depth);
        } catch (Throwable ignored) {
        }
    }

    private static void clearContentBg(android.view.View root, int depth) {
        try {
            android.view.View content = root.findViewById(android.R.id.content);
            if (content != null) clearOpaque(content, 0, depth);
        } catch (Throwable ignored) {
        }
    }

    /** 只清“纯色底”：纯色 / GradientDrawable / StateList 全是纯色 / Layer 全是纯色；图片、九宫格保留。 */
    private static boolean isPlainBg(Drawable d) {
        try {
            if (d == null) return false;
            String cls = d.getClass().getName();
            if (cls.contains("BitmapDrawable") || cls.contains("NinePatch")) return false;
            if (d instanceof android.graphics.drawable.StateListDrawable) {
                Drawable cur = d.getCurrent();
                return cur == null || isPlainBg(cur);
            }
            if (d instanceof android.graphics.drawable.LayerDrawable) {
                android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
                for (int i = 0; i < l.getNumberOfLayers(); i++) {
                    if (!isPlainBg(l.getDrawable(i))) return false;
                }
                return true;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 深清纯色底（旧版 MCTGA 的做法）：清完调用方必须重新 setBackground，否则 DecorView 背景也会没。 */
    private static void clearPlainBg(android.view.View v, int depth) {
        if (v == null || depth < 0) return;
        try {
            String cn = v.getClass().getName();
            if (!(cn.startsWith("android.") || cn.startsWith("androidx."))) return;  // 只清框架/AndroidX 容器，厂商自绘控件（COUI 等）一律不动，否则会 NPE
            Drawable d = v.getBackground();
            if (d != null && isPlainBg(d)) v.setBackground(null);
        } catch (Throwable ignored) {
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                clearPlainBg(g.getChildAt(i), depth - 1);
            }
        }
    }

    private static void clearOpaque(android.view.View v, int depth, int maxDepth) {
        if (v == null || depth > maxDepth) return;
        try {
            Drawable bg = v.getBackground();
            if ((bg instanceof android.graphics.drawable.GradientDrawable
                    || bg instanceof android.graphics.drawable.ShapeDrawable) && v instanceof android.view.ViewGroup) {
                v.setBackground(null);
            } else if (bg instanceof android.graphics.drawable.ColorDrawable) {
                int c = ((android.graphics.drawable.ColorDrawable) bg).getColor();
                if ((c >>> 24) >= 250) v.setBackground(null);
            }
            if (v instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) clearOpaque(g.getChildAt(i), depth + 1, maxDepth);
            }
        } catch (Throwable ignored) {
        }
    }



    /** 主题包里按名字找 window_bg_dark（夜间优先），没有就返回 null 走原有逻辑。 */
    /** 每个包用自己的底图：window_bg_dark_<包名点换下划线>，不再共用一张。 */
    private static Drawable packWindowBg(Resources res, Pack p, String pkg) {
        String key = "window_bg_dark_" + pkg.replace('.', '_');
        try {
            if (p == null) return null;
            String hitKey = null;
            String hitEntry = null;
            for (String k : p.names.keySet()) {
                if (!k.equals(key)) continue;
                String e = p.names.get(k);
                if (e != null && e.contains("night")) { hitKey = k; hitEntry = e; break; }
                if (hitKey == null) { hitKey = k; hitEntry = e; }
            }
            if (hitEntry == null) return null;
            return p.drawable(res, hitKey, hitEntry);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void log(String s) {

        XposedBridge.log(TAG + ": " + s);
    }

    /** 主题包内的夜间资源索引：key = 资源名（去掉扩展名与 .9），value = zip entry 路径。 */
    static final class Pack {
        final ZipFile zip;
        final Map<String, String> names = new HashMap<String, String>();
        final Map<String, String> dayNames = new HashMap<String, String>();
        private String windowBg;
        private String dayWindowBg;

        Pack(File f) throws Exception {
            zip = new ZipFile(f);
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                boolean night = n.startsWith("res/drawable-night");
                if (!night && !n.startsWith("res/drawable")) continue;
                String key = resourceName(n);
                if (key.isEmpty()) continue;
                Map<String, String> map = night ? names : dayNames;
                if (!map.containsKey(key)) {
                    map.put(key, n);
                }
                if (n.contains("window_background")) {
                    if (night) {
                        if (windowBg == null) windowBg = n;
                    } else if (dayWindowBg == null) {
                        dayWindowBg = n;
                    }
                }
            }
        }

        static String resourceName(String path) {
            int slash = path.lastIndexOf('/');
            String file = slash >= 0 ? path.substring(slash + 1) : path;
            String lower = file.toLowerCase();
            int cut = -1;
            for (String ext : new String[]{".9.png", ".png", ".webp", ".jpg", ".jpeg"}) {
                if (lower.endsWith(ext)) {
                    cut = file.length() - ext.length();
                    break;
                }
            }
            return cut > 0 ? file.substring(0, cut) : file;
        }

        boolean isWindowBgName(String name) {
            return name.startsWith("coui_window_background")
                    || name.equals("oplus_window_background")
                    || name.equals("coui_window_bg_with_card")
                    || name.equals("coui_appbar_default_bg");
        }

        String firstWindowBg() {
            return windowBg;
        }

        String firstDayWindowBg() {
            return dayWindowBg;
        }

        Drawable drawable(Resources res, String key, String entry) {
            Drawable cached = CACHE.get(key);
            if (cached != null) {
                return cached;
            }
            synchronized (zip) {
                Drawable again = CACHE.get(key);
                if (again != null) {
                    return again;
                }
                InputStream is = null;
                try {
                    ZipEntry ze = zip.getEntry(entry);
                    if (ze == null) return null;
                    is = zip.getInputStream(ze);
                    Bitmap bm = BitmapFactory.decodeStream(is);
                    if (bm == null) return null;
                    Drawable d = new BitmapDrawable(res, bm);
                    CACHE.put(key, d);
                    return d;
                } catch (Throwable t) {
                    return null;
                } finally {
                    if (is != null) {
                        try { is.close(); } catch (Throwable ignored) { }
                    }
                }
            }
        }
    }
}
