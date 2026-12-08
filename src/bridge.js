// Talks to the native ModKit plugin. In a desktop browser (preview) a mock answers instead.
import { Capacitor, registerPlugin } from '@capacitor/core';

const isNative = Capacitor.isNativePlatform();
const Native = isNative ? registerPlugin('ModKit') : null;

const MOCK_APPS = [
  ['Free Fire', 'com.dts.freefireth', '#ff7b2e'], ['Mobile Legends', 'com.mobile.legends', '#3b7bff'],
  ['YouTube', 'com.google.android.youtube', '#ff2b2b'], ['TikTok', 'com.zhiliaoapp.musically', '#111'],
  ['WhatsApp', 'com.whatsapp', '#25d366'], ['Instagram', 'com.instagram.android', '#d62976'],
  ['Roblox', 'com.roblox.client', '#e2e2e2'], ['Minecraft', 'com.mojang.minecraftpe', '#5aa02c'],
  ['Shopee', 'com.shopee.id', '#ee4d2d'], ['Chrome', 'com.android.chrome', '#4285f4'],
  ['Spotify', 'com.spotify.music', '#1db954'], ['PUBG Mobile', 'com.tencent.ig', '#f2a900'],
  ['Subway Surfers', 'com.kiloo.subwaysurf', '#ffd200'], ['Netflix', 'com.netflix.mediaclient', '#e50914'],
  ['Telegram', 'org.telegram.messenger', '#2aabee'], ['Genshin Impact', 'com.miHoYo.GenshinImpact', '#8a7cff']
];

function mockIcon(label, color) {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="72" height="72"><rect width="72" height="72" rx="18" fill="${color}"/><text x="36" y="46" font-size="30" font-family="Arial" font-weight="700" fill="#fff" text-anchor="middle">${label[0]}</text></svg>`;
  return 'data:image/svg+xml;base64,' + btoa(svg);
}

let mockBlocked = 1284;
const mock = {
  async getApps() { return { apps: MOCK_APPS.map(([label, pkg, c]) => ({ label, pkg, icon: mockIcon(label, c), system: false })) }; },
  async getStatus() {
    return { accessibility: true, engine: true, overlay: true, writeSettings: false, dnd: false, notif: true, vpn: true,
      vpnRunning: true, vpnMode: 'dns', blocked: mockBlocked += Math.floor(Math.random() * 3), hostsCount: 0, builtinCount: 260, sdk: 35, current: null };
  },
  async openPermission() {},
  async prepareVpn() { return { granted: true }; },
  async setConfig() { return { vpnRunning: true }; },
  async getNotifLog() {
    const now = Date.now();
    return { json: JSON.stringify([
      { pkg: 'com.whatsapp', title: 'Raka', text: 'bro besok latihan jam 3 ya', t: now - 60000 },
      { pkg: 'com.whatsapp', title: 'Grup Regu Singa', text: 'Dimas: siapa yang bawa speaker', t: now - 300000 },
      { pkg: 'com.instagram.android', title: 'Instagram', text: 'nadia.r menyukai foto kamu', t: now - 900000 }
    ]) };
  },
  async clearNotifLog() {},
  async getBlockedLog() {
    const d = ['googleads.g.doubleclick.net', 'auction.unityads.unity3d.com', 'ms.applovin.com', 'app-measurement.com', 'api16-access-sg.pangle.io', 'config.inmobi.com'];
    const now = Date.now();
    return { json: JSON.stringify(d.map((x, i) => `${i === 3 ? 'T' : 'A'}|${x}|${now - i * 4000}`)), count: mockBlocked };
  },
  async getUsage() { return { json: JSON.stringify({ day: '', apps: { 'com.dts.freefireth': 3600000 * 1.4, 'com.google.android.youtube': 2400000 } }) }; },
  async launchApp() {},
  async downloadHosts() { await new Promise(r => setTimeout(r, 1200)); return { count: 98213 }; }
};

export const bridge = isNative ? Native : mock;
export { isNative };
