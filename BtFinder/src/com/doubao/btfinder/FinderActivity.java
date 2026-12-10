package com.doubao.btfinder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 蓝牙寻物：扫到任意蓝牙设备后，用信号强弱估距离，精细度可调 */
public class FinderActivity extends Activity {

    private float d;

    // 首页
    private LinearLayout homePane, devList;
    private TextView txtHint, txtState;
    private Button btnScan;
    private final Map<String, Object[]> rows = new HashMap<>();

    // 详情
    private LinearLayout detailPane;
    private TextView txtName, txtDist, txtUnit, txtZone, txtRssi, txtTrend, txtMin, txtCalib, txtSig;
    private TextView btnFast, btnBalance, btnSteady;
    private Button btnLink;
    private TextView toolUnnamed, toolMore;
    private boolean showUnnamed = false;
    private boolean expandAll = false;
    private String keepOrder = "";
    private static final int LIST_CAP = 12;
    private TextView txtLinkNote;
    private View[] bars = new View[5];

    private String curAddr;
    private String lastSig = "";
    private TextView detailStar;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            h.postDelayed(this, 400);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        d = getResources().getDisplayMetrics().density;
        BleFinder.init(this);

        FrameLayout rootView = new FrameLayout(this);
        rootView.setBackgroundColor(Color.parseColor("#0B0F12"));
        rootView.addView(buildHome());
        rootView.addView(buildDetail());
        setContentView(rootView);
        showHome();

        BleFinder.setOnChange(new Runnable() {
            @Override
            public void run() {
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        refresh();
                    }
                });
            }
        });

        String[] miss = BleFinder.missingPermissions(this);
        if (miss.length > 0 && Build.VERSION.SDK_INT >= 23) requestPermissions(miss, 1001);
    }

    // ---------------- 首页 ----------------
    private View buildHome() {
        homePane = new LinearLayout(this);
        homePane.setOrientation(LinearLayout.VERTICAL);

        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        box.setPadding(pad, (int) (32 * d), pad, pad);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("蓝牙寻物");
        title.setTextSize(26);
        title.setTextColor(Color.parseColor("#F2F6F8"));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView upd = new TextView(this);
        upd.setText("检查更新");
        upd.setTextSize(13);
        upd.setTextColor(Color.parseColor("#5BA8D6"));
        upd.setPadding((int) (10 * d), (int) (8 * d), (int) (10 * d), (int) (8 * d));
        upd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateChecker.prompt(FinderActivity.this);
            }
        });
        head.addView(upd);
        box.addView(head, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (52 * d)));

        txtState = new TextView(this);
        txtState.setText("没在扫描");
        txtState.setTextSize(12);
        txtState.setTextColor(Color.parseColor("#F0A35E"));
        txtState.setPadding(0, 0, 0, (int) (10 * d));
        box.addView(txtState);

        btnScan = new Button(this);
        btnScan.setText("开始扫描附近蓝牙");
        btnScan.setAllCaps(false);
        btnScan.setTextSize(16);
        btnScan.setTextColor(Color.WHITE);
        btnScan.setBackground(round("#1098AD"));
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleScan();
            }
        });
        box.addView(btnScan, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (52 * d)));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(0, (int) (10 * d), 0, 0);

        TextView fix = new TextView(this);
        fix.setText("搜不到？重置蓝牙");
        fix.setTextSize(12);
        fix.setTextColor(Color.parseColor("#5BA8D6"));
        fix.setPadding(0, 0, (int) (18 * d), 0);
        fix.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BleFinder.hardReset(FinderActivity.this);
                Toast.makeText(FinderActivity.this, "已重置，正在重新扫描", Toast.LENGTH_SHORT).show();
            }
        });
        tools.addView(fix);

        toolUnnamed = new TextView(this);
        toolUnnamed.setTextSize(12);
        toolUnnamed.setTextColor(Color.parseColor("#5BA8D6"));
        toolUnnamed.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showUnnamed = !showUnnamed;
                lastSig = "";
                updateTools();
                refresh();
            }
        });
        tools.addView(toolUnnamed);
        box.addView(tools);
        updateTools();

        toolMore = new TextView(this);
        toolMore.setTextSize(12);
        toolMore.setTextColor(Color.parseColor("#E8C15B"));
        toolMore.setPadding((int) (4 * d), (int) (8 * d), 0, (int) (2 * d));
        toolMore.setVisibility(View.GONE);
        toolMore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                expandAll = !expandAll;
                lastSig = "";
                refresh();
            }
        });
        box.addView(toolMore);

        txtHint = new TextView(this);
        txtHint.setText("只列有名字的设备，没名字的默认收起来，免得一屏几十条。"
                + "点右边的 ★ 收藏，收藏的置顶。"
                + "手表正连着手机时它不广播，当然搜不到，先在系统蓝牙里断开再搜。");
        txtHint.setTextSize(12);
        txtHint.setTextColor(Color.parseColor("#5F6E76"));
        txtHint.setLineSpacing(0, 1.3f);
        txtHint.setPadding((int) (2 * d), (int) (10 * d), 0, (int) (6 * d));
        box.addView(txtHint);

        devList = new LinearLayout(this);
        devList.setOrientation(LinearLayout.VERTICAL);
        box.addView(devList);

        sc.addView(box);
        homePane.addView(sc, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return homePane;
    }

    private void addRow(final BleFinder.Dev dev) {
        final boolean fav = BleFinder.isFav(dev.addr);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(fav ? "#152A2E" : "#141B20"));
        g.setCornerRadius(12 * d);
        if (fav) g.setStroke((int) (1.2f * d), Color.parseColor("#2F6D6A"));
        row.setBackground(g);
        row.setPadding((int) (14 * d), (int) (11 * d), (int) (10 * d), (int) (11 * d));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView nm = new TextView(this);
        nm.setText(BleFinder.displayName(dev.addr, dev.name));
        nm.setTextSize(15);
        nm.setTextColor(Color.parseColor(fav ? "#7FE3C4" : "#E8EEF1"));
        nm.setTypeface(fav ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        col.addView(nm);
        TextView sub = new TextView(this);
        sub.setText(dev.addr + "   " + dev.rssi + " dBm");
        sub.setTextSize(11);
        sub.setTextColor(Color.parseColor("#6F7F88"));
        col.addView(sub);
        row.addView(col, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView dist = new TextView(this);
        dist.setTextSize(17);
        dist.setTypeface(Typeface.DEFAULT_BOLD);
        dist.setTextColor(Color.parseColor("#5BD6A2"));
        row.addView(dist);

        TextView star = new TextView(this);
        star.setText(fav ? "★" : "☆");
        star.setTextSize(22);
        star.setTextColor(Color.parseColor(fav ? "#E8C15B" : "#4A5A63"));
        star.setPadding((int) (12 * d), 0, (int) (4 * d), 0);
        star.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BleFinder.toggleFav(dev.addr);
                lastSig = "";
                refresh();
            }
        });
        row.addView(star);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (8 * d);
        devList.addView(row, lp);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDetail(dev.addr);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                renameDialog(dev.addr, dev.name);
                return true;
            }
        });
        rows.put(dev.addr, new Object[]{row, nm, sub, dist});
    }

    /** 收藏置顶，其余按距离从近到远 */
    private void rebuildList(List<BleFinder.Dev> list) {
        devList.removeAllViews();
        rows.clear();
        for (BleFinder.Dev dv : list) addRow(dv);
    }

    /** 无名设备开关的文字 */
    private void updateTools() {
        if (toolUnnamed == null) return;
        toolUnnamed.setText(showUnnamed ? "隐藏无名设备" : "显示无名设备");
    }

    // ---------------- 详情 ----------------
    private View buildDetail() {
        detailPane = new LinearLayout(this);
        detailPane.setOrientation(LinearLayout.VERTICAL);
        detailPane.setVisibility(View.GONE);

        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        box.setPadding(pad, (int) (32 * d), pad, pad);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("‹ 返回");
        back.setTextSize(15);
        back.setTextColor(Color.parseColor("#5BA8D6"));
        back.setPadding(0, (int) (6 * d), (int) (16 * d), (int) (6 * d));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                curAddr = null;
                showHome();
            }
        });
        head.addView(back);

        txtName = new TextView(this);
        txtName.setText("设备");
        txtName.setTextSize(17);
        txtName.setTextColor(Color.parseColor("#E8EEF1"));
        txtName.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(txtName, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        detailStar = new TextView(this);
        detailStar.setText("☆");
        detailStar.setTextSize(24);
        detailStar.setTextColor(Color.parseColor("#4A5A63"));
        detailStar.setPadding((int) (10 * d), 0, (int) (6 * d), 0);
        detailStar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (curAddr == null) return;
                boolean now = BleFinder.toggleFav(curAddr);
                detailStar.setText(now ? "★" : "☆");
                detailStar.setTextColor(Color.parseColor(now ? "#E8C15B" : "#4A5A63"));
                lastSig = "";
            }
        });
        head.addView(detailStar);

        TextView rename = new TextView(this);
        rename.setText("改名");
        rename.setTextSize(13);
        rename.setTextColor(Color.parseColor("#5BA8D6"));
        rename.setPadding((int) (8 * d), (int) (8 * d), (int) (4 * d), (int) (8 * d));
        rename.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BleFinder.Dev dv = BleFinder.devs.get(curAddr);
                renameDialog(curAddr, dv == null ? "" : dv.name);
            }
        });
        head.addView(rename);
        box.addView(head, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (48 * d)));

        // 距离大数字
        LinearLayout numRow = new LinearLayout(this);
        numRow.setOrientation(LinearLayout.HORIZONTAL);
        numRow.setGravity(Gravity.BOTTOM);
        txtDist = new TextView(this);
        txtDist.setText("--");
        txtDist.setTextSize(78);
        txtDist.setTypeface(Typeface.DEFAULT_BOLD);
        txtDist.setTextColor(Color.parseColor("#5BD6A2"));
        numRow.addView(txtDist);
        txtUnit = new TextView(this);
        txtUnit.setText(" 米");
        txtUnit.setTextSize(20);
        txtUnit.setTextColor(Color.parseColor("#7C8A92"));
        txtUnit.setPadding(0, 0, 0, (int) (16 * d));
        numRow.addView(txtUnit);
        box.addView(numRow);

        txtZone = new TextView(this);
        txtZone.setText("等信号");
        txtZone.setTextSize(16);
        txtZone.setTextColor(Color.parseColor("#8A99A1"));
        txtZone.setPadding(0, 0, 0, (int) (10 * d));
        box.addView(txtZone);

        // 信号格
        LinearLayout sigRow = new LinearLayout(this);
        sigRow.setOrientation(LinearLayout.HORIZONTAL);
        sigRow.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < 5; i++) {
            View b = new View(this);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#1E2A31"));
            bg.setCornerRadius(4 * d);
            b.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    (int) (26 * d), (int) ((12 + i * 6) * d));
            lp.rightMargin = (int) (6 * d);
            sigRow.addView(b, lp);
            bars[i] = b;
        }
        txtSig = new TextView(this);
        txtSig.setText("- dBm");
        txtSig.setTextSize(13);
        txtSig.setTextColor(Color.parseColor("#7C8A92"));
        txtSig.setPadding((int) (10 * d), 0, 0, 0);
        sigRow.addView(txtSig);
        box.addView(sigRow);

        txtTrend = new TextView(this);
        txtTrend.setText("· 力度不变");
        txtTrend.setTextSize(15);
        txtTrend.setTextColor(Color.parseColor("#8A99A1"));
        txtTrend.setPadding(0, (int) (12 * d), 0, 0);
        box.addView(txtTrend);

        txtMin = new TextView(this);
        txtMin.setText("最近到过 -- 米");
        txtMin.setTextSize(12);
        txtMin.setTextColor(Color.parseColor("#6F7F88"));
        txtMin.setPadding(0, (int) (6 * d), 0, (int) (14 * d));
        box.addView(txtMin);

        // 主动连接测距
        btnLink = new Button(this);
        btnLink.setText("连接它（对方休眠也能一直读信号）");
        btnLink.setAllCaps(false);
        btnLink.setTextSize(14);
        btnLink.setTextColor(Color.parseColor("#7FE3C4"));
        btnLink.setBackground(round("#16211F"));
        btnLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (curAddr == null) return;
                BleFinder.link(FinderActivity.this, curAddr);
            }
        });
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (46 * d));
        llp.topMargin = (int) (2 * d);
        box.addView(btnLink, llp);

        txtLinkNote = new TextView(this);
        txtLinkNote.setText("连接只是保持住链路、读数更及时；距离还是按信号强度算的，精度不会变高。");
        txtLinkNote.setTextSize(11);
        txtLinkNote.setTextColor(Color.parseColor("#5F6E76"));
        txtLinkNote.setLineSpacing(0, 1.3f);
        txtLinkNote.setPadding(0, (int) (4 * d), 0, (int) (14 * d));
        box.addView(txtLinkNote);

        // 精细度
        TextView lb = new TextView(this);
        lb.setText("精细度");
        lb.setTextSize(13);
        lb.setTextColor(Color.parseColor("#8A99A1"));
        box.addView(lb);

        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
        btnFast = segBtn("快速", BleFinder.MODE_FAST);
        btnBalance = segBtn("平衡", BleFinder.MODE_BALANCE);
        btnSteady = segBtn("稳定", BleFinder.MODE_STEADY);
        seg.addView(btnFast, weight());
        seg.addView(btnBalance, weight());
        seg.addView(btnSteady, weight());
        box.addView(seg);

        TextView segHint = new TextView(this);
        segHint.setText("快速：反应快但数字跳　稳定：数字稳但慢半拍");
        segHint.setTextSize(11);
        segHint.setTextColor(Color.parseColor("#5F6E76"));
        segHint.setPadding(0, (int) (2 * d), 0, (int) (14 * d));
        box.addView(segHint);

        // 校准
        Button cal = new Button(this);
        cal.setText("校准：我现在离它 1 米");
        cal.setAllCaps(false);
        cal.setTextSize(15);
        cal.setTextColor(Color.WHITE);
        cal.setBackground(round("#1B252B"));
        cal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BleFinder.Dev dv = BleFinder.devs.get(curAddr);
                if (dv == null) return;
                BleFinder.calibrateOneMeter(dv.smooth);
                txtCalib.setText(String.format(Locale.CHINA,
                        "已把 %d dBm 当作 1 米，距离会重新换算", (int) dv.smooth));
                Toast.makeText(FinderActivity.this, "校准完成", Toast.LENGTH_SHORT).show();
            }
        });
        box.addView(cal, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (48 * d)));

        Button reset = new Button(this);
        reset.setText("恢复蓝牙默认测距（-59 dBm ≈ 1 米）");
        reset.setAllCaps(false);
        reset.setTextSize(15);
        reset.setTextColor(Color.parseColor("#8A99A1"));
        reset.setBackground(round("#151D22"));
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BleFinder.resetCalib();
                BleFinder.Dev dv = BleFinder.devs.get(curAddr);
                if (dv != null) {
                    dv.minDistance = 999;
                    dv.samples = 0;
                }
                txtCalib.setText(String.format(Locale.CHINA,
                        "已恢复默认：%d dBm ≈ 1 米", (int) BleFinder.getCalib()));
                Toast.makeText(FinderActivity.this, "已恢复默认测距", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (48 * d));
        rlp.topMargin = (int) (8 * d);
        box.addView(reset, rlp);

        txtCalib = new TextView(this);
        txtCalib.setText(String.format(Locale.CHINA, "当前按 %d dBm ≈ 1 米换算%s",
                (int) BleFinder.getCalib(), BleFinder.isDefaultCalib() ? "（默认）" : "（已校准）"));
        txtCalib.setTextSize(11);
        txtCalib.setTextColor(Color.parseColor("#5F6E76"));
        txtCalib.setPadding(0, (int) (8 * d), 0, (int) (14 * d));
        box.addView(txtCalib);

        TextView note = new TextView(this);
        note.setText("说明：只有一部手机，测不出对方在哪个方向，所以这里不报方位，"
                + "改用「正在靠近 / 正在远离」告诉你走对没走对。"
                + "墙、身体、手挡天线都会让信号变弱、数字变大。"
                + "米数只是按信号强度估的，看强弱和趋势比看数字靠谱。");
        note.setTextSize(12);
        note.setTextColor(Color.parseColor("#5F6E76"));
        note.setLineSpacing(0, 1.35f);
        box.addView(note);

        sc.addView(box);
        detailPane.addView(sc, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return detailPane;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = (int) (6 * d);
        return lp;
    }

    private TextView segBtn(String text, final int mode) {
        final TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        t.setBackground(round("#151D22"));
        t.setTextColor(Color.parseColor("#8A99A1"));
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BleFinder.setMode(mode);
                renderMode();
            }
        });
        return t;
    }

    private void renderMode() {
        TextView[] all = {btnFast, btnBalance, btnSteady};
        int[] modes = {BleFinder.MODE_FAST, BleFinder.MODE_BALANCE, BleFinder.MODE_STEADY};
        for (int i = 0; i < all.length; i++) {
            boolean on = BleFinder.getMode() == modes[i];
            all[i].setBackground(round(on ? "#1098AD" : "#151D22"));
            all[i].setTextColor(Color.parseColor(on ? "#FFFFFF" : "#8A99A1"));
        }
    }

    private void openDetail(String addr) {
        curAddr = addr;
        BleFinder.Dev dv = BleFinder.devs.get(addr);
        txtName.setText(dv == null ? addr : BleFinder.displayName(addr, dv.name));
        boolean fav = BleFinder.isFav(addr);
        if (detailStar != null) {
            detailStar.setText(fav ? "★" : "☆");
            detailStar.setTextColor(Color.parseColor(fav ? "#E8C15B" : "#4A5A63"));
        }
        homePane.setVisibility(View.GONE);
        detailPane.setVisibility(View.VISIBLE);
        renderMode();
    }

    private void showHome() {
        detailPane.setVisibility(View.GONE);
        homePane.setVisibility(View.VISIBLE);
    }

    private void toggleScan() {
        if (BleFinder.scanning) {
            BleFinder.stop();
            btnScan.setText("开始扫描附近蓝牙");
            btnScan.setBackground(round("#1098AD"));
            txtState.setText("已停止扫描");
            txtState.setTextColor(Color.parseColor("#8A99A1"));
            return;
        }
        String[] miss = BleFinder.missingPermissions(this);
        if (miss.length > 0) {
            if (Build.VERSION.SDK_INT >= 23) requestPermissions(miss, 1001);
            return;
        }
        if (!BleFinder.ready(this)) {
            Toast.makeText(this, "先打开手机蓝牙", Toast.LENGTH_LONG).show();
            return;
        }
        devList.removeAllViews();
        rows.clear();
        txtState.setText("正在扫描…（设备越多越慢，等它自己冒出来）");
        txtState.setTextColor(Color.parseColor("#5BD6A2"));
        btnScan.setText("停止扫描");
        btnScan.setBackground(round("#1B252B"));
        BleFinder.start(this);
    }

    private void refresh() {
        final long now0 = System.currentTimeMillis();
        if (homePane.getVisibility() == View.VISIBLE) {
            long now = System.currentTimeMillis();
            List<BleFinder.Dev> cand = new ArrayList<>();
            for (BleFinder.Dev dv : new ArrayList<>(BleFinder.devs.values())) {
                boolean fav = BleFinder.isFav(dv.addr);
                // 收藏的即使没信号也留在列表里
                if (!fav && now - dv.lastSeen > 20000) continue;
                // 有名字的优先：没名字的默认藏起来，打开了开关也要求出现两次以上、信号别太烂
                if (!fav && BleFinder.isUnnamed(dv)) {
                    if (!showUnnamed) continue;
                    if (dv.samples < 2 || dv.rssi < -90) continue;
                }
                cand.add(dv);
            }
            // 分档 + 地址固定排序：只在跨档时才挪位置，列表不会一直跳
            Collections.sort(cand, new Comparator<BleFinder.Dev>() {
                @Override
                public int compare(BleFinder.Dev a, BleFinder.Dev b) {
                    int ra = BleFinder.sortRank(a, BleFinder.isFav(a.addr), now0);
                    int rb = BleFinder.sortRank(b, BleFinder.isFav(b.addr), now0);
                    if (ra != rb) return ra < rb ? -1 : 1;
                    return a.addr.compareToIgnoreCase(b.addr);
                }
            });

            // 只放前面一小批，剩下的收起来
            List<BleFinder.Dev> list = new ArrayList<>();
            int extra = 0, shown = 0;
            for (BleFinder.Dev dv : cand) {
                boolean fav = BleFinder.isFav(dv.addr);
                if (!fav) {
                    if (!expandAll && shown >= LIST_CAP) {
                        extra++;
                        continue;
                    }
                    shown++;
                }
                list.add(dv);
            }
            if (toolMore != null) {
                if (extra > 0) {
                    toolMore.setVisibility(View.VISIBLE);
                    toolMore.setText("还有 " + extra + " 台没收起 · 点这里全部展开");
                } else if (expandAll) {
                    toolMore.setVisibility(View.VISIBLE);
                    toolMore.setText("收起，只看前 " + LIST_CAP + " 台");
                } else {
                    toolMore.setVisibility(View.GONE);
                }
            }

            StringBuilder sb = new StringBuilder();
            for (BleFinder.Dev dv : list) {
                sb.append(dv.addr).append(BleFinder.isFav(dv.addr) ? "F" : "-")
                        .append(BleFinder.hasAlias(dv.addr) ? "A" : "-")
                        .append(BleFinder.sortRank(dv, BleFinder.isFav(dv.addr), now0)).append('|');
            }
            if (expandAll) sb.append("X");
            String sig = sb.toString();
            if (!sig.equals(lastSig)) {
                lastSig = sig;
                rebuildList(list);
            }
            for (BleFinder.Dev dv : list) {
                Object[] r = rows.get(dv.addr);
                if (r == null) continue;
                boolean alive = now - dv.lastSeen < 6000;
                ((TextView) r[1]).setText(BleFinder.displayName(dv.addr, dv.name));
                ((TextView) r[2]).setText(alive ? (dv.addr + "   " + dv.rssi + " dBm")
                        : (dv.addr + "   无信号"));
                TextView dist = (TextView) r[3];
                if (alive) {
                    dist.setText(BleFinder.distanceText(dv.distance) + " m");
                    double dd = dv.distance;
                    dist.setTextColor(Color.parseColor(dd < 1.5 ? "#5BD6A2" : dd < 4 ? "#E8C15B" : "#F0A35E"));
                } else {
                    dist.setText("--");
                    dist.setTextColor(Color.parseColor("#5F6E76"));
                }
            }
            if (BleFinder.scanning) {
                if (BleFinder.devs.isEmpty()) {
                    txtState.setText("正在扫描…还没发现设备");
                } else {
                    int named = 0;
                    for (BleFinder.Dev dv : new ArrayList<>(BleFinder.devs.values())) {
                        if (!BleFinder.isUnnamed(dv)) named++;
                    }
                    txtState.setText("扫描中 · 有名字的 " + named + " 台，其余 "
                            + (BleFinder.devs.size() - named) + " 台没名字");
                    txtState.setTextColor(Color.parseColor("#5BD6A2"));
                }
            }
        } else {
            BleFinder.Dev dv = curAddr == null ? null : BleFinder.devs.get(curAddr);
            if (dv == null) return;
            boolean alive = System.currentTimeMillis() - dv.lastSeen < 6000;
            txtDist.setText(alive ? BleFinder.distanceText(dv.distance) : "--");
            String z = alive ? BleFinder.zoneText(dv.distance) : "信号丢了，往刚才的方向走走";
            txtZone.setText(z);
            txtZone.setTextColor(Color.parseColor(alive ? "#E8EEF1" : "#F0A35E"));
            txtSig.setText(dv.rssi + " dBm" + (dv.linked ? " · 已连接" : ""));
            txtTrend.setText(alive ? BleFinder.trendText(dv) : "· 无信号");
            txtTrend.setTextColor(Color.parseColor(dv.trend < 0 ? "#5BD6A2"
                    : dv.trend > 0 ? "#F0705E" : "#8A99A1"));
            txtMin.setText("最近到过 " + BleFinder.distanceText(dv.minDistance == 999
                    ? dv.distance : dv.minDistance) + " 米");

            int ls = BleFinder.linkState(curAddr);
            if (ls == BleFinder.LINK_CONNECTING) {
                btnLink.setText("正在连接…（点一下取消）");
                txtLinkNote.setText("等对方回应，最多几秒。");
            } else if (ls == BleFinder.LINK_ON) {
                btnLink.setText("已连接 · 点一下断开");
                txtLinkNote.setText("链路已经建立，对方屏幕黑了也会继续回信号。距离仍是估算值。");
            } else if (ls == BleFinder.LINK_FAIL) {
                btnLink.setText("重新连接");
                txtLinkNote.setText("没连上：对方不接受连接，或者已经被别的设备（比如手机）/别的 App 占着。点按钮可以重试。");
            } else {
                btnLink.setText("连接它（对方休眠也能一直读信号）");
                txtLinkNote.setText("连接只是保持住链路、读数更及时；距离还是按信号强度算的，精度不会变高。");
            }

            // 信号格：-95..-45 映射 0..5
            int lvl = (int) Math.round((dv.rssi + 95) / 10.0);
            if (lvl < 0) lvl = 0;
            if (lvl > 5) lvl = 5;
            for (int i = 0; i < 5; i++) {
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(4 * d);
                bg.setColor(Color.parseColor(i < lvl ? (lvl >= 4 ? "#5BD6A2" : lvl >= 2 ? "#E8C15B" : "#F0A35E") : "#1E2A31"));
                bars[i].setBackground(bg);
            }
            txtCalib.setText(String.format(Locale.CHINA, "当前按 %d dBm ≈ 1 米换算%s",
                (int) BleFinder.getCalib(), BleFinder.isDefaultCalib() ? "（默认）" : "（已校准）"));
        }
    }

    /** 改名：留空保存 = 恢复设备原名 */
    private void renameDialog(final String addr, final String fallback) {
        final EditText et = new EditText(this);
        et.setText(BleFinder.displayName(addr, fallback));
        et.setSelection(et.getText().length());
        et.setHint(fallback);
        et.setTextColor(Color.parseColor("#E8EEF1"));
        et.setHintTextColor(Color.parseColor("#6F7F88"));
        et.setSingleLine(true);
        float dd = getResources().getDisplayMetrics().density;
        et.setPadding((int) (20 * dd), (int) (14 * dd), (int) (20 * dd), (int) (14 * dd));

        new AlertDialog.Builder(this)
                .setTitle("给这个设备改个名字")
                .setMessage("留空保存就是恢复原名")
                .setView(et)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dlg, int w) {
                        BleFinder.setAlias(addr, et.getText().toString());
                        lastSig = "";
                        if (curAddr != null && curAddr.equals(addr)) {
                            BleFinder.Dev dv = BleFinder.devs.get(addr);
                            txtName.setText(BleFinder.displayName(addr, dv == null ? addr : dv.name));
                        }
                        refresh();
                    }
                })
                .setNeutralButton("恢复原名", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dlg, int w) {
                        BleFinder.setAlias(addr, "");
                        lastSig = "";
                        BleFinder.Dev dv = BleFinder.devs.get(addr);
                        if (curAddr != null && curAddr.equals(addr)) {
                            txtName.setText(dv == null ? addr : dv.name);
                        }
                        refresh();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private GradientDrawable round(String color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(color));
        g.setCornerRadius(14 * d);
        return g;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == 1001) {
            if (BleFinder.missingPermissions(this).length == 0) {
                toggleScan();
            } else {
                Toast.makeText(this, "没有蓝牙权限扫不到设备，去系统设置里给「蓝牙寻物」打开附近设备权限",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        h.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        BleFinder.unlink();
        super.onDestroy();
        BleFinder.stop();
        BleFinder.setOnChange(null);
    }
}
