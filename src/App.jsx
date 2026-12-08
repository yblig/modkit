import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { CATS, MODS, MOD_BY_ID, PERMS, PERM_KEY } from './mods.js';
import {
  useStore, getState, setGlobal, setAppMod, setDefault, modDefault, appsWithMod, activeCount,
  refreshStatus, toast, loadApps
} from './store.js';
import { bridge, isNative } from './bridge.js';
import { Icon, Toggle, Seg, ModValue, Sheet, SubScreen, LogoMark, timeAgo } from './ui.jsx';
import { sfx } from './sfx.js';
import { storage } from './lib/storage.js';
import { haptics } from './lib/haptics.js';
import { audio } from './lib/audio.js';
import { native } from './lib/native.js';

const catOf = id => CATS.find(c => c.id === id);

// ---------------------------------------------------------------- permissions

function missingPerms(mod, status) {
  if (!status) return [];
  return mod.needs.filter(n => !status[PERM_KEY[n]]);
}

let permSheetSetter = null;

async function ensurePerms(mod) {
  const st = getState().status;
  const miss = missingPerms(mod, st);
  if (!miss.length) return true;
  if (miss.length === 1 && miss[0] === 'vpn') {
    const r = await bridge.prepareVpn();
    await refreshStatus();
    if (r?.granted) { sfx.success(); return true; }
    sfx.error();
    toast('Izin VPN ditolak, iklan ga bisa diblok', 'error');
    return false;
  }
  sfx.error();
  permSheetSetter?.({ mod, miss });
  return false;
}

function PermSheet() {
  const [data, setData] = useState(null);
  const status = useStore(s => s.status);
  permSheetSetter = setData;
  const close = useCallback(() => setData(null), []);
  const miss = data ? missingPerms(data.mod, status) : [];
  useEffect(() => { if (data && miss.length === 0) { sfx.success(); setData(null); } }, [data, miss.length]);
  return (
    <Sheet open={!!data} onClose={close}>
      {data && (
        <>
          <h3>Butuh izin dulu bro</h3>
          <p><b style={{ color: 'var(--text)' }}>{data.mod.name}</b> butuh izin di bawah. Pencet, nyalain ModKit di situ, terus balik ke sini.</p>
          <div className="list">
            {miss.map(n => <PermRow key={n} id={n} status={status} />)}
          </div>
          {miss.includes('acc') && <RestrictedNote />}
        </>
      )}
    </Sheet>
  );
}

async function openPerm(id) {
  sfx.tap();
  if (id === 'vpn') {
    const r = await bridge.prepareVpn();
    if (r?.granted) sfx.success();
    refreshStatus();
    return;
  }
  bridge.openPermission({ name: PERM_KEY[id] });
}

function PermRow({ id, status }) {
  const p = PERMS[id];
  const ok = !!status?.[PERM_KEY[id]];
  return (
    <div className={'perm' + (ok ? ' ok' : '')}>
      <div className="ico"><Icon name={p.icon} /></div>
      <div style={{ flex: 1, minWidth: 0 }}>
        <div style={{ fontWeight: 700, fontSize: 14.5 }}>{p.name}</div>
        <div style={{ color: 'var(--muted)', fontSize: 12, marginTop: 2 }}>{p.desc}</div>
      </div>
      {ok ? <span className="ok-badge"><Icon name="Check" size={14} />AKTIF</span>
        : <button className="btn sm" onClick={() => openPerm(id)}>Izinin</button>}
    </div>
  );
}

function RestrictedNote() {
  return (
    <div className="note" style={{ marginTop: 12 }}>
      <b>Aksesibilitas abu-abu / "setelan terbatas"?</b> Android 13+ ngunci izin ini buat APK di luar Play Store.
      <ol>
        <li>Pencet <b>Info App</b> di bawah</li>
        <li>Pencet titik tiga <b>⋮</b> pojok kanan atas</li>
        <li>Pilih <b>Izinkan setelan terbatas</b></li>
        <li>Balik, nyalain <b>ModKit Engine</b> di Aksesibilitas</li>
      </ol>
      <button className="btn ghost sm" style={{ marginTop: 10 }} onClick={() => { sfx.tap(); bridge.openPermission({ name: 'appinfo' }); }}>
        <Icon name="Info" size={16} />Buka Info App
      </button>
    </div>
  );
}

// ---------------------------------------------------------------- mod list

function ModCard({ mod, onOpen }) {
  const config = useStore(s => s.config);
  const cat = catOf(mod.cat);
  const isGlobal = mod.scope === 'global';
  const gval = config.global[mod.id];
  const count = isGlobal ? 0 : Object.values(config.apps).filter(a => a[mod.id] !== undefined).length;
  const on = isGlobal ? !!gval : count > 0;
  const opensDetail = !isGlobal || mod.id === 'custom_block';

  const click = async () => {
    if (opensDetail) { sfx.tap(); onOpen(mod.id); return; }
    if (!on) {
      if (!(await ensurePerms(mod))) return;
      setGlobal(mod.id, mod.type ? modDefault(mod.id) : true);
      sfx.on();
    } else { setGlobal(mod.id, false); sfx.off(); }
  };

  return (
    <motion.button layout="position" className={'card' + (on ? ' on' : '')} style={{ '--accent': cat.color }} onClick={click}>
      <div className="ico"><Icon name={mod.icon} /></div>
      <div className="body">
        <div className="name">{mod.name} <span className={'tag' + (isGlobal ? ' g' : '')}>{isGlobal ? 'GLOBAL' : 'PER APP'}</span></div>
        <div className="desc">{mod.desc}</div>
        {isGlobal && on && mod.type === 'select' && (
          <div className="ctl"><Seg options={mod.options} value={gval} onChange={v => { sfx.tap(); setGlobal(mod.id, v); }} /></div>
        )}
      </div>
      {opensDetail
        ? <span className={'side' + (on ? ' on' : '')}>{isGlobal ? (on ? 'ON' : '') : count > 0 ? `${count} app` : ''}<Icon name="ChevronRight" size={18} /></span>
        : <Toggle on={on} />}
    </motion.button>
  );
}

function ModsTab({ onOpenMod, goTab }) {
  const config = useStore(s => s.config);
  const status = useStore(s => s.status);
  const [cat, setCat] = useState('all');
  const active = activeCount(config);
  const moddedApps = Object.keys(config.apps).length;
  const needSetup = status && !status.accessibility;
  const list = cat === 'all' ? MODS : MODS.filter(m => m.cat === cat);

  return (
    <>
      <div className="hero">
        <svg className="hero-art" width="150" height="150" viewBox="0 0 150 150">
          <g fill="none" stroke="rgba(182,255,59,.35)" strokeWidth="1.5">
            <rect x="52" y="22" width="56" height="100" rx="12" transform="rotate(18 80 72)" />
            <rect x="52" y="22" width="56" height="100" rx="12" transform="rotate(-12 80 72)" strokeDasharray="4 5" />
            <path d="M28 104a56 56 0 0 1 8-62" strokeLinecap="round" />
            <path d="M30 40l6 2-1 6" strokeLinecap="round" />
          </g>
        </svg>
        <div className="kicker">// NO ROOT NEEDED</div>
        <h1>Oprek app lain<br />sesukamu.</h1>
        <p>Rotasi paksa, blokir iklan, putus internet, kunci app, dan banyak lagi.</p>
        <div className="stats">
          <div className="stat"><div className="n">{MODS.length}</div><div className="l">total mod</div></div>
          <div className="stat"><div className="n" style={{ color: 'var(--lime)' }}>{active}</div><div className="l">lagi aktif</div></div>
          <div className="stat"><div className="n">{moddedApps}</div><div className="l">app dimodif</div></div>
        </div>
      </div>

      {needSetup && (
        <button className="warn" style={{ width: '100%', textAlign: 'left' }} onClick={() => { sfx.tap(); goTab('izin'); }}>
          <Icon name="TriangleAlert" size={26} />
          <div style={{ flex: 1 }}>
            <div className="t">Mesin ModKit belum nyala</div>
            <div className="s">Nyalain izin Aksesibilitas biar mod per app jalan</div>
          </div>
          <Icon name="ChevronRight" />
        </button>
      )}

      <div className="chips">
        <button className={'chip' + (cat === 'all' ? ' act' : '')} onClick={() => { sfx.pop(); setCat('all'); }}>
          <Icon name="LayoutGrid" size={15} />Semua
        </button>
        {CATS.map(c => (
          <button key={c.id} className={'chip' + (cat === c.id ? ' act' : '')} onClick={() => { sfx.pop(); setCat(c.id); }}>
            <Icon name={c.icon} size={15} />{c.short}
          </button>
        ))}
      </div>

      {(cat === 'all' ? CATS : CATS.filter(c => c.id === cat)).map(c => {
        const mods = list.filter(m => m.cat === c.id);
        return (
          <div key={c.id}>
            <div className="sec">
              <span style={{ color: c.color }}><Icon name={c.icon} size={18} /></span>
              <h2>{c.name}</h2><span className="c">{mods.length} MOD</span>
            </div>
            <div className="list">{mods.map(m => <ModCard key={m.id} mod={m} onOpen={onOpenMod} />)}</div>
          </div>
        );
      })}
    </>
  );
}

// ---------------------------------------------------------------- mod detail

function AppPickRow({ app, on, onToggle }) {
  return (
    <button className="app" onClick={onToggle}>
      <img src={app.icon} alt="" />
      <div className="body"><div className="name">{app.label}</div><div className="pkg">{app.pkg}</div></div>
      <span className={'check' + (on ? ' on' : '')}>{on && <Icon name="Check" size={16} />}</span>
    </button>
  );
}

function useAppSearch(apps, q) {
  return useMemo(() => {
    const s = q.trim().toLowerCase();
    return s ? apps.filter(a => a.label.toLowerCase().includes(s) || a.pkg.includes(s)) : apps;
  }, [apps, q]);
}

function ModDetail({ id, onBack, onOpenNotif }) {
  const mod = MOD_BY_ID[id];
  const cat = catOf(mod.cat);
  const config = useStore(s => s.config);
  const apps = useStore(s => s.apps);
  const [q, setQ] = useState('');
  const filtered = useAppSearch(apps, q);
  const isGlobal = mod.scope === 'global';
  const selected = new Set(Object.keys(config.apps).filter(p => config.apps[p][id] !== undefined));
  const sorted = useMemo(() => [...filtered].sort((a, b) => (selected.has(b.pkg) ? 1 : 0) - (selected.has(a.pkg) ? 1 : 0)),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [filtered]);

  const toggleApp = async pkg => {
    if (selected.has(pkg)) { setAppMod(pkg, id, false); sfx.off(); return; }
    if (!(await ensurePerms(mod))) return;
    setAppMod(pkg, id, mod.type ? modDefault(id) : true);
    sfx.on();
  };

  const gOn = !!config.global[id];
  const toggleGlobal = async () => {
    if (gOn) { setGlobal(id, false); sfx.off(); return; }
    if (!(await ensurePerms(mod))) return;
    setGlobal(id, mod.type ? modDefault(id) : true);
    sfx.on();
  };

  return (
    <SubScreen title={mod.name} onBack={onBack}>
      <div className="apphero" style={{ alignItems: 'flex-start' }}>
        <div className="ico" style={{ width: 52, height: 52, background: cat.color, color: '#0A0D0C', borderColor: 'transparent', borderRadius: 15 }}>
          <Icon name={mod.icon} size={26} />
        </div>
        <div style={{ flex: 1 }}>
          <div style={{ fontFamily: 'var(--mono)', fontSize: 10.5, color: cat.color, fontWeight: 700, letterSpacing: 1 }}>{cat.name.toUpperCase()}</div>
          <div style={{ fontSize: 14, color: 'var(--muted)', marginTop: 4, lineHeight: 1.45 }}>{mod.desc}</div>
          {!isGlobal && <div className="mono" style={{ fontSize: 12, marginTop: 8, color: 'var(--lime)' }}>{selected.size} app dipilih</div>}
        </div>
      </div>

      {isGlobal && (
        <div className={'modrow' + (gOn ? ' on' : '')} style={{ marginTop: 12 }}>
          <button className="top" style={{ width: '100%', textAlign: 'left' }} onClick={toggleGlobal}>
            <div style={{ flex: 1, fontWeight: 700 }}>{gOn ? 'Nyala' : 'Mati'}</div><Toggle on={gOn} />
          </button>
        </div>
      )}

      {id === 'custom_block' && (
        <>
          <div className="sec"><h2>Daftar domain</h2></div>
          <textarea className="txt" rows={6} placeholder={'contoh:\nsitusjudi.com\niklan.contoh.net'}
            value={config.global.custom_domains || ''} onChange={e => setGlobal('custom_domains', e.target.value)} />
          <div style={{ color: 'var(--dim)', fontSize: 12, marginTop: 6 }}>Satu domain per baris. Subdomain ikut keblok.</div>
        </>
      )}

      {mod.type && !isGlobal && (
        <>
          <div className="sec"><h2>Nilai</h2><span className="c">BERLAKU KE SEMUA APP DIPILIH</span></div>
          <div className="modrow"><ModValue mod={mod} value={modDefault(id)} onChange={v => setDefault(id, v)} /></div>
        </>
      )}

      {id === 'app_lock' && <PinSetting />}
      {id === 'notif_log' && (
        <button className="btn ghost" style={{ width: '100%', marginTop: 12 }} onClick={() => { sfx.tap(); onOpenNotif(null); }}>
          <Icon name="History" size={18} />Lihat Riwayat Notif
        </button>
      )}
      {(mod.group === 'rot') && (
        <div className="note" style={{ marginTop: 12 }}>Satu app cuma bisa pake satu mode rotasi. Kalo layar ga muter, cek izin <b>Tampil di Atas App</b>.</div>
      )}
      {id === 'firewall' && (
        <div className="note" style={{ marginTop: 12 }}>Kalo <b>Blokir Iklan</b> juga nyala, Putus Internet jalan lewat DNS jadi app yang pake IP langsung masih bisa lolos dikit. Mau total? Matiin mod iklan.</div>
      )}

      {!isGlobal && (
        <>
          <div className="sec"><h2>Pilih app</h2><span className="c">{apps.length} APP</span></div>
          <div className="search"><Icon name="Search" /><input placeholder="Cari app..." value={q} onChange={e => setQ(e.target.value)} /></div>
          <div className="list" style={{ marginTop: 10 }}>
            {sorted.map(a => <AppPickRow key={a.pkg} app={a} on={selected.has(a.pkg)} onToggle={() => toggleApp(a.pkg)} />)}
            {!apps.length && <div className="empty">Lagi ngambil daftar app...</div>}
          </div>
        </>
      )}
    </SubScreen>
  );
}

function PinSetting() {
  const pin = useStore(s => s.config.global.lock_pin) || '1234';
  return (
    <>
      <div className="sec"><h2>PIN ModKit</h2><span className="c">DEFAULT 1234</span></div>
      <div className="search">
        <Icon name="KeyRound" />
        <input inputMode="numeric" maxLength={8} value={pin}
          onChange={e => { const v = e.target.value.replace(/\D/g, '').slice(0, 8); setGlobal('lock_pin', v.length >= 4 ? v : '1234'); }} />
      </div>
      <div style={{ color: 'var(--dim)', fontSize: 12, marginTop: 6 }}>4 sampai 8 angka. Kalo kurang dari 4, balik ke 1234.</div>
    </>
  );
}

// ---------------------------------------------------------------- apps

function AppsTab({ onOpenApp }) {
  const apps = useStore(s => s.apps);
  const config = useStore(s => s.config);
  const [q, setQ] = useState('');
  const [only, setOnly] = useState(false);
  let list = useAppSearch(apps, q);
  if (only) list = list.filter(a => config.apps[a.pkg]);
  const modCount = pkg => Object.keys(config.apps[pkg] || {}).filter(k => MOD_BY_ID[k]).length;

  return (
    <>
      <div className="search"><Icon name="Search" /><input placeholder="Cari app yang mau dioprek..." value={q} onChange={e => setQ(e.target.value)} /></div>
      <div className="chips" style={{ marginTop: 12 }}>
        <button className={'chip' + (!only ? ' act' : '')} onClick={() => { sfx.pop(); setOnly(false); }}>Semua · {apps.length}</button>
        <button className={'chip' + (only ? ' act' : '')} onClick={() => { sfx.pop(); setOnly(true); }}>
          <Icon name="Wrench" size={14} />Dimodif · {Object.keys(config.apps).length}
        </button>
      </div>
      <div className="list" style={{ marginTop: 14 }}>
        {list.map(a => {
          const n = modCount(a.pkg);
          return (
            <button key={a.pkg} className="app" onClick={() => { sfx.tap(); onOpenApp(a.pkg); }}>
              <img src={a.icon} alt="" />
              <div className="body"><div className="name">{a.label}</div><div className="pkg">{a.pkg}</div></div>
              {n > 0 && <span className="badge">{n} MOD</span>}
              <Icon name="ChevronRight" size={18} style={{ color: 'var(--dim)' }} />
            </button>
          );
        })}
        {!list.length && (
          <div className="empty"><Icon name="AppWindow" size={40} /><div>{only ? 'Belum ada app yang dimodif' : apps.length ? 'Ga ketemu' : 'Lagi ngambil daftar app...'}</div></div>
        )}
      </div>
    </>
  );
}

function AppDetail({ pkg, onBack, onOpenNotif }) {
  const apps = useStore(s => s.apps);
  const config = useStore(s => s.config);
  const app = apps.find(a => a.pkg === pkg) || { pkg, label: pkg, icon: '' };
  const mods = config.apps[pkg] || {};
  const [usage, setUsage] = useState(0);
  const perApp = MODS.filter(m => m.scope === 'app');
  const n = Object.keys(mods).filter(k => MOD_BY_ID[k]).length;

  useEffect(() => {
    bridge.getUsage().then(r => {
      try { const o = JSON.parse(r.json); setUsage(o.apps?.[pkg] || 0); } catch { /* ignore */ }
    }).catch(() => {});
  }, [pkg]);

  const toggle = async m => {
    if (mods[m.id] !== undefined) { setAppMod(pkg, m.id, false); sfx.off(); return; }
    if (!(await ensurePerms(m))) return;
    setAppMod(pkg, m.id, m.type ? modDefault(m.id) : true);
    sfx.on();
  };

  const mins = Math.round(usage / 60000);
  return (
    <SubScreen title={app.label} onBack={onBack}>
      <div className="apphero">
        {app.icon && <img src={app.icon} alt="" />}
        <div style={{ flex: 1, minWidth: 0 }}>
          <div className="n">{app.label}</div>
          <div className="p">{pkg}</div>
          <div className="mono" style={{ fontSize: 11.5, marginTop: 6, color: 'var(--muted)' }}>
            <span style={{ color: 'var(--lime)' }}>{n} mod</span> · dipake {mins >= 60 ? `${Math.floor(mins / 60)}j ${mins % 60}m` : `${mins}m`} hari ini
          </div>
        </div>
      </div>
      <div className="row" style={{ marginTop: 10 }}>
        <button className="btn" style={{ flex: 1 }} onClick={() => { sfx.success(); bridge.launchApp({ pkg }).catch(() => toast('App ga bisa dibuka', 'error')); }}>
          <Icon name="Play" size={18} />Buka & Tes
        </button>
        {n > 0 && (
          <button className="btn ghost" onClick={() => { sfx.off(); Object.keys(mods).forEach(k => setAppMod(pkg, k, false)); }}>
            <Icon name="Trash2" size={18} />Reset
          </button>
        )}
      </div>

      {CATS.map(c => {
        const ms = perApp.filter(m => m.cat === c.id);
        if (!ms.length) return null;
        return (
          <div key={c.id}>
            <div className="sec"><span style={{ color: c.color }}><Icon name={c.icon} size={18} /></span><h2>{c.name}</h2></div>
            <div className="list">
              {ms.map(m => {
                const on = mods[m.id] !== undefined;
                return (
                  <div key={m.id} className={'modrow' + (on ? ' on' : '')} style={{ '--accent': c.color }}>
                    <button className="top" style={{ width: '100%', textAlign: 'left' }} onClick={() => toggle(m)}>
                      <div className="ico" style={on ? { background: c.color, color: '#0A0D0C', borderColor: 'transparent' } : null}><Icon name={m.icon} /></div>
                      <div style={{ flex: 1, minWidth: 0 }}>
                        <div style={{ fontWeight: 700, fontSize: 14.5 }}>{m.name}</div>
                        <div style={{ color: 'var(--muted)', fontSize: 12, marginTop: 2 }}>{m.desc}</div>
                      </div>
                      <Toggle on={on} />
                    </button>
                    {on && m.type && (
                      <div className="ctl"><ModValue mod={m} value={mods[m.id]} onChange={v => setAppMod(pkg, m.id, v)} /></div>
                    )}
                    {on && m.id === 'notif_log' && (
                      <button className="btn ghost sm" style={{ marginTop: 10 }} onClick={() => { sfx.tap(); onOpenNotif(pkg); }}>
                        <Icon name="History" size={15} />Lihat riwayat
                      </button>
                    )}
                    {on && m.id === 'app_lock' && <div style={{ color: 'var(--dim)', fontSize: 12, marginTop: 8 }}>PIN diatur di tab Izin. Default 1234.</div>}
                  </div>
                );
              })}
            </div>
          </div>
        );
      })}
    </SubScreen>
  );
}

// ---------------------------------------------------------------- notif log

function NotifLog({ pkg, onBack }) {
  const apps = useStore(s => s.apps);
  const [items, setItems] = useState(null);
  const load = useCallback(() => {
    bridge.getNotifLog().then(r => {
      try { let a = JSON.parse(r.json); if (pkg) a = a.filter(x => x.pkg === pkg); setItems(a); } catch { setItems([]); }
    }).catch(() => setItems([]));
  }, [pkg]);
  useEffect(() => { load(); const t = setInterval(load, 3000); return () => clearInterval(t); }, [load]);
  const byPkg = Object.fromEntries(apps.map(a => [a.pkg, a]));
  return (
    <SubScreen title="Riwayat Notif" onBack={onBack}
      right={<button className="iconbtn" onClick={() => { sfx.off(); bridge.clearNotifLog(); setItems([]); }}><Icon name="Trash2" /></button>}>
      <div className="list" style={{ marginTop: 12 }}>
        {items?.map((n, i) => (
          <div key={i} className="app" style={{ alignItems: 'flex-start', WebkitUserSelect: 'text', userSelect: 'text' }}>
            {byPkg[n.pkg]?.icon ? <img src={byPkg[n.pkg].icon} alt="" style={{ width: 36, height: 36 }} /> : <div className="ico"><Icon name="Bell" /></div>}
            <div className="body">
              <div style={{ display: 'flex', gap: 8 }}>
                <div className="name" style={{ flex: 1, minWidth: 0, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{n.title || byPkg[n.pkg]?.label || n.pkg}</div>
                <span className="mono" style={{ fontSize: 11, color: 'var(--dim)' }}>{timeAgo(n.t)}</span>
              </div>
              <div style={{ color: 'var(--muted)', fontSize: 13, marginTop: 3, lineHeight: 1.4, wordBreak: 'break-word' }}>{n.text}</div>
            </div>
          </div>
        ))}
        {items && !items.length && (
          <div className="empty"><Icon name="History" size={40} /><div>Belum ada notif kesimpen.<br />Nyalain <b>Simpan Notif</b> di app yang kamu mau.</div></div>
        )}
      </div>
    </SubScreen>
  );
}

// ---------------------------------------------------------------- ads tab

function AdsTab({ onOpenMod }) {
  const status = useStore(s => s.status);
  const config = useStore(s => s.config);
  const [log, setLog] = useState([]);
  const [dl, setDl] = useState(false);

  useEffect(() => {
    const load = () => {
      refreshStatus();
      bridge.getBlockedLog().then(r => { try { setLog(JSON.parse(r.json)); } catch { /* ignore */ } }).catch(() => {});
    };
    load();
    const t = setInterval(load, 2500);
    return () => clearInterval(t);
  }, []);

  const running = !!status?.vpnRunning;
  const fwCount = Object.values(config.apps).filter(a => a.firewall).length;
  const toggle = async id => {
    const m = MOD_BY_ID[id];
    if (config.global[id]) { setGlobal(id, false); sfx.off(); return; }
    if (!(await ensurePerms(m))) return;
    setGlobal(id, m.type ? modDefault(id) : true);
    sfx.on();
  };
  const update = async () => {
    setDl(true); sfx.tap();
    try { const r = await bridge.downloadHosts(); sfx.success(); toast(`${r.count.toLocaleString('id-ID')} domain iklan masuk daftar`, 'ok'); refreshStatus(); }
    catch (e) { sfx.error(); toast('Gagal download, cek internet', 'error'); }
    setDl(false);
  };

  const Row = ({ id }) => {
    const m = MOD_BY_ID[id];
    const on = !!config.global[id];
    return (
      <button className={'card' + (on ? ' on' : '')} style={{ '--accent': '#3BE7FF' }} onClick={() => toggle(id)}>
        <div className="ico"><Icon name={m.icon} /></div>
        <div className="body">
          <div className="name">{m.name}</div><div className="desc">{m.desc}</div>
          {on && m.type === 'select' && <div className="ctl"><Seg options={m.options} value={config.global[id]} onChange={v => { sfx.tap(); setGlobal(id, v); }} /></div>}
        </div>
        <Toggle on={on} />
      </button>
    );
  };

  return (
    <>
      <div className={'shield' + (running ? ' on' : '')}>
        <div className="ring">
          <motion.div animate={running ? { scale: [1, 1.06, 1] } : { scale: 1 }} transition={{ repeat: Infinity, duration: 2.2 }}
            style={{ width: 76, height: 76, borderRadius: 24, display: 'grid', placeItems: 'center',
              background: running ? 'var(--lime)' : 'var(--s3)', color: running ? '#0A0D0C' : 'var(--dim)',
              boxShadow: running ? '0 8px 30px rgba(182,255,59,.4)' : 'none' }}>
            <Icon name={running ? 'ShieldCheck' : 'Shield'} size={38} />
          </motion.div>
        </div>
        <div className="big" style={{ color: running ? 'var(--text)' : 'var(--dim)' }}>{(status?.blocked || 0).toLocaleString('id-ID')}</div>
        <div className="lbl">{running ? `iklan & pelacak diblok • mode ${status?.vpnMode === 'hard' ? 'firewall' : 'DNS'}` : 'perisai mati'}</div>
      </div>

      <div className="sec"><h2>Blokir</h2></div>
      <div className="list">
        <Row id="adblock" /><Row id="trackers" /><Row id="family" /><Row id="dns" /><Row id="reward_chill" />
        <button className={'card' + (config.global.custom_block ? ' on' : '')} style={{ '--accent': '#3BE7FF' }} onClick={() => { sfx.tap(); onOpenMod('custom_block'); }}>
          <div className="ico"><Icon name="Ban" /></div>
          <div className="body"><div className="name">Blokir Situs Kustom</div><div className="desc">Tulis sendiri domain yang mau diblok</div></div>
          <Icon name="ChevronRight" size={18} style={{ color: 'var(--dim)' }} />
        </button>
        <button className={'card' + (fwCount ? ' on' : '')} style={{ '--accent': '#3BE7FF' }} onClick={() => { sfx.tap(); onOpenMod('firewall'); }}>
          <div className="ico"><Icon name="WifiOff" /></div>
          <div className="body"><div className="name">Putus Internet per App</div><div className="desc">{fwCount ? `${fwCount} app dikurung offline` : 'Pilih app yang ga boleh online'}</div></div>
          <Icon name="ChevronRight" size={18} style={{ color: 'var(--dim)' }} />
        </button>
        <button className="card" style={{ '--accent': '#3BE7FF' }} onClick={() => { sfx.tap(); onOpenMod('skip_ads'); }}>
          <div className="ico"><Icon name="FastForward" /></div>
          <div className="body"><div className="name">Skip Iklan Otomatis</div><div className="desc">Pilih app yang tombol Skip-nya mau dipencetin</div></div>
          <Icon name="ChevronRight" size={18} style={{ color: 'var(--dim)' }} />
        </button>
      </div>

      <div className="sec"><h2>Daftar iklan</h2></div>
      <div className="modrow">
        <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
          <div style={{ flex: 1 }}>
            <div className="mono" style={{ fontSize: 20, fontWeight: 700 }}>
              {((status?.hostsCount || 0) + (status?.builtinCount || 0)).toLocaleString('id-ID')}
            </div>
            <div style={{ color: 'var(--muted)', fontSize: 12 }}>{status?.hostsCount ? 'domain (bawaan + StevenBlack)' : 'domain bawaan · update biar makin sakti'}</div>
          </div>
          <button className="btn sm" disabled={dl} onClick={update}>
            <motion.span animate={dl ? { rotate: 360 } : { rotate: 0 }} transition={dl ? { repeat: Infinity, duration: 1, ease: 'linear' } : {}} style={{ display: 'flex' }}>
              <Icon name={dl ? 'RefreshCw' : 'Download'} size={16} />
            </motion.span>{dl ? 'Download...' : 'Update'}
          </button>
        </div>
      </div>

      <div className="sec"><h2>Barusan diblok</h2><span className="c">LIVE</span></div>
      <div className="box log">
        {log.slice(0, 40).map((s, i) => {
          const [k, d, t] = s.split('|');
          return (
            <div className="li" key={i}>
              <span className={'k' + (k === 'T' ? ' t' : '')}>{k === 'T' ? 'TRACK' : k === 'C' ? 'KUSTOM' : 'IKLAN'}</span>
              <span className="d">{d}</span><span className="tm">{timeAgo(Number(t))}</span>
            </div>
          );
        })}
        {!log.length && <div className="empty" style={{ padding: 24 }}>{running ? 'Belum ada, buka game yang banyak iklannya' : 'Nyalain Blokir Iklan dulu'}</div>}
      </div>
      <div className="note" style={{ marginTop: 12 }}>
        <b>Jujur aja:</b> iklan YouTube & beberapa app yang servernya nyatu sama konten ga bisa diblok lewat DNS, pake <b>Skip Iklan Otomatis</b> aja.
        Iklan berhadiah yang diblok = hadiahnya ga keluar, makanya ada <b>Iklan Hadiah Santai</b>. Kalo ada app error, matiin dulu Blokir Iklan.
      </div>
    </>
  );
}

// ---------------------------------------------------------------- setup tab

function SetupTab() {
  const status = useStore(s => s.status);
  const config = useStore(s => s.config);
  const [snd, setSnd] = useState(!audio.settings.muted);
  const [vib, setVib] = useState(haptics.isEnabled());
  useEffect(() => { refreshStatus(); const t = setInterval(refreshStatus, 2500); return () => clearInterval(t); }, []);
  const okCount = status ? Object.keys(PERMS).filter(k => status[PERM_KEY[k]]).length : 0;

  return (
    <>
      <div className="hero">
        <div className="kicker">// SETUP</div>
        <h1>{okCount}/{Object.keys(PERMS).length} izin aktif</h1>
        <p>Izinin sekali aja. ModKit jalan di HP kamu sendiri, ga ada data yang dikirim keluar.</p>
        <div style={{ height: 6, borderRadius: 9, background: 'rgba(0,0,0,.35)', marginTop: 14, overflow: 'hidden' }}>
          <motion.div animate={{ width: `${(okCount / 6) * 100}%` }} style={{ height: '100%', background: 'var(--lime)', borderRadius: 9 }} />
        </div>
      </div>
      <div className="sec"><h2>Izin</h2></div>
      <div className="list">{Object.keys(PERMS).map(k => <PermRow key={k} id={k} status={status} />)}</div>
      {status && !status.accessibility && <RestrictedNote />}
      <div className="perm" style={{ marginTop: 8 }}>
        <div className="ico"><Icon name="Battery" /></div>
        <div style={{ flex: 1 }}><div style={{ fontWeight: 700, fontSize: 14.5 }}>Hemat Baterai</div>
          <div style={{ color: 'var(--muted)', fontSize: 12, marginTop: 2 }}>Set ModKit ke "Tidak dibatasi" biar ga dimatiin sistem</div></div>
        <button className="btn ghost sm" onClick={() => { sfx.tap(); bridge.openPermission({ name: 'battery' }); }}>Buka</button>
      </div>

      <PinSetting />

      <div className="sec"><h2>Posisi HUD</h2></div>
      <Seg options={[{ v: 'left', l: 'Kiri atas' }, { v: 'right', l: 'Kanan atas' }]} value={config.global.hud_pos || 'left'}
        onChange={v => { sfx.tap(); setGlobal('hud_pos', v); }} />

      <div className="sec"><h2>Aplikasi ini</h2></div>
      <div className="list">
        <button className="card" onClick={() => { const m = !snd; setSnd(m); audio.set({ muted: !m }); if (m) sfx.on(); }}>
          <div className="ico"><Icon name="Volume2" /></div><div className="body"><div className="name">Efek suara</div></div><Toggle on={snd} />
        </button>
        <button className="card" onClick={() => { const v = !vib; setVib(v); haptics.setEnabled(v); sfx.tap(); }}>
          <div className="ico"><Icon name="Smartphone" /></div><div className="body"><div className="name">Getar</div></div><Toggle on={vib} />
        </button>
        <button className="card" onClick={() => { sfx.tap(); loadApps(); toast('Daftar app di-refresh'); }}>
          <div className="ico"><Icon name="RefreshCw" /></div><div className="body"><div className="name">Refresh daftar app</div></div>
        </button>
      </div>
      <div className="note" style={{ marginTop: 14 }}>
        <b>ModKit v1</b> · tanpa root. Mod nempel dari luar app (overlay, aksesibilitas, VPN lokal), jadi app aslinya ga diubah dan aman diupdate.
        Android 16 di tablet / HP lipat kadang nolak rotasi paksa.
      </div>
    </>
  );
}

// ---------------------------------------------------------------- shell

function Onboarding({ onDone }) {
  return (
    <motion.div className="onb" exit={{ opacity: 0, scale: 1.04 }} transition={{ duration: 0.35 }}>
      <motion.div initial={{ scale: 0.4, rotate: -30, opacity: 0 }} animate={{ scale: 1, rotate: 0, opacity: 1 }}
        transition={{ type: 'spring', damping: 12, stiffness: 120 }}>
        <LogoMark size={96} />
      </motion.div>
      <motion.h1 initial={{ y: 20, opacity: 0 }} animate={{ y: 0, opacity: 1 }} transition={{ delay: 0.2 }}>Mod<b>Kit</b></motion.h1>
      <motion.p initial={{ y: 20, opacity: 0 }} animate={{ y: 0, opacity: 1 }} transition={{ delay: 0.3 }}>
        {MODS.length} mod buat ngoprek app lain di HP kamu. Ga perlu root, ga ngubah file app.
      </motion.p>
      <motion.div className="feat" initial={{ y: 20, opacity: 0 }} animate={{ y: 0, opacity: 1 }} transition={{ delay: 0.4 }}>
        <div><Icon name="RotateCw" />Rotasi paksa</div>
        <div><Icon name="ShieldBan" />Blokir iklan</div>
        <div><Icon name="WifiOff" />Putus internet</div>
        <div><Icon name="LockKeyhole" />Kunci app</div>
        <div><Icon name="Crosshair" />Crosshair</div>
        <div><Icon name="Gift" />Iklan santai</div>
      </motion.div>
      <motion.button className="btn" style={{ width: '100%', maxWidth: 360, height: 56, fontSize: 17 }}
        initial={{ y: 20, opacity: 0 }} animate={{ y: 0, opacity: 1 }} transition={{ delay: 0.5 }}
        onClick={() => { sfx.intro(); onDone(); }}>
        Gas mulai <Icon name="ChevronRight" />
      </motion.button>
    </motion.div>
  );
}

const TABS = [
  { id: 'mod', label: 'Mod', icon: 'Wrench' },
  { id: 'app', label: 'App', icon: 'AppWindow' },
  { id: 'iklan', label: 'Iklan', icon: 'ShieldBan' },
  { id: 'izin', label: 'Izin', icon: 'Accessibility' }
];

export default function App() {
  const status = useStore(s => s.status);
  const toastState = useStore(s => s.toast);
  const [tab, setTab] = useState(() => storage.get('onboarded', false) ? 'mod' : 'izin');
  const [onb, setOnb] = useState(() => !storage.get('onboarded', false));
  const [stack, setStack] = useState([]);
  const [shownToast, setShownToast] = useState(null);

  useEffect(() => {
    native.toast = m => toast(m.includes('again') ? 'Pencet back sekali lagi buat keluar' : m);
    native.onResume(() => { refreshStatus(); });
    native.hideSplash();
  }, []);

  useEffect(() => {
    if (!toastState) return;
    setShownToast(toastState);
    const t = setTimeout(() => setShownToast(s => (s?.id === toastState.id ? null : s)), 2600);
    return () => clearTimeout(t);
  }, [toastState]);

  useEffect(() => {
    if (tab === 'mod') return;
    return native.onBack(() => { setTab('mod'); return true; });
  }, [tab]);

  const push = s => setStack(st => [...st, s]);
  const pop = useCallback(() => { sfx.pop(); setStack(st => st.slice(0, -1)); }, []);
  const goTab = t => { if (t !== tab) { sfx.pop(); setTab(t); } };
  const missing = status && !status.accessibility;
  const engineOn = !!status?.engine || (!isNative && status?.accessibility);

  return (
    <>
      <div className="grid-bg" />
      <header className="hdr">
        <div className="brand"><div className="logo"><LogoMark size={34} /></div><div className="wordmark">Mod<b>Kit</b></div></div>
        <span className={'pill ' + (engineOn ? 'on' : 'off')}><span className="dot" />{engineOn ? 'ENGINE ON' : 'ENGINE OFF'}</span>
      </header>

      <AnimatePresence mode="wait">
        <motion.main key={tab} className="page" initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -6 }}
          transition={{ duration: 0.18 }}>
          {tab === 'mod' && <ModsTab onOpenMod={id => push({ t: 'mod', id })} goTab={goTab} />}
          {tab === 'app' && <AppsTab onOpenApp={pkg => push({ t: 'app', pkg })} />}
          {tab === 'iklan' && <AdsTab onOpenMod={id => push({ t: 'mod', id })} />}
          {tab === 'izin' && <SetupTab />}
        </motion.main>
      </AnimatePresence>

      <nav className="tabs">
        {TABS.map(t => (
          <button key={t.id} className={'tab' + (tab === t.id ? ' act' : '')} onClick={() => goTab(t.id)}>
            {tab === t.id && <motion.span layoutId="tabbg" className="bgp" transition={{ type: 'spring', damping: 26, stiffness: 340 }} />}
            <Icon name={t.icon} size={21} />{t.label}
            {t.id === 'izin' && missing && tab !== 'izin' && <span className="tdot" />}
          </button>
        ))}
      </nav>

      <AnimatePresence>
        {stack.map((s, i) => {
          const key = s.t + (s.id || s.pkg || '') + i;
          if (s.t === 'mod') return <ModDetail key={key} id={s.id} onBack={pop} onOpenNotif={pkg => push({ t: 'notif', pkg })} />;
          if (s.t === 'app') return <AppDetail key={key} pkg={s.pkg} onBack={pop} onOpenNotif={pkg => push({ t: 'notif', pkg })} />;
          if (s.t === 'notif') return <NotifLog key={key} pkg={s.pkg} onBack={pop} />;
          return null;
        })}
      </AnimatePresence>

      <PermSheet />

      <AnimatePresence>
        {shownToast && (
          <motion.div key={shownToast.id} className={'toast ' + shownToast.kind} initial={{ y: 30, opacity: 0 }} animate={{ y: 0, opacity: 1 }} exit={{ y: 20, opacity: 0 }}>
            {shownToast.msg}
          </motion.div>
        )}
      </AnimatePresence>

      <AnimatePresence>{onb && <Onboarding onDone={() => { storage.set('onboarded', true); setOnb(false); setTab('izin'); }} />}</AnimatePresence>
    </>
  );
}
