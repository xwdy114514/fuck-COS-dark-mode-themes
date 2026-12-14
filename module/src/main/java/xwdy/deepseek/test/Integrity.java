package xwdy.deepseek.test;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.util.Log;

import java.security.MessageDigest;

/**
 * 签名自校验：确认当前运行的 APK 是用官方 keystore 签名的。
 *
 * 为什么有用：盗版站重新打包必然要换签名（他们没有我们的私钥），
 * 所以只要签名对不上，就能判定这个包不是官方发布版。
 *
 * 开源前提下这招依然有效：源码公开≠私钥公开，别人照着源码重新构建，
 * 签出来的包签名也不一样。
 *
 * 注意：这是「劝退 + 溯源」级别的防护，不是不可绕过的硬保护——
 * 拿到源码的人可以删掉这段判断。所以：
 *  - 校验失败时不做硬崩溃（容易被反编译者针对性 patch 一个 return 就绕过），
 *    而是走「限流 + 上报」路径；
 *  - 结果同时交给云控，方便在服务端统计盗版分布。
 */
public final class Integrity {

    private static final String TAG = "MCTGA";

    /** 官方签名证书的 SHA-256（eta.keystore，不可更换）。 */
    private static final String OFFICIAL_SHA256 =
            "8d72cc15fb70b9d18cfa8c8d5d54e6f687a3800967da827d2d25af59ec9508ef";

    /** 缓存结果，避免每次调用都查 PackageManager。 */
    private static int cached = -1; // -1 未知 / 1 官方 / 0 非官方

    private Integrity() {
    }

    /** true 表示是官方签名的包。查不到信息时按「不确定」处理，返回 true 以免误伤。 */
    public static synchronized boolean isOfficial(Context ctx) {
        if (cached != -1) return cached == 1;
        boolean ok = check(ctx);
        cached = ok ? 1 : 0;
        if (!ok) Log.w(TAG, "integrity: signature mismatch, unofficial build");
        return ok;
    }

    public static String actualSha256(Context ctx) {
        try {
            byte[] cert = certBytes(ctx);
            if (cert == null) return "";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(cert);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static boolean check(Context ctx) {
        String actual = actualSha256(ctx);
        if (actual.isEmpty()) {
            // 读不到签名信息：可能是系统限制或异常情况，不做误判
            return true;
        }
        return OFFICIAL_SHA256.equalsIgnoreCase(actual);
    }

    private static byte[] certBytes(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName();
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                SigningInfo si = pi.signingInfo;
                if (si == null) return null;
                Signature[] sigs = si.hasMultipleSigners()
                        ? si.getApkContentsSigners()
                        : si.getSigningCertificateHistory();
                if (sigs == null || sigs.length == 0) return null;
                return sigs[0].toByteArray();
            } else {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
                if (pi.signatures == null || pi.signatures.length == 0) return null;
                return pi.signatures[0].toByteArray();
            }
        } catch (Throwable t) {
            return null;
        }
    }
}