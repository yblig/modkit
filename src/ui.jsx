import React, { useEffect } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import {
  Smartphone, RectangleHorizontal, FlipHorizontal2, RefreshCcw, Rotate3d, RotateCw, SunMedium, Sun, Timer, Moon, Eye,
  ShieldBan, EyeOff, ShieldCheck, Zap, Ban, WifiOff, FastForward, CircleX, Gift, Volume2, VolumeX, BellOff, PhoneOff,
  MessageSquareOff, History, Undo2, PanelLeft, Hand, Camera, Volume1, Crosshair, MousePointerClick, Trash2, CircleSlash,
  Hourglass, LockKeyhole, Coffee, Clock, Activity, TimerReset, Gamepad2, Gauge, Accessibility, Layers, SlidersHorizontal,
  Bell, ChevronRight, ChevronLeft, Search, Check, TriangleAlert, Play, Download, RefreshCw, Wrench, LayoutGrid,
  AppWindow, Shield, Info, X, KeyRound, Battery, Sparkles, Cpu
} from 'lucide-react';
import { native } from './lib/native.js';

const ICONS = {
  Smartphone, RectangleHorizontal, FlipHorizontal2, RefreshCcw, Rotate3d, RotateCw, SunMedium, Sun, Timer, Moon, Eye,
  ShieldBan, EyeOff, ShieldCheck, Zap, Ban, WifiOff, FastForward, CircleX, Gift, Volume2, VolumeX, BellOff, PhoneOff,
  MessageSquareOff, History, Undo2, PanelLeft, Hand, Camera, Volume1, Crosshair, MousePointerClick, Trash2, CircleSlash,
  Hourglass, LockKeyhole, Coffee, Clock, Activity, TimerReset, Gamepad2, Gauge, Accessibility, Layers, SlidersHorizontal,
  Bell, ChevronRight, ChevronLeft, Search, Check, TriangleAlert, Play, Download, RefreshCw, Wrench, LayoutGrid,
  AppWindow, Shield, Info, X, KeyRound, Battery, Sparkles, Cpu
};

export function Icon({ name, size = 20, ...rest }) {
  const C = ICONS[name] || Sparkles;
  return <C size={size} strokeWidth={2.2} {...rest} />;
}

export function Toggle({ on }) {
  return <span className={'tg' + (on ? ' on' : '')} role="switch" aria-checked={!!on} />;
}

export function Seg({ options, value, onChange }) {
  return (
    <div className="seg">
      {options.map(o => (
        <button key={String(o.v)} className={String(value) === String(o.v) ? 'act' : ''} onClick={e => { e.stopPropagation(); onChange(o.v); }}>
          {o.l}
        </button>
      ))}
    </div>
  );
}

export function Range({ min, max, step, value, unit, onChange }) {
  const p = ((value - min) / (max - min)) * 100;
  return (
    <div className="range" onClick={e => e.stopPropagation()}>
      <input type="range" min={min} max={max} step={step} value={value} style={{ '--p': p + '%' }}
        onChange={e => onChange(Number(e.target.value))} />
      <span className="v">{value}{unit === '%' ? '%' : ' ' + unit}</span>
    </div>
  );
}

/** Value editor for a mod with type slider / select / text. */
export function ModValue({ mod, value, onChange }) {
  if (mod.type === 'slider') return <Range {...mod} value={Number(value) || mod.def} onChange={onChange} />;
  if (mod.type === 'select') return <Seg options={mod.options} value={value} onChange={onChange} />;
  if (mod.type === 'text') {
    return (
      <textarea className="txt" rows={2} value={typeof value === 'string' ? value : ''} placeholder={mod.placeholder}
        onClick={e => e.stopPropagation()} onChange={e => onChange(e.target.value)} />
    );
  }
  return null;
}

export function Sheet({ open, onClose, children }) {
  useEffect(() => {
    if (!open) return;
    return native.onBack(() => { onClose(); return true; });
  }, [open, onClose]);
  return (
    <AnimatePresence>
      {open && (
        <>
          <motion.div className="scrim" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} onClick={onClose} />
          <motion.div className="sheet" initial={{ y: '100%' }} animate={{ y: 0 }} exit={{ y: '100%' }}
            transition={{ type: 'spring', damping: 30, stiffness: 320 }}>
            <div className="grab" />
            {children}
          </motion.div>
        </>
      )}
    </AnimatePresence>
  );
}

export function SubScreen({ title, onBack, right, children }) {
  useEffect(() => native.onBack(() => { onBack(); return true; }), [onBack]);
  return (
    <motion.div className="sub" initial={{ x: '100%' }} animate={{ x: 0 }} exit={{ x: '100%' }}
      transition={{ type: 'spring', damping: 32, stiffness: 300 }}>
      <div className="subhdr">
        <button className="iconbtn" onClick={onBack} aria-label="Kembali"><Icon name="ChevronLeft" size={26} /></button>
        <h3>{title}</h3>
        {right}
      </div>
      <div className="page" style={{ paddingBottom: 'calc(var(--bot) + 30px)' }}>{children}</div>
    </motion.div>
  );
}

export function LogoMark({ size = 34 }) {
  return (
    <svg width={size} height={size} viewBox="0 0 64 64">
      <defs>
        <linearGradient id="lg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stopColor="#D4FF7A" /><stop offset="1" stopColor="#8FE01C" /></linearGradient>
      </defs>
      <rect width="64" height="64" rx="18" fill="url(#lg)" />
      <path d="M17 44V20l15 14 15-14v24" fill="none" stroke="#0A0D0C" strokeWidth="6" strokeLinecap="round" strokeLinejoin="round" />
      <circle cx="32" cy="50" r="3.5" fill="#0A0D0C" />
    </svg>
  );
}

export function timeAgo(t) {
  const s = Math.max(0, Math.floor((Date.now() - t) / 1000));
  if (s < 60) return s + 'd';
  if (s < 3600) return Math.floor(s / 60) + 'm';
  if (s < 86400) return Math.floor(s / 3600) + 'j';
  return Math.floor(s / 86400) + 'h';
}
