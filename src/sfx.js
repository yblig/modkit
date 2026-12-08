import { audio } from './lib/audio.js';
import { haptics } from './lib/haptics.js';

let ready = false;
export async function loadSfx() {
  try {
    await audio.load({
      tap: 'audio/tap.mp3', on: 'audio/on.mp3', off: 'audio/off.mp3', success: 'audio/success.mp3',
      error: 'audio/error.mp3', pop: 'audio/pop.mp3', intro: 'audio/intro.mp3'
    });
    ready = true;
  } catch { /* ignore */ }
}

export const sfx = {
  tap() { if (ready) audio.play('tap', { volume: 0.5, rate: 0.95 + Math.random() * 0.1 }); haptics.tap(); },
  pop() { if (ready) audio.play('pop', { volume: 0.5 }); haptics.tap(); },
  on() { if (ready) audio.play('on', { volume: 0.7 }); haptics.light(); },
  off() { if (ready) audio.play('off', { volume: 0.6 }); haptics.light(); },
  success() { if (ready) audio.play('success', { volume: 0.6 }); haptics.success(); },
  error() { if (ready) audio.play('error', { volume: 0.55 }); haptics.error(); },
  intro() { if (ready) audio.play('intro', { volume: 0.6 }); haptics.medium(); }
};
