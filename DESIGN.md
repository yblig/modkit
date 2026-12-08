# ModKit — desain

**Konsep:** app Android tanpa root buat "ngemod" perilaku app lain dari luar: rotasi paksa, blokir iklan,
putus internet, kunci app, overlay game, dll. 41 mod (40 + bonus Iklan Hadiah Santai). UI bahasa Indonesia.

**Interpretasi:** "modify aplikasi lain" = ngubah cara app lain jalan di HP tanpa ngedit APK-nya
(overlay window, AccessibilityService, VpnService lokal, NotificationListener, Settings.System).
Bypass hadiah iklan TIDAK dibuat (butuh malsuin callback SDK/server = nipu developer & ga mungkin tanpa root);
gantinya "Iklan Hadiah Santai": bisuin + auto pencet X setelah timer, hadiah tetap sah.

## Mesin (native, android/app/src/main/java/com/yblig/modkit)
- `ModAccessService` — deteksi app foreground (getWindows), terapkan mod per app, semua overlay
  (rotasi via TYPE_APPLICATION_OVERLAY screenOrientation, filter, crosshair, HUD, tombol melayang, PIN),
  auto-klik (skip iklan, popup, teks kustom, tutup iklan hadiah), tombol volume, batas waktu.
- `ModVpnService` — VPN DNS lokal (hanya IP DNS palsu 10.120.0.53 yang di-route). NXDOMAIN buat iklan/pelacak/kustom.
  Firewall: mode DNS per-UID (getConnectionOwnerUid, TTL=0) kalo fitur DNS nyala, mode "hard" (route semua & drop) kalo cuma firewall.
- `ModNotifService` — bungkam & simpan notif. `Blocklist` — daftar bawaan + StevenBlack hosts (download).
- `ModKitPlugin` — jembatan Capacitor. Config JSON {global, apps:{pkg:{modId:value}}, defaults} di SharedPreferences.

## UI (React)
Tab: Mod (41 kartu per kategori) · App (daftar app → semua mod per app) · Iklan (perisai, counter live, log) · Izin (checklist).
Palet: bg #080B0A, surface #0F1412/#151B18, lime #B6FF3B, cyan #3BE7FF, merah #FF5470, amber #FFB547.
Font: Space Grotesk + JetBrains Mono. SFX dari myinstants (tap, on, off, success, error, pop, intro).
