package xwdy.deepseek.test;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 诊断：把 ColorOS 主题相关系统类的可用接口打到 Xposed 日志里。
 * 目的：找出「系统主题接口」里能直接拿主题素材的方法，替代自己解 zip。
 *
 * 只在 com.android.settings 里跑一次，避免刷屏。
 */
public final class ThemeApiDump {

    private static final String[] CLASSES = {
            "android.content.res.OplusThemeManager",
            "android.content.res.IOplusThemeManager",
            "android.content.res.OplusThemeResources",
            "android.content.res.OplusThemeResourcesSystem",
            "android.content.res.OplusThemeZipFile",
            "android.app.OplusThemeHelper",
            "com.oplus.theme.IOplusThemeStyle",
            "com.oplus.theme.OplusThemeStyle",
            "android.content.res.OplusThemeBundle",
    };

    private static boolean sDone;

    public static void dump(String pkg) {
        if (sDone) return;
        if (!"com.android.settings".equals(pkg)) return;
        sDone = true;
        for (String name : CLASSES) {
            try {
                Class<?> c = XposedHelpers.findClass(name, null);
                log("API " + name);
                java.lang.reflect.Method[] ms = c.getDeclaredMethods();
                int n = 0;
                for (java.lang.reflect.Method m : ms) {
                    if (m.isSynthetic()) continue;
                    if (n++ > 40) { log("API " + name + " …"); break; }
                    StringBuilder sb = new StringBuilder("  ");
                    sb.append(java.lang.reflect.Modifier.toString(m.getModifiers() & 0x0007))
                            .append(' ').append(simple(m.getReturnType())).append(' ')
                            .append(m.getName()).append('(');
                    Class<?>[] ps = m.getParameterTypes();
                    for (int i = 0; i < ps.length; i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(simple(ps[i]));
                    }
                    sb.append(')');
                    log("API  " + name + "#" + sb);
                }
                if (n == 0) log("API " + name + " (no declared methods)");
            } catch (Throwable t) {
                log("API " + name + ": MISSING (" + t.getClass().getSimpleName() + ")");
            }
        }
    }

    private static String simple(Class<?> c) {
        if (c == null) return "?";
        String n = c.getName();
        return n.startsWith("java.lang.") ? n.substring(10) : n;
    }

    private static void log(String s) {
        XposedBridge.log("DarkInject: " + s);
    }

    private ThemeApiDump() {
    }
}
