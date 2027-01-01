package com.stradaos.launcher;

import android.app.Activity;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 2019 款逍客车机（Android 4.4.3 / ARMv7 / 2G）高德悬浮地图。
 *  可拖动小窗显示高德中文瓦片地图；接收高德巡航广播
 *  AUTONAVI_STANDARD_BROADCAST_SEND（KEY_TYPE=60073）显示红绿灯倒计时。
 *  点按地图打开高德地图 App，点 × 关闭。轻量：单线程取瓦片、小缓存、GPS 2 秒/5 米。 */
public final class AmapFloat {
    static final String PREF = "amap_float";
    static volatile boolean running;
    private AmapFloat() {}

    /** 桌面图标入口：开/关悬浮窗。 */
    public static class Toggle extends Activity {
        protected void onCreate(Bundle b) {
            super.onCreate(b);
            SharedPreferences p = getSharedPreferences(PREF, MODE_PRIVATE);
            if (running) {
                p.edit().putBoolean("enabled", false).apply();
                stopService(new Intent(this, Svc.class));
            } else if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
            } else {
                p.edit().putBoolean("enabled", true).apply();
                startService(new Intent(this, Svc.class));
            }
            finish();
        }
    }

    /** 高德巡航广播入口：巡航时自动弹出（手动关闭后不再自动弹出）。 */
    public static class Receiver extends BroadcastReceiver {
        public void onReceive(Context c, Intent i) {
            if (i == null || i.getIntExtra("KEY_TYPE", -1) != 60073) return;
            if (!c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("enabled", true)) return;
            Intent s = new Intent(c, Svc.class);
            if (i.getExtras() != null) s.putExtras(i.getExtras());
            try { c.startService(s); } catch (Exception ignored) {}
        }
    }

    public static class Svc extends Service implements LocationListener {
        WindowManager wm; LinearLayout root; TextView light; MapView map;
        WindowManager.LayoutParams lp; LocationManager lm;
        final Handler ui = new Handler(Looper.getMainLooper());
        int status = -1, countdown = -1; long lastLight;
        final Runnable tick = new Runnable() { public void run() {
            if (countdown > 0 && System.currentTimeMillis() - lastLight > 1500) { countdown--; showLight(); }
            ui.postDelayed(this, 1000);
        }};

        public IBinder onBind(Intent i) { return null; }
        int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }

        public void onCreate() {
            super.onCreate(); running = true;
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            int sw = getResources().getDisplayMetrics().widthPixels;
            int w = Math.min(dp(340), (int) (sw * .42f));
            root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE61B2430); bg.setCornerRadius(dp(14));
            bg.setStroke(dp(1), 0xFF3D5A80); root.setBackgroundDrawable(bg);
            root.setPadding(dp(6), dp(4), dp(6), dp(6));
            LinearLayout head = new LinearLayout(this);
            TextView title = new TextView(this);
            title.setText("高德悬浮地图 · 可拖动"); title.setTextColor(Color.WHITE);
            title.setTextSize(15); title.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(title, new LinearLayout.LayoutParams(0, dp(34), 1));
            TextView close = new TextView(this);
            close.setText("  ×  "); close.setTextColor(Color.WHITE); close.setTextSize(20);
            close.setGravity(Gravity.CENTER);
            close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                getSharedPreferences(PREF, MODE_PRIVATE).edit().putBoolean("enabled", false).apply();
                stopSelf();
            }});
            head.addView(close, new LinearLayout.LayoutParams(dp(48), dp(34)));
            root.addView(head);
            map = new MapView(this);
            root.addView(map, new LinearLayout.LayoutParams(w, (int) (w * .68f)));
            light = new TextView(this);
            light.setText("● 红绿灯：等待高德巡航广播"); light.setTextColor(0xFFB0BEC5);
            light.setTextSize(17); light.setGravity(Gravity.CENTER); light.setPadding(0, dp(5), 0, dp(2));
            root.addView(light);
            SharedPreferences p = getSharedPreferences(PREF, MODE_PRIVATE);
            int type = Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_PHONE;
            lp = new WindowManager.LayoutParams(w + dp(12), WindowManager.LayoutParams.WRAP_CONTENT,
                    type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.x = p.getInt("x", Math.max(0, sw - w - dp(24))); lp.y = p.getInt("y", dp(48));
            root.setOnTouchListener(new View.OnTouchListener() {
                float dx, dy; int ox, oy; long down; boolean moved;
                public boolean onTouch(View v, MotionEvent e) {
                    if (e.getAction() == MotionEvent.ACTION_DOWN) {
                        dx = e.getRawX(); dy = e.getRawY(); ox = lp.x; oy = lp.y;
                        down = System.currentTimeMillis(); moved = false; return true;
                    } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                        int nx = ox + (int) (e.getRawX() - dx), ny = oy + (int) (e.getRawY() - dy);
                        if (Math.abs(nx - ox) + Math.abs(ny - oy) > dp(8)) moved = true;
                        lp.x = Math.max(0, nx); lp.y = Math.max(0, ny);
                        try { wm.updateViewLayout(root, lp); } catch (Exception ignored) {}
                        return true;
                    } else if (e.getAction() == MotionEvent.ACTION_UP) {
                        getSharedPreferences(PREF, MODE_PRIVATE).edit()
                                .putInt("x", lp.x).putInt("y", lp.y).apply();
                        if (!moved && System.currentTimeMillis() - down < 400 && e.getY() > dp(38)) openAmap();
                        return true;
                    }
                    return false;
                }
            });
            try { wm.addView(root, lp); } catch (Exception ex) { stopSelf(); return; }
            lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            try {
                Location last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (last == null) last = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                if (last != null) onLocationChanged(last);
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000, 5, this);
            } catch (Exception ignored) {}
            try { lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000, 10, this); }
            catch (Exception ignored) {}
            ui.postDelayed(tick, 1000);
        }

        void openAmap() {
            String[] pkgs = {"com.autonavi.amapauto", "com.autonavi.minimap", "com.autonavi.amapautolite"};
            for (String pkg : pkgs) {
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); return; }
            }
            light.setText("● 未找到高德地图 App");
        }

        public int onStartCommand(Intent i, int flags, int id) {
            if (i != null && i.getExtras() != null) parseLight(i.getExtras());
            return START_NOT_STICKY;
        }

        void parseLight(Bundle b) {
            int st = b.getInt("trafficLightStatus", -1);
            int cd = b.getInt("redLightCountDownSeconds", -1);
            if (cd < 0) cd = b.getInt("greenLightLastSecond", -1);
            String json = b.getString("lightsData");
            if (json != null) try {
                JSONArray a = new JSONArray(json);
                if (a.length() > 0) {
                    JSONObject o = a.getJSONObject(0);
                    st = o.optInt("trafficLightStatus", st);
                    cd = o.optInt("redLightCountDownSeconds", -1);
                    if (cd < 0) cd = o.optInt("greenLightLastSecond", -1);
                    if (cd < 0) cd = o.optInt("countDownSeconds", o.optInt("countdown", cd));
                }
            } catch (Exception ignored) {}
            if (st >= 0 || cd >= 0) { status = st; countdown = cd; lastLight = System.currentTimeMillis(); showLight(); }
        }

        void showLight() {
            if (light == null) return;
            String name; int color;
            if (status == 1) { name = "红灯"; color = 0xFFFF5252; }
            else if (status == 4) { name = "绿灯"; color = 0xFF69F0AE; }
            else { name = "黄灯"; color = 0xFFFFD740; }
            light.setTextColor(color);
            light.setText("● " + name + (countdown >= 0 ? " " + countdown + " 秒" : ""));
        }

        public void onLocationChanged(Location l) { if (map != null && l != null) map.setPos(l.getLatitude(), l.getLongitude()); }
        public void onStatusChanged(String p, int s, Bundle b) {}
        public void onProviderEnabled(String p) {}
        public void onProviderDisabled(String p) {}

        public void onDestroy() {
            running = false; ui.removeCallbacks(tick);
            if (lm != null) try { lm.removeUpdates(this); } catch (Exception ignored) {}
            if (map != null) map.shutdown();
            if (wm != null && root != null) try { wm.removeView(root); } catch (Exception ignored) {}
            super.onDestroy();
        }
    }

    /** 高德中文瓦片小地图（GCJ-02 坐标），无 SDK、无 Key、低内存缓存。 */
    static class MapView extends View {
        static final int Z = 16, TS = 256;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final HashMap<String, Bitmap> cache = new HashMap<String, Bitmap>();
        final HashSet<String> pending = new HashSet<String>();
        final ExecutorService pool = Executors.newSingleThreadExecutor();
        final Handler ui = new Handler(Looper.getMainLooper());
        double lat = Double.NaN, lng = Double.NaN;
        MapView(Context c) { super(c); setBackgroundColor(0xFF263238); }
        void shutdown() { pool.shutdownNow(); cache.clear(); }
        void setPos(double la, double ln) {
            double[] g = gcj(la, ln); lat = g[0]; lng = g[1]; invalidate();
        }
        protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            if (Double.isNaN(lat)) {
                paint.setColor(Color.WHITE); paint.setTextSize(28); paint.setTextAlign(Paint.Align.CENTER);
                cv.drawText("等待 GPS 定位…", getWidth() / 2f, getHeight() / 2f, paint); return;
            }
            double n = Math.pow(2, Z);
            double cx = (lng + 180) / 360 * n * TS;
            double r = Math.toRadians(lat);
            double cy = (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * n * TS;
            int x0 = (int) Math.floor((cx - getWidth() / 2.0) / TS);
            int x1 = (int) Math.floor((cx + getWidth() / 2.0) / TS);
            int y0 = (int) Math.floor((cy - getHeight() / 2.0) / TS);
            int y1 = (int) Math.floor((cy + getHeight() / 2.0) / TS);
            for (int tx = x0; tx <= x1; tx++) for (int ty = y0; ty <= y1; ty++) {
                String k = tx + "/" + ty;
                Bitmap b = cache.get(k);
                float px = (float) (tx * TS - (cx - getWidth() / 2.0));
                float py = (float) (ty * TS - (cy - getHeight() / 2.0));
                if (b != null) cv.drawBitmap(b, px, py, paint); else fetch(tx, ty, k);
            }
            paint.setColor(0xFF2979FF);
            cv.drawCircle(getWidth() / 2f, getHeight() / 2f, 12, paint);
            paint.setColor(Color.WHITE);
            cv.drawCircle(getWidth() / 2f, getHeight() / 2f, 5, paint);
        }
        void fetch(final int tx, final int ty, final String k) {
            if (!pending.add(k)) return;
            pool.execute(new Runnable() { public void run() {
                Bitmap b = null;
                try {
                    String u = "https://webrd0" + ((tx + ty) % 4 + 1)
                            + ".is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x="
                            + tx + "&y=" + ty + "&z=" + Z;
                    HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
                    c.setConnectTimeout(5000); c.setReadTimeout(5000);
                    c.setRequestProperty("User-Agent", "StradaOS-Qashqai");
                    InputStream in = c.getInputStream();
                    b = BitmapFactory.decodeStream(in); in.close(); c.disconnect();
                } catch (Exception ignored) {}
                final Bitmap fb = b;
                ui.post(new Runnable() { public void run() {
                    pending.remove(k);
                    if (fb != null) {
                        if (cache.size() > 12) cache.clear();
                        cache.put(k, fb); invalidate();
                    }
                }});
            }});
        }
        static double[] gcj(double la, double ln) {
            if (ln < 72.004 || ln > 137.8347 || la < 0.8293 || la > 55.8271) return new double[]{la, ln};
            double a = 6378245.0, ee = 0.00669342162296594323;
            double dLa = tLat(ln - 105, la - 35), dLn = tLng(ln - 105, la - 35);
            double rad = la / 180 * Math.PI, m = Math.sin(rad);
            m = 1 - ee * m * m; double sm = Math.sqrt(m);
            dLa = dLa * 180 / (a * (1 - ee) / (m * sm) * Math.PI);
            dLn = dLn * 180 / (a / sm * Math.cos(rad) * Math.PI);
            return new double[]{la + dLa, ln + dLn};
        }
        static double tLat(double x, double y) {
            double v = -100 + 2 * x + 3 * y + .2 * y * y + .1 * x * y + .2 * Math.sqrt(Math.abs(x));
            v += (20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2 / 3;
            v += (20 * Math.sin(y * Math.PI) + 40 * Math.sin(y / 3 * Math.PI)) * 2 / 3;
            v += (160 * Math.sin(y / 12 * Math.PI) + 320 * Math.sin(y * Math.PI / 30)) * 2 / 3;
            return v;
        }
        static double tLng(double x, double y) {
            double v = 300 + x + 2 * y + .1 * x * x + .1 * x * y + .1 * Math.sqrt(Math.abs(x));
            v += (20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2 / 3;
            v += (20 * Math.sin(x * Math.PI) + 40 * Math.sin(x / 3 * Math.PI)) * 2 / 3;
            v += (150 * Math.sin(x / 12 * Math.PI) + 300 * Math.sin(x / 30 * Math.PI)) * 2 / 3;
            return v;
        }
    }
}
