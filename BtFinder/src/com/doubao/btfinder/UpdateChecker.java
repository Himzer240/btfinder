package com.doubao.btfinder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;

/** 从 GitHub 读 version.json，比版本号，能直接下载安装 */
public class UpdateChecker {

    private static final String[] VERSION_URLS = {
            "https://gh-proxy.com/https://raw.githubusercontent.com/Himzer240/btfinder/main/version.json",
            "https://raw.githubusercontent.com/Himzer240/btfinder/main/version.json",
            "https://cdn.jsdelivr.net/gh/Himzer240/btfinder@main/version.json"
    };

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Handler main = new Handler(Looper.getMainLooper());

    public interface OnResult {
        void onDone(boolean ok, String message, JSONObject info);
    }

    public static int localCode(Activity a) {
        try {
            return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionCode;
        } catch (Throwable e) {
            return 0;
        }
    }

    public static String localName(Activity a) {
        try {
            return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Throwable e) {
            return "?";
        }
    }

    private static JSONObject fetchOne(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Cache-Control", "no-cache");
        InputStream in = c.getInputStream();
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[2048];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        c.disconnect();
        return new JSONObject(new String(bo.toByteArray(), UTF8));
    }

    /** 手动检查：几个镜像都问一遍，取 versionCode 最大的 */
    public static void check(final Activity a, final OnResult cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                JSONObject best = null;
                int bestCode = -1;
                String err = "连不上 GitHub";
                for (String u : VERSION_URLS) {
                    try {
                        JSONObject o = fetchOne(u);
                        int code = o.optInt("versionCode", 0);
                        if (code > bestCode) {
                            best = o;
                            bestCode = code;
                        }
                    } catch (Throwable e) {
                        err = e.getMessage() == null ? err : e.getMessage();
                    }
                }
                final JSONObject info = best;
                final String error = err;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (info == null) {
                            cb.onDone(false, "检查失败：" + error, null);
                            return;
                        }
                        int code = info.optInt("versionCode", 0);
                        String name = info.optString("versionName", info.optString("version", "?"));
                        if (code > localCode(a)) {
                            cb.onDone(true, name, info);
                        } else {
                            cb.onDone(true, null, info);
                        }
                    }
                });
            }
        }).start();
    }

    public static void prompt(final Activity a) {
        Toast.makeText(a, "正在检查更新…", Toast.LENGTH_SHORT).show();
        check(a, new OnResult() {
            @Override
            public void onDone(boolean ok, String message, final JSONObject info) {
                if (!ok) {
                    new AlertDialog.Builder(a)
                            .setTitle("检查更新失败")
                            .setMessage(message + "\n\n当前版本 v" + localName(a)
                                    + "\nGitHub: github.com/Himzer240/btfinder")
                            .setPositiveButton("知道了", null)
                            .show();
                    return;
                }
                if (message == null) {
                    new AlertDialog.Builder(a)
                            .setTitle("已是最新版本")
                            .setMessage("当前 v" + localName(a) + "，没有更新的版本了。")
                            .setPositiveButton("好的", null)
                            .show();
                    return;
                }
                final String url = info.optString("android", "");
                new AlertDialog.Builder(a)
                        .setTitle("发现新版本 v" + message)
                        .setMessage(info.optString("notes", "") + "\n\n当前 v" + localName(a))
                        .setPositiveButton("下载更新", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                if (url.isEmpty()) {
                                    Toast.makeText(a, "version.json 里没有下载地址", Toast.LENGTH_LONG).show();
                                    return;
                                }
                                download(a, url, message);
                            }
                        })
                        .setNegativeButton("以后再说", null)
                        .show();
            }
        });
    }

    private static void download(final Activity a, final String url, final String ver) {
        final TextView tv = new TextView(a);
        float d = a.getResources().getDisplayMetrics().density;
        tv.setPadding((int) (20 * d), (int) (18 * d), (int) (20 * d), (int) (10 * d));
        tv.setText("正在下载 v" + ver + "…");
        final AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle("下载更新")
                .setView(tv)
                .setNegativeButton("取消", null)
                .create();
        dlg.show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File out = new File(ApkProvider.dir(a), "BtFinder-" + ver + ".apk");
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(20000);
                    InputStream in = c.getInputStream();
                    FileOutputStream fo = new FileOutputStream(out);
                    long got = 0;
                    int n;
                    byte[] b = new byte[8192];
                    while ((n = in.read(b)) > 0) {
                        fo.write(b, 0, n);
                        got += n;
                        final long g = got;
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                tv.setText("正在下载 v" + ver + "…\n已接收 " + (g / 1024) + " KB");
                            }
                        });
                    }
                    fo.close();
                    in.close();
                    c.disconnect();
                    final File f = out;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            dlg.dismiss();
                            install(a, f);
                        }
                    });
                } catch (final Throwable e) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            dlg.dismiss();
                            new AlertDialog.Builder(a)
                                    .setTitle("下载失败")
                                    .setMessage(e.getMessage() + "\n\n可以直接去 github.com/Himzer240/btfinder 手动下")
                                    .setPositiveButton("知道了", null)
                                    .show();
                        }
                    });
                }
            }
        }).start();
    }

    private static void install(Activity a, File f) {
        try {
            Uri uri = ApkProvider.uriFor(f);
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setDataAndType(uri, "application/vnd.android.package-archive");
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(it);
            Toast.makeText(a, "按提示点「安装」覆盖升级", Toast.LENGTH_LONG).show();
        } catch (Throwable e) {
            Toast.makeText(a, "打不开安装器：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
