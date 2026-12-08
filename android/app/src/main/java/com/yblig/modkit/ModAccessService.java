package com.yblig.modkit;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.TrafficStats;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * The engine. Detects which app is on screen and applies that app's mods,
 * and hosts every overlay (rotation lock, filters, floating buttons, HUD…).
 */
public class ModAccessService extends AccessibilityService {
    static volatile ModAccessService instance;
    static volatile String currentPkg;

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private AudioManager audio;
    private final Set<String> imes = new HashSet<>();

    private JSONObject cur;           // current app's mods (may be null)
    private boolean adMode = false;   // a rewarded/interstitial ad screen is showing
    private long sessionStart = 0;
    private int breaksShown = 0;
    private final Set<String> unlocked = new HashSet<>();
    private final Map<String, Integer> saved = new HashMap<>();
    private final Map<String, Long> clickCooldown = new HashMap<>();
    private long lastScan = 0;
    private boolean scanPending = false;

    // usage tracking (ms per package for today)
    private final Map<String, Long> usage = new HashMap<>();
    private String usageDay = "";
    private int ticks = 0;

    // overlays
    private View ctrlView, dimView, warmView, crossView, pinView, shieldView;
    private TextView hudView;
    private View backBtn, dockView, lockBtn;
    private int ctrlOrientation = Integer.MIN_VALUE;
    private boolean ctrlKeepOn = false;
    private long lastRx = -1, lastTx = -1;
    private String netText = "";

    private static final String OWN = "com.yblig.modkit";

    // ------------------------------------------------------------ lifecycle

    @Override
    protected void onServiceConnected() {
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                    | AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                    | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            setServiceInfo(info);
        } catch (Exception ignored) {}
        loadImes();
        loadUsage();
        Blocklist.ensure(this);
        applyGlobals();
        h.post(tick);
        // bring the ad blocker back after a reboot
        try {
            if (needsVpn(this) && VpnService.prepare(this) == null) ModVpnService.start(this);
        } catch (Exception ignored) {}
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanupAll();
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanupAll();
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {}

    static boolean needsVpn(Context c) {
        JSONObject g = ModConfig.global(c);
        return ModConfig.isOn(g, "adblock") || ModConfig.isOn(g, "trackers") || ModConfig.isOn(g, "family")
                || ModConfig.isOn(g, "dns") || ModConfig.isOn(g, "custom_block")
                || !ModConfig.appsWith(c, "firewall").isEmpty();
    }

    /** Called by the plugin after the UI saved a new config. */
    static void reloadStatic() {
        ModAccessService s = instance;
        if (s == null) return;
        s.h.post(() -> {
            s.applyGlobals();
            String p = currentPkg;
            if (p != null) {
                s.cur = OWN.equals(p) ? null : ModConfig.app(s, p);
                s.applyPerApp();
            }
        });
    }

    private void loadImes() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            for (InputMethodInfo i : imm.getInputMethodList()) imes.add(i.getPackageName());
        } catch (Exception ignored) {}
    }

    private boolean ignorable(String pkg) {
        return pkg == null || pkg.equals("com.android.systemui") || pkg.equals("android")
                || imes.contains(pkg) || pkg.startsWith("com.android.permissioncontroller")
                || pkg.equals("com.google.android.permissioncontroller");
    }

    // ------------------------------------------------------------ events

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null) return;
        int type = e.getEventType();
        CharSequence pc = e.getPackageName();
        String pkg = pc == null ? null : pc.toString();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence cn = e.getClassName();
            String cls = cn == null ? "" : cn.toString();
            if (OWN.equals(pkg)) {
                if (cls.contains("MainActivity")) onForeground(OWN);
                return;
            }
            if (ignorable(pkg)) return;
            if (pkg != null && pkg.equals(currentPkg)) checkAdScreen(cls);
            h.removeCallbacks(resolveForeground);
            pendingPkg = pkg;
            pendingCls = cls;
            h.postDelayed(resolveForeground, 120);
            scheduleScan();
        } else if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (pkg != null && pkg.equals(currentPkg)) scheduleScan();
        }
    }

    private String pendingPkg, pendingCls;
    private final Runnable resolveForeground = () -> {
        String pkg = activeAppPackage();
        if (pkg == null) pkg = pendingPkg;
        if (ignorable(pkg) || pkg == null) return;
        if (OWN.equals(pkg)) return; // own overlays; own activity handled directly
        onForeground(pkg);
        if (pkg.equals(pendingPkg)) checkAdScreen(pendingCls);
    };

    private String activeAppPackage() {
        try {
            List<AccessibilityWindowInfo> ws = getWindows();
            for (AccessibilityWindowInfo w : ws) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && (w.isFocused() || w.isActive())) {
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r != null && r.getPackageName() != null) return r.getPackageName().toString();
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void onForeground(String pkg) {
        if (pkg.equals(currentPkg)) return;
        String old = currentPkg;
        currentPkg = pkg;
        if (old != null) leave(old);
        enter(pkg);
    }

    private void leave(String old) {
        unlocked.remove(old);
        removePin();
        adMode = false;
        JSONObject oc = ModConfig.app(this, old);
        if (ModConfig.isOn(oc, "kill_bg")) {
            h.postDelayed(() -> {
                if (old.equals(currentPkg)) return;
                try {
                    ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
                    am.killBackgroundProcesses(old);
                } catch (Exception ignored) {}
            }, 2000);
        }
        saveUsage();
    }

    private void enter(String pkg) {
        cur = OWN.equals(pkg) ? null : ModConfig.app(this, pkg);
        sessionStart = System.currentTimeMillis();
        breaksShown = 0;
        if (cur != null) {
            if (ModConfig.isOn(cur, "app_block")) {
                applyPerApp();
                kickOut("🚫 " + label(pkg) + " diblokir ModKit");
                return;
            }
            int limit = cur.optInt("time_limit", 0);
            if (limit > 0 && usedToday(pkg) >= limit * 60000L) {
                applyPerApp();
                kickOut("⏰ Jatah " + label(pkg) + " hari ini udah abis");
                return;
            }
            if (ModConfig.isOn(cur, "app_lock") && !unlocked.contains(pkg)) showPin(pkg);
        }
        applyPerApp();
    }

    private void kickOut(String msg) {
        performGlobalAction(GLOBAL_ACTION_HOME);
        toast(msg);
    }

    // ------------------------------------------------------------ ad screens

    private static final String[] AD_ACTIVITIES = {
        "com.google.android.gms.ads.AdActivity", "AdActivity", "AdUnitActivity", "FullScreenWebViewDisplay",
        "AppLovinFullscreenActivity", "AppLovinInterstitialActivity", "MaxDebuggerActivity",
        "ControllerActivity", "InterstitialActivity", "VungleActivity", "AdActivity",
        "MBRewardVideoActivity", "TTRewardVideoActivity", "TTFullScreenVideoActivity", "TTRewardExpressVideoActivity",
        "PAGRewardVideoActivity", "RewardedVideoActivity", "RewardedActivity", "InneractiveFullscreenAdActivity",
        "CBImpressionActivity", "AudienceNetworkActivity", "InMobiAdActivity", "AdColonyInterstitialActivity",
        "MraidActivity", "VideoAdActivity", "FullscreenAdActivity", "TJAdUnitActivity", "BigoAdActivity",
        "MBridgeRewardVideoActivity", "LiftoffActivity", "MolocoActivity", "FyberActivity"
    };

    private void checkAdScreen(String cls) {
        if (cls == null || cls.isEmpty()) return;
        boolean isAd = false;
        for (String a : AD_ACTIVITIES) if (cls.endsWith(a) || cls.contains("." + a)) { isAd = true; break; }
        if (!isAd && (cls.startsWith("android.") || cls.startsWith("androidx."))) return; // dialogs/frames: keep state
        if (isAd == adMode) return;
        adMode = isAd;
        if (ModConfig.gOn(this, "reward_chill")) {
            applyInt("reward_mute", isAd ? 1 : null,
                    () -> audio.isStreamMute(AudioManager.STREAM_MUSIC) ? 1 : 0,
                    v -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                            v == 1 ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, 0));
            if (isAd) toast("🎁 Iklan hadiah kedeteksi, santai aja ya");
        }
    }

    // ------------------------------------------------------------ auto clicking

    private static final String[] SKIP_TEXT = {"skip ad", "skip ads", "skip", "lewati", "lewati iklan", "skip video",
            "lewati iklan >", "skip >", "skip ad >", "skip trial", "lewatkan", "melewati"};
    private static final String[] SKIP_IDS = {"skip_ad", "skip_button", "ad_skip", "skipbutton", "btn_skip", "skip_ad_button"};
    private static final String[] POPUP_TEXT = {"no thanks", "no, thanks", "not now", "later", "maybe later", "nanti",
            "nanti saja", "lain kali", "tidak, terima kasih", "tidak terima kasih", "close", "tutup", "dismiss",
            "×", "✕", "✖", "x", "batal", "lewati saja", "jangan sekarang", "bukan sekarang", "abaikan"};
    private static final String[] AD_CLOSE_TEXT = {"close", "close ad", "tutup", "tutup iklan", "skip", "×", "✕", "✖",
            "x", "lewati", "skip video", "continue", "lanjutkan", "dismiss", "close button", "close_button", "exit"};
    private static final String[] AD_CLOSE_IDS = {"close", "skip", "dismiss", "exit", "btn_x", "iv_close", "ad_close",
            "close_button", "mbridge_iv_close", "tt_video_ad_close", "reward_close"};

    private boolean wantsScan() {
        if (adMode && ModConfig.gOn(this, "reward_chill")) return true;
        return cur != null && (ModConfig.isOn(cur, "skip_ads") || ModConfig.isOn(cur, "close_popup")
                || ModConfig.isOn(cur, "auto_click"));
    }

    private void scheduleScan() {
        if (!wantsScan() || scanPending) return;
        long wait = Math.max(0, 350 - (System.currentTimeMillis() - lastScan));
        scanPending = true;
        h.postDelayed(() -> { scanPending = false; lastScan = System.currentTimeMillis(); scan(); }, wait);
    }

    private void scan() {
        if (!wantsScan()) return;
        AccessibilityNodeInfo root;
        try { root = getRootInActiveWindow(); } catch (Exception e) { return; }
        if (root == null || root.getPackageName() == null || !root.getPackageName().toString().equals(currentPkg)) return;
        boolean skip = ModConfig.isOn(cur, "skip_ads");
        boolean popup = ModConfig.isOn(cur, "close_popup");
        boolean reward = adMode && ModConfig.gOn(this, "reward_chill");
        String[] custom = new String[0];
        if (ModConfig.isOn(cur, "auto_click")) {
            String raw = cur.optString("auto_click", "");
            if (raw.equals("true")) raw = "";
            custom = raw.toLowerCase(Locale.ROOT).split("\\s*[,\\n]\\s*");
        }
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int n = 0;
        while (!q.isEmpty() && n < 1500) {
            AccessibilityNodeInfo node = q.poll();
            n++;
            if (node == null) continue;
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo ch = node.getChild(i);
                if (ch != null) q.add(ch);
            }
            if (!node.isVisibleToUser()) continue;
            String text = lower(node.getText());
            String desc = lower(node.getContentDescription());
            String id = node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName().toLowerCase(Locale.ROOT);
            String key = null;
            if (skip && (eqAny(text, SKIP_TEXT) || eqAny(desc, SKIP_TEXT) || idAny(id, SKIP_IDS))) key = "skip";
            else if (reward && (eqAny(text, AD_CLOSE_TEXT) || eqAny(desc, AD_CLOSE_TEXT) || idAny(id, AD_CLOSE_IDS))) key = "adclose";
            else if (popup && (eqAny(text, POPUP_TEXT) || eqAny(desc, POPUP_TEXT))) key = "popup";
            else if (custom.length > 0) {
                for (String c : custom) {
                    if (c.length() > 0 && (text.contains(c) || desc.contains(c))) { key = "custom:" + c; break; }
                }
            }
            if (key != null && tryClick(node, key + "|" + text + desc + id)) return;
        }
    }

    private static String lower(CharSequence s) {
        return s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
    }

    private static boolean eqAny(String s, String[] list) {
        if (s.isEmpty() || s.length() > 24) return false;
        for (String x : list) if (s.equals(x)) return true;
        return false;
    }

    private static boolean idAny(String id, String[] list) {
        if (id.isEmpty()) return false;
        int slash = id.indexOf(":id/");
        String name = slash >= 0 ? id.substring(slash + 4) : id;
        for (String x : list) if (name.contains(x)) return true;
        return false;
    }

    private boolean tryClick(AccessibilityNodeInfo node, String key) {
        long now = System.currentTimeMillis();
        Long last = clickCooldown.get(key);
        if (last != null && now - last < 1500) return false;
        AccessibilityNodeInfo t = node;
        for (int i = 0; i < 5 && t != null; i++) {
            if (t.isClickable() && t.isEnabled()) {
                if (t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    clickCooldown.put(key, now);
                    return true;
                }
            }
            t = t.getParent();
        }
        return false;
    }

    // ------------------------------------------------------------ keys

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_VOLUME_DOWN && k != KeyEvent.KEYCODE_VOLUME_UP) return false;
        if (cur == null) return false;
        if (ModConfig.isOn(cur, "vol_screenshot") && k == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (e.getAction() == KeyEvent.ACTION_UP && Build.VERSION.SDK_INT >= 28) {
                performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
            }
            return true;
        }
        return ModConfig.isOn(cur, "vol_lock");
    }

    // ------------------------------------------------------------ per-app application

    private void applyPerApp() {
        JSONObject c = cur;
        // orientation + keep screen on share a tiny control window
        int orient = Integer.MIN_VALUE;
        if (ModConfig.isOn(c, "rot_portrait")) orient = 1;              // SCREEN_ORIENTATION_PORTRAIT
        else if (ModConfig.isOn(c, "rot_landscape")) orient = 0;        // LANDSCAPE
        else if (ModConfig.isOn(c, "rot_rev_landscape")) orient = 8;    // REVERSE_LANDSCAPE
        else if (ModConfig.isOn(c, "rot_sensor_landscape")) orient = 6; // SENSOR_LANDSCAPE
        else if (ModConfig.isOn(c, "rot_full_sensor")) orient = 10;     // FULL_SENSOR
        setCtrl(orient, ModConfig.isOn(c, "keep_on"));

        setFilter(true, c == null ? 0 : c.optInt("dim", 0));
        setFilter(false, c == null ? 0 : c.optInt("warm", 0));
        setCrosshair(c == null || !ModConfig.isOn(c, "crosshair") ? null : c.optString("crosshair", "plus"));

        boolean canWrite = Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(this);
        if (canWrite) {
            String ar = c == null ? "" : c.optString("auto_rotate", "");
            Integer arv = ar.equals("on") ? Integer.valueOf(1) : ar.equals("off") ? Integer.valueOf(0) : null;
            applyInt("auto_rotate", arv, () -> sysGet(Settings.System.ACCELEROMETER_ROTATION, 1),
                    v -> sysPut(Settings.System.ACCELEROMETER_ROTATION, v));

            Integer br = c != null && c.has("brightness") ? Integer.valueOf(Math.max(1, c.optInt("brightness") * 255 / 100)) : null;
            applyInt("bright_mode", br != null ? Integer.valueOf(Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) : null,
                    () -> sysGet(Settings.System.SCREEN_BRIGHTNESS_MODE, 0),
                    v -> sysPut(Settings.System.SCREEN_BRIGHTNESS_MODE, v));
            applyInt("bright", br, () -> sysGet(Settings.System.SCREEN_BRIGHTNESS, 128),
                    v -> sysPut(Settings.System.SCREEN_BRIGHTNESS, v));

            Integer to = c != null && c.has("timeout") ? Integer.valueOf(c.optInt("timeout") * 1000) : null;
            applyInt("timeout", to, () -> sysGet(Settings.System.SCREEN_OFF_TIMEOUT, 60000),
                    v -> sysPut(Settings.System.SCREEN_OFF_TIMEOUT, v));
        }

        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        Integer vol = c != null && c.has("volume") ? Integer.valueOf(Math.round(c.optInt("volume") * max / 100f)) : null;
        applyInt("volume", vol, () -> audio.getStreamVolume(AudioManager.STREAM_MUSIC),
                v -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0));
        applyInt("mute", ModConfig.isOn(c, "mute") ? Integer.valueOf(1) : null,
                () -> audio.isStreamMute(AudioManager.STREAM_MUSIC) ? 1 : 0,
                v -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        v == 1 ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, 0));

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm.isNotificationPolicyAccessGranted()) {
            applyInt("dnd", ModConfig.isOn(c, "dnd") ? Integer.valueOf(NotificationManager.INTERRUPTION_FILTER_PRIORITY) : null,
                    nm::getCurrentInterruptionFilter, nm::setInterruptionFilter);
            applyInt("ringer", ModConfig.isOn(c, "silent_ring") ? Integer.valueOf(AudioManager.RINGER_MODE_SILENT) : null,
                    audio::getRingerMode, audio::setRingerMode);
        }
        updateHud();
    }

    /** Applies a value while an app is open and restores the user's original value afterwards. */
    private void applyInt(String key, Integer desired, IntSupplier getter, IntConsumer setter) {
        try {
            if (desired != null) {
                if (!saved.containsKey(key)) saved.put(key, getter.getAsInt());
                setter.accept(desired);
            } else if (saved.containsKey(key)) {
                Integer v = saved.remove(key);
                if (v != null) setter.accept(v);
            }
        } catch (Exception ignored) {}
    }

    private int sysGet(String k, int def) {
        try { return Settings.System.getInt(getContentResolver(), k); } catch (Exception e) { return def; }
    }

    private void sysPut(String k, int v) {
        try { Settings.System.putInt(getContentResolver(), k, v); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------ overlays

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private WindowManager.LayoutParams lp(int w, int hgt, int flags, boolean accessibilityType) {
        int type = accessibilityType || Build.VERSION.SDK_INT < 26 || !Settings.canDrawOverlays(this)
                ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, hgt, type, flags, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        return p;
    }

    private void safeRemove(View v) {
        if (v == null) return;
        try { wm.removeViewImmediate(v); } catch (Exception ignored) {}
    }

    private void setCtrl(int orient, boolean keepOn) {
        if (orient == ctrlOrientation && keepOn == ctrlKeepOn && (ctrlView != null) == (orient != Integer.MIN_VALUE || keepOn)) return;
        safeRemove(ctrlView);
        ctrlView = null;
        ctrlOrientation = orient;
        ctrlKeepOn = keepOn;
        if (orient == Integer.MIN_VALUE && !keepOn) return;
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | (keepOn ? WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON : 0);
        WindowManager.LayoutParams p = lp(1, 1, flags, false);
        if (orient != Integer.MIN_VALUE) p.screenOrientation = orient;
        View v = new View(this);
        v.setBackgroundColor(Color.TRANSPARENT);
        try { wm.addView(v, p); ctrlView = v; } catch (Exception e) {
            // fall back to an accessibility window
            try {
                WindowManager.LayoutParams p2 = lp(1, 1, flags, true);
                if (orient != Integer.MIN_VALUE) p2.screenOrientation = orient;
                wm.addView(v, p2);
                ctrlView = v;
            } catch (Exception ignored) {}
        }
    }

    private int dimLevel = 0, warmLevel = 0;

    private void setFilter(boolean dim, int level) {
        level = Math.max(0, Math.min(90, level));
        if (dim ? level == dimLevel : level == warmLevel) return;
        View old = dim ? dimView : warmView;
        if (level == 0) {
            safeRemove(old);
            if (dim) { dimView = null; dimLevel = 0; } else { warmView = null; warmLevel = 0; }
            return;
        }
        int color = dim ? Color.argb(Math.round(level * 2.55f), 0, 0, 0)
                : Color.argb(Math.round(level * 2.55f * 0.55f), 255, 140, 0);
        if (old != null) {
            old.setBackgroundColor(color);
        } else {
            View v = new View(this);
            v.setBackgroundColor(color);
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            int big = Math.max(getResources().getDisplayMetrics().heightPixels, getResources().getDisplayMetrics().widthPixels) + dp(200);
            WindowManager.LayoutParams p = lp(big, big, flags, true);
            p.x = -dp(100);
            p.y = -dp(100);
            try { wm.addView(v, p); } catch (Exception e) { return; }
            if (dim) dimView = v; else warmView = v;
        }
        if (dim) dimLevel = level; else warmLevel = level;
    }

    private String crossStyle = null;

    private void setCrosshair(String style) {
        if (style != null && style.equals("true")) style = "plus";
        if (TextUtils.equals(style, crossStyle)) return;
        safeRemove(crossView);
        crossView = null;
        crossStyle = style;
        if (style == null) return;
        final String st = style;
        View v = new View(this) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float cx = getWidth() / 2f, cy = getHeight() / 2f, s = getWidth() / 2f - dp(2);
                p.setStrokeCap(Paint.Cap.ROUND);
                for (int pass = 0; pass < 2; pass++) {
                    p.setColor(pass == 0 ? 0xAA000000 : 0xFFB6FF3B);
                    p.setStrokeWidth(pass == 0 ? dp(4) : dp(2));
                    p.setStyle(Paint.Style.STROKE);
                    if (st.equals("dot")) {
                        p.setStyle(Paint.Style.FILL);
                        c.drawCircle(cx, cy, pass == 0 ? dp(4) : dp(3), p);
                    } else if (st.equals("circle")) {
                        c.drawCircle(cx, cy, s * 0.7f, p);
                        p.setStyle(Paint.Style.FILL);
                        c.drawCircle(cx, cy, pass == 0 ? dp(3) : dp(2), p);
                    } else {
                        float gap = dp(4);
                        c.drawLine(cx - s, cy, cx - gap, cy, p);
                        c.drawLine(cx + gap, cy, cx + s, cy, p);
                        c.drawLine(cx, cy - s, cx, cy - gap, p);
                        c.drawLine(cx, cy + gap, cx, cy + s, p);
                    }
                }
            }
        };
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        WindowManager.LayoutParams p = lp(dp(44), dp(44), flags, true);
        p.gravity = Gravity.CENTER;
        try { wm.addView(v, p); crossView = v; } catch (Exception ignored) {}
    }

    // ---------- global floating stuff

    private void applyGlobals() {
        JSONObject g = ModConfig.global(this);
        boolean wantBack = ModConfig.isOn(g, "float_back");
        if (wantBack && backBtn == null) backBtn = makeBackButton();
        else if (!wantBack && backBtn != null) { safeRemove(backBtn); backBtn = null; }

        boolean wantDock = ModConfig.isOn(g, "float_dock");
        if (wantDock && dockView == null) dockView = makeDock();
        else if (!wantDock && dockView != null) { safeRemove(dockView); dockView = null; }

        boolean wantLock = ModConfig.isOn(g, "touch_lock");
        if (wantLock && lockBtn == null) lockBtn = makeLockButton();
        else if (!wantLock && lockBtn != null) { safeRemove(lockBtn); lockBtn = null; removeShield(); }

        if (!ModConfig.isOn(g, "reward_chill") && saved.containsKey("reward_mute")) {
            applyInt("reward_mute", null, () -> 0, v -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    v == 1 ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, 0));
        }
        updateHud();
    }

    private GradientDrawable pill(int color, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(30));
        d.setStroke(dp(1.5f), stroke);
        return d;
    }

    private TextView glyph(String s, float size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(0xFFB6FF3B);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    interface TapHandler { void onTap(float x, float y); }

    @SuppressLint("ClickableViewAccessibility")
    private void makeDraggable(View v, WindowManager.LayoutParams p, TapHandler tap, Runnable longPress) {
        final float[] start = new float[4];
        final boolean[] moved = {false};
        final Runnable lp = longPress == null ? null : () -> { moved[0] = true; longPress.run(); };
        v.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    start[0] = ev.getRawX(); start[1] = ev.getRawY(); start[2] = p.x; start[3] = p.y;
                    moved[0] = false;
                    view.setAlpha(0.7f);
                    if (lp != null) h.postDelayed(lp, 1200);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getRawX() - start[0], dy = ev.getRawY() - start[1];
                    if (!moved[0] && Math.hypot(dx, dy) > dp(8)) { moved[0] = true; if (lp != null) h.removeCallbacks(lp); }
                    if (moved[0]) {
                        p.x = Math.round(start[2] + dx);
                        p.y = Math.round(start[3] + dy);
                        try { wm.updateViewLayout(view, p); } catch (Exception ignored) {}
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.setAlpha(1f);
                    if (lp != null) h.removeCallbacks(lp);
                    if (!moved[0] && ev.getActionMasked() == MotionEvent.ACTION_UP) tap.onTap(ev.getX(), ev.getY());
                    return true;
            }
            return false;
        });
    }

    private int floatFlags() {
        return WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
    }

    private View makeBackButton() {
        TextView t = glyph("‹", 30);
        t.setPadding(0, 0, dp(2), dp(4));
        t.setBackground(pill(0xE6101413, 0xFFB6FF3B));
        WindowManager.LayoutParams p = lp(dp(52), dp(52), floatFlags(), true);
        p.x = getResources().getDisplayMetrics().widthPixels - dp(68);
        p.y = getResources().getDisplayMetrics().heightPixels / 2;
        makeDraggable(t, p, (x, y) -> performGlobalAction(GLOBAL_ACTION_BACK), null);
        try { wm.addView(t, p); return t; } catch (Exception e) { return null; }
    }

    private View makeDock() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(pill(0xE6101413, 0xFFB6FF3B));
        l.setPadding(0, dp(6), 0, dp(6));
        String[] g = {"◀", "●", "■", "⏻"};
        for (String s : g) {
            TextView t = glyph(s, s.equals("●") ? 20 : 16);
            l.addView(t, new LinearLayout.LayoutParams(dp(48), dp(46)));
        }
        WindowManager.LayoutParams p = lp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, floatFlags(), true);
        p.x = dp(8);
        p.y = getResources().getDisplayMetrics().heightPixels / 3;
        makeDraggable(l, p, (x, y) -> {
            int idx = (int) ((y - dp(6)) / dp(46));
            if (idx <= 0) performGlobalAction(GLOBAL_ACTION_BACK);
            else if (idx == 1) performGlobalAction(GLOBAL_ACTION_HOME);
            else if (idx == 2) performGlobalAction(GLOBAL_ACTION_RECENTS);
            else if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
        }, null);
        try { wm.addView(l, p); return l; } catch (Exception e) { return null; }
    }

    private View makeLockButton() {
        TextView t = glyph("🔓", 22);
        t.setBackground(pill(0xE6101413, 0xFFB6FF3B));
        WindowManager.LayoutParams p = lp(dp(52), dp(52), floatFlags(), true);
        p.x = getResources().getDisplayMetrics().widthPixels - dp(68);
        p.y = getResources().getDisplayMetrics().heightPixels / 4;
        makeDraggable(t, p, (x, y) -> showShield(), null);
        try { wm.addView(t, p); return t; } catch (Exception e) { return null; }
    }

    private void showShield() {
        if (shieldView != null) return;
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0x01000000);
        f.setClickable(true);
        TextView badge = glyph("🔒", 22);
        badge.setBackground(pill(0xE6101413, 0xFFB6FF3B));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP | Gravity.END);
        bp.topMargin = dp(90);
        bp.rightMargin = dp(16);
        f.addView(badge, bp);
        badge.setOnLongClickListener(v -> { removeShield(); toast("🔓 Layar kebuka"); return true; });
        f.setOnClickListener(v -> toast("🔒 Layar dikunci • tahan gembok buat buka"));
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        WindowManager.LayoutParams p = lp(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, flags, true);
        try { wm.addView(f, p); shieldView = f; toast("🔒 Sentuhan dikunci"); } catch (Exception ignored) {}
        if (lockBtn != null) lockBtn.setVisibility(View.GONE);
    }

    private void removeShield() {
        safeRemove(shieldView);
        shieldView = null;
        if (lockBtn != null) lockBtn.setVisibility(View.VISIBLE);
    }

    // ---------- PIN lock

    private void showPin(String pkg) {
        removePin();
        final String pin = ModConfig.global(this).optString("lock_pin", "1234");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(0xF20A0D0C);
        root.setClickable(true);
        TextView title = glyph("🔒 " + label(pkg), 22);
        title.setTextColor(Color.WHITE);
        root.addView(title);
        TextView sub = glyph("masukin PIN ModKit", 14);
        sub.setTextColor(0xFF8A9690);
        sub.setPadding(0, dp(6), 0, dp(18));
        root.addView(sub);
        final TextView dots = glyph("", 30);
        dots.setLetterSpacing(0.3f);
        dots.setPadding(0, 0, 0, dp(18));
        root.addView(dots);
        final StringBuilder entered = new StringBuilder();
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✕"};
        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER);
            for (int cI = 0; cI < 3; cI++) {
                final String k = keys[r * 3 + cI];
                TextView b = glyph(k, 24);
                b.setTextColor(Color.WHITE);
                b.setBackground(pill(0xFF161B19, 0xFF2A332F));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(72), dp(72));
                blp.setMargins(dp(8), dp(8), dp(8), dp(8));
                b.setOnClickListener(v -> {
                    if (k.equals("✕")) { removePin(); performGlobalAction(GLOBAL_ACTION_HOME); return; }
                    if (k.equals("⌫")) { if (entered.length() > 0) entered.deleteCharAt(entered.length() - 1); }
                    else if (entered.length() < 8) entered.append(k);
                    StringBuilder d = new StringBuilder();
                    for (int i = 0; i < entered.length(); i++) d.append("●");
                    dots.setText(d);
                    if (entered.toString().equals(pin)) {
                        unlocked.add(pkg);
                        removePin();
                    } else if (entered.length() >= pin.length()) {
                        entered.setLength(0);
                        dots.setText("");
                        sub.setText("PIN salah bro");
                        sub.setTextColor(0xFFFF5470);
                    }
                });
                row.addView(b, blp);
            }
            root.addView(row);
        }
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        WindowManager.LayoutParams p = lp(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, flags, true);
        try { wm.addView(root, p); pinView = root; } catch (Exception ignored) {}
    }

    private void removePin() {
        safeRemove(pinView);
        pinView = null;
    }

    // ---------- HUD (clock, net speed, session timer)

    private void updateHud() {
        JSONObject g = ModConfig.global(this);
        boolean clock = ModConfig.isOn(g, "float_clock");
        boolean net = ModConfig.isOn(g, "net_speed");
        boolean timer = ModConfig.isOn(cur, "session_timer");
        if (!clock && !net && !timer) {
            safeRemove(hudView);
            hudView = null;
            return;
        }
        if (hudView == null) {
            TextView t = new TextView(this);
            t.setTextColor(0xFFB6FF3B);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            t.setShadowLayer(dp(2), 0, 0, Color.BLACK);
            GradientDrawable d = new GradientDrawable();
            d.setColor(0x99000000);
            d.setCornerRadius(dp(8));
            t.setBackground(d);
            t.setPadding(dp(8), dp(4), dp(8), dp(4));
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
            WindowManager.LayoutParams p = lp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, flags, true);
            boolean right = "right".equals(g.optString("hud_pos", "left"));
            p.gravity = Gravity.TOP | (right ? Gravity.END : Gravity.START);
            p.x = dp(10);
            p.y = dp(34);
            try { wm.addView(t, p); hudView = t; } catch (Exception e) { return; }
        }
        List<String> lines = new ArrayList<>();
        if (clock) lines.add("🕒 " + new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()));
        if (net) lines.add(netText.isEmpty() ? "↓ 0 KB/s ↑ 0 KB/s" : netText);
        if (timer) {
            long s = (System.currentTimeMillis() - sessionStart) / 1000;
            lines.add(String.format(Locale.US, "⏱ %02d:%02d", s / 60, s % 60));
        }
        hudView.setText(TextUtils.join("\n", lines));
    }

    private static String speed(long bytes) {
        if (bytes >= 1024 * 1024) return String.format(Locale.US, "%.1f MB/s", bytes / 1048576f);
        return (bytes / 1024) + " KB/s";
    }

    // ---------- 1 second ticker

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try { onTick(); } catch (Exception ignored) {}
            h.postDelayed(this, 1000);
        }
    };

    private void onTick() {
        long rx = TrafficStats.getTotalRxBytes(), tx = TrafficStats.getTotalTxBytes();
        if (lastRx >= 0 && rx >= lastRx && tx >= lastTx) netText = "↓ " + speed(rx - lastRx) + " ↑ " + speed(tx - lastTx);
        lastRx = rx;
        lastTx = tx;

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean on = pm.isInteractive();
        String pkg = currentPkg;
        if (on && pkg != null && !OWN.equals(pkg)) {
            String day = ModConfig.today();
            if (!day.equals(usageDay)) { usage.clear(); usageDay = day; }
            Long u = usage.get(pkg);
            usage.put(pkg, (u == null ? 0 : u) + 1000);
            if (cur != null) {
                int limit = cur.optInt("time_limit", 0);
                if (limit > 0 && usedToday(pkg) >= limit * 60000L) {
                    kickOut("⏰ Jatah " + label(pkg) + " hari ini abis");
                    currentPkg = null;
                }
                int brk = cur.optInt("break_reminder", 0);
                if (brk > 0) {
                    long mins = (System.currentTimeMillis() - sessionStart) / 60000;
                    if (mins >= (long) brk * (breaksShown + 1)) {
                        breaksShown++;
                        toast("🧘 Udah " + mins + " menit di " + label(pkg) + ", istirahat dulu bro");
                    }
                }
            }
        }
        if (++ticks % 15 == 0) saveUsage();
        if (hudView != null || ModConfig.isOn(cur, "session_timer")) updateHud();
    }

    long usedToday(String pkg) {
        if (!ModConfig.today().equals(usageDay)) return 0;
        Long u = usage.get(pkg);
        return u == null ? 0 : u;
    }

    private void loadUsage() {
        try {
            JSONObject o = new JSONObject(ModConfig.prefs(this).getString("usage", "{}"));
            usageDay = o.optString("day", "");
            if (!ModConfig.today().equals(usageDay)) { usageDay = ModConfig.today(); return; }
            JSONObject m = o.optJSONObject("apps");
            if (m == null) return;
            java.util.Iterator<String> it = m.keys();
            while (it.hasNext()) { String k = it.next(); usage.put(k, m.optLong(k)); }
        } catch (Exception ignored) {}
    }

    private void saveUsage() {
        try {
            JSONObject m = new JSONObject();
            for (Map.Entry<String, Long> e : usage.entrySet()) m.put(e.getKey(), e.getValue());
            JSONObject o = new JSONObject();
            o.put("day", usageDay);
            o.put("apps", m);
            ModConfig.prefs(this).edit().putString("usage", o.toString()).apply();
        } catch (Exception ignored) {}
    }

    static String usageJson(Context c) {
        ModAccessService s = instance;
        if (s != null) s.saveUsage();
        return ModConfig.prefs(c).getString("usage", "{}");
    }

    // ---------- helpers

    private String label(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (Exception e) { return pkg; }
    }

    private void toast(String s) {
        h.post(() -> Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show());
    }

    private void cleanupAll() {
        h.removeCallbacksAndMessages(null);
        cur = null;
        try { applyPerApp(); } catch (Exception ignored) {}
        for (View v : new View[]{ctrlView, dimView, warmView, crossView, pinView, shieldView, hudView, backBtn, dockView, lockBtn}) safeRemove(v);
        ctrlView = dimView = warmView = crossView = pinView = shieldView = backBtn = dockView = lockBtn = null;
        hudView = null;
        saveUsage();
    }
}
