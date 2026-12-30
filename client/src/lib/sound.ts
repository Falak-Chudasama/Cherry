/**
 * Cherry UI Sound Effects (SFX) Subsystem
 *
 * Balanced Acoustic Micro-interactions.
 * Hits the sweet spot between crisp tactile feedback and warm organic body.
 * Neither harsh/high-pitched nor muddy/low-pitched.
 */

export type SoundCategory = 'scroll' | 'nav' | 'enter' | 'back' | 'failed' | 'notification';

const SFX_FILES: Record<SoundCategory, string> = {
  scroll: '/sfx/scroll.wav',
  nav: '/sfx/nav.wav',
  enter: '/sfx/enter.wav',
  back: '/sfx/back.wav',
  failed: '/sfx/failed.wav',
  notification: '/sfx/notification.wav',
};

const VOLUMES: Record<SoundCategory, number> = {
  scroll: 0.14,
  nav: 0.18,
  enter: 0.22,
  back: 0.18,
  failed: 0.24,
  notification: 0.28,
};

const STORAGE_KEY_MUTED = 'cherry_sound_muted';
const SFX_TEMPORARILY_DISABLED = false;

const audioCache: Partial<Record<SoundCategory, HTMLAudioElement>> = {};
let lastScrollTime = 0;
const SCROLL_THROTTLE_MS = 100;

let audioCtx: AudioContext | null = null;

function getAudioContext(): AudioContext | null {
  if (typeof window === 'undefined') return null;
  try {
    const AudioContextClass = window.AudioContext || (window as any).webkitAudioContext;
    if (!AudioContextClass) return null;
    if (!audioCtx) {
      audioCtx = new AudioContextClass();
    }
    if (audioCtx.state === 'suspended') {
      audioCtx.resume().catch(() => {});
    }
    return audioCtx;
  } catch {
    return null;
  }
}

/**
 * Helper: play a crisp, pure, bell-like partial tone (sine + soft harmonic shimmer).
 */
function strikeBell(
  ctx: AudioContext,
  freq: number,
  startAt: number,
  amp: number,
  decaySec: number,
) {
  const osc1 = ctx.createOscillator();
  const g1 = ctx.createGain();
  osc1.type = 'sine';
  osc1.frequency.setValueAtTime(freq, startAt);
  g1.gain.setValueAtTime(0.0001, startAt);
  g1.gain.linearRampToValueAtTime(amp, startAt + 0.0025);
  g1.gain.exponentialRampToValueAtTime(0.0001, startAt + decaySec);
  osc1.connect(g1);
  g1.connect(ctx.destination);
  osc1.start(startAt);
  osc1.stop(startAt + decaySec + 0.02);

  const osc2 = ctx.createOscillator();
  const g2 = ctx.createGain();
  osc2.type = 'sine';
  osc2.frequency.setValueAtTime(freq * 2.0, startAt);
  g2.gain.setValueAtTime(0.0001, startAt);
  g2.gain.linearRampToValueAtTime(amp * 0.28, startAt + 0.002);
  g2.gain.exponentialRampToValueAtTime(0.0001, startAt + decaySec * 0.48);
  osc2.connect(g2);
  g2.connect(ctx.destination);
  osc2.start(startAt);
  osc2.stop(startAt + decaySec * 0.5 + 0.02);

  const osc3 = ctx.createOscillator();
  const g3 = ctx.createGain();
  osc3.type = 'sine';
  osc3.frequency.setValueAtTime(freq * 3.008, startAt);
  g3.gain.setValueAtTime(0.0001, startAt);
  g3.gain.linearRampToValueAtTime(amp * 0.12, startAt + 0.0015);
  g3.gain.exponentialRampToValueAtTime(0.0001, startAt + decaySec * 0.28);
  osc3.connect(g3);
  g3.connect(ctx.destination);
  osc3.start(startAt);
  osc3.stop(startAt + decaySec * 0.3 + 0.02);
}

/**
 * 1. Selection: whisper crisp glass detent (A6 micro tick)
 */
function synthScroll(ctx: AudioContext, vol: number) {
  strikeBell(ctx, 1760.0, ctx.currentTime, vol * 0.45, 0.035);
}

/**
 * 2. Page Navigation: airy soft bell step (C6 + G6 shimmer)
 */
function synthNav(ctx: AudioContext, vol: number) {
  const t = ctx.currentTime;
  strikeBell(ctx, 1046.5, t, vol * 0.48, 0.14);
  strikeBell(ctx, 1567.98, t + 0.015, vol * 0.22, 0.13);
}

/**
 * 3. Enter / Task Done: crisp iPhone-style crystal bell (E6 + whisper B6 bloom)
 */
function synthEnter(ctx: AudioContext, vol: number) {
  const t = ctx.currentTime;
  strikeBell(ctx, 1318.51, t, vol * 0.65, 0.48);
  strikeBell(ctx, 1975.53, t + 0.018, vol * 0.18, 0.36);
}

/**
 * 4. Back / Cancel: delicate descending glass tick (D6 -> A5)
 */
function synthBack(ctx: AudioContext, vol: number) {
  const t = ctx.currentTime;
  strikeBell(ctx, 1174.66, t, vol * 0.42, 0.10);
  strikeBell(ctx, 880.0, t + 0.028, vol * 0.48, 0.13);
}

/**
 * 5. Notification / Alert: delicate iPhone-style twin bell (B5 -> F#6)
 */
function synthNotification(ctx: AudioContext, vol: number) {
  const t = ctx.currentTime;
  strikeBell(ctx, 987.77, t, vol * 0.56, 0.38);
  strikeBell(ctx, 1479.98, t + 0.092, vol * 0.66, 0.56);
}

/**
 * 6. Failed: crisp muted crystalline double-tick (F#5 -> D5)
 */
function synthFailed(ctx: AudioContext, vol: number) {
  const t = ctx.currentTime;
  strikeBell(ctx, 739.99, t, vol * 0.50, 0.18);
  strikeBell(ctx, 587.33, t + 0.072, vol * 0.46, 0.24);
}

export function isSoundMuted(): boolean {
  if (typeof window === 'undefined') return false;
  try {
    return localStorage.getItem(STORAGE_KEY_MUTED) === 'true';
  } catch {
    return false;
  }
}

export function setSoundMuted(muted: boolean): void {
  if (typeof window === 'undefined') return;
  try {
    localStorage.setItem(STORAGE_KEY_MUTED, muted ? 'true' : 'false');
  } catch {
    // Ignore storage errors
  }
}

export function toggleSound(): boolean {
  const current = isSoundMuted();
  const next = !current;
  setSoundMuted(next);
  if (!next) {
    playNotification();
  }
  return next;
}

/**
 * Play a balanced, studio-grade UI sound effect.
 */
export function playSound(category: SoundCategory): void {
  if (SFX_TEMPORARILY_DISABLED) {
    return;
  }

  if (typeof window === 'undefined') {
    return;
  }

  if (isSoundMuted()) {
    return;
  }

  if (category === 'scroll') {
    const now = Date.now();
    if (now - lastScrollTime < SCROLL_THROTTLE_MS) {
      return;
    }
    lastScrollTime = now;
  }

  const vol = VOLUMES[category] ?? 0.25;

  const ctx = getAudioContext();
  if (ctx && ctx.state === 'running') {
    try {
      switch (category) {
        case 'scroll':
          synthScroll(ctx, vol);
          return;
        case 'nav':
          synthNav(ctx, vol);
          return;
        case 'enter':
          synthEnter(ctx, vol);
          return;
        case 'back':
          synthBack(ctx, vol);
          return;
        case 'notification':
          synthNotification(ctx, vol);
          return;
        case 'failed':
          synthFailed(ctx, vol);
          return;
      }
    } catch {
      // Fall through to audio element fallback
    }
  }

  try {
    let audio = audioCache[category];
    if (!audio) {
      audio = new Audio(SFX_FILES[category]);
      audio.preload = 'auto';
      audio.volume = vol;
      audioCache[category] = audio;
    } else {
      audio.currentTime = 0;
    }

    const promise = audio.play();
    if (promise && typeof promise.catch === 'function') {
      promise.catch(() => {});
    }
  } catch {
    // Fail silently
  }
}

export const playEnter = () => playSound('enter');
export const playBack = () => playSound('back');
export const playFailed = () => playSound('failed');
export const playNotification = () => playSound('notification');
export const playScroll = () => playSound('scroll');
export const playPageNav = () => playSound('nav');

export const sound = {
  play: (cat: SoundCategory) => playSound(cat),
  toggle: () => toggleSound(),
};

export type TemperamentSoundKind = 'high' | 'low' | 'psycho';

const TEMPERAMENT_SFX: Record<TemperamentSoundKind, string> = {
  high: '/sfx/high-temperament.mp3',
  low: '/sfx/low-temperament.mp3',
  psycho: '/sfx/psycho-temperament.mp3',
};

const temperamentAudioCache: Partial<Record<TemperamentSoundKind, HTMLAudioElement>> = {};

/**
 * Play profile temperament SFX (high, low, or psycho-transition).
 * Plays once per trigger regardless of micro-interaction SFX mute flag,
 * while still honoring explicit user audio mute ('m' key).
 */
export function playTemperamentSound(kind: TemperamentSoundKind): void {
  if (typeof window === 'undefined' || isSoundMuted()) {
    return;
  }
  try {
    let audio = temperamentAudioCache[kind];
    if (!audio) {
      audio = new Audio(TEMPERAMENT_SFX[kind]);
      audio.preload = 'auto';
      audio.volume = 1.0;
      temperamentAudioCache[kind] = audio;
    } else {
      audio.volume = 1.0;
      audio.pause();
      audio.currentTime = 0;
    }
    const promise = audio.play();
    if (promise && typeof promise.catch === 'function') {
      promise.catch(() => {});
    }
  } catch {
    // Fail silently if browser blocks autoplay prior to user gesture
  }
}
