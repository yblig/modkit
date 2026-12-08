import { useSyncExternalStore } from 'react';
import { storage } from './lib/storage.js';
import { bridge } from './bridge.js';
import { MOD_BY_ID, VPN_MODS } from './mods.js';

const listeners = new Set();
let state = {
  config: { global: {}, apps: {}, defaults: {} },
  status: null,
  apps: [],
  appsLoaded: false,
  toast: null
};

function emit() { listeners.forEach(l => l()); }
function setState(patch) { state = { ...state, ...patch }; emit(); }

export function useStore(sel) {
  return useSyncExternalStore(cb => { listeners.add(cb); return () => listeners.delete(cb); }, () => sel(state));
}
export const getState = () => state;

let pushTimer = null;
function pushConfig() {
  storage.set('config', state.config);
  clearTimeout(pushTimer);
  pushTimer = setTimeout(async () => {
    try { await bridge.setConfig({ json: JSON.stringify(state.config) }); } catch { /* ignore */ }
    refreshStatus();
  }, 200);
}

export async function initStore() {
  const saved = storage.get('config', null);
  if (saved) state = { ...state, config: { global: {}, apps: {}, defaults: {}, ...saved } };
  try { await bridge.setConfig({ json: JSON.stringify(state.config) }); } catch { /* ignore */ }
  refreshStatus();
  loadApps();
}

export async function loadApps() {
  const cached = storage.get('appsCache', null);
  if (cached && !state.appsLoaded) setState({ apps: cached });
  try {
    const { apps } = await bridge.getApps({ icons: true });
    setState({ apps, appsLoaded: true });
    storage.set('appsCache', apps);
  } catch { setState({ appsLoaded: true }); }
}

export async function refreshStatus() {
  try { setState({ status: await bridge.getStatus() }); } catch { /* ignore */ }
}

export function toast(msg, kind = 'info') {
  setState({ toast: { msg, kind, id: Date.now() } });
}

// ------- config edits
function cloneConfig() {
  const c = state.config;
  return { global: { ...c.global }, apps: { ...c.apps }, defaults: { ...c.defaults } };
}

export function modDefault(id) {
  const m = MOD_BY_ID[id];
  const d = state.config.defaults?.[id];
  return d !== undefined ? d : (m.def !== undefined ? m.def : true);
}

export function setGlobal(key, value) {
  const c = cloneConfig();
  if (value === false || value === null || value === undefined) delete c.global[key];
  else c.global[key] = value;
  state = { ...state, config: c };
  emit();
  pushConfig();
}

export function setAppMod(pkg, id, value) {
  const c = cloneConfig();
  const a = { ...(c.apps[pkg] || {}) };
  const m = MOD_BY_ID[id];
  if (value === false || value === null || value === undefined) delete a[id];
  else {
    if (m?.group) for (const k of Object.keys(a)) if (MOD_BY_ID[k]?.group === m.group) delete a[k];
    a[id] = value;
  }
  if (Object.keys(a).length) c.apps[pkg] = a; else delete c.apps[pkg];
  state = { ...state, config: c };
  emit();
  pushConfig();
}

export function setDefault(id, value) {
  const c = cloneConfig();
  c.defaults[id] = value;
  // apply to every app that already has this mod on
  for (const [pkg, a] of Object.entries(c.apps)) if (a[id] !== undefined) c.apps[pkg] = { ...a, [id]: value };
  state = { ...state, config: c };
  emit();
  pushConfig();
}

export function appsWithMod(id) {
  return Object.entries(state.config.apps).filter(([, a]) => a[id] !== undefined).map(([p]) => p);
}

export function isModActive(id) {
  const m = MOD_BY_ID[id];
  if (m.scope === 'global') return !!state.config.global[id];
  return appsWithMod(id).length > 0;
}

export function activeCount(config) {
  let n = Object.keys(config.global).filter(k => MOD_BY_ID[k] && config.global[k]).length;
  for (const a of Object.values(config.apps)) n += Object.keys(a).filter(k => MOD_BY_ID[k]).length;
  return n;
}

export const needsVpnMod = id => VPN_MODS.includes(id);
