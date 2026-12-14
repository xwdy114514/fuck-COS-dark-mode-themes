package xwdy.deepseek.test;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 混搭历史：一行一条 JSON，存在 App 私有目录，记「文件 / 模板 / 每个区块取自谁 / 删了谁」。
 * 只做记录，不复制主题包；包本体仍在 Download/MCTGA。
 */
final class MixHistory {

    static final class Rec {
        String file = "";
        long ts;
        String tplFile = "";
        String tplUuid = "";
        JSONObject blocks = new JSONObject();   // 区块 -> 主题 id（只记非模板的）
        JSONArray drop = new JSONArray();       // 被删掉的区块

        String time() {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(ts));
        }
    }

    private MixHistory() {
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), "history.jsonl");
    }

    static List<Rec> load(Context c) {
        List<Rec> out = new ArrayList<Rec>();
        File f = file(c);
        if (!f.isFile()) {
            // 第一次运行由 App 自己建，保证属主与 SELinux 标签正确
            try {
                File dir = f.getParentFile();
                if (dir != null && !dir.exists()) dir.mkdirs();
                f.createNewFile();
            } catch (Throwable ignored) {
            }
            return out;
        }
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.length() == 0) continue;
                try {
                    JSONObject o = new JSONObject(line);
                    Rec rec = new Rec();
                    rec.file = o.optString("file", "");
                    rec.ts = o.optLong("ts", 0);
                    rec.tplFile = o.optString("tplFile", "");
                    rec.tplUuid = o.optString("tplUuid", "");
                    rec.blocks = o.optJSONObject("blocks");
                    if (rec.blocks == null) rec.blocks = new JSONObject();
                    rec.drop = o.optJSONArray("drop");
                    if (rec.drop == null) rec.drop = new JSONArray();
                    out.add(rec);
                } catch (Throwable t) {
                    android.util.Log.w("MixLab", "history parse fail: " + line, t);
                }
            }
        } catch (Throwable t) {
            android.util.Log.w("MixLab", "history read fail: " + f, t);
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        return out;
    }

    static void add(Context c, Rec rec) {
        if (rec.ts == 0) rec.ts = System.currentTimeMillis();
        try {
            OutputStreamWriter w = new OutputStreamWriter(
                    new FileOutputStream(file(c), true), "UTF-8");
            w.write(toJson(rec).toString());
            w.write("\n");
            w.close();
        } catch (Throwable ignored) {
        }
    }

    /** 删除历史条目后整份重写。 */
    static void rewrite(Context c, List<Rec> list) {
        try {
            OutputStreamWriter w = new OutputStreamWriter(
                    new FileOutputStream(file(c), false), "UTF-8");
            for (Rec rec : list) {
                w.write(toJson(rec).toString());
                w.write("\n");
            }
            w.close();
        } catch (Throwable ignored) {
        }
    }

    private static JSONObject toJson(Rec rec) throws Exception {
        JSONObject o = new JSONObject();
        o.put("file", rec.file);
        o.put("ts", rec.ts);
        o.put("tplFile", rec.tplFile);
        o.put("tplUuid", rec.tplUuid);
        o.put("blocks", rec.blocks);
        o.put("drop", rec.drop);
        return o;
    }
}
