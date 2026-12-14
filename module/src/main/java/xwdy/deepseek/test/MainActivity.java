package xwdy.deepseek.test;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import rikka.shizuku.Shizuku;

/**
 * MCTGA 控制台。
 *
 * 分区：主题常驻（主功能）→ 高级。
 * 身份：写 /data/theme 与重启应用要 Root；pm suspend/unsuspend 用 Shizuku 的 shell 即可；
 *       空文件替换（锁定/解锁）要能读写商店的 Android/data。
 */
public class MainActivity extends Activity {

    /**
     * ColorOS 令牌：颜色/圆角全部取自本机系统 Settings 的 coui_ 资源实测值——
     * 卡片 #FFFFFFFF（夜间 10% 白）、页面底 #FFF0F1F2、分割线 #26000000、
     * 箭头 #33000000、卡片圆角 12dp、按钮胶囊半径 21.5dp、强调绿 #FF00BD13。
     * 刻意不是 static final：要在 onCreate 里按系统深浅色选一套。
     */
    private boolean night;
    private int COLOR_BG_TOP;
    private int COLOR_BG_BOTTOM;
    private int COLOR_CARD;
    private int COLOR_CARD_ALT;
    private int COLOR_LINE;
    private int COLOR_TEXT;
    private int COLOR_SUB;
    private int COLOR_FAINT;
    private int COLOR_ACCENT;
    private int COLOR_ACCENT_DEEP;
    private int COLOR_WARN;
    private int COLOR_BAD;
    private int COLOR_ACCENT_FILL;

    private static final int BTN_PRIMARY = 0;
    private static final int BTN_SECONDARY = 1;
    private static final int BTN_GHOST = 2;
    private static final int BTN_TEXT = 3;

    private static final String PREFS = "cfg";
    private static final int REQ_PICK = 1;
    private static final int REQ_SHIZUKU = 100;

    private static final String[] CANDIDATES = {
            "com.heytap.themestore", "com.oplus.themestore", "com.nearme.themestore"
    };


    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean changing = new AtomicBoolean();
    private final AtomicBoolean querying = new AtomicBoolean();

    private SharedPreferences prefs;
    private Binder shizukuCallback;

    private TextView tvStore;
    private TextView tvSystem;
    private TextView cloudNotice;
    private TextView tvStoreState;
    private TextView tvThemes;
    private TextView tvRoot;
    private TextView tvShizuku;
    private TextView tvChannel;
    private TextView tvLog;
    private TextView btnInstall;
    private TextView tvRiskNote;
    private TextView btnStoreImport;
    private TextView tvNoRootHint;
    private TextView tvGuide;
    private TextView btnGuide;
    private TextView btnGuideAlt;
    private LinearLayout guideList;
    private java.util.List<String> scannedThemes = new java.util.ArrayList<String>();
    private java.util.Map<String, Long> scannedSizes = new java.util.HashMap<String, Long>();
    private String lastEntryName;
    private long lastScanAt;
    private boolean scanning;
    /** theme_uri 指向的文件是否还在（商店导入完常把源文件删掉）。 */
    private boolean themeUriOk;
    private boolean themeApplied;
    /** /data/theme 目录的修改时间（秒），用来判断「选了文件之后主题真的被应用了」。 */
    private long themeMtime;
    private boolean hookReady;
    private boolean hookChecked;
    private boolean hookUnknown;
    private int packsCount = -1;
    private LinearLayout advanced;

    private String storePkg = "";
    private String themesState = "检测中…";
    private boolean storeSuspended;
    private boolean storeSuspendedKnown;
    private boolean rootReady;
    private boolean rootChecked;
    private boolean rootChecking, hookChecking;
    private String channelText = "—";
    private boolean foreground;
    private boolean blocked;
    private volatile boolean stopped;

    private final Shizuku.OnBinderReceivedListener receivedListener =
            new Shizuku.OnBinderReceivedListener() {
                @Override
                public void onBinderReceived() {
                    post(new Runnable() {
                        @Override
                        public void run() {
                            refresh();
                        }
                    });
                }
            };

    private final Shizuku.OnBinderDeadListener deadListener = new Shizuku.OnBinderDeadListener() {
        @Override
        public void onBinderDead() {
            post(new Runnable() {
                @Override
                public void run() {
                    refresh();
                }
            });
        }
    };

    private final Shizuku.OnRequestPermissionResultListener permissionListener =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int request, int result) {
                    if (request != REQ_SHIZUKU) return;
                    post(new Runnable() {
                        @Override
                        public void run() {
                            toast(ShizukuBridge.granted() ? "Shizuku 已授权" : "Shizuku 授权未完成");
                            refresh();
                        }
                    });
                }
            };

    // ================================================================ 生命周期

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initTokens();
        OsVersion.check();
        prefs = getSharedPreferences(PREFS, 0);
        officialBuild = Integrity.isOfficial(this);
        if (!osAllowed()) {
            showBlockedScreen();
            return;
        }
        buildUi();
        try {
            Shizuku.addBinderReceivedListenerSticky(receivedListener);
            Shizuku.addBinderDeadListener(deadListener);
            Shizuku.addRequestPermissionResultListener(permissionListener);
        } catch (Throwable ignored) {
        }
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!ShizukuBridge.connected()) requestBinderBroadcast(true);
            }
        }, 800);
        detectStore();
        refresh();
        // 先把「文件还在不在」按旧记录乐观处理，refreshGuide 拿到真实结果后再纠正，避免首帧闪一下第 1 步
        themeUriOk = !prefs.getString("theme_uri", "").isEmpty();
        cleanupCacheCopies();
        if (!officialBuild) showUnofficialWarning();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (blocked) return;
        foreground = true;
        if (pendingCloudDialog != null) {
            Cloud.Info info = pendingCloudDialog;
            pendingCloudDialog = null;
            if (cloudBlocked) showCloudBlocked(info); else showCloudUpdate(info);
        }
        if (!rootChecking) rootChecked = false;
        if (!hookChecking) hookChecked = false;
        refresh();
        askAllFilesAccess();
        applyStatusBarIcons();
        refreshGuide();
        // 从文件选择器返回时 onActivityResult 先于 onResume，风险确认对话框会弹不出来；
        // 这里补一次，等界面真正回到前台再问，而不是只丢一句 toast。
    }

    @Override
    protected void onPause() {
        foreground = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopped = true;
        try {
            Shizuku.removeBinderReceivedListener(receivedListener);
            Shizuku.removeBinderDeadListener(deadListener);
            Shizuku.removeRequestPermissionResultListener(permissionListener);
        } catch (Throwable ignored) {
        }
        ui.removeCallbacksAndMessages(null);
        exec.shutdownNow();
        super.onDestroy();
    }

    // ================================================================ 界面构建

    /** 非 ColorOS / 版本过低时的整屏拦截，除了退出什么都做不了。 */
    private void showBlockedScreen() {
        blocked = true;
        ScrollView sv = new ScrollView(this);
        sv.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{COLOR_BG_TOP, COLOR_BG_BOTTOM}));
        sv.setFillViewport(true);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(40), dp(28), dp(40));

        TextView title = new TextView(this);
        title.setText("MCTGA 无法在此设备运行");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(COLOR_TEXT);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView reason = new TextView(this);
        reason.setText(OsVersion.unsupportedHint());
        reason.setTextSize(14);
        reason.setTextColor(COLOR_BAD);
        reason.setGravity(Gravity.CENTER);
        reason.setPadding(0, dp(14), 0, 0);
        box.addView(reason);

        TextView detail = new TextView(this);
        detail.setText("设备信息\n"
                + "厂商 / 机型：" + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "系统：" + OsVersion.label() + "\n"
                + "Android：" + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）\n\n"
                + "本软件只针对 ColorOS 11+ / realme UI 2.0+ 的主题引擎实现，其它系统上所有功能都不会工作，"
                + "所以直接拒绝启动。换到 ColorOS 11+ 或 realme UI 2.0+ 设备再打开即可。");
        detail.setTextSize(12);
        detail.setTextColor(COLOR_SUB);
        detail.setLineSpacing(dp(4), 1f);
        detail.setGravity(Gravity.CENTER);
        detail.setPadding(0, dp(20), 0, 0);
        box.addView(detail);

        TextView exit = button("退出", BTN_GHOST, new Runnable() {
            @Override
            public void run() {
                finishAndRemoveTask();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        lp.topMargin = dp(28);
        exit.setLayoutParams(lp);
        box.addView(exit);

        sv.addView(box);
        setContentView(sv);
        bindTextOverride();
        loadCloud();
        sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                v.setPadding(0, insets.getSystemWindowInsetTop(), 0,
                        insets.getSystemWindowInsetBottom());
                return insets;
            }
        });
    }

    private android.widget.Switch swLock;
    private android.widget.Switch swFreeze;
    private boolean syncingToggles;
    private final View[] stepBars = new View[3];

    /** 主界面：ColorOS 设置式分组——标题区 → 状态卡 → 主题常驻 → 工具 → 更多 → 日志 → 说明。 */
    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG_TOP);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), 0, dp(16), dp(28));
        scroll.addView(root);
        setContentView(scroll);
        applyThemeBg(scroll);
        applyStatusBarIcons();
        bindTextOverride();
        loadCloud();
        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                v.setPadding(0, insets.getSystemWindowInsetTop(), 0,
                        insets.getSystemWindowInsetBottom());
                return insets;
            }
        });

        // ===== 标题区 =====
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(4), dp(20), dp(4), dp(2));
        root.addView(header);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("MCTGA", 26, COLOR_TEXT, Typeface.BOLD);
        title.setAccessibilityHeading(true);
        titleRow.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView ver = text(ver(), 11.5f, COLOR_SUB, Typeface.NORMAL);
        ver.setPadding(dp(9), dp(3), dp(9), dp(3));
        ver.setBackground(rounded(COLOR_CARD_ALT, 0, 9));
        titleRow.addView(ver);
        header.addView(titleRow);

        TextView sub = text("主题常驻 · 只读主题素材，不写入系统主题目录",
                12.5f, COLOR_FAINT, Typeface.NORMAL);
        sub.setPadding(0, dp(6), 0, 0);
        header.addView(sub);

        addCloudNotice(header);

        tvSystem = text("", 12, COLOR_SUB, Typeface.NORMAL);
        tvSystem.setLineSpacing(dp(3), 1f);
        tvSystem.setPadding(0, dp(8), 0, 0);
        header.addView(tvSystem);

        // ===== 状态卡（行式，平铺，不再折叠）=====
        LinearLayout status = cardBlock();
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(14);
        status.setLayoutParams(stLp);
        tvStoreState = valueRow(status, "商店状态", true);
        tvThemes = valueRow(status, "锁定目录", true);
        tvStore = valueRow(status, "主题商店", true);
        tvRoot = valueRow(status, "Root", true);
        tvShizuku = valueRow(status, "Shizuku", true);
        tvChannel = valueRow(status, "权限通道", false);

        addDeviceLine(status);
        root.addView(status);
        // ===== 赞助（提到首屏，方便看见）=====
        sponsorEntry(root);

        // ===== 主题常驻 =====
        groupTitle(root, "主题常驻");
        LinearLayout guide = cardBlock();
        guide.setPadding(dp(16), dp(14), dp(16), dp(16));
        guide.addView(stepBar());
        tvGuide = text("正在检查引导状态…", 13.5f, COLOR_TEXT, Typeface.NORMAL);
        tvGuide.setLineSpacing(dp(4), 1f);
        tvGuide.setPadding(0, dp(12), 0, dp(2));
        guide.addView(tvGuide);

        btnGuide = button("…", BTN_PRIMARY, new Runnable() {
            @Override
            public void run() {
                guideAction(guideStep());
            }
        });
        LinearLayout.LayoutParams gbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gbLp.topMargin = dp(14);
        btnGuide.setLayoutParams(gbLp);
        guide.addView(btnGuide);

        // 备用分支：第 1 步「自己在文件管理里点 .theme」，第 2 步「退回上一步」。
        btnGuideAlt = button("…", BTN_TEXT, new Runnable() {
            @Override
            public void run() {
                if (guideStep() == 1) {
                    openFileManager();
                    toast("在文件管理中打开 .theme，再到主题商店点「免费试用」。");
                } else {
                    backToPick();
                }
            }
        });
        LinearLayout.LayoutParams gaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gaLp.topMargin = dp(4);
        btnGuideAlt.setLayoutParams(gaLp);
        btnGuideAlt.setVisibility(View.GONE);
        guide.addView(btnGuideAlt);

        // 第 1 步会在这里列出扫描到的 ColorOS 主题，点一下直接试用
        guideList = new LinearLayout(this);
        guideList.setOrientation(LinearLayout.VERTICAL);
        guideList.setVisibility(View.GONE);
        guide.addView(guideList);
        root.addView(guide);

        // ===== 工具 =====
        groupTitle(root, "工具");
        LinearLayout tools = cardBlock();
        tools.setPadding(dp(16), dp(14), dp(16), dp(12));

        btnInstall = button("选择主题文件", BTN_PRIMARY, new Runnable() {
            @Override
            public void run() {
                pickTheme();
            }
        });
        tools.addView(btnInstall);

        btnStoreImport = button("打开文件管理", BTN_SECONDARY, new Runnable() {
            @Override
            public void run() {
                openFileManager();
                toast("请在文件管理中打开 .theme，再到主题商店应用。此操作不等于补齐资源。");
            }
        });
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bsLp.topMargin = dp(8);
        btnStoreImport.setLayoutParams(bsLp);
        tools.addView(btnStoreImport);

        tvRiskNote = text("主题文件会复制到 Download/MCTGA，随后打开主题商店。"
                + "请在商店中完成应用；MCTGA 不写入系统主题目录。",
                11.5f, COLOR_FAINT, Typeface.NORMAL);
        tvRiskNote.setLineSpacing(dp(3), 1f);
        tvRiskNote.setPadding(0, dp(12), 0, dp(2));
        tools.addView(tvRiskNote);

        tvNoRootHint = text("Root 不可用；主题常驻功能可通过 Shizuku 使用。",
                11.5f, COLOR_FAINT, Typeface.NORMAL);
        tvNoRootHint.setLineSpacing(dp(3), 1f);
        tvNoRootHint.setPadding(0, dp(4), 0, dp(2));
        tvNoRootHint.setVisibility(View.GONE);
        tools.addView(tvNoRootHint);

        hairline(tools);
        swLock = switchRow(tools, "锁定主题", "阻止试用到期后恢复默认");
        swLock.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                if (syncingToggles) return;
                changeTheme(checked);
            }
        });
        hairline(tools);
        swFreeze = switchRow(tools, "冻结商店", "冻结后商店无法打开");
        swFreeze.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                if (syncingToggles) return;
                storeAction(!checked);
            }
        });
        hairline(tools);
        hairline(tools);
        navRow(tools, "主题混搭", "从商店缓存里挑区块，混成一个新主题包", new Runnable() {
            @Override
            public void run() {
                startActivity(new android.content.Intent(MainActivity.this, MixActivity.class));
            }
        });
        navRow(tools, "刷新状态", "重新检测商店、目录与权限通道", new Runnable() {
            @Override
            public void run() {
                refresh();
                toast("正在刷新状态…");
            }
        });
        root.addView(tools);

        TextView lockHint = text("锁定效果取决于系统与商店版本；锁定期间更换主题必须先关闭锁定。",
                11.5f, COLOR_FAINT, Typeface.NORMAL);
        lockHint.setLineSpacing(dp(3), 1f);
        lockHint.setPadding(dp(4), dp(8), dp(4), 0);
        root.addView(lockHint);

        // ===== 更多 =====
        groupTitle(root, "更多");
        advanced = cardBlock();
        advanced.setPadding(dp(16), dp(6), dp(16), dp(6));
        navRow(advanced, "选择主题商店", null, new Runnable() {
            @Override
            public void run() {
                switchStore();
            }
        });
        hairline(advanced);
        navRow(advanced, "查看诊断信息", "环境、通道与最近一次操作", new Runnable() {
            @Override
            public void run() {
                showDiagnostics();
            }
        });
        hairline(advanced);
        navRow(advanced, "重启 SystemUI", "切换深浅色后控制中心配色错乱时点这里", new Runnable() {
            @Override
            public void run() {
                restartSystemUiManual();
            }
        });
        hairline(advanced);

        navRow(advanced, "关于 MCTGA", "版本 " + ver(), new Runnable() {
            @Override
            public void run() {
                showAbout();
            }
        });
        root.addView(advanced);

        // ===== 最近操作 =====
        groupTitle(root, "最近操作");
        tvLog = text(brief(prefs.getString("last_log", "最近操作：无")),
                12, COLOR_SUB, Typeface.NORMAL);
        tvLog.setLineSpacing(dp(3), 1f);
        tvLog.setPadding(dp(16), dp(14), dp(16), dp(14));
        tvLog.setBackground(rounded(COLOR_CARD, 0, 12));
        root.addView(tvLog);

        // ===== 使用说明 =====
        groupTitle(root, "使用说明");
        LinearLayout help = cardBlock();
        help.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView helpBody = text("1. 选择主题文件，前往主题商店。\n"
                + "2. 在商店中点「免费试用」或「应用」，完成后返回。\n"
                + "3. 确认主题已应用，再锁定；更换前先解锁。\n\n"
                + "更新模块或更换主题后，请结束并重新打开目标应用。"
                + "重启 SystemUI 可能短暂黑屏，无需反复执行。",
                12.5f, COLOR_SUB, Typeface.NORMAL);
        helpBody.setLineSpacing(dp(4), 1f);
        help.addView(helpBody);
        TextView helpNote = text("主题常驻需要 Root 或已授权的 Shizuku，且通道能访问商店目录。"
                + "请保留主题商店，不要卸载。",
                11.5f, COLOR_FAINT, Typeface.NORMAL);
        helpNote.setLineSpacing(dp(3), 1f);
        helpNote.setPadding(0, dp(10), 0, 0);
        help.addView(helpNote);
        root.addView(help);

        TextView footer = text("项目守则：不催主题作者做适配 · 严禁倒卖",
                10.5f, COLOR_FAINT, Typeface.NORMAL);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(20), 0, 0);
        root.addView(footer);
    }

    // ================================================================ ColorOS 组件

    /** 按系统深浅色取一套 ColorOS 令牌。 */
    private void initTokens() {
        night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (night) {
            COLOR_BG_TOP = 0xFF000000;
            COLOR_BG_BOTTOM = 0xFF000000;
            COLOR_CARD = 0x59000000;
            COLOR_CARD_ALT = 0x4D000000;
            COLOR_LINE = 0x1FFFFFFF;
            COLOR_TEXT = 0xFFE6E6E6;
            COLOR_SUB = 0xB3FFFFFF;
            COLOR_FAINT = 0x80FFFFFF;
            COLOR_ACCENT = 0xFF4ED267;
            COLOR_ACCENT_DEEP = 0xFF2E7D3A;
            COLOR_ACCENT_FILL = 0xFF24B232;
            COLOR_WARN = 0xFFFFB86B;
            COLOR_BAD = 0xFFF87171;
        } else {
            COLOR_BG_TOP = 0xFFF0F1F2;
            COLOR_BG_BOTTOM = 0xFFF0F1F2;
            COLOR_CARD = 0x99FFFFFF;
            COLOR_CARD_ALT = 0xB3FFFFFF;
            COLOR_LINE = 0x26000000;
            COLOR_TEXT = 0xFF000000;
            COLOR_SUB = 0x99000000;
            COLOR_FAINT = 0x61000000;
            COLOR_ACCENT = 0xFF0B8A1A;
            COLOR_ACCENT_DEEP = 0xFF00780D;
            COLOR_ACCENT_FILL = 0xFF00BD13;
            COLOR_WARN = 0xFFB26A00;
            COLOR_BAD = 0xFFD32F2F;
        }
    }

    private TextView text(CharSequence s, float size, int color, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, style);
        return t;
    }

    /** 一张 ColorOS 卡片：白底、12dp 圆角、左右 16dp 内边距。 */
    private LinearLayout cardBlock() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(6), dp(16), dp(6));
        box.setBackground(rounded(COLOR_CARD, 0, 12));
        box.setClipToOutline(true);
        return box;
    }

    private void groupTitle(LinearLayout parent, String title) {
        TextView t = text(title, 13, COLOR_SUB, Typeface.NORMAL);
        t.setAccessibilityHeading(true);
        t.setPadding(dp(4), dp(22), 0, dp(8));
        parent.addView(t);
    }

    private void hairline(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(COLOR_LINE);
        parent.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(0.5f)));
    }

    /** 「标签 — 值」行，返回值 TextView 供 render() 改写。 */
    private TextView valueRow(LinearLayout parent, String label, boolean dividerAfter) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(42));
        TextView l = text(label, 14.5f, COLOR_TEXT, Typeface.NORMAL);
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.34f));
        TextView v = text("—", 13, COLOR_SUB, Typeface.NORMAL);
        v.setGravity(Gravity.END);
        r.addView(v, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.66f));
        parent.addView(r);
        if (dividerAfter) hairline(parent);
        return v;
    }

    /** 可点行：标题（+ 副标题）+ 右箭头，ColorOS 设置的行样式。 */
    private void navRow(LinearLayout parent, String title, String summary, final Runnable onClick) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(52));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(9), dp(8), dp(9));
        col.addView(text(title, 15, COLOR_TEXT, Typeface.NORMAL));
        if (summary != null && !summary.isEmpty()) {
            TextView s = text(summary, 12, COLOR_FAINT, Typeface.NORMAL);
            s.setPadding(0, dp(3), 0, 0);
            col.addView(s);
        }
        r.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chev = text("›", 20, COLOR_FAINT, Typeface.NORMAL);
        chev.setPadding(dp(8), 0, 0, 0);
        r.addView(chev);

        r.setClickable(true);
        r.setFocusable(true);
        r.setBackground(new RippleDrawable(
                ColorStateList.valueOf(night ? 0x1FFFFFFF : 0x14000000), null,
                rounded(0xFFFFFFFF, 0, 12)));
        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClick.run();
            }
        });
        parent.addView(r);
    }

    /** 赞助入口卡：放在状态卡下面，首屏就能看到。 */
    private void sponsorEntry(LinearLayout parent) {
        LinearLayout card = cardBlock();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        card.setLayoutParams(lp);
        card.setPadding(dp(16), dp(4), dp(16), dp(4));

        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(58));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(10), dp(8), dp(10));
        col.addView(text("赞助支持", 15, COLOR_ACCENT, Typeface.BOLD));
        TextView s = text("项目完全免费，赞助不解锁任何功能", 12, COLOR_FAINT, Typeface.NORMAL);
        s.setPadding(0, dp(3), 0, 0);
        col.addView(s);
        r.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(text("›", 20, COLOR_FAINT, Typeface.NORMAL));

        r.setClickable(true);
        r.setFocusable(true);
        r.setBackground(new RippleDrawable(
                ColorStateList.valueOf(night ? 0x1FFFFFFF : 0x14000000), null,
                rounded(0xFFFFFFFF, 0, 12)));
        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSponsor();
            }
        });
        card.addView(r);
        parent.addView(card);
    }

    /** 开关行：标题（+ 副标题）+ 系统 Switch（跟随 ColorOS 主题着色）。 */
    private android.widget.Switch switchRow(LinearLayout parent, String title, String summary) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(56));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(10), dp(10), dp(10));
        col.addView(text(title, 15, COLOR_TEXT, Typeface.NORMAL));
        if (summary != null && !summary.isEmpty()) {
            TextView s = text(summary, 12, COLOR_FAINT, Typeface.NORMAL);
            s.setLineSpacing(dp(2), 1f);
            s.setPadding(0, dp(3), 0, 0);
            col.addView(s);
        }
        r.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setText("");
        sw.setShowText(false);
        sw.setSwitchMinWidth(dp(46));
        sw.setSwitchPadding(dp(6));
        sw.setThumbTextPadding(0);
        sw.setPadding(0, 0, 0, 0);
        sw.setBackgroundColor(0);
        r.addView(sw, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(r);
        return sw;
    }

    /** 引导进度：三段条，按当前步骤点亮。 */
    private LinearLayout stepBar() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            View v = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(3), 1f);
            if (i > 0) lp.leftMargin = dp(6);
            v.setLayoutParams(lp);
            v.setBackground(rounded(COLOR_LINE, 0, 2));
            row.addView(v);
            stepBars[i] = v;
        }
        return row;
    }

    private void renderSteps(int step) {
        for (int i = 0; i < stepBars.length; i++) {
            if (stepBars[i] == null) continue;
            boolean on = step > 0 && i < Math.min(step, 3);
            stepBars[i].setBackground(rounded(on ? COLOR_ACCENT_FILL : COLOR_LINE, 0, 2));
        }
    }

    /** 把开关状态同步成真实状态；setChecked 期间屏蔽监听，避免自己触发自己。 */
    private void syncToggles() {
        if (swLock == null) return;
        syncingToggles = true;
        try {
            swLock.setChecked(themesState != null && themesState.startsWith("已锁定"));
            if (swFreeze != null) {
                swFreeze.setChecked(storeSuspendedKnown && storeSuspended);
            }
        } finally {
            syncingToggles = false;
        }
    }

    private GradientDrawable rounded(int color, int strokeColor, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout.LayoutParams marginTop(int px) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px;
        return lp;
    }

    /** 统一按钮：主操作为 ColorOS 胶囊绿底，次级为浅底，文字按钮只有绿色文字。 */
    private TextView button(String label, int style, final Runnable onClick) {
        final TextView b = new TextView(this);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setClickable(true);
        b.setFocusable(true);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        b.setLineSpacing(dp(2), 1f);
        b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });

        Drawable bg;
        int ripple;
        if (style == BTN_PRIMARY) {
            b.setTextSize(16);
            b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            b.setTextColor(0xFFFFFFFF);
            b.setMinHeight(dp(50));
            b.setPadding(dp(18), dp(13), dp(18), dp(13));
            bg = rounded(COLOR_ACCENT_FILL, 0, 25);
            ripple = 0x33FFFFFF;
        } else if (style == BTN_SECONDARY) {
            b.setTextSize(15);
            b.setTextColor(COLOR_TEXT);
            b.setMinHeight(dp(46));
            b.setPadding(dp(16), dp(11), dp(16), dp(11));
            bg = rounded(COLOR_CARD_ALT, 0, 23);
            ripple = night ? 0x1FFFFFFF : 0x14000000;
        } else if (style == BTN_TEXT) {
            b.setTextSize(14);
            b.setTextColor(COLOR_ACCENT);
            b.setMinHeight(dp(40));
            b.setPadding(dp(8), dp(8), dp(8), dp(8));
            bg = rounded(0x00000000, 0, 20);
            ripple = night ? 0x14FFFFFF : 0x0D000000;
        } else {
            b.setTextSize(14.5f);
            b.setTextColor(COLOR_SUB);
            b.setMinHeight(dp(44));
            b.setPadding(dp(16), dp(10), dp(16), dp(10));
            bg = rounded(COLOR_CARD_ALT, 0, 22);
            ripple = night ? 0x1FFFFFFF : 0x14000000;
        }
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), bg, null));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClick.run();
            }
        });
        return b;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void post(Runnable r) {
        if (stopped) return;
        ui.post(new Runnable() {
            @Override public void run() { if (!stopped && !isDestroyed()) r.run(); }
        });
    }

    private void submit(Runnable task) {
        if (stopped) return;
        try { exec.execute(task); }
        catch (java.util.concurrent.RejectedExecutionException e) {
            if (!stopped) android.util.Log.w("MCTGA", "task rejected", e);
        }
    }

    private boolean canShowDialog() {
        return foreground && !stopped && !isFinishing() && !isDestroyed();
    }

    private String ver() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return "v" + pi.versionName;
        } catch (Throwable t) {
            return "";
        }
    }

    private int vcode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    // ================================================================ 状态


    /** 硬门槛：非 ColorOS 或主版本 < 11 一律不给用；调试开关只能让它更严格。 */
    private boolean osAllowed() {
        if (!OsVersion.supported()) return false;
        try {
            return Settings.Global.getInt(getContentResolver(),
                    "mctga_force_unsupported", 0) == 0;
        } catch (Throwable t) {
            return true;
        }
    }

    private void refresh() {
        if (blocked || stopped) return;
        detectStore();
        render();
        refreshRoot();      // Root 探测完成后会触发 refreshStore / refreshEnv
        refreshHook();
    }

    private void render() {
        syncToggles();
        boolean osOk = OsVersion.supported();
        boolean isColorOs = OsVersion.colorOs();
        if (!osOk) {
            if (btnInstall != null) {
                btnInstall.setEnabled(false);
                btnInstall.setAlpha(0.45f);
                btnInstall.setText(isColorOs ? "仅支持 ColorOS 11+ / realme UI 2.0+，当前已停用"
                        : "仅支持 OPPO 系系统（ColorOS / realme UI），当前已停用");
            }
        }
        if (tvSystem != null) {
            boolean okOs = OsVersion.supported();
            tvSystem.setText((okOs ? "系统：" : "系统（不支持）：") + OsVersion.label());
            tvSystem.setTextColor(okOs ? COLOR_SUB : COLOR_BAD);
        }
        if (tvStore == null) return;

        if (storePkg.isEmpty()) {
            paint(tvStore, "未确定", COLOR_WARN);
        } else {
            String v = storePkg;
            try {
                PackageInfo pi = getPackageManager().getPackageInfo(storePkg, 0);
                v += " " + pi.versionName;
            } catch (Throwable ignored) {
            }
            paint(tvStore, v, COLOR_TEXT);
        }

        if (!storeSuspendedKnown) paint(tvStoreState, "未知", COLOR_SUB);
        else paint(tvStoreState, storeSuspended ? "已冻结" : "正常", storeSuspended ? COLOR_WARN : COLOR_ACCENT);

        if (themesState.startsWith("已锁定")) paint(tvThemes, themesState, COLOR_ACCENT);
        else if (themesState.startsWith("正常目录")) paint(tvThemes, themesState, COLOR_TEXT);
        else if (themesState.contains("读不了") || themesState.contains("无法")) paint(tvThemes, themesState, COLOR_WARN);
        else paint(tvThemes, themesState, COLOR_SUB);

        if (!rootChecked) paint(tvRoot, "检测中…", COLOR_SUB);
        else paint(tvRoot, rootReady ? "可用" : "暂不可用（授权未通过或通道不可见）",
                rootReady ? COLOR_ACCENT : COLOR_WARN);

        String sh = ShizukuBridge.state();
        paint(tvShizuku, sh, sh.startsWith("已授权") ? COLOR_ACCENT : COLOR_WARN);
        paint(tvChannel, channelText, COLOR_SUB);
        boolean hasRoot = rootChecked && rootReady;
        if (btnInstall != null) btnInstall.setVisibility(View.VISIBLE);
        if (tvRiskNote != null) tvRiskNote.setVisibility(View.VISIBLE);
        if (btnStoreImport != null) btnStoreImport.setVisibility(hasRoot ? View.GONE : View.VISIBLE);
        if (tvNoRootHint != null) tvNoRootHint.setVisibility(hasRoot ? View.GONE : View.VISIBLE);
    }


    private void paint(TextView v, String text, int color) {
        v.setText(text);
        v.setTextColor(color);
    }


    private String brief(String text) {
        String[] lines = text.split("\r?\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length && i < 3; i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines[i]);
        }
        if (sb.length() > 220) sb.setLength(220);
        if (lines.length > 3) sb.append("\n…（详见诊断信息）");
        return sb.toString();
    }

    private void setLog(String text) {
        prefs.edit().putString("last_log_full", text).apply();
        String briefText = brief(text);
        prefs.edit().putString("last_log", briefText).apply();
        if (tvLog != null) tvLog.setText(briefText);
    }

    /**
     * Hook 能不能生效，取决于 LSPosed 是否在运行。没有 LSPosed（本质要 Root）就没有 Hook，
     * 那么「补齐」写进去的主题包也没人读，所以补齐按钮要以这个为前提。
     */


    private void refreshHook() {
        if (stopped || hookChecked || hookChecking) return;
        if (!rootReady) {
            hookChecked = true;
            hookUnknown = true;
            render();
            return;
        }
        hookChecking = true;
        submit(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                boolean unknown = false;
                try {
                    ShellRunner.Result r = RootShell.shell("id -u; " + EnvCheck.lspdProbe(), 10000);
                    ok = r.ok() && EnvCheck.lspdRunning(r.out);
                    unknown = !r.ok();
                } catch (Throwable t) {
                    unknown = true;
                }
                final boolean ready = ok;
                final boolean unk = unknown;
                post(new Runnable() {
                    @Override
                    public void run() {
                        hookChecking = false;
                        hookChecked = true;
                        hookReady = ready;
                        hookUnknown = unk;
                        render();
                    }
                });
            }
        });
    }

    private void refreshRoot() {
        if (stopped || rootChecking) return;
        if (rootChecked) {
            refreshStore();
            return;
        }
        rootChecking = true;
        submit(new Runnable() {
            @Override
            public void run() {
                final boolean ok = RootShell.available();
                post(new Runnable() {
                    @Override
                    public void run() {
                        rootChecking = false;
                        rootChecked = true;
                        rootReady = ok;
                        // 首次探测可能跑在 Root 就绪之前（那时只能用 shell 身份，看不到 /data/adb），Root 一到就重测
                        if (ok && hookChecked && !hookReady && hookUnknown) {
                            hookChecked = false;
                            hookUnknown = false;
                        }
                        render();
                        refreshGuide();
                        refreshStore();
                        if (!hookChecked) refreshHook();
                    }
                });
            }
        });
    }

    /**
     * 通道选择：有 Root 就优先 Root —— 读 Android/data、写 /data/theme 只有 Root 能保证；
     * Shizuku 的 shell（uid 2000, u:r:ksu:s0）会被外部存储的 FUSE 拒掉，只能做 pm 类操作。
     * 返回 true 表示走 Shizuku。
     */
    private boolean useShizukuChannel() {
        return !(rootChecked && rootReady) && ShizukuBridge.granted();
    }

    // ================================================================ 引导
    // ---------------------------------------------------------------- 引导

    /**
     * 引导步骤：1=选 .theme 并拉起商店详情页 2=等商店应用完成 3=锁定 4=全部完成。
     */
    private int guideStep() {
        String uri = prefs.getString("theme_uri", "");
        boolean picked = !uri.isEmpty() && themeUriOk;
        boolean locked = themesState.startsWith("已锁定");
        if (!picked) return 1;
        if (!appliedConfirmed()) return 2;
        // ThemeFree（商店按钮层/试用层）已并入主程序：试用到期不会恢复默认，
        // 锁定不再是必需步骤；保留「手动操作」里的锁定按钮作为可选保险。
        return 4;
    }

    /**
     * 「选的这个 .theme 已经被商店应用了」怎么判：
     * A) 用户点过「我在商店点过免费试用」→ ack_at >= pick_at；
     * B) 自动：/data/theme 的修改时间晚于选文件时间；
     * C) 老数据（没有 pick_at）：以系统状态或历史确认为准。
     */
    private boolean appliedConfirmed() {
        long pickAt = prefs.getLong("pick_at", 0L);
        long ackAt = prefs.getLong("ack_at", 0L);
        if (pickAt <= 0) return themeApplied || ackAt > 0;
        if (ackAt >= pickAt) return true;
        return themeApplied && themeMtime >= pickAt;
    }

    private String pickedName() {
        String n = prefs.getString("theme_name", "");
        if (n == null) n = "";
        n = n.trim();
        return n.isEmpty() ? "（未记录文件名）" : n;
    }

    private String guideTitle(int step) {
        switch (step) {
            case 1: return "第 1 步 / 共 3 步：选择主题文件";
            case 2: return "第 2 步 / 共 3 步：在商店应用主题";
            case 3: return "第 3 步（可选）：锁定主题";
            default: return "主题引导已完成";
        }
    }

    private String guideBody(int step) {
        switch (step) {
            case 1:
                return "列表会显示存储根目录及夸克下载目录中，名称含 ColorOS 的 .theme、.exe 或 .7z 文件。\n"
                        + "找不到所需文件时，可自行选择 .theme，或打开文件管理。\n"
                        + "选中文件后会准备副本并打开主题商店，还需在商店中完成应用。";
            case 2:
                return "已选文件：" + pickedName() + "\n"
                        + "请在主题商店中点「免费试用」或「应用」，等待完成。\n"
                        + "返回后若未自动进入下一步，请确认主题已应用，再点下方按钮。\n"
                        + "需要重选时，点「重新选择」。";
            case 3:
                return "试用到期后，商店可能恢复默认主题。锁定会限制商店运行和缓存写入，以阻止恢复；效果因系统和商店版本而异。\n"
                        + "更换主题前请先解锁。";
            default:
                return "主题已应用并确认；防试用回退由模块内置（商店按钮层）接管，锁定不再是必需步骤。\n"
                        + "如需更换，点「更换主题」并按提示操作；需要额外保险可在「工具」里锁定。\n";
        }
    }

    private void guideAction(int step) {
        if (!channelReady()) {
            shizukuSetup();
            return;
        }
        if (step == 1 && ((storeSuspendedKnown && storeSuspended)
                || themesState.startsWith("已锁定"))) {
            handleLockedState();
            return;
        }
        switch (step) {
            case 1:
                pickTheme();
                break;
            case 2:
                confirmApplied();
                break;
            case 3:
                changeTheme(true);
                break;
            default:
                startChangeTheme();
                break;
        }
    }

    /** 第 2 步人工确认：/data/theme 的 mtime 没刷新时也能继续，避免卡在这一步。 */
    private void confirmApplied() {
        prefs.edit().putLong("ack_at", System.currentTimeMillis() / 1000L).apply();
        setLog("最近操作：已记录用户的应用确认（非自动验证）");
        toast("已记录你的确认，继续锁定步骤。");
        refreshGuide();
    }

    /** 第 2 步退回第 1 步：清掉这次的选择，重新列出扫描结果让用户重选。 */
    private void backToPick() {
        prefs.edit().remove("pick_at")
                .remove("ack_at")
                .putString("theme_uri", "")
                .putString("theme_name", "").apply();
        scannedThemes.clear();
        scannedSizes.clear();
        lastScanAt = 0;
        setLog("最近操作：已退回上一步（重新选 .theme）");
        toast("已返回选择步骤，请重新选择主题文件。");
        refreshGuide();
    }
    /** 全部完成后再换主题：先让用户去商店恢复默认主题，再把这套状态清掉重走一遍。 */
    private void startChangeTheme() {
        if (!canShowDialog()) {
            toast("请回到 MCTGA 前台后重试。");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("更换主题")
                .setMessage("建议先恢复默认主题，再应用新主题，"
                        + "避免旧主题状态影响导入。\n\n"
                        + "1. 打开「我的资源」，选择「默认主题」并恢复。\n"
                        + "2. 返回 MCTGA，确认恢复完成后重新选择。\n\n"
                        + "打开商店前会尝试解锁并解冻，请留意操作结果。")
                .setPositiveButton("前往我的资源", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        // 换主题一律回到第 1 步：清掉这次的选择，免得回来还停在第 2 步确认旧文件
                        resetForNewTheme();
                        unlockAndOpenStore();
                    }
                })
                .setNeutralButton("已恢复，重新选择", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        resetForNewTheme();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 清掉这一次的选用状态，回到第 1 步重新选（不解锁、不改已经应用的主题）。 */
    private void resetForNewTheme() {
        prefs.edit().remove("pick_at")
                .remove("ack_at")
                .putString("theme_uri", "")
                .putString("theme_name", "").apply();
        themeUriOk = false;
        scannedThemes.clear();
        scannedSizes.clear();
        lastScanAt = 0;
        setLog("最近操作：开始换主题，请重新选 .theme");
        toast("已返回第 1 步，请选择新主题。");
        refreshGuide();
    }

    /** 换主题前打开商店：先解冻 + 删掉 Themes 占位文件，再拉起商店。 */
    private void unlockAndOpenStore() {
        final String pkg = (storePkg == null || storePkg.isEmpty())
                ? "com.heytap.themestore" : storePkg;
        final boolean useRoot = rootReady;
        final boolean viaShizuku = !useRoot && ShizukuBridge.granted();
        setLog("最近操作：开始解冻商店（root=" + useRoot + "）");
        toast("正在解冻主题商店…");
        submit(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    ShellRunner.Result r = sh(ThemeEngine.unlock(pkg, useRoot), 20000, viaShizuku);
                    msg = r.ok() && ThemeEngine.operationSucceeded(r.out, false)
                            ? "已解锁主题并解冻商店" : "解锁结果未确认，请检查权限后刷新状态。";
                } catch (Throwable t) {
                    msg = "解冻失败：" + t;
                }
                final String m = msg;
                post(new Runnable() {
                    @Override
                    public void run() {
                        toast(m);
                        openDefaultThemeList();
                    }
                });
            }
        });
    }

    /** 商店没有公开的“默认主题详情”入口，只能到「我的资源」列表，再点「默认主题」。 */
    private void openDefaultThemeList() {
        String pkg = (storePkg == null || storePkg.isEmpty())
                ? "com.heytap.themestore" : storePkg;
        try {
            Intent i = new Intent();
            i.setComponent(new android.content.ComponentName(pkg,
                    "com.nearme.themespace.activities.MyResourcesUnifiedActivity"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            toast("已打开「我的资源」，点「默认主题」→「恢复默认主题」");
            return;
        } catch (Throwable ignored) {
        }
        openStoreApp();
    }

    private void openStoreApp() {
        String pkg = (storePkg == null || storePkg.isEmpty()) ? "com.heytap.themestore" : storePkg;
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            }
        } catch (Throwable ignored) {
        }
        toast("找不到主题商店");
    }


    private void renderGuide() {
        if (tvGuide == null || btnGuide == null) return;
        renderSteps(channelReady() ? guideStep() : 0);
        // 没通道什么也做不了：扫描、核对、交给商店都要 Shizuku 或 Root
        if (!channelReady()) {
            tvGuide.setText("先连接并授权 Shizuku，或授予 Root 权限\n"
                    + "自动扫描与引导需要可用的特权通道，"
                    + "仅打开 Shizuku 应用并不等于服务已启动。\n\n"
                    + "1. 在 Shizuku 中启动服务。\n"
                    + "2. 返回 MCTGA，点击下方按钮授权。\n"
                    + "3. 授权成功后继续主题引导。");
            tvGuide.setTextColor(COLOR_WARN);
            btnGuide.setText("连接并授权 Shizuku");
            btnGuide.setEnabled(true);
            btnGuide.setAlpha(1f);
            if (btnGuideAlt != null) btnGuideAlt.setVisibility(View.GONE);
            if (guideList != null) guideList.setVisibility(View.GONE);
            return;
        }
        int step = guideStep();
        boolean storeSusp = storeSuspendedKnown && storeSuspended;
        boolean themesEmpty = themesState.startsWith("已锁定");
        if (guideStep() == 1 && (storeSusp || themesEmpty)) {
            String why = storeSusp && themesEmpty ? "主题商店已冻结，主题目录处于锁定状态"
                    : storeSusp ? "主题商店已冻结" : "主题目录处于锁定状态";
            tvGuide.setText("选择主题前，先解除锁定\n" + why
                    + "，可能无法打开商店或更换主题。\n\n"
                    + "点击下方按钮尝试解锁并解冻。确认成功后继续选择主题。");
            tvGuide.setTextColor(COLOR_WARN);
            btnGuide.setText("解锁并解冻商店");
            btnGuide.setEnabled(true);
            btnGuide.setAlpha(1f);
            if (btnGuideAlt != null) btnGuideAlt.setVisibility(View.GONE);
            if (guideList != null) guideList.setVisibility(View.GONE);
            return;
        }
        tvGuide.setText(guideTitle(step) + "\n" + guideBody(step));
        tvGuide.setTextColor(COLOR_TEXT);
        if (step >= 4) {
            btnGuide.setText("更换主题");
            btnGuide.setEnabled(true);
            btnGuide.setAlpha(1f);
        } else {
            btnGuide.setText(guideButtonText(step));
            btnGuide.setEnabled(true);
            btnGuide.setAlpha(1f);
        }
        if (btnGuideAlt != null) {
            if (step == 1 || step == 2) {
                btnGuideAlt.setVisibility(View.VISIBLE);
                btnGuideAlt.setText(step == 1 ? "打开文件管理" : "重新选择");
            } else {
                btnGuideAlt.setVisibility(View.GONE);
            }
        }
        if (step == 1) {
            renderThemeList();
            if (scannedThemes.isEmpty()) scanThemes(false);
        } else if (guideList != null) {
            guideList.setVisibility(View.GONE);
        }
    }

    private String guideButtonText(int step) {
        switch (step) {
            case 1: return "选择主题文件";
            case 2: return "我已在商店完成应用";
            default: return "锁定主题";
        }
    }

    /** 扫根目录 + 夸克网盘两个下载目录里的 ColorOS 主题（含 exe/7z 压缩包）；App 没存储权限，只能走特权通道。 */
    private void scanThemes(boolean force) {
        if (scanning || !channelReady()) return;
        if (!force && System.currentTimeMillis() - lastScanAt < 5000L) return;
        scanning = true;
        lastScanAt = System.currentTimeMillis();
        final boolean viaShizuku = useShizukuChannel();
        submit(new Runnable() {
            @Override
            public void run() {
                // 根目录按时间倒序；夸克目录递归；每行「大小<TAB>路径」
                String cmd = "{ ls -1t /storage/emulated/0/*.theme 2>/dev/null\n"
                        + "  find /storage/emulated/0/Download/QuarkDownloads/CloudDrive"
                        + " /storage/emulated/0/Download/QuarkCloudDrive -maxdepth 3 -type f 2>/dev/null\n"
                        + "} | while read -r p; do\n"
                        + "  case \"$p\" in *.theme|*.exe|*.7z) ;; *) continue;; esac\n"
                        + "  s=$(stat -c %s \"$p\" 2>/dev/null)\n"
                        + "  [ -n \"$s\" ] && printf '%s\\t%s\\n' \"$s\" \"$p\"\n"
                        + "done\n";
                ShellRunner.Result r = sh(cmd, 40000, viaShizuku);
                final java.util.List<String> hits = new java.util.ArrayList<String>();
                final java.util.Map<String, Long> sizes = new java.util.HashMap<String, Long>();
                java.util.Set<String> seen = new java.util.HashSet<String>();
                for (String line : r.out.split("\r?\n")) {
                    String row = line.trim();
                    int tab = row.indexOf('\t');
                    if (tab <= 0) continue;
                    String path = row.substring(tab + 1).trim();
                    long size;
                    try {
                        size = Long.parseLong(row.substring(0, tab).trim());
                    } catch (Throwable t) {
                        continue;
                    }
                    if (!path.endsWith(".theme") && !path.endsWith(".exe") && !path.endsWith(".7z")) {
                        continue;
                    }
                    if (!isColorOsTheme(path)) continue;
                    // 去重：同路径只留一次；同文件名 + 同大小也视为同一份（夸克两个目录是镜像）
                    String key = baseName(path).toLowerCase() + "|" + size;
                    if (!seen.add(key)) continue;
                    hits.add(path);
                    sizes.put(path, size);
                    if (hits.size() >= 12) break;
                }
                post(new Runnable() {
                    @Override
                    public void run() {
                        scanning = false;
                        scannedThemes = hits;
                        scannedSizes = sizes;
                        renderThemeList();
                    }
                });
            }
        });
    }

    /** 把扫描结果画成按钮，点一下就走「复制/解压 → 打开免费试用页」。 */
    private void renderThemeList() {
        if (guideList == null) return;
        guideList.removeAllViews();
        boolean show = channelReady() && guideStep() == 1;
        guideList.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        TextView head = new TextView(this);
        if (scannedThemes.isEmpty()) {
            head.setText("未找到名称含 ColorOS 的候选文件（扫描范围：根目录及夸克下载目录）。\n"
                    + "可点击「选择主题文件」，或自行打开文件管理。");
        } else {
            head.setText("找到 " + scannedThemes.size()
                    + " 个候选主题文件，选择后前往商店应用：");
        }
        head.setTextSize(11.5f);
        head.setTextColor(COLOR_SUB);
        head.setPadding(0, dp(10), 0, 0);
        guideList.addView(head);
        for (final String path : scannedThemes) {
            String nm = baseName(path);
            String label = nm;
            Long sz = scannedSizes.get(path);
            if (isArchiveFile(nm)) {
                label = nm + "  ·  压缩包" + (sz == null ? "" : " " + humanSize(sz)) + "（选择后解压）";
            }
            TextView b = button(label, BTN_SECONDARY, new Runnable() {
                @Override
                public void run() {
                    useLocalTheme(path);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            b.setLayoutParams(lp);
            b.setTextSize(12.5f);
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            guideList.addView(b);
        }
    }

    /** 点中扫描结果：复制到 下载/MCTGA，再拉起商店详情页。 */
    private void useLocalTheme(final String src) {
        if (!channelReady()) {
            shizukuSetup();
            return;
        }
        if (!isColorOsTheme(src)) {
            toast("文件名未包含 ColorOS，暂不接受。请确认这是兼容主题，而不是只修改扩展名。");
            return;
        }
        final String name = baseName(src);
        final boolean archive = isArchiveFile(name);
        final boolean viaShizuku = useShizukuChannel();
        toast(archive ? "正在解压 " + name + " …" : "正在准备 " + name + " …");
        submit(new Runnable() {
            @Override
            public void run() {
                String dest = null;
                String err = null;
                String finalName = name;
                java.io.File pkg = null;
                try {
                    // App 自己读不了 /storage：让特权通道 cat 源文件，app 把字节写进自己的缓存
                    pkg = stageFile(src, "pkg.bin");
                    java.io.File theme;
                    if (archive) {
                        theme = extractThemeFromArchive(pkg);
                        if (theme == null) throw new java.io.IOException("未能从压缩包中提取 .theme 文件");
                        if (lastEntryName != null && lastEntryName.toLowerCase().endsWith(".theme")) {
                            finalName = lastEntryName;
                        } else {
                            finalName = name.replaceAll("(?i)\\.(exe|7z|zip)$", "") + ".theme";
                        }
                    } else {
                        theme = pkg;
                    }
                    if (!looksLikeZip(theme)) {
                        throw new java.io.IOException("文件格式不符合 .theme 的 ZIP 特征，请检查文件是否完整");
                    }
                    String safe = safeThemeName(finalName);
                    String dir = android.os.Environment
                            .getExternalStoragePublicDirectory(
                                    android.os.Environment.DIRECTORY_DOWNLOADS)
                            .getAbsolutePath() + "/MCTGA";
                    java.io.InputStream in = new java.io.FileInputStream(theme);
                    dest = writeToDownloads(in, theme.length(), safe, dir);
                    in.close();
                    finalName = safe;
                    // 商店按路径读，尽量把权限放开（FUSE 上可能无效，root 下才有实际效果）
                    sh("chmod 0644 " + shq(dest) + " 2>/dev/null\n", 10000, viaShizuku);
                } catch (Throwable t) {
                    err = String.valueOf(t);
                } finally {
                    deleteQuietly(pkg);
                    // 解压出来的临时主题已经写进 下载/MCTGA，不用留着占 80+ MB
                    deleteQuietly(new java.io.File(getCacheDir(), "extracted.theme"));
                    lastEntryName = null;
                }
                final String fDest = dest;
                final String fErr = err;
                final String fName = finalName;
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (fErr != null || fDest == null) {
                            android.util.Log.w("MCTGA", "useLocalTheme fail: " + fErr);
                            setLog("最近操作：准备失败 " + fErr);
                            toast("准备失败：" + fErr);
                            return;
                        }
                        prefs.edit().putString("theme_uri", "file://" + fDest)
                                .putString("theme_name", fName)
                                .putLong("pick_at", System.currentTimeMillis() / 1000L)
                                .putLong("ack_at", 0L).apply();
                        refreshGuide();
                        openThemePreview(fDest);
                    }
                });
            }
        });
    }

    /** 是不是 ColorOS 主题：目前按文件名判定（大小写不敏感）。 */
    private boolean isColorOsTheme(String pathOrName) {
        return pathOrName != null && pathOrName.toLowerCase().contains("coloros");
    }

    private String baseName(String path) {
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }

    /** 单引号转义，拼 shell 路径用。 */
    private String shq(String s) {
        return ThemeEngine.quote(s == null ? "" : s);
    }

    /** .exe / .7z 当压缩包处理（夸克网盘下来的主题多为 7-Zip SFX，扩展名是 exe）。 */
    private boolean isArchiveFile(String name) {
        if (name == null) return false;
        String n = name.toLowerCase();
        return n.endsWith(".exe") || n.endsWith(".7z");
    }

    private String safeThemeName(String raw) {

        String safe = raw == null ? "" : raw.replaceAll("[/\\\\:*?\"<>|]", "_").trim();
        if (safe.isEmpty()) safe = "theme.theme";
        if (!safe.toLowerCase().endsWith(".theme")) safe = safe + ".theme";
        return safe;
    }

    /**
     * 把外部路径的文件流式搬进 app 自己的缓存：shell 有读权限，app 有写自己目录的权限，
     * 中间不落任何 app 读不了的中间文件。
     */
    private java.io.File stageFile(String src, String dstName) throws Exception {
        final boolean viaShizuku = useShizukuChannel();
        // 先问一下源文件多大：读取中途被截断是最容易让商店「读不出来」的原因
        long expect = -1;
        try {
            ShellRunner.Result st = sh("stat -c %s " + shq(src) + "\n", 15000, viaShizuku);
            expect = Long.parseLong(st.out.trim());
        } catch (Throwable ignored) {
        }
        java.io.File dst = new java.io.File(getCacheDir(), dstName);
        Process p = viaShizuku
                ? ShizukuBridge.process("cat " + shq(src))
                : RootShell.process("cat " + shq(src));
        java.io.InputStream in = p.getInputStream();
        java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
        long total = 0;
        try {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
            }
        } finally {
            try { out.close(); } catch (Throwable ignored) { }
            try { in.close(); } catch (Throwable ignored) { }
        }
        int code;
        try {
            code = p.waitFor();
        } catch (Throwable t) {
            code = -1;
        }
        if (code != 0 || total == 0 || (expect > 0 && total != expect)) {
            deleteQuietly(dst);
            throw new java.io.IOException("读取源文件失败或不完整（" + total + " / "
                    + (expect > 0 ? expect : -1) + " 字节，exit=" + code + "）");
        }
        return dst;
    }

    /** .theme 本体是 zip，用来挡掉解压出来不是主题包的情况。 */
    private boolean looksLikeZip(java.io.File f) {
        java.io.InputStream in = null;
        try {
            in = new java.io.FileInputStream(f);
            int a = in.read();
            int b = in.read();
            return a == 'P' && b == 'K';
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    /** 找 7z 签名偏移（SFX exe 前半段是 PE 头，真正的 7z 数据在后面）；没有返回 -1。 */
    private long find7zOffset(java.io.File f) {
        byte[] sig = {0x37, 0x7A, (byte) 0xBC, (byte) 0xAF, 0x27, 0x1C};
        java.io.InputStream in = null;
        try {
            in = new java.io.BufferedInputStream(new java.io.FileInputStream(f), 1 << 16);
            long pos = 0;
            int matched = 0;
            int b;
            while ((b = in.read()) >= 0) {
                if ((byte) b == sig[matched]) {
                    matched++;
                    if (matched == sig.length) return pos - sig.length + 1;
                } else {
                    matched = (byte) b == sig[0] ? 1 : 0;
                }
                pos++;
            }
        } catch (Throwable t) {
            android.util.Log.w("MCTGA", "7z scan fail " + t);
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
        return -1;
    }

    /** 从 exe/7z 里解出第一个 .theme 到 cache/extracted.theme；条目名记在 lastEntryName。 */
    private java.io.File extractThemeFromArchive(java.io.File pkg) {
        long off = find7zOffset(pkg);
        if (off < 0) return null;
        java.io.File out = new java.io.File(getCacheDir(), "extracted.theme");
        java.nio.channels.FileChannel fc = null;
        org.apache.commons.compress.archivers.sevenz.SevenZFile z = null;
        try {
            fc = new java.io.RandomAccessFile(pkg, "r").getChannel();
            z = new org.apache.commons.compress.archivers.sevenz.SevenZFile(
                    new ShiftChannel(fc, off));
            org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String en = e.getName() == null ? "" : e.getName();
                if (!en.toLowerCase().endsWith(".theme")) continue;
                lastEntryName = baseName(en);
                java.io.FileOutputStream os = new java.io.FileOutputStream(out);
                try {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = z.read(buf)) > 0) os.write(buf, 0, n);
                } finally {
                    os.close();
                }
                // 解出来的长度必须和条目声明一致，否则宁可报错也别把半截文件丢给商店
                if (out.length() != e.getSize()) {
                    android.util.Log.w("MCTGA", "7z extract short: " + out.length() + " / " + e.getSize());
                    deleteQuietly(out);
                    lastEntryName = null;
                    return null;
                }
                return out;
            }
        } catch (Throwable t) {
            android.util.Log.w("MCTGA", "7z extract fail " + t);
        } finally {
            try { if (z != null) z.close(); } catch (Throwable ignored) { }
            try { if (fc != null) fc.close(); } catch (Throwable ignored) { }
        }
        deleteQuietly(out);
        return null;
    }

    /** 把底层文件从某个偏移当作一个新的可读通道，省掉再复制一份 7z 数据。 */
    private static final class ShiftChannel implements java.nio.channels.SeekableByteChannel {
        private final java.nio.channels.FileChannel base;
        private final long off;
        private final long len;
        private long pos;

        ShiftChannel(java.nio.channels.FileChannel base, long off) throws java.io.IOException {
            this.base = base;
            this.off = off;
            this.len = base.size() - off;
        }

        public int read(java.nio.ByteBuffer dst) throws java.io.IOException {
            if (pos >= len) return -1;
            int want = (int) Math.min(dst.remaining(), len - pos);
            java.nio.ByteBuffer tmp = dst.duplicate();
            tmp.limit(tmp.position() + want);
            int n = base.read(tmp, off + pos);
            if (n > 0) {
                dst.position(dst.position() + n);
                pos += n;
            }
            return n;
        }

        public int write(java.nio.ByteBuffer src) {
            throw new UnsupportedOperationException();
        }

        public long position() {
            return pos;
        }

        public java.nio.channels.SeekableByteChannel position(long newPosition) {
            pos = newPosition;
            return this;
        }

        public long size() {
            return len;
        }

        public java.nio.channels.SeekableByteChannel truncate(long size) {
            throw new UnsupportedOperationException();
        }

        public boolean isOpen() {
            return base.isOpen();
        }

        public void close() throws java.io.IOException {
            base.close();
        }
    }

    private String humanSize(long bytes) {
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.1f GB", bytes / 1073741824.0);
        }
        if (bytes >= 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.0f MB", bytes / 1048576.0);
        }
        return String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0);
    }
    /** 查一次「主题是否应用」「/data/theme 的 mtime」「补齐包有几个」，用来推进引导。 */
    private void refreshGuide() {
        final String packsDir = new File(getFilesDir(), "theme-packs").getAbsolutePath();
        final boolean viaShizuku = useShizukuChannel();
        final String uri = prefs.getString("theme_uri", "");
        // theme_uri 指向的文件还在不在：商店导入完成后常把源文件删掉，状态得跟着回退
        String uriCheck = "";
        if (uri.startsWith("file://")) {
            String path = uri.substring(7);
            uriCheck = "echo URIHAS:$( [ -f " + shq(path) + " ] && echo 1 || echo 0 )\n";
        }
        final String extra = uriCheck;
        submit(new Runnable() {
            @Override
            public void run() {
                ShellRunner.Result r = sh("echo APPLIED:$( [ -f /data/theme/com.android.settings ] && echo 1 || echo 0 )\n"
                        + "echo MTIME:$(stat -c %Y /data/theme 2>/dev/null || echo 0)\n"
                        + "echo PACKS:$(ls '" + packsDir + "' 2>/dev/null | wc -l)\n"
                        + extra, 12000, viaShizuku);
                final boolean applied = r.out.contains("APPLIED:1");
                long mtime = 0;
                int packs = 0;
                boolean urihas = false;
                boolean uriChecked = false;
                for (String line : r.out.split("\r?\n")) {
                    if (line.startsWith("PACKS:")) {
                        try { packs = Integer.parseInt(line.substring(6).trim()); } catch (Throwable ignored) { }
                    }
                    if (line.startsWith("MTIME:")) {
                        try { mtime = Long.parseLong(line.substring(6).trim()); } catch (Throwable ignored) { }
                    }
                    if (line.startsWith("URIHAS:")) {
                        uriChecked = true;
                        urihas = line.contains("URIHAS:1");
                    }
                }
                final boolean fUriOk = uriChecked ? urihas : checkContentUri(uri);
                final int packCount = packs;
                final long fmtime = mtime;
                post(new Runnable() {
                    @Override
                    public void run() {
                        themeApplied = applied;
                        themeMtime = fmtime;
                        themeUriOk = uri.isEmpty() ? false : fUriOk;
                        packsCount = packCount;
                        renderGuide();
                    }
                });
            }
        });
    }

    /** content:// 的可用性只能用 Java 试读；file:// 交给 shell 判断（app 自己 stat 不了 /storage）。 */
    private boolean checkContentUri(String uri) {
        if (uri == null || uri.isEmpty()) return false;
        if (uri.startsWith("file://")) return true;
        java.io.InputStream in = null;
        try {
            in = getContentResolver().openInputStream(android.net.Uri.parse(uri));
            if (in == null) return false;
            return in.read() >= 0;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    private void refreshStore() {
        if (querying.get()) return;
        final String pkg = storePkg;
        if (!ThemeEngine.allowed(pkg)) {
            themesState = "未确定主题商店";
            storeSuspendedKnown = false;
            render();
            return;
        }
        final boolean viaShizuku = useShizukuChannel();
        querying.set(true);
        submit(new Runnable() {
            @Override
            public void run() {
                ShellRunner.Result r = sh(ThemeEngine.inspect(pkg), 15000, viaShizuku);
                final String state = ThemeEngine.state(r.out);
                final String uid = ThemeEngine.uid(r.out);
                final boolean suspended = isSuspended(pkg, r.out);
                final boolean timeout = r.timedOut;
                post(new Runnable() {
                    @Override
                    public void run() {
                        querying.set(false);
                        if (stopped || !pkg.equals(storePkg)) return;
                        storeSuspended = suspended;
                        storeSuspendedKnown = !timeout;
                        themesState = describe(state, suspended, timeout);
                        channelText = !r.out.contains("UID:") ? "不可用"
                                : ("0".equals(uid)
                                        ? (viaShizuku ? "Shizuku（root）" : "su（root）")
                                        : "Shizuku（shell 2000）")
                                        + ("INACCESSIBLE".equals(state) ? " · 无目录权限" : "");
                        render();
                        refreshGuide();
                    }
                });
            }
        });
    }


    private String describe(String state, boolean suspended, boolean timeout) {
        String suffix = suspended ? " · 商店已冻结" : "";
        if (timeout) return "查询超时";
        if ("EMPTY".equals(state)) return "已锁定（空文件）" + suffix;
        if ("DIRECTORY".equals(state)) return "正常目录" + suffix;
        if ("ABSENT".equals(state)) return "不存在（还没导入）" + suffix;
        if ("CONFLICT".equals(state)) return "同名文件冲突" + suffix;
        if ("INACCESSIBLE".equals(state)) return "目录读不了";
        return "未知（无特权通道）";
    }

    private boolean isSuspended(String pkg, String out) {
        try {
            return getPackageManager().isPackageSuspended(pkg);
        } catch (Throwable t) {
            for (String line : out.split("\r?\n")) {
                String s = line.trim();
                if (s.startsWith("SUSPENDED:")) return "true".equals(s.substring(10).trim());
            }
            return false;
        }
    }

    // ================================================================ 特权通道

    private ShellRunner.Result sh(String script, long timeout, boolean viaShizuku) {
        return viaShizuku ? ShizukuBridge.shell(script, timeout) : RootShell.shell(script, timeout);
    }

    /** 商店被挂起 / Themes 是空占位文件，任一成立就主动问一次要不要处理。 */
    private void handleLockedState() {
        final String pkg = (storePkg == null || storePkg.isEmpty())
                ? "com.heytap.themestore" : storePkg;
        final boolean useRoot = rootReady;
        final boolean viaShizuku = !useRoot && ShizukuBridge.granted();
        toast("正在解冻主题商店…");
        submit(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    ShellRunner.Result r = sh(ThemeEngine.unlock(pkg, useRoot), 20000, viaShizuku);
                    msg = r.ok() && ThemeEngine.operationSucceeded(r.out, false)
                            ? "已解除锁定并解冻商店" : "处理未确认（检查 Root / Shizuku）";
                } catch (Throwable t) {
                    prefs.edit().putString("last_error", "handleLockedState: " + t).apply();
                    msg = "处理失败：" + t;
                }
                final String m = msg;
                post(new Runnable() {
                    @Override
                    public void run() {
                        toast(m);
                        refresh();
                    }
                });
            }
        });
    }

    private boolean channelReady() {
        return ShizukuBridge.granted() || rootReady;
    }

    private void requireChannel() {
        if (!canShowDialog()) {
            toast("需要 Shizuku 或 Root");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("需要操作权限")
                .setMessage("Shizuku 未授权，Root 也不可用。\n\n"
                        + "· 冻结或解冻商店：需要 Root 或 Shizuku 授权。\n"
                        + "· 锁定或解锁主题：还需通道能访问商店目录。MCTGA 不写入 /data/theme。")
                .setPositiveButton("去授权", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        shizukuSetup();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ================================================================ 商店识别

    private boolean isInstalled(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private List<String> installedCandidates() {
        List<String> list = new ArrayList<String>();
        for (String p : CANDIDATES) if (isInstalled(p)) list.add(p);
        return list;
    }

    private boolean looksLikeStore(String pkg) {
        try {
            if (getPackageManager().getLaunchIntentForPackage(pkg) != null) return true;
        } catch (Throwable ignored) {
        }
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(
                    pkg, PackageManager.GET_ACTIVITIES);
            if (pi.activities != null) {
                for (android.content.pm.ActivityInfo ai : pi.activities) {
                    String n = ai.name;
                    if (n == null) continue;
                    if (n.contains("LocalProductListActivity") || n.contains("ThemeActivity")
                            || n.contains("ThemeDetailActivity")) return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void detectStore() {
        List<String> installed = installedCandidates();
        String saved = prefs.getString("store_pkg", "");
        if (ThemeEngine.allowed(saved) && installed.contains(saved)) {
            storePkg = saved;
            return;
        }
        List<String> stores = new ArrayList<String>();
        for (String pkg : installed) if (looksLikeStore(pkg)) stores.add(pkg);
        if (stores.size() == 1) {
            storePkg = stores.get(0);
            prefs.edit().putString("store_pkg", storePkg).apply();
        } else if (installed.contains(storePkg)) {
            // 保持现有选择
        } else {
            storePkg = "";
        }
    }

    private void switchStore() {
        if (changing.get()) {
            toast("正在操作，请稍候");
            return;
        }
        final List<String> stores = new ArrayList<String>();
        String saved = prefs.getString("store_pkg", "");
        for (String pkg : installedCandidates()) {
            if (looksLikeStore(pkg) || pkg.equals(saved)) stores.add(pkg);
        }
        if (stores.isEmpty()) {
            toast("没有找到可确认的主题商店");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("选择主题商店")
                .setItems(stores.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int index) {
                        storePkg = stores.get(index);
                        prefs.edit().putString("store_pkg", storePkg).apply();
                        themesState = "检测中…";
                        storeSuspendedKnown = false;
                        refresh();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ================================================================ 主题常驻

    private void changeTheme(final boolean lock) {
        if (!channelReady()) {
            requireChannel();
            return;
        }
        final String pkg = storePkg;
        if (!ThemeEngine.allowed(pkg) || !isInstalled(pkg) || (lock && !looksLikeStore(pkg))) {
            toast("请先确定主题商店");
            return;
        }
        if (android.os.Process.myUid() / 100000 != 0) {
            toast("仅支持主用户");
            return;
        }
        if (themesState.contains("读不了")) {
            showNoDataAccess();
            return;
        }
        if (!changing.compareAndSet(false, true)) {
            toast("已有操作正在执行，请稍候。");
            return;
        }
        toast(lock ? "正在锁定…" : "正在解锁…");
        final boolean viaShizuku = useShizukuChannel();
        submit(new Runnable() {
            @Override
            public void run() {
                ShellRunner.Result result;
                try {
                    boolean allowRoot = uidOf(viaShizuku) == 0;
                    String script = lock ? ThemeEngine.lock(pkg, allowRoot)
                            : ThemeEngine.unlock(pkg, allowRoot);
                    result = sh(script, 45000, viaShizuku);
                    if (result.ok() && !ThemeEngine.operationSucceeded(result.out, lock)) {
                        result = new ShellRunner.Result(-2, false, result.out,
                                result.err + "\n缺少最终校验标记");
                    }
                } catch (Throwable t) {
                    result = new ShellRunner.Result(-1, false, "", String.valueOf(t));
                } finally {
                    changing.set(false);
                }
                final ShellRunner.Result fin = result;
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (fin.ok()) {
                            String msg = fin.out.contains("RESULT:ALREADY_UNLOCKED")
                                    ? "当前已解锁"
                                    : fin.out.contains("RESULT:ALREADY_LOCKED")
                                    ? "主题已锁定（原本就是锁定状态）"
                                    : (lock ? "主题已锁定" : "已解锁");
                            toast(msg);
                            setLog("最近操作：" + msg);
                        } else {
                            finishWithError(lock ? "锁定未完成" : "解锁未完成", fin, lock);
                        }
                        refresh();
                    }
                });
            }
        });
    }

    private void finishWithError(String title, ShellRunner.Result r, boolean lock) {
        String hint = hintFor(r, lock);
        setLog("最近操作：" + title + "\n" + hint);
        if (!canShowDialog()) return;
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(hint + "\n\n" + r.text())
                .setPositiveButton("知道了", null)
                .show();
    }

    private String hintFor(ShellRunner.Result r, boolean lock) {
        String all = r.out + "\n" + r.err;
        if (r.timedOut) return "操作超时，结果未确认。请先刷新状态，不要立即重复执行；通道异常时再检查 Root 或 Shizuku。";
        if (all.contains("SHELL_IDENTITY_REQUIRED")) return "当前权限不足，请检查 Root 或 Shizuku 授权。技术信息：需要 UID 0 或 2000。";
        if (all.contains("OWNER_PROFILE_REQUIRED")) return "仅支持手机主用户，请勿在应用分身、系统分身或访客中使用。";
        if (all.contains("DIRECTORY_ACCESS") || all.contains("Permission denied")) {
            return "读不到商店目录：需要能用 Android/data 的身份（无线调试/ADB 启动的 Shizuku，或 Root）。";
        }
        if (all.contains("PATH_MISMATCH") || all.contains("SYMLINK") || all.contains("CONFLICT")) {
            return "目录状态异常，已停止操作以保留数据。";
        }
        if (all.contains("SUSPEN")) return "商店冻结状态未确认，请刷新后核对；详细结果见下方输出。";
        if (all.contains("PLACEHOLDER_CREATE")) return "占位文件创建失败：商店目录不可写，或已存在同名文件。";
        if (all.contains("EXISTING_FILE")) return "Themes 已是非空文件，已停止以保留原数据。";
        if (all.contains("BACKUP_FAILED") || all.contains("RESTORE_FAILED")) {
            return "移动或还原主题目录失败，操作可能只完成了一部分。请先刷新状态再处理。";
        }
        return lock ? "锁定没有完成。" : "解锁没有完成。";
    }

    private void showNoDataAccess() {
        if (!canShowDialog()) {
            toast("当前身份读不到 Android/data");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("当前身份读不到 Android/data")
                .setMessage("当前通道无法访问 "
                        + "Android/data，暂时无法执行主题目录的锁定或解锁。\n\n"
                        + "· 冻结或解冻商店：可尝试，仍以执行结果为准。\n"
                        + "· 锁定或解锁主题：需可访问该目录的 Root 或 Shizuku 通道。\n\n"
                        + "请检查服务启动方式与授权，再返回刷新状态。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private void storeAction(final boolean unsuspend) {
        if (!channelReady()) {
            requireChannel();
            return;
        }
        final String pkg = storePkg;
        if (!ThemeEngine.allowed(pkg) || !isInstalled(pkg)) {
            toast("请先确定主题商店");
            return;
        }
        final boolean viaShizuku = useShizukuChannel();
        if (!changing.compareAndSet(false, true)) {
            toast("已有操作正在执行，请稍候。");
            return;
        }
        toast(unsuspend ? "正在解冻商店…" : "正在冻结商店…");
        submit(new Runnable() {
            @Override
            public void run() {
                final ShellRunner.Result r = sh(
                        unsuspend ? ThemeEngine.unsuspend(pkg) : ThemeEngine.suspend(pkg),
                        30000, viaShizuku);
                final boolean ok = r.ok() && (r.out.contains("RESULT:UNSUSPENDED")
                        || r.out.contains("RESULT:SUSPENDED"));
                changing.set(false);
                post(new Runnable() {
                    @Override
                    public void run() {
                        String what = unsuspend ? "解冻商店" : "冻结商店";
                        if (ok) {
                            toast(unsuspend ? "商店已解冻" : "商店已冻结");
                            setLog("最近操作：" + what + " 完成");
                        } else {
                            finishWithError(what + " 未完成", r, !unsuspend);
                        }
                        refresh();
                    }
                });
            }
        });
    }

    // ================================================================ 安装 / 生效

    private void openFileManager() {
        for (String pkg : new String[]{"com.coloros.filemanager", "com.oplus.filemanager"}) {
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i != null) {
                    startActivity(i);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        toast("没有找到系统文件管理");
    }

    private void pickTheme() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        // 尽量从上次选的目录 / 下载目录打开，少让用户翻文件夹（不认这个 extra 的选择器会忽略）
        try {
            String last = prefs.getString("theme_uri", "");
            i.putExtra("android.provider.extra.INITIAL_URI", last.isEmpty()
                    ? android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    : Uri.parse(last));
        } catch (Throwable ignored) {
        }
        try {
            startActivityForResult(i, REQ_PICK);
        } catch (Throwable t) {
            toast("打开文件选择器失败：" + t);
        }
    }

    private String queryName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String n = c.getString(idx);
                    if (n != null && !n.isEmpty()) return n;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        String last = uri.getLastPathSegment();
        return last == null ? uri.toString() : last;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQ_PICK) return;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable ignored) {
        }
        String name = queryName(uri);
        if (!isColorOsTheme(name)) {
            toast("文件名未包含 ColorOS，暂不接受。名称校验不代表已验证主题兼容性。");
            setLog("最近操作：已拒绝 " + name + "\n文件名未包含 ColorOS，未继续导入。");
            refreshGuide();
            return;
        }
        // 每次重新选文件都清掉上一次的「已应用」确认，引导才会重新问一遍。
        long now = System.currentTimeMillis() / 1000L;
        prefs.edit().putString("theme_uri", uri.toString())
                .putString("theme_name", name)
                .putLong("pick_at", now)
                .putLong("ack_at", 0L).apply();
        refreshGuide();
        handoffTheme(uri);
    }


    /** 选中的 .theme 交给主题商店：流式直写 Download/MCTGA，再打开商店详情页，不写 /data/theme。 */
    private void handoffTheme(final Uri uri) {
        final String name = queryName(uri);
        final long size = querySize(uri);
        toast("正在交给主题商店…");
        submit(new Runnable() {
            @Override
            public void run() {
                String dest = null;
                String err = null;
                java.io.InputStream in = null;
                try {
                    String safe = safeThemeName(name);
                    String dir = android.os.Environment
                            .getExternalStoragePublicDirectory(
                                    android.os.Environment.DIRECTORY_DOWNLOADS)
                            .getAbsolutePath() + "/MCTGA";
                    in = getContentResolver().openInputStream(uri);
                    if (in == null) throw new java.io.IOException("无法读取所选文件");
                    dest = writeToDownloads(in, size, safe, dir);
                    if (rootReady && dest != null) {
                        // 有 root 时补一次 chmod，保证商店按路径一定能读到
                        RootShell.shell("chmod 0644 " + shq(dest), 10000);
                    }
                } catch (Throwable t) {
                    err = String.valueOf(t);
                } finally {
                    if (in != null) {
                        try { in.close(); } catch (Throwable ignored) { }
                    }
                }
                final String fDest = dest;
                final String fErr = err;
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (fErr != null || fDest == null) {
                            toast("保存失败：" + fErr);
                            return;
                        }
                        openThemePreview(fDest);
                    }
                });
            }
        });
    }

    /** 所选文件的大小；取不到返回 -1（-1 时不做「同名同大小复用」）。 */
    private long querySize(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx);
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return -1L;
    }

    /** 用 MediaStore 把流直接写进 下载/MCTGA（API 29+ 不需要存储权限）；返回真实文件路径。 */
    private String writeToDownloads(java.io.InputStream src, long size, String name, String dir)
            throws Exception {
        android.content.ContentResolver cr = getContentResolver();
        android.net.Uri collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI;

        // 同名同大小才复用；而且必须确认那个文件真的还在——只信 MediaStore 的记录会拿到已删文件
        if (size > 0) {
            android.database.Cursor c = cr.query(collection,
                    new String[]{android.provider.MediaStore.Downloads._ID,
                            android.provider.MediaStore.Downloads.DISPLAY_NAME},
                    android.provider.MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                            + android.provider.MediaStore.Downloads.SIZE + "=? AND "
                            + android.provider.MediaStore.Downloads.RELATIVE_PATH + " LIKE ?",
                    new String[]{name, String.valueOf(size), "Download/MCTGA%"},
                    android.provider.MediaStore.Downloads._ID + " DESC");
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        String realName = c.getString(1);
                        android.net.Uri row = android.content.ContentUris.withAppendedId(collection, id);
                        android.content.res.AssetFileDescriptor fd = null;
                        try {
                            fd = cr.openAssetFileDescriptor(row, "r");
                            if (fd != null && fd.getLength() == size) {
                                return dir + "/" + realName;
                            }
                        } catch (Throwable ignored) {
                            // 文件已经没了，下面把这行清掉重新写
                        } finally {
                            try { if (fd != null) fd.close(); } catch (Throwable ignored) { }
                        }
                        try { cr.delete(row, null, null); } catch (Throwable ignored) { }
                    }
                } finally {
                    c.close();
                }
            }
        }

        android.content.ContentValues v = new android.content.ContentValues();
        v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/MCTGA/");
        v.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
        v.put(android.provider.MediaStore.Downloads.IS_PENDING, 1);
        android.net.Uri item = cr.insert(collection, v);
        if (item == null) throw new java.io.IOException("系统拒绝写入下载目录");
        try {
            java.io.OutputStream os = cr.openOutputStream(item);
            if (os == null) throw new java.io.IOException("打不开目标文件");
            byte[] buf = new byte[65536];
            int n;
            while ((n = src.read(buf)) > 0) os.write(buf, 0, n);
            os.close();
            android.content.ContentValues done = new android.content.ContentValues();
            done.put(android.provider.MediaStore.Downloads.IS_PENDING, 0);
            cr.update(item, done, null, null);
        } catch (Exception e) {
            cr.delete(item, null, null);
            throw e;
        }
        String real = name;
        android.database.Cursor c2 = cr.query(item,
                new String[]{android.provider.MediaStore.Downloads.DISPLAY_NAME},
                null, null, null);
        if (c2 != null) {
            try {
                if (c2.moveToFirst()) real = c2.getString(0);
            } finally {
                c2.close();
            }
        }
        return dir + "/" + real;
    }

    private void deleteQuietly(java.io.File f) {
        try {
            if (f != null && f.isFile()) f.delete();
        } catch (Throwable ignored) {
        }
    }

    /** 启动时清掉上一轮遗留的大副本；仍被当作主题来源的那份要留着。 */
    /** 启动时清掉上一轮遗留的中转文件；import.theme 可能正被补齐使用，10 分钟内的不动。 */
    private void cleanupCacheCopies() {
        java.io.File c = getCacheDir();
        // 旧版本（流式改造前）留下的副本，现在不写了，只做清理
        deleteQuietly(new java.io.File(c, "handoff.theme"));
        java.io.File imp = new java.io.File(c, "import.theme");
        if (System.currentTimeMillis() - imp.lastModified() > 10 * 60 * 1000L) deleteQuietly(imp);
        // 解压 exe/7z 的中转文件（正常流程自己会删，这里兜底崩溃残留）
        deleteQuietly(new java.io.File(c, "pkg.bin"));
        deleteQuietly(new java.io.File(c, "extracted.theme"));
    }

    /** 调商店自己的主题详情页；文件管理点 .theme 用的就是这套 action + extra。 */
    private void openThemePreview(final String path) {
        final String pkg = (storePkg == null || storePkg.isEmpty()) ? "com.heytap.themestore" : storePkg;
        if (!channelReady()) {
            // 没有特权通道就没法 force-stop，商店可能仍显示上一次的主题
            if (tryPreview(pkg, path)) return;
            setLog("最近操作：打不开主题商店详情页\n文件已放在 " + path);
            toast("打不开主题商店详情页，文件已放在 下载/MCTGA");
            openFileManager();
            return;
        }
        final boolean viaShizuku = useShizukuChannel();
        submit(new Runnable() {
            @Override
            public void run() {
                // 关键：商店会把上一次的本地主题记住，不换进程就一直打开旧的那份——
                // 先结束它的进程，再拉详情页，才能保证加载的是这次的文件。
                sh("pm unsuspend --user 0 " + shq(pkg) + " 2>/dev/null || :\n"
                        + "am force-stop " + shq(pkg) + "\n", 20000, viaShizuku);
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (tryPreview(pkg, path)) return;
                        setLog("最近操作：打不开主题商店详情页\n文件已放在 " + path);
                        toast("打不开主题商店详情页，文件已放在 下载/MCTGA");
                        openFileManager();
                    }
                });
            }
        });
    }

    private boolean tryPreview(String pkg, String path) {
        // 顺序很重要：FileManager 用的是 oppo.intent.action.OPPO_PREVIEW_THEME（本地文件解析分支）；
        // 先试 com.oplus.themestore.action.PREVIEW_THEME 会进另一条分支——页面打开但内容全空。
        String[] actions = {
                "oppo.intent.action.OPPO_PREVIEW_THEME",
                "com.oplus.themestore.action.PREVIEW_THEME",
                "android.intent.action.OPPO_PREVIEW_THEME",
        };
        for (String action : actions) {
            try {
                Intent i = new Intent(action);
                i.setPackage(pkg);
                i.putExtra("preview_theme_path", path);
                i.putExtra("oppo_preview_theme_path", path);
                i.putExtra("oplus_preview_theme_path", path);
                // 不加 SINGLE_TOP：商店栈顶已有详情页时会复用旧实例、不重新加载（会显示上一个主题）
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                startActivity(i);
                toast("已请求打开主题详情。加载完成后，请在商店中点「免费试用」或「应用」。");
                return true;
            } catch (Throwable t) {
                android.util.Log.w("MCTGA", "preview fail " + action + " -> " + t);
            }
        }
        return false;
    }

    private void doInstallTheme() {
        final String uriStr = prefs.getString("theme_uri", "");
        setLog("最近操作：正在校验并补齐 .theme…");
        submit(new Runnable() {
            @Override
            public void run() {
                String message;
                String detail;
                try {
                    File cache = new File(getCacheDir(), "import.theme");
                    boolean copied = false;
                    // 扫描出来的主题只有文件路径（App 自己读不了 /storage），走特权通道 cp
                    if (uriStr.startsWith("file://") && channelReady()) {
                        String srcPath = Uri.parse(uriStr).getPath();
                        ShellRunner.Result cp = sh("cp -f " + shq(srcPath) + " "
                                + shq(cache.getAbsolutePath()) + "\n", 180000, useShizukuChannel());
                        copied = cp.ok() && cache.length() > 0;
                    }
                    if (!copied) {
                        InputStream in = getContentResolver().openInputStream(Uri.parse(uriStr));
                        if (in == null) throw new java.io.IOException("无法读取所选文件");
                        FileOutputStream out = new FileOutputStream(cache);
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        in.close();
                        out.close();
                    }

                    String cfgText = "";
                    if (rootReady) { try { cfgText = RootShell.shell("cat /data/theme/config 2>/dev/null", 10000).out; } catch (Throwable ignored) { } }
                    int packs = buildPacks(cache, cfgText);
                    if (packs == 0) throw new java.io.IOException("没有可发布的主题包");
                    ShellRunner.Result sync = sh(
                            "set -e\nmkdir -p /data/local/tmp/mctga-packs\n"
                                    + "chmod 755 /data/local/tmp/mctga-packs\n"
                                    + "cp -f " + shq(new File(getFilesDir(), "theme-packs").getAbsolutePath())
                                    + "/* /data/local/tmp/mctga-packs/\n"
                                    + "chmod 644 /data/local/tmp/mctga-packs/*\n"
                                    + "echo RESULT:PACKS_COPIED\n", 30000,
                            !rootReady && ShizukuBridge.granted());
                    if (!sync.ok() || !sync.out.contains("RESULT:PACKS_COPIED"))
                        throw new java.io.IOException("本地包已生成，但发布未确认: " + sync.text());
                    if (rootReady) {
                        ShellRunner.Result stoppedApps = RootShell.shell("am force-stop com.android.contacts && am force-stop com.android.mms", 15000);
                        if (!stoppedApps.ok()) throw new java.io.IOException("资源已发布，目标应用停止未确认: " + stoppedApps.text());
                    }
                    if (packs == 0) {
                        message = "没解出可用的主题包，未写入";
                        detail = "";
                    } else {
                        message = "已准备主题资源：" + packs + " 个包";
                        detail = "未修改 /data/theme；" + (rootReady ? "已停止联系人 / 短信，下次打开加载资源" : "请手动重启联系人 / 短信");
                    }
                } catch (Throwable t) {
                    prefs.edit().putString("last_error", String.valueOf(t)).apply();
                    message = "安装失败：" + t;
                    detail = "";
                }
                final String msg = message;
                final String det = detail;
                post(new Runnable() {
                    @Override
                    public void run() {
                        setLog("最近操作：" + msg + (det.isEmpty() ? "" : "\n" + det));
                        toast(msg);
                        refresh();
                    }
                });
            }
        });
    }


    /** 从「V17.0.0」这种 ROM 版本得出 17000 形式的 OS 代号。 */
    private int osCode() {
        return OsVersion.major() * 1000;
    }

    /** 从商店写的 config 里取本机 OS 的变体：正式包名 -> 变体成员名。 */
    private java.util.Map<String, String> variantMapFromConfig(String cfg,
            java.util.zip.ZipFile zf, int os) {
        java.util.Map<String, String> map = new java.util.HashMap<String, String>();
        if (cfg == null || cfg.isEmpty() || os == 0) return map;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "\"filePath\"\\s*:\\s*\"(com\\.[A-Za-z0-9._]+?)_(\\d{3})\""
                        + "[\\s\\S]{0,400}?\"themeOsVersion\"\\s*:\\s*\"?(\\d+)").matcher(cfg);
        while (m.find()) {
            if (Integer.parseInt(m.group(3)) != os) continue;
            String base = m.group(1);
            String variant = base + "_" + m.group(2);
            if (zf.getEntry(variant) != null) map.put(base, variant);
        }
        return map;
    }

    /** 兜底：themeInfo 里 version="001,004"，OS17 以上取最高后缀。 */
    private void variantsFromInfo(java.util.zip.ZipFile zf, int os,
            java.util.Map<String, String> map) {
        if (os < 17000) return;
        try {
            java.util.zip.ZipEntry e = zf.getEntry("themeInfo.xml");
            if (e == null) return;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            java.io.InputStream is = zf.getInputStream(e);
            byte[] b = new byte[8192];
            int n;
            while ((n = is.read(b)) > 0) bo.write(b, 0, n);
            is.close();
            String xml = bo.toString("UTF-8");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "<package name=\"(com\\.[A-Za-z0-9._]+)\" version=\"([0-9,]+)\"")
                    .matcher(xml);
            while (m.find()) {
                String base = m.group(1);
                int best = -1;
                for (String v : m.group(2).split(",")) {
                    try {
                        int x = Integer.parseInt(v.trim());
                        if (x > best) best = x;
                    } catch (Throwable ignored) {
                    }
                }
                if (best <= 1) continue;
                String variant = base + "_" + String.format(java.util.Locale.US, "%03d", best);
                if (zf.getEntry(variant) != null) map.put(base, variant);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 合并两种来源：优先商店 config，其次 themeInfo。 */
    private java.util.Map<String, String> variantMap(File theme, String cfgText) {
        java.util.zip.ZipFile zf = null;
        java.util.Map<String, String> map = new java.util.HashMap<String, String>();
        try {
            zf = new java.util.zip.ZipFile(theme);
            int os = osCode();
            map = variantMapFromConfig(cfgText, zf, os);
            if (map.isEmpty()) variantsFromInfo(zf, os, map);
        } catch (Throwable ignored) {
        } finally {
            if (zf != null) try { zf.close(); } catch (Throwable ignored) { }
        }
        return map;
    }

    /** 生成只含 com.* 的规范化副本：本机变体改回正式包名，其它变体丢弃。 */

    /** 把 .theme 里的各包（本机变体 + 匹配的夜间图）写进本应用 files/theme-packs，不动 /data/theme。 */
    /** 从 wallpaper zip 里挑最匹配屏幕宽度的 png，返回原始字节。 */
    private byte[] pickWallpaperPng(java.io.File zip) {
        java.util.zip.ZipFile zf = null;
        try {
            zf = new java.util.zip.ZipFile(zip);
            int want = getResources().getDisplayMetrics().widthPixels;
            java.util.zip.ZipEntry best = null;
            long bestScore = Long.MAX_VALUE;
            java.util.Enumeration<? extends java.util.zip.ZipEntry> es = zf.entries();
            while (es.hasMoreElements()) {
                java.util.zip.ZipEntry e = es.nextElement();
                String n = e.getName();
                if (!n.endsWith(".png")) continue;
                long res = 0;
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("-(\\d+)x(\\d+)").matcher(n);
                if (m.find()) {
                    try {
                        res = Math.min(Long.parseLong(m.group(1)), Long.parseLong(m.group(2)));
                    } catch (Throwable ignored) {
                    }
                }
                long score = res == 0 ? 100000 : Math.abs(res - want);
                if (score < bestScore) {
                    bestScore = score;
                    best = e;
                }
            }
            if (best == null) return null;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            java.io.InputStream is = zf.getInputStream(best);
            byte[] b = new byte[65536];
            int n;
            while ((n = is.read(b)) > 0) bo.write(b, 0, n);
            is.close();
            return bo.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (zf != null) try { zf.close(); } catch (Throwable ignored) { }
        }
    }

    private int buildPacks(File theme, String cfgText) throws Exception {
        java.util.Map<String, String> map = variantMap(theme, cfgText);
        java.util.zip.ZipFile zf = new java.util.zip.ZipFile(theme);
        java.io.File dir = new java.io.File(getFilesDir(), "theme-packs");
        dir.mkdirs();
        int count = 0;
        byte[] buf = new byte[65536];
        try {
            java.util.Set<String> bases = new java.util.LinkedHashSet<String>();
            java.util.Enumeration<? extends java.util.zip.ZipEntry> es = zf.entries();
            while (es.hasMoreElements()) {
                String n = es.nextElement().getName();
                if (!n.startsWith("com.") || n.contains("/")) continue;
                bases.add(n.matches("com\\..+_\\d{3}") ? n.substring(0, n.length() - 4) : n);
            }
            for (String base : bases) {
                String chosen = map.containsKey(base) ? map.get(base) : base;
                java.util.zip.ZipEntry ce = zf.getEntry(chosen);
                if (ce == null) continue;
                java.io.File tmp = new java.io.File(dir, base + ".tmp");
                java.util.zip.ZipOutputStream zo = new java.util.zip.ZipOutputStream(
                        new java.io.BufferedOutputStream(new java.io.FileOutputStream(tmp)));
                java.util.Set<String> names = new java.util.HashSet<String>();
                boolean hasNight = false;
                try {
                    java.util.zip.ZipInputStream zis =
                            new java.util.zip.ZipInputStream(zf.getInputStream(ce));
                    java.util.zip.ZipEntry e;
                    while ((e = zis.getNextEntry()) != null) {
                        if (e.isDirectory()) continue;
                        String nm = e.getName();
                        if (nm.contains("-night")) hasNight = true;
                        names.add(nm);
                        zo.putNextEntry(new java.util.zip.ZipEntry(nm));
                        int n;
                        while ((n = zis.read(buf)) > 0) zo.write(buf, 0, n);
                        zo.closeEntry();
                    }
                    zis.close();
                    if (!hasNight && !base.equals(chosen) && zf.getEntry(base) != null) {
                        java.util.zip.ZipInputStream zis2 =
                                new java.util.zip.ZipInputStream(zf.getInputStream(zf.getEntry(base)));
                        java.util.zip.ZipEntry e2;
                        while ((e2 = zis2.getNextEntry()) != null) {
                            String nm = e2.getName();
                            if (!nm.contains("-night")) continue;
                            if (names.contains(nm) || !names.contains(nm.replace("-night", ""))) continue;
                            zo.putNextEntry(new java.util.zip.ZipEntry(nm));
                            int n;
                            while ((n = zis2.read(buf)) > 0) zo.write(buf, 0, n);
                            zo.closeEntry();
                            names.add(nm);
                        }
                        zis2.close();
                    }
                } finally {
                    zo.close();
                }
                java.io.File out = new java.io.File(dir, base);
                boolean ok = false;
                try {
                    java.util.zip.ZipFile vz = new java.util.zip.ZipFile(tmp);
                    ok = vz.size() > 0;
                    vz.close();
                } catch (Throwable ignored) {
                }
                if (!ok) {
                    tmp.delete();
                    continue;
                }
                if (out.exists()) out.delete();
                if (tmp.renameTo(out)) count++;
            }
            java.util.zip.ZipEntry we = zf.getEntry("wallpaper");
            if (we != null) {
                // 1) 原样保存 wallpaper（zip）
                java.io.File wpt = new java.io.File(dir, "wallpaper.tmp");
                java.io.InputStream wis = zf.getInputStream(we);
                java.io.FileOutputStream wos = new java.io.FileOutputStream(wpt);
                byte[] wb = new byte[65536];
                int wn;
                while ((wn = wis.read(wb)) > 0) wos.write(wb, 0, wn);
                wos.close();
                wis.close();
                java.io.File wout = new java.io.File(dir, "wallpaper");
                if (wout.exists()) wout.delete();
                if (wpt.renameTo(wout)) count++;

                // 2) 顺便解出最匹配屏幕的一张，存成 wallpaper.png
                java.io.InputStream zis = zf.getInputStream(we);
                java.io.File pngTmp = new java.io.File(dir, "wp.png.tmp");
                java.io.FileOutputStream pngOut = new java.io.FileOutputStream(pngTmp);
                byte[] pb = new byte[65536];
                int pn;
                while ((pn = zis.read(pb)) > 0) pngOut.write(pb, 0, pn);
                pngOut.close();
                zis.close();
                byte[] picked = pickWallpaperPng(pngTmp);
                java.io.File pngOutFile = new java.io.File(dir, "wallpaper.png");
                if (picked != null) {
                    if (pngOutFile.exists()) pngOutFile.delete();
                    java.io.FileOutputStream po = new java.io.FileOutputStream(pngOutFile);
                    po.write(picked);
                    po.close();
                }
                pngTmp.delete();
            }
        } finally {
            zf.close();
        }
        return count;
    }




    /** 统一的提示弹窗；不在前台就退化成 toast。 */
    private void showHint(String title, String message, String shortToast) {
        if (!canShowDialog()) {
            toast(shortToast);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }


    private void shizukuSetup() {
        if (ShizukuBridge.granted()) {
            toast("Shizuku 已授权");
            return;
        }
        try {
            if (!ShizukuBridge.connected()) {
                requestBinderBroadcast(false);
                showShizukuGuide();
                return;
            }
            Shizuku.requestPermission(REQ_SHIZUKU);
            toast("已发送授权请求");
        } catch (Throwable t) {
            requestBinderBroadcast(false);
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!ShizukuBridge.granted()) showShizukuGuide();
                }
            }, 1500);
        }
    }

    private void requestBinderBroadcast(boolean silent) {
        try {
            shizukuCallback = new Binder() {
                @Override
                protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                        throws RemoteException {
                    if (code == 1) {
                        IBinder binder = data.readStrongBinder();
                        data.readString();
                        if (binder != null) {
                            rikka.shizuku.Shizuku.onBinderReceived(binder, getPackageName());
                            post(new Runnable() {
                                @Override
                                public void run() {
                                    refresh();
                                }
                            });
                        }
                        return true;
                    }
                    return super.onTransact(code, data, reply, flags);
                }
            };
            Bundle bundle = new Bundle();
            bundle.putBinder("binder", shizukuCallback);
            Intent intent = new Intent("rikka.shizuku.intent.action.REQUEST_BINDER");
            intent.setPackage("moe.shizuku.privileged.api");
            intent.putExtra("data", bundle);
            sendBroadcast(intent);
            if (!silent) toast("已请求连接 Shizuku 服务。");
        } catch (Throwable t) {
            if (!silent) toast("连接 Shizuku 服务失败：" + t);
        }
    }

    private void showShizukuGuide() {
        if (!canShowDialog()) return;
        new AlertDialog.Builder(this)
                .setTitle("需要 Shizuku 授权")
                .setMessage("主题常驻可通过 Shizuku 执行，"
                        + "能否访问商店目录取决于系统和服务启动方式。\n\n"
                        + "1. 在 Shizuku 中通过无线调试或 ADB 启动服务。\n"
                        + "2. 允许 MCTGA 使用 Shizuku。\n"
                        + "3. 返回 MCTGA，刷新状态。")
                .setPositiveButton("打开 Shizuku", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        try {
                            Intent i = getPackageManager().getLaunchIntentForPackage(
                                    "moe.shizuku.privileged.api");
                            if (i != null) startActivity(i);
                            else toast("没有找到 Shizuku 应用");
                        } catch (Throwable t) {
                            toast("打开失败：" + t);
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                          int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SHIZUKU) {
            toast(grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    ? "Shizuku 授权成功" : "Shizuku 授权被拒绝");
            refresh();
        }
    }

    // ================================================================ 诊断 / 关于

    private static final String DIAG_SCRIPT =
            "echo UID:$(id -u)\n"
                    + "id -Z 2>&1\n"
                    + "echo --- 路径 ---\n"
                    + "ls -ld /storage/emulated/0/Android/data 2>&1\n"
                    + "ls /storage/emulated/0/Android/data 2>&1 | head -5\n"
                    + "ls -ld /storage/emulated/0/Android/data/com.heytap.themestore/files 2>&1\n"
                    + "ls -ld /storage/emulated/0/Android/data/com.heytap.themestore/files/Themes 2>&1\n"
                    + "echo --- root ---\n"
                    + "command -v su 2>&1\n"
                    + "/system/bin/su -c 'echo SU_OK' 2>&1\n"
                    + "echo DONE\n";



    /** 可滚动、可复制 / 分享的文本弹窗。 */
    private void showDiagnostics() {
        final boolean viaShizuku = useShizukuChannel();
        toast("正在收集诊断…");
        submit(new Runnable() {
            @Override
            public void run() {
                final ShellRunner.Result r = sh(DIAG_SCRIPT, 30000, viaShizuku);
                String extra = "echo THEME_FILES:$(ls /data/theme 2>/dev/null | wc -l)\n"
                        + "for p in com.android.contacts com.android.mms com.android.settings"
                        + " com.android.systemui; do "
                        + "n=$(unzip -l /data/theme/$p 2>/dev/null | grep -c night); "
                        + "echo NIGHT:$p=$n; done\n"
                        + "T=/storage/emulated/0/Android/data/" + storePkg + "/files/Themes\n"
                        + "echo THEMES:$(stat -c %s \"$T\" 2>/dev/null || echo none)\n"
                        + "echo LOCKDIR:$(ls -d /storage/emulated/0/Android/data/" + storePkg
                        + "/files/.Themes.lockdir-* 2>/dev/null | wc -l)\n"
                        + "echo SUSPEND_ENTRIES:$(dumpsys package " + storePkg
                        + " 2>/dev/null | grep -c suspendingPackage=)\n"
                        + "echo LSPD:$(pidof lspd 2>/dev/null || echo none)\n";
                final ShellRunner.Result e = sh(extra, 20000, viaShizuku);
                StringBuilder sb = new StringBuilder();
                sb.append("MCTGA ").append(ver()).append("（").append(vcode()).append("）\n");
                sb.append("设备：").append(android.os.Build.MANUFACTURER).append(' ')
                        .append(android.os.Build.MODEL).append(" / Android ")
                        .append(android.os.Build.VERSION.RELEASE).append('\n');
                sb.append("品牌：").append(android.os.Build.BRAND).append("\n");
                sb.append("设备代号：").append(android.os.Build.DEVICE).append("\n");
                sb.append("版本名称：").append(OsVersion.prop("ro.build.display.id")).append("\n");
                sb.append("系统：").append(osVersion()).append('\n');
                sb.append("系统门槛：").append(OsVersion.supported() ? "符合要求" : "不支持").append('\n');
                sb.append("Root：").append(rootReady ? "可用" : "不可用").append('\n');
                sb.append("Shizuku：").append(ShizukuBridge.state()).append('\n');
                sb.append("LSPosed：").append(hookChecked
                        ? (hookUnknown ? "未确认（请检查 Root 授权）"
                        : (hookReady ? "运行中" : "未运行")) : "检测中").append('\n');
                sb.append("通道：").append(channelText)
                        .append('（').append(viaShizuku ? "Shizuku" : "Root").append("）\n");
                sb.append("商店：").append(storePkg.isEmpty() ? "未确定" : storePkg).append('\n');
                sb.append("商店状态：").append(storeSuspendedKnown
                        ? (storeSuspended ? "已冻结" : "正常") : "未知").append('\n');
                sb.append("锁定目录：").append(themesState).append('\n');
                sb.append("主题文件：").append(prefs.getString("theme_name", "无")).append('\n');
                String le = prefs.getString("last_error", "");
                if (!le.isEmpty()) sb.append("最近错误：").append(le).append('\n');
                java.io.File dir = new java.io.File(getFilesDir(), "theme-packs");
                java.io.File[] packs = dir.listFiles();
                if (packs == null || packs.length == 0) {
                    sb.append("补齐包：无\n");
                } else {
                    sb.append("补齐包：");
                    for (java.io.File f : packs) {
                        sb.append(f.getName()).append('(').append(f.length()).append(") ");
                    }
                    sb.append('\n');
                }
                sb.append("\n--- 主题 / 商店 ---\n").append(e.out).append(e.err);
                sb.append("\n--- 通道 ---\n").append(r.out).append(r.err);
                sb.append("\n--- 最近操作 ---\n").append(prefs.getString("last_log", "无"));
                final String text = sb.toString();
                post(new Runnable() {
                    @Override
                    public void run() {
                        showShareable("诊断信息", text);
                        setLog("最近操作：诊断已生成");
                    }
                });
            }
        });
    }
    private void showShareable(final String title, final String text) {
        if (!canShowDialog()) {
            copyText(text);
            toast("已复制到剪贴板");
            return;
        }
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(10.5f);
        tv.setTextColor(COLOR_TEXT);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(14), dp(12), dp(14), dp(12));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("复制", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        copyText(text);
                        toast("已复制到剪贴板");
                    }
                })
                .setNeutralButton("分享", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        shareText(title, text);
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void copyText(String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("MCTGA", text));
        } catch (Throwable ignored) {
        }
    }

    private void shareText(String title, String text) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, title);
            i.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(i, "分享诊断"));
        } catch (Throwable t) {
            toast("分享失败：" + t);
        }
    }


    private String readProp(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Object v = c.getMethod("get", String.class).invoke(null, key);
            return v == null ? "" : (String) v;
        } catch (Throwable t) {
            return "";
        }
    }

    private String osVersion() {
        String s = "Android " + Build.VERSION.RELEASE;
        String rom = readProp("ro.build.version.oplusrom");
        if (rom == null || rom.isEmpty()) rom = readProp("ro.build.version.opporom");
        if (rom != null && !rom.isEmpty()) s += " / ColorOS " + rom;
        return s;
    }

    private void showAbout() {
        final Dialog dlg = new Dialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(20), dp(20), dp(14));
        box.setBackground(rounded(COLOR_CARD, COLOR_LINE, 20));

        TextView t = new TextView(this);
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(12.5f);
        t.setLineSpacing(dp(3), 1f);
        t.setText("MCTGA\nMake ColorOS Themes Great Again\n\n"
                + "版本 " + ver() + "（versionCode " + vcode() + "）\n"
                + "包名 xwdy.deepseek.test\n\n"
                + "功能\n"
                + "· 主题常驻：限制商店运行与缓存写入，以阻止试用到期恢复。\n\n"
                + "系统门槛为 ColorOS 11+ / realme UI 2.0+。具体兼容性取决于系统及应用版本。\n\n"
                + "主题常驻需要可用的 Shizuku 或 Root 通道。"
                + "本应用不提供主题素材。");
        box.addView(t);

        // 相关链接
        TextView linkTitle = new TextView(this);
        linkTitle.setText("相关链接");
        linkTitle.setTextSize(12);
        linkTitle.setTextColor(COLOR_FAINT);
        linkTitle.setPadding(0, dp(16), 0, dp(4));
        box.addView(linkTitle);

        link(box, "B 站 @weeazn（主题作者）", "https://space.bilibili.com/67368617");
        link(box, "weeazn 的主题教程文档", "https://www.kdocs.cn/l/cuXTjG62IqXw");
        link(box, "weeazn 往期主题下载", "https://www.kdocs.cn/l/cn5igSraFFa3");
        link(box, "MCTGA 项目主页", "https://github.com/xwdy114514/fuck-COS-dark-mode-themes");

        TextView rules = new TextView(this);
        rules.setTextColor(COLOR_SUB);
        rules.setTextSize(11.5f);
        rules.setLineSpacing(dp(3), 1f);
        rules.setPadding(0, dp(16), 0, 0);
        rules.setText("项目守则\n1 不要向主题作者催促适配深色主题，否则停更删库\n2 严禁倒卖\n\n"
                + "本应用不含任何 .theme 主题包、系统 APK 或反编译代码。");
        box.addView(rules);

        TextView close = button("关闭", BTN_GHOST, new Runnable() {
            @Override
            public void run() {
                dlg.dismiss();
            }
        });
        box.addView(close);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        dlg.setContentView(sv);
        dlg.show();
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /** 赞助：两张收款码从 drawable 读；资源缺失时给文字提示，不崩溃。 */
    private void showSponsor() {
        final Dialog dlg = new Dialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(10));
        box.setBackground(rounded(COLOR_CARD, COLOR_LINE, 20));

        TextView title = new TextView(this);
        title.setText("赞助支持");
        title.setTextSize(15f);
        title.setTextColor(COLOR_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        TextView intro = new TextView(this);
        intro.setTextSize(12f);
        intro.setTextColor(COLOR_SUB);
        intro.setLineSpacing(dp(4), 1f);
        intro.setText("这个项目是免费的，也没有任何付费功能。如果它帮到了你，可以扫码赞助一下，金额随意。\n\n"
                + "赞助不解锁任何东西，也不影响任何功能。");
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(8);
        box.addView(intro, ilp);

        addSponsorQr(box, "sponsor_wechat", "微信支付");
        addSponsorQr(box, "sponsor_alipay", "支付宝");

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        dlg.setContentView(sv);
        dlg.show();
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.78));
        }
    }

    /** 把收款码存进相册，方便在微信/支付宝的扫一扫里从相册选。 */
    private void saveQrToGallery(int resId, String name) {
        try {
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeResource(getResources(), resId);
            if (bm == null) return;
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "MCTGA-" + name + "-赞助码.png");
            cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
            cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_PICTURES + "/MCTGA");
            android.net.Uri uri = getContentResolver().insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return;
            java.io.OutputStream os = getContentResolver().openOutputStream(uri);
            if (os == null) return;
            bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os);
            os.close();
            toast("收款码已存到相册（Pictures/MCTGA），可在" + name + "扫一扫里从相册选");
        } catch (Throwable t) {
            toast("保存收款码失败：" + t.getMessage());
        }
    }

    private void addSponsorQr(LinearLayout parent, String resName, String label) {
        final boolean wechat = resName != null && resName.contains("wechat");
        final String targetPkg = wechat ? "com.tencent.mm" : "com.eg.android.AlipayGphone";
        final String targetName = wechat ? "微信" : "支付宝";

        TextView cap = new TextView(this);
        cap.setText(label + " · 点击存相册并打开" + targetName);
        cap.setTextSize(12.5f);
        cap.setTextColor(COLOR_TEXT);
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        capLp.topMargin = dp(16);
        parent.addView(cap, capLp);

        int id;
        try {
            id = getResources().getIdentifier(resName, "drawable", getPackageName());
        } catch (Throwable t) {
            id = 0;
        }
        if (id == 0) {
            TextView miss = new TextView(this);
            miss.setTextSize(11.5f);
            miss.setTextColor(COLOR_FAINT);
            miss.setText("（二维码未内置）");
            parent.addView(miss);
            return;
        }
        final int resId = id;
        View.OnClickListener click = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveQrToGallery(resId, targetName);
                openSponsorApp(targetPkg, targetName);
            }
        };
        cap.setClickable(true);
        cap.setOnClickListener(click);

        ImageView iv = new ImageView(this);
        iv.setImageResource(resId);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        iv.setClickable(true);
        iv.setOnClickListener(click);
        parent.addView(iv, lp);
    }

    /** 点赞助码：拉起微信 / 支付宝 App，让用户在 App 里扫码或直接转账。 */
    private void openSponsorApp(String targetPkg, String targetName) {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(targetPkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Intent u = new Intent(Intent.ACTION_VIEW,
                    android.net.Uri.parse(targetPkg.equals("com.tencent.mm") ? "weixin://" : "alipays://"));
            u.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(u);
            return;
        } catch (Throwable ignored) {
        }
        toast("没检测到" + targetName + "，直接扫上面的码也能赞助");
    }

    /** 一行可点击的外链。 */
    private void link(LinearLayout parent, String label, final String url) {
        TextView v = new TextView(this);
        v.setText(label + "\n" + url);
        v.setTextSize(12);
        v.setTextColor(COLOR_ACCENT);
        v.setLineSpacing(dp(3), 1f);
        v.setPadding(dp(12), dp(10), dp(12), dp(10));
        v.setBackground(rounded(COLOR_CARD_ALT, COLOR_LINE, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        v.setLayoutParams(lp);
        v.setClickable(true);
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openUrl(url);
            }
        });
        parent.addView(v);
    }

    private void openUrl(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            toast("打不开链接：" + t.getMessage());
        }
    }

    private int uidOf(boolean viaShizuku) {
        ShellRunner.Result r = sh("id -u", 8000, viaShizuku);
        try {
            return Integer.parseInt(r.out.trim().split("\n")[0].trim());
        } catch (Throwable t) {
            return -1;
        }
    }

    // ---------------------------------------------------------------- 回滚




    /** 文案外置：布局发生变化就应用一次 texts.json 的覆盖（幂等，换过的节点打 tag）。 */

    /** 文案外置：布局变化即应用；另外每 800ms 检查一次 texts.json，改完立刻反映到界面。 */
    /** 用当前主题「设置包」里的日夜窗口图当本应用背景。素材来自 /data/theme，APK 不内置。 */
    private boolean allFilesAsked;

    /** 混搭需要「所有文件访问」：未授权时自动拉起系统授权页（需要用户手动打开那个开关）。 */
    /** 深浅色切换后 SystemUI 可能残留旧配色（控制中心变黑/花），切模式后自动重启 SystemUI 修复。 */
    /** 手动重启 SystemUI：切深浅色后控制中心配色错乱时用（用户点按钮才执行，不自动跑）。 */
    private void restartSystemUiManual() {
        if (!channelReady()) {
            showHint("重启 SystemUI", "需要 Root 或 Shizuku 才能重启 SystemUI。", "需要 Root 或 Shizuku");
            return;
        }
        toast("正在重启 SystemUI…");
        submit(new Runnable() {
            @Override
            public void run() {
                sh("killall com.android.systemui", 8000, false);
                post(new Runnable() {
                    @Override
                    public void run() {
                        setLog("最近操作：已重启 SystemUI");
                        toast("SystemUI 已重启");
                    }
                });
            }
        });
    }

    private void checkUiModeRestart() {
        try {
            int mode = getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            int last = prefs.getInt("last_ui_mode", -1);
            prefs.edit().putInt("last_ui_mode", mode).apply();
            if (last == -1 || last == mode) return;
            if (!channelReady()) return;
            final boolean viaShizuku = false;  // killall systemui 需要 root
            submit(new Runnable() {
                @Override
                public void run() {
                    sh("killall com.android.systemui", 8000, viaShizuku);
                    post(new Runnable() {
                        @Override
                        public void run() {
                            setLog("最近操作：检测到深浅色切换，已重启 SystemUI（修复控制中心配色）");
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void askAllFilesAccess() {
        try {
            if (android.os.Environment.isExternalStorageManager()) return;
            if (allFilesAsked) return;
            allFilesAsked = true;
            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    android.net.Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            toast("请打开「允许访问所有文件」，混搭功能需要它");
        } catch (Throwable t) {
            try {
                Intent i2 = new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                i2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i2);
                toast("请打开「允许访问所有文件」，混搭功能需要它");
            } catch (Throwable ignored) {
            }
        }
    }

    /** 浅色模式下把状态栏图标设为深色（不然浅底白图标看不清）。 */
    private void applyStatusBarIcons() {
        try {
            boolean night = (getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            android.view.Window w = getWindow();
            if (w == null) return;
            android.view.View dv = w.getDecorView();
            int flags = dv.getSystemUiVisibility();
            if (night) {
                flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            dv.setSystemUiVisibility(flags);
            try {
                android.view.WindowInsetsController ic = w.getInsetsController();
                if (ic != null) {
                    ic.setSystemBarsAppearance(
                            night ? 0 : android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    private void applyThemeBg(android.view.View bgView) {
        try {
            final java.io.File f = new java.io.File(getCacheDir(), "theme_settings_pack.zip");
            if (!f.exists() || f.length() < 1024) {
                RootShell.shell("cat /data/theme/com.android.settings > '" + f.getAbsolutePath()
                        + "' 2>/dev/null; chmod 644 '" + f.getAbsolutePath() + "'", 15000);
            }
            if (!f.exists() || f.length() < 1024) return;
            boolean night = (getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            String entry = night
                    ? "res/drawable-night-xxhdpi/coui_window_background_selector.9.png"
                    : "res/drawable-xxhdpi/coui_window_background_selector.9.png";
            android.graphics.Bitmap bm = null;
            java.util.zip.ZipFile z = new java.util.zip.ZipFile(f);
            try {
                java.util.zip.ZipEntry e = z.getEntry(entry);
                if (e != null) {
                    java.io.InputStream in = z.getInputStream(e);
                    bm = android.graphics.BitmapFactory.decodeStream(in);
                    in.close();
                }
            } finally {
                z.close();
            }
            if (bm == null) return;
            android.graphics.drawable.BitmapDrawable d =
                    new android.graphics.drawable.BitmapDrawable(getResources(), bm);
            d.setGravity(Gravity.FILL);
            getWindow().setBackgroundDrawable(d);
            if (bgView != null) bgView.setBackgroundColor(0x00000000);
        } catch (Throwable ignored) {
        }
    }

    private void bindTextOverride() {
        final android.view.View decor = getWindow().getDecorView();
        decor.getViewTreeObserver().addOnGlobalLayoutListener(
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        Texts.apply(decor);
                    }
                });
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                Texts.apply(decor);
                handler.postDelayed(this, 800L);
            }
        }, 800L);
    }

    /** 主界面设备信息：品牌机型 + 设备代号 + 完整版本串（全部反射读取，不依赖特权通道）。 */
    private void addDeviceLine(LinearLayout root) {
        TextView tv = new TextView(this);
        tv.setTextSize(11.5f);
        tv.setTextColor(COLOR_FAINT);
        tv.setLineSpacing(dp(3), 1f);
        tv.setPadding(0, dp(2), 0, 0);
        String id = OsVersion.prop("ro.build.display.id");
        if (id.isEmpty()) id = OsVersion.prop("ro.build.fingerprint");
        tv.setText("设备：" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                + "（" + android.os.Build.DEVICE + "）\n版本名称：" + id);
        root.addView(tv);
    }

    /** 顶栏云控公告（没有就不占位）。 */
    private void addCloudNotice(LinearLayout root) {
        cloudNotice = new TextView(this);
        cloudNotice.setTextSize(11.5f);
        cloudNotice.setTextColor(COLOR_WARN);
        cloudNotice.setPadding(0, dp(6), 0, 0);
        cloudNotice.setVisibility(View.GONE);
        root.addView(cloudNotice);
    }

    /** 拉取已验签云控；更新提示/版本停用策略保持不变，失败静默。 */
    private void loadCloud() {
        if (!Cloud.enabled()) return;
        Cloud.fetch(MainActivity.this, new Cloud.Callback() {
            @Override
            public void onResult(Cloud.Info info) {
                if (stopped || isDestroyed() || info == null) return;
                if (info.notice != null && info.notice.length() > 0 && cloudNotice != null) {
                    cloudNotice.setText(info.notice);
                    cloudNotice.setVisibility(View.VISIBLE);
                }
                int cur = vcode();
                boolean blocked = false;
                for (int b : info.blocked) {
                    if (b == cur) {
                        blocked = true;
                        break;
                    }
                }
                writeCloudBlockFlag(blocked);
                if (blocked) {
                    showCloudBlocked(info);
                } else if (info.minVersionCode > 0 && cur < info.minVersionCode) {
                    showCloudUpdate(info);
                }
            }
        });
    }

    private void showCloudUpdate(final Cloud.Info info) {
        if (!canShowDialog()) { pendingCloudDialog = info; return; }
        String title = "需要更新";
        String msg = info.notice != null && info.notice.length() > 0
                ? info.notice
                : "当前版本过旧，请下载新版本。";
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("知道了", null);
        if (info.downloadUrl != null && info.downloadUrl.length() > 0) {
            b.setNeutralButton("去下载", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    try {
                        startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(info.downloadUrl)));
                    } catch (Throwable t) {
                        toast("打不开链接：" + info.downloadUrl);
                    }
                }
            });
        }
        b.show();
    }

    /** 是否官方签名构建（签名自校验结果）。 */
    private boolean officialBuild = true;
    /** 版本被停用：拦住整个界面，只能退出。 */
    private boolean cloudBlocked;
    private Cloud.Info pendingCloudDialog;

    @Override
    public void onBackPressed() {
        if (cloudBlocked) return;
        super.onBackPressed();
    }

    /** 签名自校验失败：提示这是第三方重新打包的版本，不阻断使用。 */
    private void showUnofficialWarning() {
        new AlertDialog.Builder(this)
                .setTitle("非官方版本")
                .setMessage("此安装包的签名与本应用官方签名不一致，"
                        + "可能是第三方下载站重新打包的版本。\n\n"
                        + "官方版本只从作者的发布渠道获取，"
                        + "第三方重打包的版本可能被修改过代码，存在风险。")
                .setPositiveButton("我知道了", null)
                .show();
    }

    private void showCloudBlocked(final Cloud.Info info) {
        cloudBlocked = true;
        if (!canShowDialog()) { pendingCloudDialog = info; return; }
        String msg = info.notice != null && info.notice.length() > 0
                ? info.notice
                : "当前版本已被停用，请下载新版本后再使用。";
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("此版本已停用")
                .setMessage(msg)
                .setCancelable(false)
                .setPositiveButton("退出应用", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finishAffinity();
                    }
                })
                .create();
        d.setCanceledOnTouchOutside(false);
        d.show();
    }

    /** 把云控停用状态写成系统属性，供 Hook 在目标应用进程里判断（Hook 读属性不需要上下文）。 */
    private void writeCloudBlockFlag(final boolean blocked) {
        submit(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!writeBooleanProperty("persist.mctga.cloud_block", blocked))
                        android.util.Log.w("MCTGA", "cloud block write not confirmed");
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private boolean writeBooleanProperty(String key, boolean value) {
        String want = value ? "1" : "0";
        ShellRunner.Result r = RootShell.shell("setprop " + shq(key) + " " + want
                + " && getprop " + shq(key), 8000);
        return r.ok() && want.equals(r.out.trim());
    }

}
