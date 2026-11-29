package xwdy.deepseek.test;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 开源版占位实现。
 *
 * 本仓库不包含「主题商店按钮层 / 试用层」相关的 hook 实现：这部分属于
 * 主题商店侧的处理，作者选择不在开源仓库里分发，因此这里既没有目标类名、
 * 方法名，也没有任何注入逻辑。
 *
 * 也就是说：用本仓库源码构建出来的 APK，模块只会在进程里加载并打一行日志，
 * 不会对主题商店做任何修改。应用主体（交给主题商店、锁定/冻结、引导、诊断、
 * 云控）与这部分无关，照常可用。
 */
public class Hook implements IXposedHookLoadPackage, IXposedHookZygoteInit {

    private static void log(String s) {
        XposedBridge.log("MCTGA: " + s);
    }

    @Override
    public void initZygote(IXposedHookZygoteInit.StartupParam param) {
        log("loaded (open-source build, no theme store hooks)");
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        // 开源版不做任何注入。
    }
}
