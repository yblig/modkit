package com.yblig.modkit;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.system.OsConstants;

import org.json.JSONObject;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Local DNS-filtering VPN. Only the fake DNS address is routed into the tunnel, so
 * normal traffic never passes through it. Ad/tracker lookups get NXDOMAIN.
 * "Putus Internet" either blocks per-app DNS (when DNS features are on) or routes
 * the chosen apps fully into the tunnel and drops everything (hard mode).
 */
public class ModVpnService extends VpnService {
    static volatile ModVpnService instance;
    static volatile boolean running = false;
    static volatile String mode = "off";
    static volatile int blockedCount = 0;
    static final LinkedList<String> recent = new LinkedList<>();

    private static final String DNS_IP = "10.120.0.53";
    private ParcelFileDescriptor tun;
    private Thread thread;
    private FileOutputStream out;
    private ExecutorService pool;

    private boolean blockAds, blockTrackers, blockCustom, rewriteTtl;
    private Set<String> firewall;
    private String upstream = "1.1.1.1", fallback = "8.8.8.8";

    static void start(Context c) {
        Intent i = new Intent(c, ModVpnService.class).setAction("RELOAD");
        try { c.startService(i); } catch (Exception ignored) {}
    }

    static void stop(Context c) {
        ModVpnService s = instance;
        if (s != null) s.shutdown();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        instance = this;
        if (intent != null && "STOP".equals(intent.getAction())) { shutdown(); return START_NOT_STICKY; }
        reload();
        return START_STICKY;
    }

    @Override
    public void onRevoke() { shutdown(); }

    @Override
    public void onDestroy() {
        closeTunnel();
        running = false;
        mode = "off";
        instance = null;
        super.onDestroy();
    }

    void shutdown() {
        closeTunnel();
        running = false;
        mode = "off";
        stopSelf();
    }

    synchronized void reload() {
        Blocklist.ensure(this);
        Blocklist.reloadCustom(this);
        JSONObject g = ModConfig.global(this);
        blockAds = ModConfig.isOn(g, "adblock");
        blockTrackers = ModConfig.isOn(g, "trackers");
        blockCustom = ModConfig.isOn(g, "custom_block");
        boolean family = ModConfig.isOn(g, "family");
        boolean dns = ModConfig.isOn(g, "dns");
        firewall = ModConfig.appsWith(this, "firewall");
        firewall.remove(getPackageName());

        String prov = dns ? g.optString("dns", "cloudflare") : "cloudflare";
        switch (prov) {
            case "google": upstream = "8.8.8.8"; fallback = "8.8.4.4"; break;
            case "adguard": upstream = "94.140.14.14"; fallback = "94.140.15.15"; break;
            case "quad9": upstream = "9.9.9.9"; fallback = "149.112.112.112"; break;
            default: upstream = "1.1.1.1"; fallback = "1.0.0.1";
        }
        if (family) { upstream = "1.1.1.3"; fallback = "1.0.0.3"; }

        boolean dnsMode = blockAds || blockTrackers || blockCustom || family || dns;
        boolean hard = !dnsMode && !firewall.isEmpty();
        if (!dnsMode && !hard) { shutdown(); return; }
        rewriteTtl = dnsMode && !firewall.isEmpty();

        closeTunnel();
        try {
            Builder b = new Builder().setSession("ModKit");
            if (Build.VERSION.SDK_INT >= 29) b.setMetered(false);
            b.setBlocking(true);
            if (hard) {
                b.addAddress("10.120.0.1", 32);
                b.addRoute("0.0.0.0", 0);
                b.addAddress("fd00:120::1", 128);
                b.addRoute("::", 0);
                int added = 0;
                for (String p : firewall) {
                    try { b.addAllowedApplication(p); added++; } catch (PackageManager.NameNotFoundException ignored) {}
                }
                if (added == 0) { shutdown(); return; }
            } else {
                b.addAddress("10.120.0.1", 24);
                b.addDnsServer(DNS_IP);
                b.addRoute(DNS_IP, 32);
                b.allowFamily(OsConstants.AF_INET6);
                try { b.addDisallowedApplication(getPackageName()); } catch (Exception ignored) {}
            }
            tun = b.establish();
        } catch (Exception e) {
            tun = null;
        }
        if (tun == null) { shutdown(); return; }
        running = true;
        mode = hard ? "hard" : "dns";
        out = new FileOutputStream(tun.getFileDescriptor());
        pool = Executors.newFixedThreadPool(6);
        final ParcelFileDescriptor myTun = tun;
        final boolean isHard = hard;
        thread = new Thread(() -> loop(myTun, isHard), "modkit-vpn");
        thread.start();
    }

    private synchronized void closeTunnel() {
        if (pool != null) { pool.shutdownNow(); pool = null; }
        if (thread != null) { thread.interrupt(); thread = null; }
        if (tun != null) { try { tun.close(); } catch (Exception ignored) {} tun = null; }
    }

    private void loop(ParcelFileDescriptor myTun, boolean hard) {
        try (FileInputStream in = new FileInputStream(myTun.getFileDescriptor())) {
            byte[] buf = new byte[32767];
            while (!Thread.currentThread().isInterrupted()) {
                int n = in.read(buf);
                if (n <= 0) { Thread.sleep(20); continue; }
                if (hard) continue; // drop everything from blocked apps
                handle(Arrays.copyOf(buf, n));
            }
        } catch (Exception ignored) {}
    }

    private void handle(byte[] pkt) {
        if (pkt.length < 28 || ((pkt[0] >> 4) & 0xF) != 4) return;
        int ihl = (pkt[0] & 0xF) * 4;
        if ((pkt[9] & 0xFF) != 17 || pkt.length < ihl + 8) return;
        int dstPort = ((pkt[ihl + 2] & 0xFF) << 8) | (pkt[ihl + 3] & 0xFF);
        if (dstPort != 53) return;
        int udpLen = ((pkt[ihl + 4] & 0xFF) << 8) | (pkt[ihl + 5] & 0xFF);
        int end = Math.min(pkt.length, ihl + udpLen);
        if (end - (ihl + 8) < 12) return;
        final byte[] dnsq = Arrays.copyOfRange(pkt, ihl + 8, end);
        String[] qend = new String[1];
        int qEnd = questionEnd(dnsq, qend);
        if (qEnd < 0) return;
        String domain = qend[0];

        int verdict = Blocklist.check(domain, blockAds, blockTrackers, blockCustom);
        if (verdict == 0 && !firewall.isEmpty() && Build.VERSION.SDK_INT >= 29) {
            if (fromFirewalledApp(pkt, ihl)) verdict = 4;
        }
        if (verdict != 0) {
            blockedCount++;
            if (verdict != 4) note(domain, verdict);
            reply(pkt, ihl, nxdomain(dnsq, qEnd));
            return;
        }
        ExecutorService p = pool;
        if (p == null) return;
        try {
            p.submit(() -> forward(pkt, ihl, dnsq));
        } catch (Exception ignored) {}
    }

    private boolean fromFirewalledApp(byte[] pkt, int ihl) {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            InetAddress src = InetAddress.getByAddress(Arrays.copyOfRange(pkt, 12, 16));
            InetAddress dst = InetAddress.getByAddress(Arrays.copyOfRange(pkt, 16, 20));
            int srcPort = ((pkt[ihl] & 0xFF) << 8) | (pkt[ihl + 1] & 0xFF);
            int uid = cm.getConnectionOwnerUid(OsConstants.IPPROTO_UDP,
                    new InetSocketAddress(src, srcPort), new InetSocketAddress(dst, 53));
            if (uid < 0) return false;
            String[] pkgs = getPackageManager().getPackagesForUid(uid);
            if (pkgs == null) return false;
            for (String s : pkgs) if (firewall.contains(s)) return true;
        } catch (Exception ignored) {}
        return false;
    }

    private static void note(String domain, int verdict) {
        synchronized (recent) {
            recent.addFirst((verdict == 2 ? "T|" : verdict == 3 ? "C|" : "A|") + domain + "|" + System.currentTimeMillis());
            while (recent.size() > 120) recent.removeLast();
        }
    }

    private void forward(byte[] pkt, int ihl, byte[] q) {
        for (String server : new String[]{upstream, fallback}) {
            try (DatagramSocket s = new DatagramSocket()) {
                protect(s);
                s.setSoTimeout(4000);
                InetAddress addr = InetAddress.getByName(server);
                s.send(new DatagramPacket(q, q.length, addr, 53));
                byte[] buf = new byte[4096];
                DatagramPacket r = new DatagramPacket(buf, buf.length);
                s.receive(r);
                byte[] resp = Arrays.copyOf(buf, r.getLength());
                if (rewriteTtl) zeroTtl(resp);
                reply(pkt, ihl, resp);
                return;
            } catch (Exception ignored) {}
        }
    }

    /** Parses the first question; returns the offset after it, fills the domain name. */
    private static int questionEnd(byte[] d, String[] name) {
        try {
            int qd = ((d[4] & 0xFF) << 8) | (d[5] & 0xFF);
            if (qd < 1) return -1;
            int i = 12;
            StringBuilder sb = new StringBuilder();
            while (true) {
                int len = d[i] & 0xFF;
                if (len == 0) { i++; break; }
                if ((len & 0xC0) != 0) return -1;
                if (sb.length() > 0) sb.append('.');
                sb.append(new String(d, i + 1, len, "US-ASCII"));
                i += len + 1;
            }
            name[0] = sb.toString();
            return i + 4 <= d.length ? i + 4 : -1;
        } catch (Exception e) { return -1; }
    }

    private static byte[] nxdomain(byte[] q, int qEnd) {
        byte[] r = Arrays.copyOf(q, qEnd);
        r[2] = (byte) (0x80 | (q[2] & 0x79));   // QR=1, keep opcode + RD
        r[3] = (byte) 0x83;                       // RA=1, RCODE=3 NXDOMAIN
        r[4] = 0; r[5] = 1;                       // QDCOUNT 1
        r[6] = r[7] = r[8] = r[9] = r[10] = r[11] = 0;
        return r;
    }

    private static int skipName(byte[] d, int i) {
        while (i < d.length) {
            int len = d[i] & 0xFF;
            if (len == 0) return i + 1;
            if ((len & 0xC0) == 0xC0) return i + 2;
            i += len + 1;
        }
        return d.length;
    }

    /** Sets answer TTLs to 0 so the shared system DNS cache can't leak answers to blocked apps. */
    private static void zeroTtl(byte[] d) {
        try {
            int qd = ((d[4] & 0xFF) << 8) | (d[5] & 0xFF);
            int rr = (((d[6] & 0xFF) << 8) | (d[7] & 0xFF)) + (((d[8] & 0xFF) << 8) | (d[9] & 0xFF))
                    + (((d[10] & 0xFF) << 8) | (d[11] & 0xFF));
            int i = 12;
            for (int k = 0; k < qd; k++) i = skipName(d, i) + 4;
            for (int k = 0; k < rr && i < d.length; k++) {
                i = skipName(d, i);
                if (i + 10 > d.length) return;
                int type = ((d[i] & 0xFF) << 8) | (d[i + 1] & 0xFF);
                if (type != 41) { d[i + 4] = 0; d[i + 5] = 0; d[i + 6] = 0; d[i + 7] = 0; }
                int rdlen = ((d[i + 8] & 0xFF) << 8) | (d[i + 9] & 0xFF);
                i += 10 + rdlen;
            }
        } catch (Exception ignored) {}
    }

    /** Wraps a DNS payload in IPv4/UDP addressed back to the asking app and writes it to the tunnel. */
    private void reply(byte[] req, int ihl, byte[] payload) {
        int total = 20 + 8 + payload.length;
        byte[] p = new byte[total];
        p[0] = 0x45;
        p[2] = (byte) (total >> 8); p[3] = (byte) total;
        p[6] = 0x40;                  // don't fragment
        p[8] = 64;                    // TTL
        p[9] = 17;                    // UDP
        System.arraycopy(req, 16, p, 12, 4); // src = original dst
        System.arraycopy(req, 12, p, 16, 4); // dst = original src
        int sum = 0;
        for (int i = 0; i < 20; i += 2) sum += ((p[i] & 0xFF) << 8) | (p[i + 1] & 0xFF);
        while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
        sum = ~sum & 0xFFFF;
        p[10] = (byte) (sum >> 8); p[11] = (byte) sum;
        // UDP header: swap ports, checksum 0 (allowed for IPv4)
        p[20] = req[ihl + 2]; p[21] = req[ihl + 3];
        p[22] = req[ihl]; p[23] = req[ihl + 1];
        int ulen = 8 + payload.length;
        p[24] = (byte) (ulen >> 8); p[25] = (byte) ulen;
        System.arraycopy(payload, 0, p, 28, payload.length);
        FileOutputStream o = out;
        if (o == null) return;
        synchronized (this) {
            try { o.write(p); } catch (Exception ignored) {}
        }
    }

    static String recentJson() {
        org.json.JSONArray a = new org.json.JSONArray();
        synchronized (recent) { for (String s : recent) a.put(s); }
        return a.toString();
    }
}
