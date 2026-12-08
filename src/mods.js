// Every mod ModKit offers. scope "app" = set per app, "global" = one switch for the whole phone.
// needs: acc (aksesibilitas), overlay, write (ubah setelan sistem), dnd, notif, vpn

export const CATS = [
  { id: 'layar', name: 'Rotasi & Layar', short: 'Layar', icon: 'RotateCw', color: '#B6FF3B' },
  { id: 'iklan', name: 'Iklan & Internet', short: 'Iklan', icon: 'ShieldBan', color: '#3BE7FF' },
  { id: 'suara', name: 'Suara & Notif', short: 'Suara', icon: 'Volume2', color: '#FFB547' },
  { id: 'kontrol', name: 'Kontrol', short: 'Kontrol', icon: 'Gamepad2', color: '#C792FF' },
  { id: 'batas', name: 'Batas & Kunci', short: 'Batas', icon: 'LockKeyhole', color: '#FF5470' },
  { id: 'hud', name: 'Info Melayang', short: 'HUD', icon: 'Gauge', color: '#5CFFB0' }
];

const A = ['acc'];
export const MODS = [
  // ---------- layar
  { id: 'rot_portrait', cat: 'layar', scope: 'app', group: 'rot', icon: 'Smartphone', needs: ['acc', 'overlay'],
    name: 'Paksa Portrait', desc: 'App yang maksa landscape jadi tegak' },
  { id: 'rot_landscape', cat: 'layar', scope: 'app', group: 'rot', icon: 'RectangleHorizontal', needs: ['acc', 'overlay'],
    name: 'Paksa Landscape', desc: 'App yang cuma tegak dipaksa miring' },
  { id: 'rot_rev_landscape', cat: 'layar', scope: 'app', group: 'rot', icon: 'FlipHorizontal2', needs: ['acc', 'overlay'],
    name: 'Landscape Kebalik', desc: 'Miring ke arah sebaliknya, enak buat colokan charger' },
  { id: 'rot_sensor_landscape', cat: 'layar', scope: 'app', group: 'rot', icon: 'RefreshCcw', needs: ['acc', 'overlay'],
    name: 'Landscape 2 Sisi', desc: 'Landscape tapi ngikut sensor kiri kanan' },
  { id: 'rot_full_sensor', cat: 'layar', scope: 'app', group: 'rot', icon: 'Rotate3d', needs: ['acc', 'overlay'],
    name: 'Putar Bebas 360', desc: 'Abaikan kunci rotasi app, muter ke segala arah' },
  { id: 'auto_rotate', cat: 'layar', scope: 'app', icon: 'RotateCw', needs: ['acc', 'write'], type: 'select', def: 'on',
    options: [{ v: 'on', l: 'Nyala' }, { v: 'off', l: 'Mati' }],
    name: 'Auto-Rotate Sistem', desc: 'Nyalain / matiin auto-rotate HP pas app ini kebuka' },
  { id: 'keep_on', cat: 'layar', scope: 'app', icon: 'SunMedium', needs: A,
    name: 'Layar Tetap Nyala', desc: 'Layar ga bakal mati sendiri selama app kebuka' },
  { id: 'brightness', cat: 'layar', scope: 'app', icon: 'Sun', needs: ['acc', 'write'], type: 'slider', min: 1, max: 100, step: 1, unit: '%', def: 80,
    name: 'Kecerahan Khusus', desc: 'Atur terang layar khusus app ini' },
  { id: 'timeout', cat: 'layar', scope: 'app', icon: 'Timer', needs: ['acc', 'write'], type: 'select', def: 300,
    options: [{ v: 30, l: '30d' }, { v: 60, l: '1m' }, { v: 300, l: '5m' }, { v: 600, l: '10m' }, { v: 1800, l: '30m' }],
    name: 'Timeout Layar', desc: 'Berapa lama layar mati kalo didiemin' },
  { id: 'dim', cat: 'layar', scope: 'app', icon: 'Moon', needs: A, type: 'slider', min: 10, max: 85, step: 5, unit: '%', def: 40,
    name: 'Redup Ekstra', desc: 'Lebih gelap dari kecerahan minimum, buat malem' },
  { id: 'warm', cat: 'layar', scope: 'app', icon: 'Eye', needs: A, type: 'slider', min: 10, max: 80, step: 5, unit: '%', def: 35,
    name: 'Filter Mata', desc: 'Filter cahaya biru warna anget' },

  // ---------- iklan
  { id: 'adblock', cat: 'iklan', scope: 'global', icon: 'ShieldBan', needs: ['vpn'],
    name: 'Blokir Iklan', desc: 'Blok server iklan AdMob, Unity, AppLovin, Pangle dll di semua app' },
  { id: 'trackers', cat: 'iklan', scope: 'global', icon: 'EyeOff', needs: ['vpn'],
    name: 'Blokir Pelacak', desc: 'Matiin analytics & tracker yang ngintip kamu' },
  { id: 'family', cat: 'iklan', scope: 'global', icon: 'ShieldCheck', needs: ['vpn'],
    name: 'Mode Aman', desc: 'Blok situs dewasa & malware lewat DNS keluarga' },
  { id: 'dns', cat: 'iklan', scope: 'global', icon: 'Zap', needs: ['vpn'], type: 'select', def: 'cloudflare',
    options: [{ v: 'cloudflare', l: 'Cloudflare' }, { v: 'google', l: 'Google' }, { v: 'adguard', l: 'AdGuard' }, { v: 'quad9', l: 'Quad9' }],
    name: 'DNS Kencang', desc: 'Ganti DNS, AdGuard sekalian anti iklan' },
  { id: 'custom_block', cat: 'iklan', scope: 'global', icon: 'Ban', needs: ['vpn'],
    name: 'Blokir Situs Kustom', desc: 'Tulis sendiri domain yang mau diblok' },
  { id: 'firewall', cat: 'iklan', scope: 'app', icon: 'WifiOff', needs: ['vpn'],
    name: 'Putus Internet', desc: 'App ini ga bisa online sama sekali' },
  { id: 'skip_ads', cat: 'iklan', scope: 'app', icon: 'FastForward', needs: A,
    name: 'Skip Iklan Otomatis', desc: 'Auto pencet "Skip" / "Lewati" pas iklan video' },
  { id: 'close_popup', cat: 'iklan', scope: 'app', icon: 'CircleX', needs: A,
    name: 'Tutup Popup Otomatis', desc: 'Auto pencet "Nanti saja", "Close", "No thanks"' },
  { id: 'reward_chill', cat: 'iklan', scope: 'global', icon: 'Gift', needs: A,
    name: 'Iklan Hadiah Santai', desc: 'Iklan berhadiah dibisuin & X dipencet otomatis pas timer abis, hadiah tetep masuk' },

  // ---------- suara
  { id: 'volume', cat: 'suara', scope: 'app', icon: 'Volume2', needs: A, type: 'slider', min: 0, max: 100, step: 5, unit: '%', def: 50,
    name: 'Volume Khusus', desc: 'Volume media otomatis diatur pas app kebuka' },
  { id: 'mute', cat: 'suara', scope: 'app', icon: 'VolumeX', needs: A,
    name: 'Bisukan App', desc: 'Suara media mati total selama app kebuka' },
  { id: 'dnd', cat: 'suara', scope: 'app', icon: 'BellOff', needs: ['acc', 'dnd'],
    name: 'Jangan Ganggu', desc: 'Mode DND otomatis, cocok buat main game' },
  { id: 'silent_ring', cat: 'suara', scope: 'app', icon: 'PhoneOff', needs: ['acc', 'dnd'],
    name: 'Dering Senyap', desc: 'Telpon & notif ga bunyi selama app kebuka' },
  { id: 'block_notif', cat: 'suara', scope: 'app', icon: 'MessageSquareOff', needs: ['notif'],
    name: 'Bungkam Notif', desc: 'Notif dari app ini langsung diapus' },
  { id: 'notif_log', cat: 'suara', scope: 'app', icon: 'History', needs: ['notif'],
    name: 'Simpan Notif', desc: 'Notif disimpen, pesan yang ditarik tetep kebaca' },

  // ---------- kontrol
  { id: 'float_back', cat: 'kontrol', scope: 'global', icon: 'Undo2', needs: A,
    name: 'Tombol Back Melayang', desc: 'Bulet melayang buat back, bisa digeser' },
  { id: 'float_dock', cat: 'kontrol', scope: 'global', icon: 'PanelLeft', needs: A,
    name: 'Dock Navigasi', desc: 'Back, Home, Recent & kunci layar melayang' },
  { id: 'touch_lock', cat: 'kontrol', scope: 'global', icon: 'Hand', needs: A,
    name: 'Kunci Sentuh', desc: 'Kunci layar pas nonton biar ga kepencet, tahan gembok buat buka' },
  { id: 'vol_screenshot', cat: 'kontrol', scope: 'app', icon: 'Camera', needs: A,
    name: 'Volume = Screenshot', desc: 'Tombol volume bawah jadi tombol SS' },
  { id: 'vol_lock', cat: 'kontrol', scope: 'app', icon: 'Volume1', needs: A,
    name: 'Kunci Tombol Volume', desc: 'Tombol volume ga ngaruh, anti kepencet' },
  { id: 'crosshair', cat: 'kontrol', scope: 'app', icon: 'Crosshair', needs: A, type: 'select', def: 'plus',
    options: [{ v: 'plus', l: 'Plus' }, { v: 'dot', l: 'Titik' }, { v: 'circle', l: 'Bunder' }],
    name: 'Crosshair Game', desc: 'Bidikan di tengah layar buat game tembak' },
  { id: 'auto_click', cat: 'kontrol', scope: 'app', icon: 'MousePointerClick', needs: A, type: 'text', def: 'claim, ambil',
    placeholder: 'contoh: claim, ambil, lanjut',
    name: 'Auto Klik Teks', desc: 'Tombol dengan tulisan ini auto dipencet' },
  { id: 'kill_bg', cat: 'kontrol', scope: 'app', icon: 'Trash2', needs: A,
    name: 'Bersih Pas Keluar', desc: 'Proses app dimatiin pas kamu keluar biar hemat RAM' },

  // ---------- batas
  { id: 'app_block', cat: 'batas', scope: 'app', icon: 'CircleSlash', needs: A,
    name: 'Blokir App', desc: 'App ga bisa dibuka sama sekali' },
  { id: 'time_limit', cat: 'batas', scope: 'app', icon: 'Hourglass', needs: A, type: 'slider', min: 5, max: 240, step: 5, unit: 'mnt', def: 60,
    name: 'Batas Waktu Harian', desc: 'Jatah main per hari, abis langsung ditendang' },
  { id: 'app_lock', cat: 'batas', scope: 'app', icon: 'LockKeyhole', needs: A,
    name: 'Kunci PIN', desc: 'Buka app harus pake PIN ModKit' },
  { id: 'break_reminder', cat: 'batas', scope: 'app', icon: 'Coffee', needs: A, type: 'slider', min: 10, max: 120, step: 5, unit: 'mnt', def: 30,
    name: 'Pengingat Istirahat', desc: 'Dikasih tau tiap sekian menit main' },

  // ---------- hud
  { id: 'float_clock', cat: 'hud', scope: 'global', icon: 'Clock', needs: A,
    name: 'Jam Melayang', desc: 'Jam kecil di pojok layar, enak pas fullscreen' },
  { id: 'net_speed', cat: 'hud', scope: 'global', icon: 'Activity', needs: A,
    name: 'Speedometer Internet', desc: 'Kecepatan download upload live' },
  { id: 'session_timer', cat: 'hud', scope: 'app', icon: 'TimerReset', needs: A,
    name: 'Timer Main', desc: 'Nunjukin udah berapa lama di app ini' }
];

export const MOD_BY_ID = Object.fromEntries(MODS.map(m => [m.id, m]));
export const VPN_MODS = MODS.filter(m => m.needs.includes('vpn')).map(m => m.id);

export const PERMS = {
  acc: { name: 'Aksesibilitas', desc: 'Mesin utama: deteksi app yang kebuka, overlay, auto klik', icon: 'Accessibility' },
  overlay: { name: 'Tampil di Atas App', desc: 'Buat maksa rotasi layar', icon: 'Layers' },
  write: { name: 'Ubah Setelan Sistem', desc: 'Kecerahan, timeout, auto-rotate per app', icon: 'SlidersHorizontal' },
  dnd: { name: 'Akses Jangan Ganggu', desc: 'Mode DND & dering senyap per app', icon: 'BellOff' },
  notif: { name: 'Akses Notifikasi', desc: 'Bungkam & simpan notif', icon: 'Bell' },
  vpn: { name: 'VPN Lokal', desc: 'Blokir iklan & putus internet, ga keluar dari HP', icon: 'ShieldBan' }
};

export const PERM_KEY = { acc: 'accessibility', overlay: 'overlay', write: 'writeSettings', dnd: 'dnd', notif: 'notif', vpn: 'vpn' };
