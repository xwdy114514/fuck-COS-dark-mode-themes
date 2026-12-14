package xwdy.deepseek.test;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import rikka.shizuku.Shizuku;

/**
 * 主题混搭实验室（独立测试版）。
 *
 * 通道：Shizuku（uid 2000 的 shell），能读商店的 Android/data；不需要 Root。
 * 模板：本机 Download 里的 .theme，由用户选；不依赖 UUID 匹配，也不需要生成新 UUID。
 * 导出：以模板为底逐条替换/删除区块，重新打包到 Download/MCTGA 并交给商店。
 */
public class MixActivity extends Activity {

    static final String THEMES_ROOT =
            "/storage/emulated/0/Android/data/com.heytap.themestore/files/Themes";
    static final String THEME_DIR =
            "/storage/emulated/0/Android/data/com.heytap.themestore/files/Themes/.data/src/applying/theme";
    static final String PREVIEW_DIR =
            "/storage/emulated/0/Android/data/com.heytap.themestore/files/Themes/.data/previews/theme";
    static final String DL_DIR = "/storage/emulated/0/Download";
    static final String OUT_DIR = "/storage/emulated/0/Download/MCTGA";
    static final String TPL = "TPL";
    static final String DEL = "DEL";
    static final int REQ_SHIZUKU = 100;

    /** 区块 → 人能看懂的名字、影响的界面、分组。 */
    static class BlockInfo {
        final String title;
        final String desc;
        final String cat;

        BlockInfo(String title, String desc, String cat) {
            this.title = title;
            this.desc = desc;
            this.cat = cat;
        }
    }

    private static final Map<String, BlockInfo> INFO = new HashMap<String, BlockInfo>();

    static {
        // 系统界面
        INFO.put("com.android.systemui", new BlockInfo("状态栏与通知栏",
                "状态栏、通知栏、控制中心、音量条、锁屏通知", "系统界面"));
        INFO.put("com.android.settings", new BlockInfo("设置",
                "设置主页、显示与亮度、电池、存储等全部设置页", "系统界面"));
        INFO.put("com.android.launcher", new BlockInfo("桌面",
                "桌面图标布局、文件夹、搜索栏、最近任务", "系统界面"));
        INFO.put("com.oppo.launcher", new BlockInfo("桌面（旧包名）",
                "旧版 ColorOS 的桌面包，只有老主题才有", "系统界面"));
        INFO.put("lockscreen", new BlockInfo("锁屏样式",
                "锁屏时钟、通知、解锁动画（lockstyle 包）", "系统界面"));
        INFO.put("com.heytap.mcs", new BlockInfo("推送服务",
                "没有可见界面，纯后台配置，删掉不影响外观", "系统界面"));

        // 应用界面
        INFO.put("com.android.contacts", new BlockInfo("联系人",
                "联系人列表、详情页、拨号盘配色", "应用界面"));
        INFO.put("com.android.incallui", new BlockInfo("通话界面",
                "来电、去电、通话中页面", "应用界面"));
        INFO.put("com.android.mms", new BlockInfo("短信",
                "信息列表与对话页", "应用界面"));
        INFO.put("com.coloros.alarmclock", new BlockInfo("时钟",
                "时钟、闹钟、计时器页面", "应用界面"));
        INFO.put("com.coloros.calendar", new BlockInfo("日历",
                "月视图、日程详情", "应用界面"));
        INFO.put("com.coloros.widget.smallweather", new BlockInfo("天气小组件",
                "桌面天气小组件的样式", "应用界面"));
        INFO.put("com.heytap.browser", new BlockInfo("浏览器",
                "浏览器首页、标签页", "应用界面"));
        INFO.put("com.coloros.filemanager", new BlockInfo("文件管理",
                "文件列表与分类页", "应用界面"));
        INFO.put("com.coloros.gallery3d", new BlockInfo("相册",
                "照片列表与图集页", "应用界面"));
        INFO.put("com.coloros.video", new BlockInfo("视频",
                "视频列表与播放页", "应用界面"));
        INFO.put("com.coloros.soundrecorder", new BlockInfo("录音",
                "录音列表与录制页", "应用界面"));
        INFO.put("com.coloros.note", new BlockInfo("便签",
                "便签列表与编辑页", "应用界面"));
        INFO.put("com.coloros.digitalwellbeing", new BlockInfo("数字健康",
                "使用时长、应用限额页", "应用界面"));
        INFO.put("com.coloros.familyguard", new BlockInfo("家人守护",
                "家人守护各页面", "应用界面"));
        INFO.put("com.heytap.cloud", new BlockInfo("云服务",
                "云备份、云相册页", "应用界面"));
        INFO.put("com.heytap.health", new BlockInfo("健康",
                "运动、睡眠、心率页", "应用界面"));
        INFO.put("com.heytap.themestore", new BlockInfo("主题商店",
                "商店首页、详情页", "应用界面"));
        INFO.put("com.oplus.tips", new BlockInfo("小贴士",
                "使用技巧页", "应用界面"));
        INFO.put("com.coloros.shortcuts", new BlockInfo("快捷指令",
                "快捷指令卡片", "应用界面"));
        INFO.put("com.heytap.speechassist", new BlockInfo("语音助手",
                "语音助手界面", "应用界面"));
        INFO.put("com.oplus.aimemory", new BlockInfo("AI 记忆",
                "AI 记忆相关页面", "应用界面"));
        INFO.put("com.coloros.calculator", new BlockInfo("计算器",
                "计算器按键与配色", "应用界面"));

        // 外观素材
        INFO.put("assets", new BlockInfo("主题配色",
                "所有界面的文字色与控件底色，换掉等于整体换色调", "外观素材"));
        INFO.put("icons", new BlockInfo("应用图标",
                "桌面、文件夹、最近任务里的应用图标", "外观素材"));
        INFO.put("wallpaper", new BlockInfo("壁纸",
                "桌面壁纸（锁屏壁纸在锁屏样式中）", "外观素材"));
        INFO.put("livewallpaper", new BlockInfo("动态壁纸",
                "桌面/锁屏动态壁纸，固定取模板", "外观素材"));

        // ===== 补全：主题/商店缓存里出现、之前没有中文解释的包 =====
        INFO.put("com.android.permissioncontroller", new BlockInfo("权限管理",
                "权限申请弹窗、权限详情页", "系统界面"));
        INFO.put("com.android.phone", new BlockInfo("电话服务",
                "通话与移动网络状态相关页面", "系统界面"));
        INFO.put("com.android.printspooler", new BlockInfo("打印服务",
                "打印预览、打印设置页", "系统界面"));
        INFO.put("com.oplus.wirelesssettings", new BlockInfo("无线设置",
                "WLAN、蓝牙、热点等二级设置页", "系统界面"));
        INFO.put("com.oplus.battery", new BlockInfo("电池",
                "电池设置、耗电排行、省电模式", "系统界面"));
        INFO.put("com.oplus.notificationmanager", new BlockInfo("通知管理",
                "通知中心与通知设置", "系统界面"));
        INFO.put("com.oplus.sos", new BlockInfo("紧急 SOS",
                "紧急求助设置与呼叫页", "系统界面"));
        INFO.put("com.oplus.securitypermission", new BlockInfo("隐私与安全",
                "权限管理、自启动、隐私保护", "系统界面"));
        INFO.put("com.coloros.operationManual", new BlockInfo("使用说明",
                "帮助与反馈页面", "系统界面"));
        INFO.put("com.oplus.pantanal.ums", new BlockInfo("智能建议服务",
                "场景建议卡片，基本没有独立界面", "系统界面"));
        INFO.put("com.oplus.aiunit", new BlockInfo("AI 服务引擎",
                "AI 能力面板，基本没有独立界面", "系统界面"));
        INFO.put("com.oplus.pay", new BlockInfo("安全支付",
                "支付验证与收银台安全页", "系统界面"));
        INFO.put("com.coloros.accessibilityassistant", new BlockInfo("AI 语音摘记",
                "无障碍里的语音摘记页面", "系统界面"));
        INFO.put("com.coloros.systemclone", new BlockInfo("系统分身",
                "系统分身设置页", "系统界面"));
        INFO.put("com.oplus.contentportal", new BlockInfo("内容中心",
                "负一屏内容推荐页", "系统界面"));
        INFO.put("com.oplus.multiapp", new BlockInfo("应用分身",
                "应用分身管理页", "系统界面"));
        INFO.put("com.oplus.pscanvas", new BlockInfo("多窗口",
                "分屏与浮窗管理页", "系统界面"));
        INFO.put("com.oplus.riderMode", new BlockInfo("高能户外模式",
                "户外模式开关页", "系统界面"));
        INFO.put("com.oplus.linker", new BlockInfo("多屏互联",
                "跨屏互联与设备协同页", "系统界面"));
        INFO.put("com.coloros.smartsidebar", new BlockInfo("智能侧边栏",
                "侧边栏面板与设置", "系统界面"));
        INFO.put("com.coloros.oshare", new BlockInfo("互传",
                "分享面板与互传页面", "系统界面"));
        INFO.put("com.coloros.sharescreen", new BlockInfo("屏幕共享",
                "屏幕共享与投屏页面", "系统界面"));
        INFO.put("com.finshell.wallet", new BlockInfo("钱包",
                "钱包卡片与支付页", "系统界面"));
        INFO.put("com.heytap.accessory", new BlockInfo("快速连接",
                "耳机、手环等设备弹窗", "系统界面"));
    }

    static String blockKey(String block) {
        if (block.startsWith("lockscreen/")) return "lockscreen";
        if (block.startsWith("picture/")) return "picture";
        return block.replaceAll("_[0-9]{3}$", "");
    }

    static BlockInfo infoOf(String block) {
        BlockInfo i = INFO.get(blockKey(block));
        if (i != null) return i;
        return new BlockInfo(block, "未收录的区块，按包名判断：" + blockKey(block), "其他");
    }

    // 颜色按系统深浅色走（与 MCTGA 的 ColorOS 令牌一致）
    private int C_BG;
    private int C_CARD;
    private int C_TEXT;
    private int C_SUB;
    private int C_FAINT;
    private int C_LINE;
    private int C_GREEN;
    private int C_BAD;
    private boolean night;

    /** 用当前主题「设置包」里的日夜窗口图当本应用背景。素材来自 /data/theme，APK 不内置。 */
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

    private void initTokens() {
        night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (night) {
            C_BG = 0xFF000000;
            C_CARD = 0x59000000;
            C_TEXT = 0xFFE6E6E6;
            C_SUB = 0xB3FFFFFF;
            C_FAINT = 0x80FFFFFF;
            C_LINE = 0x1FFFFFFF;
            C_GREEN = 0xFF24B232;
            C_BAD = 0xFFF87171;
        } else {
            C_BG = 0xFFF0F1F2;
            C_CARD = 0x99FFFFFF;
            C_TEXT = 0xFF000000;
            C_SUB = 0x99000000;
            C_FAINT = 0x61000000;
            C_LINE = 0x26000000;
            C_GREEN = 0xFF00BD13;
            C_BAD = 0xFFD32F2F;
        }
    }

    static class Theme {
        String id;
        String uuid;
        String name;
        final Set<String> files = new HashSet<String>();
        Bitmap thumb;

        String label() {
            if (name != null && name.length() > 0) return name;
            String shortId = uuid.length() > 8 ? uuid.substring(0, 8) : uuid;
            return "未识别主题 " + shortId;
        }
    }

    static class Tpl {
        File file;
        String uuid;
        String name;
        long mtime;
        Map<String, String> index;
        boolean indexLoaded;
    }


    private final List<Theme> themes = new ArrayList<Theme>();
    private final List<Tpl> templates = new ArrayList<Tpl>();
    private final List<MixHistory.Rec> history = new ArrayList<MixHistory.Rec>();
    private final Map<String, String> choice = new LinkedHashMap<String, String>();
    private int tplIndex = 0;
    private String statusText = "尚未扫描";
    private String errorText = "";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout body;
    private TextView tvStatus;
    private TextView tvLog;
    private android.widget.ProgressBar pb;
    private TextView tvProgress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initTokens();
        buildUi();
        try {
            Shizuku.addRequestPermissionResultListener(new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    rescan();
                }
            });
        } catch (Throwable ignored) {
        }
        rescan();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从 Shizuku 启动服务后回来，自动重扫
        if (themes.isEmpty()) rescan();
    }

    private final java.util.concurrent.atomic.AtomicBoolean scanning =
            new java.util.concurrent.atomic.AtomicBoolean();

    private void rescan() {
        if (!scanning.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    scan();
                } finally {
                    scanning.set(false);
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        render();
                    }
                });
            }
        }).start();
    }

    // ============================================================ 扫描

    private void scan() {
        themes.clear();
        templates.clear();
        choice.clear();
        errorText = "";
        scanTemplates();
        if (templates.size() > 0) {
            tplIndex = 0;
            for (int i = 1; i < templates.size(); i++) {
                if (templates.get(i).mtime > templates.get(tplIndex).mtime) tplIndex = i;
            }
        }
        history.clear();
        history.addAll(MixHistory.load(this));
        android.util.Log.i("MixLab", "history=" + history.size()
                + " dir=" + getFilesDir() + " exists="
                + new java.io.File(getFilesDir(), "history.jsonl").isFile());
        if (!shReady() && !suReady()) {
            statusText = shState() + "\n授权后即可读取商店缓存目录";
            return;
        }
        scanThemes();
        for (Tpl t : templates) {
            for (Theme th : themes) {
                if (t.uuid != null && t.uuid.equalsIgnoreCase(th.uuid) && th.name == null) {
                    th.name = t.name;
                }
            }
        }
        statusText = "主题目录 " + themes.size() + " 个 · 模板 " + templates.size() + " 个"
                + " · 历史 " + history.size() + " 条"
                + (errorText.length() > 0 ? "\n" + errorText : "");
    }

    private void scanThemes() {
        String list = sh("ls -1 '" + THEME_DIR + "' 2>/dev/null");
        if (list.trim().length() == 0) {
            String lock = sh("[ -f '" + THEMES_ROOT + "' ] && [ ! -s '" + THEMES_ROOT + "' ] && echo LOCKED || echo OK");
            if (lock.indexOf("LOCKED") >= 0) {
                errorText = "主题目录被锁定：Themes 现在是占位文件（MCTGA 锁定主题会把它挪走）。在 MCTGA 工具里关掉「锁定主题」再回来。";
                return;
            }
            errorText = "读不到商店目录（Shizuku 服务是否在运行？主题商店是否应用过主题？）";
            return;
        }
        for (String id : lines(list)) {
            if ("-1".equals(id)) continue;
            if (byId(id) != null) continue;
            Theme t = new Theme();
            t.id = id;
            t.uuid = id.startsWith("local_") ? id.substring(6) : id;
            for (String f : lines(sh("ls -1 '" + THEME_DIR + "/" + id + "' 2>/dev/null"))) {
                t.files.add(f);
                if ("lock".equals(f)) {
                    for (String l : lines(sh("ls -1 '" + THEME_DIR + "/" + id + "/lock' 2>/dev/null"))) {
                        t.files.add("lock/" + l);
                    }
                }
            }
            t.thumb = loadThumb(id);
            themes.add(t);
        }
    }

    private Bitmap loadThumb(String id) {
        byte[] b = shBytes("cat '" + PREVIEW_DIR + "/" + id + "/thumbnail.jpg' 2>/dev/null");
        if (b == null || b.length < 1024) return null;
        return BitmapFactory.decodeByteArray(b, 0, b.length);
    }






    private void scanTemplates() {
        addThemeFiles(new File(OUT_DIR));
        addThemeFiles(new File(DL_DIR));
        // 同一个 UUID 只保留最新的一份，避免列表里全是重复副本
        List<Tpl> uniq = new ArrayList<Tpl>();
        for (Tpl t : templates) {
            int hit = -1;
            for (int i = 0; i < uniq.size(); i++) {
                if (t.uuid != null && t.uuid.equalsIgnoreCase(uniq.get(i).uuid)) {
                    hit = i;
                    break;
                }
            }
            if (hit < 0) {
                uniq.add(t);
            } else if (t.mtime > uniq.get(hit).mtime) {
                uniq.set(hit, t);
            }
        }
        templates.clear();
        templates.addAll(uniq);
    }

    private void addThemeFiles(File dir) {
        File[] fs;
        try {
            fs = dir.listFiles();
        } catch (Throwable t) {
            return;
        }
        if (fs == null) return;
        Pattern pu = Pattern.compile("<UUID>(.*?)</UUID>");
        Pattern ps = Pattern.compile("<Summary>(.*?)</Summary>");
        for (File f : fs) {
            if (!f.isFile() || !f.getName().toLowerCase(Locale.US).endsWith(".theme")) continue;
            // 自己导出的混搭包不当模板，避免越混越乱
            if (f.getName().indexOf("混搭-") >= 0) continue;
            String xml = themeInfo(f);
            if (xml == null) continue;
            Tpl t = new Tpl();
            t.file = f;
            t.mtime = f.lastModified();
            Matcher mu = pu.matcher(xml);
            Matcher ms = ps.matcher(xml);
            if (mu.find()) t.uuid = mu.group(1).trim();
            if (ms.find()) t.name = ms.group(1).trim();
            templates.add(t);
        }
    }

    private String themeInfo(File theme) {
        ZipFile zf = null;
        try {
            zf = new ZipFile(theme);
            ZipEntry e = zf.getEntry("themeInfo.xml");
            if (e == null) return null;
            InputStream in = zf.getInputStream(e);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (zf != null) zf.close(); } catch (Throwable ignored) { }
        }
    }

    // ============================================================ Shizuku 通道

    static boolean shReady() {
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    static String shState() {
        try {
            if (!Shizuku.pingBinder()) return "Shizuku 未连接：先启动 Shizuku 服务";
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return "Shizuku 已授权";
            return "Shizuku 未授权";
        } catch (Throwable t) {
            return "Shizuku 不可用：" + t.getClass().getSimpleName();
        }
    }

    static Process shProc(String cmd) throws Exception {
        Method m = Shizuku.class.getDeclaredMethod(
                "newProcess", String[].class, String[].class, String.class);
        m.setAccessible(true);
        try {
            return (Process) m.invoke(null, new Object[]{new String[]{"sh", "-c", cmd}, null, null});
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof Exception) throw (Exception) c;
            throw new IOException(String.valueOf(c));
        }
    }

    /** 优先走 MCTGA 现成的 RootShell（按绝对路径试 su），没有再退回 Shizuku。 */
    static Process proc(String cmd) throws Exception {
        if (suReady()) {
            try {
                return RootShell.process(cmd);
            } catch (Throwable ignored) {
            }
        }
        try {
            if (shReady()) return shProc(cmd);
        } catch (Throwable ignored) {
        }
        return RootShell.process(cmd);
    }

    static Boolean sSuOk;

    static boolean suReady() {
        if (sSuOk == null) sSuOk = RootShell.available();
        return sSuOk;
    }

    static String sh(String cmd) {
        Process p = null;
        try {
            p = proc(cmd);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            InputStream in = p.getInputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            p.waitFor();
            return bo.toString("UTF-8");
        } catch (Throwable t) {
            return "";
        } finally {
            if (p != null) p.destroy();
        }
    }

    static byte[] shBytes(String cmd) {
        Process p = null;
        try {
            p = proc(cmd);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            InputStream in = p.getInputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            p.waitFor();
            return bo.size() > 0 ? bo.toByteArray() : null;
        } catch (Throwable t) {
            return null;
        } finally {
            if (p != null) p.destroy();
        }
    }

    // ============================================================ 区块

    private Tpl tpl() {
        if (templates.isEmpty()) return null;
        if (tplIndex < 0 || tplIndex >= templates.size()) tplIndex = 0;
        return templates.get(tplIndex);
    }

    private List<String> blocks(Tpl t) {
        List<String> out = new ArrayList<String>();
        if (t == null) return out;
        ZipFile zf = null;
        try {
            zf = new ZipFile(t.file);
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (isFixed(n)) continue;
                out.add(n);
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (zf != null) zf.close(); } catch (Throwable ignored) { }
        }
        return out;
    }

    static boolean isFixed(String n) {
        return "themeInfo.xml".equals(n) || n.startsWith("picture/") || "livewallpaper".equals(n);
    }

    static String folderFile(String block) {
        if (block.startsWith("lockscreen/")) return "lock/" + block.substring("lockscreen/".length());
        return block.replaceAll("_[0-9]{3}$", "");
    }

    private Theme byId(String id) {
        if (id == null) return null;
        for (Theme t : themes) if (t.id.equals(id)) return t;
        return null;
    }

    /** 区块名 → 主题包条目名（按去掉版本后缀的基础名对应）。 */
    static String entryKey(String n) {
        if (n.startsWith("lockscreen/")) return "lockscreen/lockstyle";
        return n.replaceAll("_[0-9]{3}$", "");
    }

    private Map<String, String> zipIndex(Tpl t) {
        if (t.indexLoaded) return t.index;
        Map<String, String> m = new HashMap<String, String>();
        ZipFile zf = null;
        try {
            zf = new ZipFile(t.file);
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (n.endsWith("/")) continue;
                String k = entryKey(n);
                if (!m.containsKey(k)) m.put(k, n);
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (zf != null) zf.close(); } catch (Throwable ignored) { }
        }
        t.index = m;
        t.indexLoaded = true;
        return m;
    }

    private Tpl tplByFile(String name) {
        for (Tpl t : templates) if (t.file.getName().equals(name)) return t;
        return null;
    }

    private String sourceKey(Object o) {
        if (o instanceof Theme) return ((Theme) o).id;
        if (o instanceof Tpl) return "ZIP:" + ((Tpl) o).file.getName();
        return TPL;
    }

    private String currentSource(String block) {
        String sel = choice.get(block);
        return sel == null ? TPL : sel;
    }

    private void setTemplate(int idx) {
        tplIndex = idx;
        choice.clear();
        render();
    }


    /** 点区块弹选择列表：模板 / 各主题 / 删除，比循环切换好认。 */
    private void chooseSource(final String block, List<Object> opts) {
        final List<String> labels = new ArrayList<String>();
        final List<String> keys = new ArrayList<String>();
        Tpl t = tpl();
        labels.add("模板" + (t == null ? "" : "（" + (t.name == null ? t.file.getName() : t.name) + "）"));
        keys.add(TPL);
        for (Object o : opts) {
            if (o instanceof Tpl) {
                Tpl z = (Tpl) o;
                labels.add("主题包 · " + (z.name == null ? z.file.getName() : z.name));
                keys.add("ZIP:" + z.file.getName());
                continue;
            }
            if (TPL.equals(o)) continue;
            Theme th = (Theme) o;
            // 模板本身对应的那个主题就是模板内容，别再列一遍
            if (t != null && t.uuid != null && t.uuid.equalsIgnoreCase(th.uuid)) continue;
            labels.add(th.label());
            keys.add(th.id);
        }
        labels.add("删除这个区块");
        keys.add(DEL);

        String cur = currentSource(block);
        StringBuilder title = new StringBuilder(infoOf(block).title);
        title.append(" · 当前：");
        if (DEL.equals(cur)) title.append("已删除");
        else if (TPL.equals(cur)) title.append("模板");
        else {
            Theme s = byId(cur);
            title.append(s == null ? cur : s.label());
        }

        showSourceMenu(block, labels, keys, cur);
    }

    private void cycle(String block, List<Object> options) {
        String cur = currentSource(block);
        int idx = -1;
        for (int i = 0; i < options.size(); i++) {
            Object o = options.get(i);
            String key = sourceKey(o);
            if (key.equals(cur)) { idx = i; break; }
        }
        if (idx < 0) idx = options.size() - 1;
        int next = (idx + 1) % (options.size() + 1);
        if (next == options.size()) {
            choice.put(block, DEL);
        } else {
            Object o = options.get(next);
            choice.put(block, sourceKey(o));
        }
        render();
    }

    // ============================================================ 导出

    private String historySummary(MixHistory.Rec rec) {
        StringBuilder sb = new StringBuilder();
        java.util.Iterator<String> it = rec.blocks.keys();
        while (it.hasNext()) {
            String b = it.next();
            String id = rec.blocks.optString(b, "");
            Theme t = byId(id);
            if (sb.length() > 0) sb.append("，");
            sb.append(infoOf(b).title).append(" ← ").append(t != null ? t.label() : (id.startsWith("ZIP:") ? "主题包" : "已不在"));
        }
        for (int i = 0; i < rec.drop.length(); i++) {
            String b = rec.drop.optString(i, "");
            if (sb.length() > 0) sb.append("，");
            sb.append(infoOf(b).title).append(" 已删除");
        }
        if (sb.length() == 0) sb.append("全部沿用模板");
        return sb.toString();
    }

    private void showHistory(final MixHistory.Rec rec) {
        File ff = new File(OUT_DIR, rec.file);
        if (!ff.isFile()) {
            String alt = rec.file.startsWith("ColorOS17-") ? rec.file.substring(9) : "ColorOS17-" + rec.file;
            File f2 = new File(OUT_DIR, alt);
            if (f2.isFile()) ff = f2;
        }
        final File f = ff;
        String state = f.isFile() ? "文件在 Download/MCTGA" : "文件已不在";
        String[] items = {"打开详情页（导入）", "恢复这套选择", "删除这个主题包文件"};
        new android.app.AlertDialog.Builder(this)
                .setTitle(rec.file + (f.isFile() ? "" : "（文件已不在）"))
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) {
                            if (!f.isFile()) {
                                toast("文件已不在 Download/MCTGA");
                                return;
                            }
                            sh("am force-stop com.heytap.themestore 2>/dev/null || :");
                            openPreview(f.getAbsolutePath());
                            toast("已请求打开详情页，没反应就手动去商店导入");
                        } else if (which == 1) {
                            restoreHistory(rec);
                        } else {
                            if (!f.isFile()) {
                                history.remove(rec);
                                MixHistory.rewrite(MixActivity.this, history);
                                render();
                                toast("文件本来就不在，已清掉这条记录");
                                return;
                            }
                            if (f.delete()) {
                                history.remove(rec);
                                MixHistory.rewrite(MixActivity.this, history);
                                render();
                                toast("已删除主题包，并移除这条记录");
                            } else {
                                toast("删除失败：文件被占用或没有权限");
                            }
                        }
                    }
                })
                .show();
    }
    private void restoreHistory(MixHistory.Rec rec) {
        int idx = -1;
        for (int i = 0; i < templates.size(); i++) {
            if (templates.get(i).file.getName().equals(rec.tplFile)) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            toast("模板 " + rec.tplFile + " 已不在本地，无法恢复");
            return;
        }
        tplIndex = idx;
        choice.clear();
        java.util.Iterator<String> it = rec.blocks.keys();
        while (it.hasNext()) {
            String b = it.next();
            String id = rec.blocks.optString(b, "");
            if (byId(id) != null || id.startsWith("ZIP:")) choice.put(b, id);
        }
        for (int i = 0; i < rec.drop.length(); i++) {
            choice.put(rec.drop.optString(i, ""), DEL);
        }
        render();
        toast("已恢复这套选择，确认后点生成");
    }

    private void export() {
        final Tpl t = tpl();
        if (t == null) {
            toast("先选一个 .theme 作为模板");
            return;
        }
        if (pb != null) { pb.setProgress(0); pb.setVisibility(View.VISIBLE); }
        if (tvProgress != null) { tvProgress.setText("准备打包…"); tvProgress.setVisibility(View.VISIBLE); }
        tvLog.setText("正在生成…（大包可能要几十秒）");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String msg = doExport(t);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        tvLog.setText(msg);
                        hideProgress();
                    }
                });
            }
        }).start();
    }

    private void tick(int done, int total, String name) {
        final int p = total <= 0 ? 0 : Math.min(99, done * 100 / total);
        final String s = "正在打包 " + (done + 1) + "/" + total + " · " + name;
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (pb != null) pb.setProgress(p);
                if (tvProgress != null) tvProgress.setText(s);
            }
        });
    }

    private void hideProgress() {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (pb != null) pb.setVisibility(View.GONE);
                if (tvProgress != null) tvProgress.setVisibility(View.GONE);
            }
        });
    }

    private String doExport(Tpl t) {
        android.util.Log.i("MixExport", "start tpl=" + t.file.getName());
        try {
            String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
            String fileName = "ColorOS17-混搭-" + ts + ".theme";
            android.util.Log.i("MixExport", "name=" + fileName);
            File outDir = new File(OUT_DIR);
            if (!outDir.exists()) outDir.mkdirs();
            File out = new File(outDir, fileName);
            OutputStream raw = new FileOutputStream(out);
            ZipOutputStream zo = new ZipOutputStream(new BufferedOutputStream(raw, 1 << 16));
            ZipFile zf = new ZipFile(t.file);
            int replaced = 0, dropped = 0, n = 0;
            int total = 0;
            Enumeration<? extends ZipEntry> cnt = zf.entries();
            while (cnt.hasMoreElements()) { cnt.nextElement(); total++; }
            try {
                Enumeration<? extends ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    String name = e.getName();
                    tick(n, total, name);
                    if (!isFixed(name)) {
                        String sel = currentSource(name);
                        if (DEL.equals(sel)) {
                            dropped++;
                            continue;
                        }
                        if (sel.startsWith("ZIP:")) {
                            Tpl z = tplByFile(sel.substring(4));
                            String entry = z == null ? null : zipIndex(z).get(entryKey(name));
                            if (entry != null) {
                                zo.putNextEntry(new ZipEntry(name));
                                ZipFile zz = new ZipFile(z.file);
                                InputStream zin = zz.getInputStream(zz.getEntry(entry));
                                copy(zin, zo);
                                zin.close();
                                zz.close();
                                zo.closeEntry();
                                replaced++;
                                n++;
                                continue;
                            }
                        }
                        Theme src = byId(sel);
                        String file = folderFile(name);
                        if (src != null && src.files.contains(file)) {
                            String path = THEME_DIR + "/" + src.id + "/" + file;
                            zo.putNextEntry(new ZipEntry(name));
                            if (!streamSh("cat '" + path + "'", zo)) {
                                zo.closeEntry();
                                return "读取区块失败：" + name;
                            }
                            zo.closeEntry();
                            replaced++;
                            n++;
                            continue;
                        }
                    }
                    zo.putNextEntry(new ZipEntry(name));
                    InputStream in = zf.getInputStream(e);
                    copy(in, zo);
                    in.close();
                    zo.closeEntry();
                    n++;
                }
            } finally {
                zf.close();
                zo.finish();
                zo.close();
            }
            // 商店会记住上一次的本地主题：先结束进程，再用文件管理同一套 action 拉详情页
            sh("am force-stop com.heytap.themestore 2>/dev/null || :");

            // 记一条混搭历史（只记非模板来源 + 删除项）
            try {
                MixHistory.Rec rec = new MixHistory.Rec();
                rec.file = fileName;
                rec.ts = System.currentTimeMillis();
                rec.tplFile = t.file.getName();
                rec.tplUuid = t.uuid == null ? "" : t.uuid;
                for (Map.Entry<String, String> e2 : choice.entrySet()) {
                    String v = e2.getValue();
                    if (DEL.equals(v)) rec.drop.put(e2.getKey());
                    else if (!TPL.equals(v)) rec.blocks.put(e2.getKey(), v);
                }
                MixHistory.add(this, rec);
                history.add(0, rec);
            } catch (Throwable ignored) {
            }

            openPreview(out.getAbsolutePath());
            android.util.Log.i("MixExport", "done size=" + out.length());
            return "完成：" + fileName + "\n条目 " + n + "（替换 " + replaced + "，删除 " + dropped + "）\n"
                    + "位置：Download/MCTGA/";
        } catch (Throwable e) {
            return "失败：" + e;
        }
    }

    /** 用文件管理点 .theme 的那套 action 打开商店详情页（顺序不能反，见 MCTGA 坑文档）。 */
    private void openPreview(String path) {
        String[] actions = {
                "oppo.intent.action.OPPO_PREVIEW_THEME",
                "com.oplus.themestore.action.PREVIEW_THEME",
                "android.intent.action.OPPO_PREVIEW_THEME",
        };
        for (String action : actions) {
            try {
                Intent i = new Intent(action);
                i.setPackage("com.heytap.themestore");
                i.putExtra("preview_theme_path", path);
                i.putExtra("oppo_preview_theme_path", path);
                i.putExtra("oplus_preview_theme_path", path);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                startActivity(i);
                toast("已打开主题详情页，请在商店里点「免费试用」或「应用」。");
                return;
            } catch (Throwable ignored) {
            }
        }
        toast("打不开商店详情页，文件已放在 Download/MCTGA");
    }

    /** 用 Shizuku 远端进程把文件字节流直接写进 zip。 */
    static boolean streamSh(String cmd, OutputStream os) {
        Process p = null;
        try {
            p = proc(cmd);
            InputStream in = p.getInputStream();
            copy(in, os);
            in.close();
            return p.waitFor() == 0;
        } catch (Throwable t) {
            return false;
        } finally {
            if (p != null) p.destroy();
        }
    }

    static void copy(InputStream in, OutputStream os) throws Exception {
        byte[] b = new byte[65536];
        int n;
        while ((n = in.read(b)) > 0) os.write(b, 0, n);
    }

    // ============================================================ 界面

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_BG);
        sv.setFillViewport(true);
        sv.setClipToPadding(false);

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), 0, dp(16), dp(28));
        sv.addView(body);
        setContentView(sv);
        applyThemeBg(sv);
        sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                v.setPadding(0, insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
                return insets;
            }
        });

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(4), dp(20), dp(4), dp(4));
        body.addView(head);
        head.addView(text("主题混搭实验室", 26, C_TEXT, Typeface.BOLD));
        TextView sub = text("测试版 · Shizuku 读商店缓存，导出到 Download/MCTGA", 12.5f, C_FAINT, Typeface.NORMAL);
        sub.setPadding(0, dp(6), 0, 0);
        head.addView(sub);

        tvStatus = text("正在扫描…", 12, C_SUB, Typeface.NORMAL);
        tvStatus.setLineSpacing(dp(3), 1f);
        tvStatus.setPadding(0, dp(8), 0, 0);
        head.addView(tvStatus);

        tvLog = text("", 12, C_SUB, Typeface.NORMAL);
        tvLog.setLineSpacing(dp(3), 1f);
    }

    private void render() {
        if (body == null) return;
        while (body.getChildCount() > 1) body.removeViewAt(1);
        tvStatus.setText(statusText);

        if (!shReady() && !suReady()) {
            LinearLayout card = card();
            card.addView(text(shState(), 14, C_TEXT, Typeface.NORMAL));
            TextView s = text("需要 Shizuku 已启动并授权；这里的读写都以 shell 身份进行，不需要 Root。",
                    12, C_SUB, Typeface.NORMAL);
            s.setPadding(0, dp(6), 0, 0);
            card.addView(s);
            body.addView(card);
            addShizukuButtons();
            addLogCard();
            return;
        }

        Tpl cur = tpl();
        if (templates.isEmpty()) {
            LinearLayout card = card();
            card.addView(text("没有找到 .theme 模板。\n把主题包放到 Download 或 Download/MCTGA 后点「重新扫描」。",
                    13, C_SUB, Typeface.NORMAL));
            body.addView(card);
            addButtons();
            return;
        }

        body.addView(groupTitle("模板 .theme（点一下切换）"));
        LinearLayout tc = card();
        for (int i = 0; i < templates.size(); i++) {
            final int idx = i;
            Tpl t = templates.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(60));
            row.setPadding(0, dp(8), 0, dp(8));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(0, dp(2), dp(10), dp(2));
            String title = t.name == null ? t.file.getName() : t.name;
            col.addView(text(title, 14.5f, C_TEXT, Typeface.NORMAL));
            TextView s = text(t.file.getName() + (t.uuid == null ? "" : " · " + t.uuid),
                    11, C_FAINT, Typeface.NORMAL);
            s.setPadding(0, dp(3), 0, 0);
            col.addView(s);
            row.addView(col, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // 右侧方框：选中显示 ☑，未选 ☐（COUI 风格的小勾选框）
            final TextView box = text(i == tplIndex ? "☑" : "☐", 18,
                    i == tplIndex ? C_GREEN : C_FAINT, Typeface.NORMAL);
            box.setPadding(dp(10), 0, dp(2), 0);
            row.addView(box);

            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    tplIndex = idx;
                    box.setText("☑");
                    box.setTextColor(C_GREEN);
                    setTemplate(idx);
                }
            });
            tc.addView(row);
            if (i < templates.size() - 1) hairline(tc);
        }
        body.addView(tc);
        LinearLayout tcard = card();
        if (themes.isEmpty()) {
            tcard.addView(text("没有读到主题文件夹。", 13, C_SUB, Typeface.NORMAL));
        }
        for (Theme t : themes) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(64));
            row.setPadding(0, dp(6), 0, dp(6));
            if (t.thumb != null) {
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(t.thumb);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                GradientDrawable g = new GradientDrawable();
                g.setColor(0xFFE6E6E6);
                g.setCornerRadius(dp(8));
                iv.setBackground(g);
                iv.setClipToOutline(true);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(52), dp(52));
                ilp.rightMargin = dp(12);
                row.addView(iv, ilp);
            }
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(text(t.label(), 15, C_TEXT, Typeface.NORMAL));
            TextView s = text(t.uuid + " · " + t.files.size() + " 个文件", 11, C_FAINT, Typeface.NORMAL);
            s.setPadding(0, dp(2), 0, 0);
            col.addView(s);
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tcard.addView(row);
            hairline(tcard);
        }
        body.addView(tcard);

        // 字体：属于系统字体，不在 .theme 里，单独列出

        List<String> blocks = blocks(cur);
        body.addView(groupTitle("区块（点一下切换来源：模板 → 各主题 → 删除）"));

        Map<String, List<String>> groups = new LinkedHashMap<String, List<String>>();
        for (String b : blocks) {
            String cat = infoOf(b).cat;
            List<String> list = groups.get(cat);
            if (list == null) {
                list = new ArrayList<String>();
                groups.put(cat, list);
            }
            list.add(b);
        }
        if (blocks.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("这个模板里没有可混搭的区块。", 13, C_SUB, Typeface.NORMAL));
            body.addView(empty);
        }
        // 分组顺序固定：系统界面 → 应用界面 → 外观素材 → 其他
        String[] cats = {"系统界面", "应用界面", "外观素材", "其他"};
        for (String cat : cats) {
            List<String> group = groups.get(cat);
            if (group == null || group.isEmpty()) continue;
            TextView h = text(cat, 12, C_FAINT, Typeface.NORMAL);
            h.setPadding(dp(4), dp(16), 0, dp(6));
            body.addView(h);

            LinearLayout bcard = card();
            for (final String block : group) {
                final List<Object> opts = new ArrayList<Object>();
                opts.add(TPL);
                for (Theme t : themes) {
                    if (t.files.contains(folderFile(block))) opts.add(t);
                }
                Tpl curTpl = tpl();
                for (Tpl z : templates) {
                    if (z == curTpl) continue;
                    if (zipIndex(z).containsKey(entryKey(block))) opts.add(z);
                }
                BlockInfo info = infoOf(block);

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(60));
                row.setPadding(0, dp(8), 0, dp(8));

                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(0, dp(2), dp(10), dp(2));
                // 标题用人话，副标题保留包名 + 这个区块管哪些界面
                col.addView(text(info.title, 15, C_TEXT, Typeface.NORMAL));
                TextView s = text(block + " · " + info.desc, 11.5f, C_FAINT, Typeface.NORMAL);
                s.setLineSpacing(dp(2), 1f);
                s.setPadding(0, dp(3), 0, 0);
                col.addView(s);
                row.addView(col, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                String sel = currentSource(block);
                String label;
                int color;
                if (DEL.equals(sel)) {
                    label = "已删除";
                    color = C_BAD;
                } else if (sel.startsWith("ZIP:")) {
                    Tpl z = tplByFile(sel.substring(4));
                    label = "包 · " + (z == null ? sel.substring(4) : (z.name == null ? z.file.getName() : z.name));
                    color = 0xFF0B8A1A;
                } else if (TPL.equals(sel)) {
                    label = "模板";
                    color = C_FAINT;
                } else {
                    Theme s2 = byId(sel);
                    label = s2 == null ? sel : s2.label();
                    color = 0xFF0B8A1A;
                }
                TextView chip = text(label, 12, color, Typeface.NORMAL);
                chip.setPadding(dp(8), dp(4), dp(8), dp(4));
                row.addView(chip, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                row.setClickable(true);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        chooseSource(block, opts);
                    }
                });
                bcard.addView(row);
                hairline(bcard);
            }
            body.addView(bcard);
        }

        // 混搭历史
        if (!history.isEmpty()) {
            body.addView(groupTitle("混搭历史（点一下可恢复选择 / 打开 / 删除）"));
            LinearLayout hcard = card();
            int shown = 0;
            for (final MixHistory.Rec rec : history) {
                if (shown++ >= 10) break;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0, dp(10), 0, dp(10));
                row.addView(text(rec.time() + " · " + rec.file, 14, C_TEXT, Typeface.NORMAL));
                TextView s = text(historySummary(rec), 11.5f, C_FAINT, Typeface.NORMAL);
                s.setLineSpacing(dp(2), 1f);
                s.setPadding(0, dp(3), 0, 0);
                row.addView(s);
                row.setClickable(true);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showHistory(rec);
                    }
                });
                hcard.addView(row);
                hairline(hcard);
            }
            body.addView(hcard);
        }

        addButtons();
    }

    private void addShizukuButtons() {
        TextView btn = new TextView(this);
        btn.setText("连接 / 授权 Shizuku");
        btn.setTextSize(16);
        btn.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        btn.setTextColor(0xFFFFFFFF);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(50));
        btn.setClickable(true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_GREEN);
        g.setCornerRadius(dp(25));
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    if (!Shizuku.pingBinder()) {
                        Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                        if (i != null) startActivity(i);
                        toast("先启动 Shizuku 服务，再回来授权");
                        return;
                    }
                    Shizuku.requestPermission(REQ_SHIZUKU);
                } catch (Throwable t) {
                    toast("Shizuku 调用失败：" + t);
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        body.addView(btn, lp);
    }

    private void addButtons() {
        TextView btn = new TextView(this);
        btn.setText("生成主题包并导入");
        btn.setTextSize(16);
        btn.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        btn.setTextColor(0xFFFFFFFF);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(50));
        btn.setClickable(true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_GREEN);
        g.setCornerRadius(dp(25));
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                export();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        body.addView(btn, lp);

        TextView rescan = new TextView(this);
        rescan.setText("重新扫描");
        rescan.setTextSize(14);
        rescan.setTextColor(C_SUB);
        rescan.setGravity(Gravity.CENTER);
        rescan.setMinHeight(dp(44));
        rescan.setClickable(true);
        rescan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rescan();
            }
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(6);
        body.addView(rescan, rp);
        pb = new android.widget.ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        pbp.topMargin = dp(16);
        body.addView(pb, pbp);
        tvProgress = text("", 12, C_SUB, Typeface.NORMAL);
        tvProgress.setVisibility(View.GONE);
        tvProgress.setPadding(dp(4), dp(8), dp(4), 0);
        body.addView(tvProgress);
        addLogCard();
        addLogCard();
    }

    private void addLogCard() {
        if (tvLog.getText() == null || tvLog.getText().length() == 0) return;
        if (tvLog.getParent() != null) ((ViewGroup) tvLog.getParent()).removeView(tvLog);
        LinearLayout logCard = card();
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(12);
        logCard.addView(tvLog);
        body.addView(logCard, llp);
    }

    /** COUI 风格的小菜单：圆角半透明浮层，当前项打勾。 */
    private void showSourceMenu(final String block, java.util.List<String> labels,
                                final java.util.List<String> keys, String cur) {
        final android.app.Dialog dlg = new android.app.Dialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(6), dp(10), dp(6), dp(10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(night ? 0xF21C1C1E : 0xF2FFFFFF);
        g.setCornerRadius(dp(20));
        box.setBackground(g);

        for (int i = 0; i < labels.size(); i++) {
            final int idx = i;
            boolean on = keys.get(i).equals(cur);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(52));
            row.setPadding(dp(16), dp(6), dp(14), dp(6));
            TextView tv = text(labels.get(i), 14.5f, on ? C_GREEN : C_TEXT, Typeface.NORMAL);
            row.addView(tv, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (on) row.addView(text("✓", 16, C_GREEN, Typeface.NORMAL));
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    choice.put(block, keys.get(idx));
                    dlg.dismiss();
                    render();
                }
            });
            box.addView(row);
        }

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        dlg.setContentView(sv);
        dlg.show();
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.78),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_CARD);
        g.setCornerRadius(dp(12));
        box.setBackground(g);
        box.setClipToOutline(true);
        return box;
    }

    private TextView groupTitle(String s) {
        TextView t = text(s, 13, C_SUB, Typeface.NORMAL);
        t.setPadding(dp(4), dp(22), 0, dp(8));
        return t;
    }

    private void hairline(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(C_LINE);
        parent.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(0.6f)));
    }

    private TextView text(CharSequence s, float size, int color, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, style);
        return t;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    static List<String> lines(String s) {
        List<String> out = new ArrayList<String>();
        if (s == null) return out;
        for (String l : s.split("\n")) {
            String t = l.trim();
            if (t.length() > 0) out.add(t);
        }
        return out;
    }
}
