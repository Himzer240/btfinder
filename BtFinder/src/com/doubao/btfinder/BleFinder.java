package com.doubao.btfinder;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 蓝牙寻物：靠 BLE 广播的信号强度（RSSI）估算距离。
 * 持续扫描，同一设备每次广播都刷新一次，做指数平滑后换算成米。
 */
public class BleFinder {

    /** 精细度：影响平滑速度，越小越稳但越迟钝 */
    public static final int MODE_FAST = 0;
    public static final int MODE_BALANCE = 1;
    public static final int MODE_STEADY = 2;

    private static int mode = MODE_BALANCE;
    public static final float DEFAULT_A = -59f;  // 1 米处的默认 RSSI
    private static float calibA = DEFAULT_A;     // 校准后的 1 米 RSSI
    private static final float N = 2.6f;  // 环境衰减系数（2.0 太乐观，测出来偏大）

    public static class Dev {
        public String addr;
        public String name;
        public int rssi;
        public long lastSeen;
        public float smooth;
        public int samples;
        public boolean hasSmooth;
        public double distance;
        public double minDistance = 999;
        public float before;      // 2 秒前的平滑值，用来算趋势
        public long beforeAt;
        public int trend;         // -1 靠近, 1 远离, 0 稳定
        public boolean linked;    // 主动连接上了（会一直收到信号）
    }

    public static final Map<String, Dev> devs = new LinkedHashMap<>();
    public static volatile boolean scanning;
    public static volatile String selected;

    private static Context app;
    private static android.content.SharedPreferences sp;
    private static final java.util.Set<String> favs = new java.util.HashSet<>();
    private static final java.util.Map<String, String> aliases = new java.util.HashMap<>();
    private static android.content.BroadcastReceiver rx;
    private static boolean rxOn;

    private static BluetoothLeScanner scanner;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Runnable onChange;

    public static void setOnChange(Runnable r) {
        onChange = r;
    }

    private static void notifyChange() {
        if (onChange != null) onChange.run();
    }

    public static void init(Context c) {
        if (app == null) {
            app = c.getApplicationContext();
            sp = app.getSharedPreferences("finder", Context.MODE_PRIVATE);
            favs.clear();
            favs.addAll(sp.getStringSet("fav", new java.util.HashSet<String>()));
            aliases.clear();
            for (java.util.Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                String k = e.getKey();
                if (k.startsWith("n_") && e.getValue() instanceof String) {
                    aliases.put(k.substring(2), (String) e.getValue());
                }
            }
        }
    }

    /** 用户改过的名字，没有就用设备广播的名字 */
    public static String displayName(String addr, String fallback) {
        String a = addr == null ? null : aliases.get(addr);
        return (a == null || a.trim().isEmpty()) ? fallback : a;
    }

    public static boolean hasAlias(String addr) {
        return addr != null && aliases.containsKey(addr);
    }

    /** 改名；传空字符串就是恢复原名 */
    public static void setAlias(String addr, String name) {
        if (addr == null) return;
        if (name == null || name.trim().isEmpty()) {
            aliases.remove(addr);
            try {
                sp.edit().remove("n_" + addr).apply();
            } catch (Throwable ignored) {
            }
        } else {
            String v = name.trim();
            aliases.put(addr, v);
            try {
                sp.edit().putString("n_" + addr, v).apply();
            } catch (Throwable ignored) {
            }
        }
    }

    public static boolean isFav(String addr) {
        return addr != null && favs.contains(addr);
    }

    public static boolean toggleFav(String addr) {
        if (addr == null) return false;
        boolean now;
        if (favs.contains(addr)) {
            favs.remove(addr);
            now = false;
        } else {
            favs.add(addr);
            now = true;
        }
        try {
            sp.edit().putStringSet("fav", new java.util.HashSet<>(favs)).apply();
        } catch (Throwable ignored) {
        }
        return now;
    }

    /** 经典蓝牙（不是 BLE）的设备只能靠系统发现来拿信号，手表经常只在这里出现 */
    private static void startClassic() {
        BluetoothAdapter a = adapter(app);
        if (a == null) return;
        if (rx == null) {
            rx = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context c, android.content.Intent it) {
                    if (it == null) return;
                    String act = it.getAction();
                    if (BluetoothDevice.ACTION_FOUND.equals(act)) {
                        BluetoothDevice dev = it.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                        short rssi = it.getShortExtra(BluetoothDevice.EXTRA_RSSI, (short) -127);
                        if (dev == null) return;
                        String name = null;
                        try {
                            name = dev.getName();
                        } catch (Throwable ignored) {
                        }
                        String addr = dev.getAddress();
                        if (addr == null) return;
                        if (name == null || name.trim().isEmpty()) {
                            name = "未命名设备 " + addr.substring(Math.max(0, addr.length() - 5));
                        }
                        update(addr, name, rssi);
                    } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(act)) {
                        if (scanning) {
                            main.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    BluetoothAdapter a2 = adapter(app);
                                    try {
                                        if (scanning && a2 != null && a2.isEnabled()) a2.startDiscovery();
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }, 800);
                        }
                    }
                }
            };
        }
        if (!rxOn) {
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(BluetoothDevice.ACTION_FOUND);
            f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    app.registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    app.registerReceiver(rx, f);
                }
                rxOn = true;
            } catch (Throwable ignored) {
            }
        }
        try {
            a.cancelDiscovery();
            a.startDiscovery();
        } catch (Throwable ignored) {
        }
    }

    private static void stopClassic() {
        try {
            BluetoothAdapter a = adapter(app);
            if (a != null) a.cancelDiscovery();
        } catch (Throwable ignored) {
        }
        if (rxOn) {
            try {
                app.unregisterReceiver(rx);
            } catch (Throwable ignored) {
            }
            rxOn = false;
        }
    }

    public static int getMode() {
        return mode;
    }

    public static void setMode(int m) {
        mode = m;
    }

    public static float getCalib() {
        return calibA;
    }

    public static void calibrateOneMeter(float rssi) {
        calibA = rssi;
    }

    /** 恢复出厂换算：1 米 = -59 dBm */
    public static void resetCalib() {
        calibA = DEFAULT_A;
    }

    public static boolean isDefaultCalib() {
        return Math.abs(calibA - DEFAULT_A) < 0.01f;
    }

    /** 平滑系数：快速更跟手，稳定更抗抖 */
    public static float alpha() {
        switch (mode) {
            case MODE_FAST:
                return 0.45f;
            case MODE_STEADY:
                return 0.10f;
            default:
                return 0.22f;
        }
    }

    public static String modeName() {
        switch (mode) {
            case MODE_FAST:
                return "快速";
            case MODE_STEADY:
                return "稳定";
            default:
                return "平衡";
        }
    }

    public static String[] missingPermissions(Context c) {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (c.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                need.add(Manifest.permission.BLUETOOTH_SCAN);
            if (c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                need.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
                need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        return need.toArray(new String[0]);
    }

    private static BluetoothAdapter adapter(Context c) {
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    public static boolean ready(Context c) {
        BluetoothAdapter a = adapter(c);
        return a != null && a.isEnabled();
    }

    public static void start(Context c) {
        BluetoothAdapter a = adapter(c);
        if (a == null || !a.isEnabled()) return;
        scanner = a.getBluetoothLeScanner();
        if (scanner == null) return;
        if (scanning) return;
        // 重新扫描时保留收藏的设备，别让它们凭空消失
        try {
            for (String keepAddr : new ArrayList<>(devs.keySet())) {
                if (!favs.contains(keepAddr)) devs.remove(keepAddr);
            }
        } catch (Throwable ignored) {
        }
        scanning = true;
        ScanSettings st = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0)
                .build();
        try {
            scanner.startScan(null, st, cb);
        } catch (Throwable ignored) {
        }
        startClassic();
    }

    public static void stop() {
        scanning = false;
        try {
            if (scanner != null) scanner.stopScan(cb);
        } catch (Throwable ignored) {
        }
        stopClassic();
    }

    private static final ScanCallback cb = new ScanCallback() {
        @Override
        public void onScanResult(int type, ScanResult r) {
            if (r == null || r.getDevice() == null) return;
            BluetoothDevice d = r.getDevice();
            String addr = d.getAddress();
            if (addr == null) return;
            String name = null;
            try {
                name = d.getName();
            } catch (Throwable ignored) {
            }
            if (name == null && r.getScanRecord() != null) name = r.getScanRecord().getDeviceName();
            if (name == null || name.trim().isEmpty()) name = "";
            update(addr, name, r.getRssi());
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
            if (results == null) return;
            for (ScanResult r : results) onScanResult(0, r);
        }
    };

    private static void update(String addr, String name, int rssi) {
        Dev dv = devs.get(addr);
        long now = System.currentTimeMillis();
        if (dv == null) {
            dv = new Dev();
            dv.addr = addr;
            dv.name = name == null ? "" : name;
            dv.smooth = rssi;
            dv.hasSmooth = true;
            dv.before = rssi;
            dv.beforeAt = now;
            devs.put(addr, dv);
        }
        if (name != null && !name.trim().isEmpty()) dv.name = name;
        dv.rssi = rssi;
        dv.lastSeen = now;
        if (!dv.hasSmooth) {
            dv.smooth = rssi;
            dv.hasSmooth = true;
        } else {
            dv.smooth = dv.smooth * (1 - alpha()) + rssi * alpha();
        }
        dv.samples++;
        dv.distance = distance(dv.smooth);
        if (dv.samples > 4 && dv.distance < dv.minDistance) dv.minDistance = dv.distance;

        // 趋势：和 2 秒前比，信号变强 = 靠近
        if (now - dv.beforeAt > 2000) {
            float delta = dv.smooth - dv.before;
            if (delta > 2.5f) dv.trend = -1;
            else if (delta < -2.5f) dv.trend = 1;
            else dv.trend = 0;
            dv.before = dv.smooth;
            dv.beforeAt = now;
        }
        notifyChange();
    }

    /** RSSI → 米。路径损耗模型，只适合几米内的粗略判断 */
    public static double distance(float smoothRssi) {
        double d = Math.pow(10, (calibA - smoothRssi) / (10 * N));
        if (d < 0.2) d = 0.2;
        if (d > 30) d = 30;
        return d;
    }

    public static String distanceText(double d) {
        if (d < 1) return String.format(Locale.CHINA, "%.1f", d);
        if (d < 10) return String.format(Locale.CHINA, "%.1f", d);
        return String.format(Locale.CHINA, "%.0f", d);
    }

    /** 列表分档：0 收藏 1 有名字 2 无名。只在跨档时才重排，避免列表一直跳 */
    public static int sortRank(Dev dv, boolean fav, long now) {
        if (fav) return 0;
        boolean alive = now - dv.lastSeen < 6000;
        if (!alive) return 4;
        boolean named = dv.name != null && !dv.name.trim().isEmpty();
        return named ? 1 : 3;
    }

    public static boolean isUnnamed(Dev dv) {
        return dv.name == null || dv.name.trim().isEmpty();
    }

    /** 不直接说远近，只说信号强弱，因为 RSSI 换算的米数只能当参考 */
    public static String zoneText(double d) {
        if (d < 0.8) return "信号很强 · 应该就在身边";
        if (d < 2) return "信号强 · 可能在身边";
        if (d < 4) return "信号一般 · 大概在附近";
        if (d < 7) return "信号偏弱 · 可能不在身边";
        if (d < 15) return "信号弱 · 多半不在身边";
        return "信号很弱 · 不在这附近";
    }

    public static String trendText(Dev d) {
        if (d == null) return "";
        if (d.trend < 0) return "↑ 正在靠近";
        if (d.trend > 0) return "↓ 正在远离";
        return "· 力度不变";
    }

    // ---------------- 主动连接测距 ----------------
    // 连接不会让距离变准（还是同一个 RSSI），但链路保持着，
    // 对方休眠不发广播时也能一直读到信号，不会掉成「无信号」。
    public static final int LINK_IDLE = 0;
    public static final int LINK_CONNECTING = 1;
    public static final int LINK_ON = 2;
    public static final int LINK_FAIL = 3;

    private static BluetoothGatt gatt;
    private static String gattAddr;
    private static int linkState = LINK_IDLE;
    private static Runnable tick;
    private static Runnable linkTimeout;
    private static boolean resumeScan;

    /** 搜不到设备时的急救：断掉残留连接、重启扫描 */
    public static void hardReset(Context c) {
        unlink();
        stop();
        final Context cc = c;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                start(cc);
            }
        }, 800);
    }

    public static int linkState(String addr) {
        return addr != null && addr.equals(gattAddr) ? linkState : LINK_IDLE;
    }

    public static String linkedAddr() {
        return linkState == LINK_ON ? gattAddr : null;
    }

    public static void unlink() {
        if (tick != null) main.removeCallbacks(tick);
        tick = null;
        BluetoothGatt g = gatt;
        gatt = null;
        gattAddr = null;
        linkState = LINK_IDLE;
        if (g != null) {
            try {
                g.disconnect();
            } catch (Throwable ignored) {
            }
            try {
                g.close();
            } catch (Throwable ignored) {
            }
        }
        try {
            for (Dev x : new ArrayList<>(devs.values())) x.linked = false;
        } catch (Throwable ignored) {
        }
        notifyChange();
    }

    /** 点一次连，再点一次断 */
    public static void link(Context c, String addr) {
        if (addr == null) return;
        if (addr.equals(gattAddr) && (linkState == LINK_CONNECTING || linkState == LINK_ON || linkState == LINK_FAIL)) {
            unlink();
            return;
        }
        unlink();
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null || !ad.isEnabled()) return;
        BluetoothDevice dev;
        try {
            dev = ad.getRemoteDevice(addr);
        } catch (Throwable t) {
            return;
        }
        // 连接请求会把蓝牙射频占住，扫描会明显变慢甚至一个都搜不到，
        // 所以先把扫描停掉，连接结束再自动恢复。
        resumeScan = scanning;
        if (scanning) stop();
        gattAddr = addr;
        linkState = LINK_CONNECTING;
        notifyChange();
        if (linkTimeout != null) main.removeCallbacks(linkTimeout);
        linkTimeout = new Runnable() {
            @Override
            public void run() {
                if (linkState == LINK_CONNECTING) {
                    BluetoothGatt g = gatt;
                    gatt = null;
                    if (g != null) {
                        try {
                            g.disconnect();
                        } catch (Throwable ignored) {
                        }
                        try {
                            g.close();
                        } catch (Throwable ignored) {
                        }
                    }
                    linkState = LINK_FAIL;
                    notifyChange();
                    resumeScanIfNeeded();
                }
            }
        };
        main.postDelayed(linkTimeout, 9000);
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                gatt = dev.connectGatt(app, false, gattCb, BluetoothDevice.TRANSPORT_LE);
            } else {
                gatt = dev.connectGatt(app, false, gattCb);
            }
        } catch (Throwable t) {
            linkState = LINK_FAIL;
            notifyChange();
        }
    }

    private static void resumeScanIfNeeded() {
        if (resumeScan && !scanning && app != null) {
            resumeScan = false;
            start(app);
        }
    }

    private static void startTick(final BluetoothGatt g) {
        if (tick != null) main.removeCallbacks(tick);
        tick = new Runnable() {
            @Override
            public void run() {
                if (gatt == null || gatt != g || linkState != LINK_ON) return;
                try {
                    g.readRemoteRssi();
                } catch (Throwable ignored) {
                }
                main.postDelayed(this, 800);
            }
        };
        main.postDelayed(tick, 500);
    }

    private static final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (g != gatt) {
                try {
                    g.close();
                } catch (Throwable ignored) {
                }
                return;
            }
            if (linkTimeout != null) main.removeCallbacks(linkTimeout);
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                linkState = LINK_ON;
                Dev dv = devs.get(gattAddr);
                if (dv != null) dv.linked = true;
                startTick(g);
            } else {
                if (tick != null) main.removeCallbacks(tick);
                tick = null;
                linkState = LINK_FAIL;
                Dev dv = devs.get(gattAddr);
                if (dv != null) dv.linked = false;
                resumeScanIfNeeded();
            }
            main.post(new Runnable() {
                @Override
                public void run() {
                    notifyChange();
                }
            });
        }

        @Override
        public void onReadRemoteRssi(BluetoothGatt g, final int rssi, int status) {
            if (status != 0) return;
            final String a = gattAddr;
            if (a == null) return;
            main.post(new Runnable() {
                @Override
                public void run() {
                    Dev dv = devs.get(a);
                    String nm = dv == null || dv.name == null ? "" : dv.name;
                    update(a, nm, rssi);
                    Dev d2 = devs.get(a);
                    if (d2 != null) d2.linked = true;
                }
            });
        }
    };
}
