package com.yblig.modkit;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONObject;

/** Mutes notifications of chosen apps and keeps a log (so deleted / unsent messages stay readable). */
public class ModNotifService extends NotificationListenerService {
    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;
        String pkg = sbn.getPackageName();
        JSONObject cfg = ModConfig.app(this, pkg);
        if (cfg == null) return;
        boolean log = ModConfig.isOn(cfg, "notif_log");
        boolean block = ModConfig.isOn(cfg, "block_notif");
        if (!log && !block) return;
        Notification n = sbn.getNotification();
        if (log && n != null && (n.flags & Notification.FLAG_GROUP_SUMMARY) == 0) {
            Bundle ex = n.extras;
            CharSequence title = ex == null ? null : ex.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence text = ex == null ? null : ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (text == null && ex != null) text = ex.getCharSequence(Notification.EXTRA_TEXT);
            if (title != null || text != null) {
                ModConfig.logNotif(this, pkg, title == null ? "" : title.toString(), text == null ? "" : text.toString());
            }
        }
        if (block) {
            try { cancelNotification(sbn.getKey()); } catch (Exception ignored) {}
        }
    }
}
