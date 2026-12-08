package com.yblig.modkit;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Base64;

import androidx.activity.result.ActivityResult;
import androidx.core.app.NotificationManagerCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@CapacitorPlugin(name = "ModKit")
public class ModKitPlugin extends Plugin {

    private Context ctx() { return getContext().getApplicationContext(); }

    @PluginMethod
    public void getApps(PluginCall call) {
        final boolean icons = call.getBoolean("icons", true);
        new Thread(() -> {
            try {
                PackageManager pm = ctx().getPackageManager();
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
                Set<String> seen = new HashSet<>();
                List<JSObject> apps = new ArrayList<>();
                for (ResolveInfo r : list) {
                    String pkg = r.activityInfo.packageName;
                    if (pkg.equals(ctx().getPackageName()) || !seen.add(pkg)) continue;
                    JSObject o = new JSObject();
                    o.put("pkg", pkg);
                    o.put("label", r.loadLabel(pm).toString());
                    ApplicationInfo ai = r.activityInfo.applicationInfo;
                    o.put("system", (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0);
                    if (icons) o.put("icon", iconB64(r.loadIcon(pm)));
                    apps.add(o);
                }
                Collections.sort(apps, (a, b) -> a.getString("label", "").toLowerCase(Locale.ROOT)
                        .compareTo(b.getString("label", "").toLowerCase(Locale.ROOT)));
                JSArray arr = new JSArray();
                for (JSObject o : apps) arr.put(o);
                JSObject ret = new JSObject();
                ret.put("apps", arr);
                call.resolve(ret);
            } catch (Exception e) {
                call.reject(e.getMessage());
            }
        }).start();
    }

    private static String iconB64(Drawable d) {
        try {
            int s = 72;
            Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, s, s);
            d.draw(c);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
            return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
    }

    private boolean accessibilityOn() {
        try {
            String s = Settings.Secure.getString(ctx().getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (s == null) return false;
            ComponentName cn = new ComponentName(ctx(), ModAccessService.class);
            for (String part : s.split(":")) {
                ComponentName c = ComponentName.unflattenFromString(part);
                if (c != null && c.equals(cn)) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    @PluginMethod
    public void getStatus(PluginCall call) {
        Context c = ctx();
        JSObject o = new JSObject();
        o.put("accessibility", accessibilityOn());
        o.put("engine", ModAccessService.instance != null);
        o.put("overlay", Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c));
        o.put("writeSettings", Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(c));
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        o.put("dnd", nm.isNotificationPolicyAccessGranted());
        o.put("notif", NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.getPackageName()));
        o.put("vpn", VpnService.prepare(c) == null);
        o.put("vpnRunning", ModVpnService.running);
        o.put("vpnMode", ModVpnService.mode);
        o.put("blocked", ModVpnService.blockedCount);
        Blocklist.ensure(c);
        o.put("hostsCount", Blocklist.hostsCount());
        o.put("builtinCount", Blocklist.ADS.length + Blocklist.TRACKERS.length);
        o.put("sdk", Build.VERSION.SDK_INT);
        o.put("current", ModAccessService.currentPkg);
        call.resolve(o);
    }

    @PluginMethod
    public void openPermission(PluginCall call) {
        String name = call.getString("name", "");
        Context c = ctx();
        Uri pkgUri = Uri.parse("package:" + c.getPackageName());
        Intent i;
        switch (name) {
            case "accessibility": i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS); break;
            case "overlay": i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri); break;
            case "writeSettings": i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri); break;
            case "dnd": i = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); break;
            case "notif": i = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"); break;
            case "battery": i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS); break;
            case "vpnSettings": i = new Intent("android.net.vpn.SETTINGS"); break;
            default: i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri);
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (Exception e) {
            try {
                Intent f = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(f);
            } catch (Exception ignored) {}
        }
        call.resolve();
    }

    @PluginMethod
    public void prepareVpn(PluginCall call) {
        Intent i = VpnService.prepare(getContext());
        if (i == null) {
            JSObject o = new JSObject();
            o.put("granted", true);
            call.resolve(o);
            return;
        }
        startActivityForResult(call, i, "vpnResult");
    }

    @ActivityCallback
    private void vpnResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        JSObject o = new JSObject();
        o.put("granted", result.getResultCode() == Activity.RESULT_OK);
        call.resolve(o);
        if (result.getResultCode() == Activity.RESULT_OK) syncVpn();
    }

    private void syncVpn() {
        Context c = ctx();
        if (ModAccessService.needsVpn(c)) {
            if (VpnService.prepare(c) == null) ModVpnService.start(c);
        } else {
            ModVpnService.stop(c);
        }
    }

    @PluginMethod
    public void setConfig(PluginCall call) {
        String json = call.getString("json", "{}");
        ModConfig.set(ctx(), json);
        Blocklist.ensure(ctx());
        Blocklist.reloadCustom(ctx());
        ModAccessService.reloadStatic();
        syncVpn();
        JSObject o = new JSObject();
        o.put("vpnRunning", ModVpnService.running);
        call.resolve(o);
    }

    @PluginMethod
    public void getNotifLog(PluginCall call) {
        JSObject o = new JSObject();
        o.put("json", ModConfig.notifLog(ctx()));
        call.resolve(o);
    }

    @PluginMethod
    public void clearNotifLog(PluginCall call) {
        ModConfig.clearNotifLog(ctx());
        call.resolve();
    }

    @PluginMethod
    public void getBlockedLog(PluginCall call) {
        JSObject o = new JSObject();
        o.put("json", ModVpnService.recentJson());
        o.put("count", ModVpnService.blockedCount);
        call.resolve(o);
    }

    @PluginMethod
    public void getUsage(PluginCall call) {
        JSObject o = new JSObject();
        o.put("json", ModAccessService.usageJson(ctx()));
        call.resolve(o);
    }

    @PluginMethod
    public void launchApp(PluginCall call) {
        String pkg = call.getString("pkg", "");
        try {
            Intent i = ctx().getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx().startActivity(i);
                call.resolve();
                return;
            }
        } catch (Exception ignored) {}
        call.reject("Ga bisa dibuka");
    }

    @PluginMethod
    public void downloadHosts(PluginCall call) {
        new Thread(() -> {
            try {
                int n = Blocklist.download(ctx());
                ModVpnService s = ModVpnService.instance;
                if (s != null && ModVpnService.running) s.reload();
                JSObject o = new JSObject();
                o.put("count", n);
                call.resolve(o);
            } catch (Exception e) {
                call.reject(TextUtils.isEmpty(e.getMessage()) ? "Gagal download" : e.getMessage());
            }
        }).start();
    }
}
