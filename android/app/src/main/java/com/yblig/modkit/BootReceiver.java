package com.yblig.modkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        try {
            if (ModAccessService.needsVpn(c) && VpnService.prepare(c) == null) ModVpnService.start(c);
        } catch (Exception ignored) {}
    }
}
