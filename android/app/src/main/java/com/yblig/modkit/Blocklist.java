package com.yblig.modkit;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Domain lists for the DNS filter. Matching covers the domain and all parent domains. */
public final class Blocklist {
    private Blocklist() {}

    static final String HOSTS_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts";

    static final String[] ADS = {
        // Google / AdMob
        "doubleclick.net", "googleadservices.com", "googlesyndication.com", "googletagservices.com",
        "adservice.google.com", "pagead2.googlesyndication.com", "admob.com", "ads.google.com",
        "partnerad.l.google.com", "googleads.g.doubleclick.net", "afs.googlesyndication.com",
        "2mdn.net", "adsense.com", "imasdk.googleapis.com",
        // Mobile ad networks
        "unityads.unity3d.com", "auction.unityads.unity3d.com", "config.unityads.unity3d.com",
        "webview.unityads.unity3d.com", "adserver.unityads.unity3d.com",
        "applovin.com", "applvn.com", "ironsrc.com", "ironsrc.mobi", "supersonicads.com", "is.com",
        "vungle.com", "vungle.akadns.net", "liftoff.io", "chartboost.com", "inmobi.com", "inmobicdn.net",
        "mopub.com", "adcolony.com", "startappservice.com", "startapp.com", "appnext.com",
        "pangle.io", "pangleglobal.com", "pangolin-sdk-toutiao.com", "pangolin-sdk-toutiao-b.com",
        "mintegral.com", "mintegral.net", "rayjump.com", "mtgglobals.com", "fyber.com",
        "inner-active.mobi", "tapjoy.com", "tapjoyads.com", "smaato.net", "smaato.com",
        "adtiming.com", "bidmachine.io", "yandexadexchange.net", "an.yandex.ru", "adfox.ru",
        "mobvista.com", "appodeal.com", "appodealx.com", "kidoz.net", "adsmogo.com", "tappx.com",
        "verve.com", "pubnative.net", "ogury.io", "presage.io", "madvertise.com", "ad-x.co.uk",
        "chartboost-ads.com", "digitalturbine.com", "adtrack.ironsrc.mobi", "moloco.com",
        "bigabid.com", "kayzen.io", "unity3d.com.ads", "an.facebook.com",
        // OEM ads
        "api.ad.xiaomi.com", "ad.mi.com", "ad.xiaomi.com", "sdkconfig.ad.xiaomi.com",
        "globalapi.ad.xiaomi.com", "ad.intl.xiaomi.com", "samsungads.com", "config.samsungads.com",
        "adsfs.oppomobile.com", "adx.ads.oppomobile.com", "ads.heytapmobi.com", "adsfs.heytapimage.com",
        "ads.vivo.com", "adlog.vivo.com.cn", "ads.huawei.com", "pps-ads.hicloud.com",
        // Web ad exchanges
        "amazon-adsystem.com", "adnxs.com", "rubiconproject.com", "pubmatic.com", "openx.net",
        "casalemedia.com", "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "moatads.com",
        "adsrvr.org", "zedo.com", "adform.net", "smartadserver.com", "media.net", "propellerads.com",
        "popads.net", "popcash.net", "adsterra.com", "exoclick.com", "juicyads.com", "hilltopads.net",
        "onclickads.net", "mgid.com", "revcontent.com", "bidswitch.net", "sharethrough.com", "teads.tv",
        "spotxchange.com", "springserve.com", "yieldmo.com", "33across.com", "indexww.com",
        "lijit.com", "sovrn.com", "contextweb.com", "advertising.com", "adtech.de", "serving-sys.com",
        "adroll.com", "quantcount.com", "admanmedia.com", "adkernel.com", "adblade.com", "infolinks.com",
        "bidvertiser.com", "clickadu.com", "trafficjunky.net", "trafficstars.com", "adcash.com",
        "admaven.com", "ad-maven.com", "pushhouse.io", "richpush.co", "evadav.com", "monetag.com",
        "a-ads.com", "coinzilla.com", "bitmedia.io", "adskeeper.com", "adpushup.com", "vdo.ai",
        "innity.net", "innity.com", "adskom.com", "kliksaya.com", "adplus.co.id", "ad.detik.com"
    };

    static final String[] TRACKERS = {
        "google-analytics.com", "ssl.google-analytics.com", "app-measurement.com", "googletagmanager.com",
        "appsflyer.com", "appsflyersdk.com", "adjust.com", "adjust.io", "adjust.world", "kochava.com",
        "flurry.com", "mixpanel.com", "amplitude.com", "segment.io", "hotjar.com", "scorecardresearch.com",
        "quantserve.com", "mparticle.com", "branch.io.analytics", "mc.yandex.ru", "appmetrica.yandex.net",
        "tracking.miui.com", "data.mistat.xiaomi.com", "data.mistat.intl.xiaomi.com",
        "metrics.data.hicloud.com", "metrics2.data.hicloud.com", "logservice.hicloud.com",
        "tracking.intl.miui.com", "sdk.hockeyapp.net", "bugly.qq.com", "umeng.com", "umengcloud.com",
        "talkingdata.com", "tenjin.com", "tenjin.io", "singular.net", "sng.link", "apptimize.com",
        "clarity.ms", "fullstory.com", "mouseflow.com", "crazyegg.com", "inspectlet.com",
        "smartlook.com", "luckyorange.com", "chartbeat.com", "comscore.com", "nielsen.com",
        "omtrdc.net", "demdex.net", "everesttech.net", "bluekai.com", "krxd.net", "exelator.com",
        "tapad.com", "rlcdn.com", "agkn.com", "pixel.facebook.com", "analytics.tiktok.com",
        "ads-api.tiktok.com", "analytics.twitter.com", "ads-twitter.com", "static.ads-twitter.com",
        "analytics.pinterest.com", "ct.pinterest.com", "bat.bing.com", "sc-analytics.appspot.com",
        "tr.snapchat.com", "events.reddit.com"
    };

    private static volatile Set<String> ads = Collections.emptySet();
    private static volatile Set<String> hosts = Collections.emptySet();
    private static volatile Set<String> trackers = Collections.emptySet();
    private static volatile Set<String> custom = Collections.emptySet();
    private static volatile boolean loaded = false;

    static synchronized void load(Context c) {
        Set<String> a = new HashSet<>();
        Collections.addAll(a, ADS);
        ads = a;
        Set<String> t = new HashSet<>();
        Collections.addAll(t, TRACKERS);
        trackers = t;
        hosts = readHosts(hostsFile(c));
        reloadCustom(c);
        loaded = true;
    }

    static void ensure(Context c) { if (!loaded) load(c); }

    static void reloadCustom(Context c) {
        Set<String> s = new HashSet<>();
        String raw = ModConfig.global(c).optString("custom_domains", "");
        for (String d : raw.split("[\\s,;]+")) {
            d = clean(d);
            if (d.length() > 2 && d.contains(".")) s.add(d);
        }
        custom = s;
    }

    static String clean(String d) {
        d = d.trim().toLowerCase(Locale.ROOT);
        d = d.replaceFirst("^[a-z]+://", "");
        int i = d.indexOf('/');
        if (i >= 0) d = d.substring(0, i);
        if (d.startsWith("www.")) d = d.substring(4);
        if (d.startsWith("*.")) d = d.substring(2);
        return d;
    }

    static File hostsFile(Context c) { return new File(c.getFilesDir(), "hosts.txt"); }

    static int hostsCount() { return hosts.size(); }

    private static Set<String> readHosts(File f) {
        Set<String> s = new HashSet<>();
        if (!f.exists()) return s;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int h = line.indexOf('#');
                if (h > 0) line = line.substring(0, h).trim();
                String[] p = line.split("\\s+");
                if (p.length < 2) continue;
                if (!p[0].equals("0.0.0.0") && !p[0].equals("127.0.0.1")) continue;
                String d = p[1].toLowerCase(Locale.ROOT);
                if (d.equals("localhost") || d.equals("0.0.0.0") || d.endsWith(".localdomain") || !d.contains(".")) continue;
                s.add(d);
            }
        } catch (Exception ignored) {}
        return s;
    }

    /** Downloads the big community hosts list. Returns the number of domains. */
    static int download(Context c) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(HOSTS_URL).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        con.connect();
        if (con.getResponseCode() != 200) throw new Exception("HTTP " + con.getResponseCode());
        File tmp = new File(c.getFilesDir(), "hosts.tmp");
        try (InputStream in = con.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally { con.disconnect(); }
        Set<String> s = readHosts(tmp);
        if (s.size() < 1000) { tmp.delete(); throw new Exception("Daftar kosong"); }
        File f = hostsFile(c);
        f.delete();
        if (!tmp.renameTo(f)) throw new Exception("Gagal simpan");
        hosts = s;
        return s.size();
    }

    private static boolean match(Set<String> set, String d) {
        if (set.isEmpty()) return false;
        String x = d;
        while (true) {
            if (set.contains(x)) return true;
            int i = x.indexOf('.');
            if (i < 0 || i == x.length() - 1) return false;
            x = x.substring(i + 1);
            if (x.indexOf('.') < 0) return false; // don't match bare TLDs
        }
    }

    /** @return 1 ad, 2 tracker, 3 custom, 0 allowed */
    static int check(String domain, boolean blockAds, boolean blockTrackers, boolean blockCustom) {
        String d = domain.toLowerCase(Locale.ROOT);
        if (d.endsWith(".")) d = d.substring(0, d.length() - 1);
        if (blockCustom && match(custom, d)) return 3;
        if (blockAds && (match(ads, d) || match(hosts, d))) return 1;
        if (blockTrackers && match(trackers, d)) return 2;
        return 0;
    }
}
