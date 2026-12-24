import React, { useState, useEffect } from 'react';
import { Play, Pause, Square, Shield, Clock, Coffee, AlertCircle } from 'lucide-react';
import { playEnter, playBack, playNotification, playFailed } from '../../lib/sound';
import { useEcosystem } from '../../context/EcosystemContext';
import { useToast } from '../ui/ToastProvider';

export const LiveFocusTimer: React.FC = () => {
  const {
    isFocusActive,
    toggleFocus,
    focusState,
    completeFocusSession,
    toggleLemonDns,
    lemonAvailable,
  } = useEcosystem();
  const { push } = useToast();

  const phase = focusState?.phase || (isFocusActive ? 'focus' : 'idle');
  const [secondsRemaining, setSecondsRemaining] = useState<number>(60 * 60);
  const [isPaused, setIsPaused] = useState(false);
  const [dnsToggling, setDnsToggling] = useState(false);

  // Deterministic Clock Calculation from started_at timestamp
  const calculateSecondsRemaining = (): number => {
    if (phase === 'focus' && focusState?.started_at) {
      const plannedSec = (focusState.planned_minutes || 60) * 60;
      const elapsed = Math.floor(
        (Date.now() - new Date(focusState.started_at).getTime()) / 1000
      );
      return Math.max(0, plannedSec - elapsed);
    } else if (phase === 'break' && focusState?.break_started_at) {
      const breakSec = (focusState.break_minutes || 10) * 60;
      const elapsed = Math.floor(
        (Date.now() - new Date(focusState.break_started_at).getTime()) / 1000
      );
      return Math.max(0, breakSec - elapsed);
    }
    return 60 * 60;
  };

  useEffect(() => {
    setSecondsRemaining(calculateSecondsRemaining());

    let interval: any = null;
    if (phase === 'focus' || phase === 'break') {
      interval = setInterval(() => {
        const remaining = calculateSecondsRemaining();
        setSecondsRemaining(remaining);

        if (remaining <= 0) {
          if (phase === 'focus') {
            playNotification();
            push('info', '60m Focus block complete! Transitioning into 10m recovery break.');
            completeFocusSession();
          } else if (phase === 'break') {
            playNotification();
            push('success', '10m recovery break completed. Ready for the next focus block!');
          }
          clearInterval(interval);
        }
      }, 1000);
    } else {
      setSecondsRemaining(60 * 60);
      setIsPaused(false);
    }

    return () => clearInterval(interval);
  }, [phase, focusState?.started_at, focusState?.break_started_at]);

  const formatTime = (totalSeconds: number) => {
    const mins = Math.floor(totalSeconds / 60);
    const secs = totalSeconds % 60;
    return `${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`;
  };

  const maxSeconds = phase === 'break' ? 10 * 60 : 60 * 60;
  const pct = Math.min(100, Math.round(((maxSeconds - secondsRemaining) / maxSeconds) * 100));

  const handleStart = () => {
    playEnter();
    setIsPaused(false);
    toggleFocus();
  };

  const handleStop = () => {
    playBack();
    toggleFocus();
  };

  const handleManualDnsToggle = async () => {
    if (dnsToggling) return;
    setDnsToggling(true);
    playEnter();
    try {
      const success = await toggleLemonDns();
      if (success) {
        playNotification();
        push('success', 'Lemon DNS Shield toggled.');
      } else {
        playFailed();
        push('error', focusState?.error_message || 'Lemon DNS firewall offline / blackout.');
      }
    } finally {
      setDnsToggling(false);
    }
  };

  const dnsActive = focusState?.dns_protection_active;

  // When IDLE: Sleek single-row bar (no 200px hogging)
  if (phase === 'idle') {
    return (
      <div className="box-panel rounded-xl px-4 py-3 flex items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <Clock className="h-4 w-4 text-stone-400" />
          <span className="text-xs font-semibold text-stone-700 dark:text-stone-300">
            60m Focus Block
          </span>
          <span className="hidden sm:inline text-xs text-stone-400">
            · 10m break follows automatically
          </span>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={handleManualDnsToggle}
            disabled={dnsToggling}
            className={`flex items-center gap-1.5 text-xs font-semibold h-8 px-3 rounded-lg border transition-colors ${
              dnsActive
                ? 'bg-emerald-500/10 text-emerald-700 dark:text-emerald-300 border-emerald-500/30 hover:bg-emerald-500/15'
                : 'box-card text-stone-600 dark:text-stone-300 hover:border-stone-300 dark:hover:border-[#44443E]'
            }`}
            title="Toggle Lemon DNS Firewall"
          >
            <Shield className={`h-3.5 w-3.5 ${dnsActive ? 'text-emerald-500' : ''}`} />
            <span>Lemon Shield: {dnsActive ? 'ON' : 'OFF'}</span>
          </button>

          <button
            type="button"
            onClick={handleStart}
            className="btn-primary h-8 px-3"
          >
            <Play className="h-3 w-3 fill-current" />
            <span>Start 60m Focus</span>
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="box-panel rounded-xl p-4 sm:p-5 space-y-3.5">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2.5">
        <div className="flex items-center gap-2">
          {phase === 'break' ? (
            <Coffee className="h-4 w-4 text-emerald-500" />
          ) : (
            <Clock className="h-4 w-4 text-cherry-flesh" />
          )}
          <span className="text-xs font-semibold uppercase tracking-wider text-stone-700 dark:text-stone-300">
            {phase === 'break' ? 'Recovery Break (10m)' : 'Active Focus Block (60m)'}
          </span>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={handleManualDnsToggle}
            disabled={dnsToggling}
            className={`flex items-center gap-1.5 text-xs font-semibold h-7 px-2.5 rounded-md border transition-colors ${
              dnsActive
                ? 'bg-emerald-500/10 text-emerald-700 dark:text-emerald-300 border-emerald-500/30'
                : 'box-card text-stone-600 dark:text-stone-300'
            }`}
          >
            <Shield className="h-3 w-3" />
            <span>Lemon: {dnsActive ? 'ON' : 'OFF'}</span>
          </button>

          <span
            className={`text-[11px] font-mono font-semibold px-2 py-0.5 rounded-md uppercase border ${
              phase === 'focus'
                ? isPaused
                  ? 'bg-amber-500/10 text-amber-600 dark:text-amber-400 border-amber-500/25'
                  : 'bg-cherry-500/10 text-cherry-600 dark:text-cherry-300 border-cherry-500/25'
                : 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-400 border-emerald-500/25'
            }`}
          >
            {phase === 'focus' ? (isPaused ? 'PAUSED' : 'FOCUS ACTIVE') : 'BREAK ACTIVE'}
          </span>
        </div>
      </div>

      {(!lemonAvailable || focusState?.error_message) && (
        <div className="flex items-center gap-2 p-2 rounded-xl bg-amber-500/10 border border-amber-500/20 text-2xs text-amber-700 dark:text-amber-300">
          <AlertCircle className="h-3.5 w-3.5 shrink-0" />
          <span>{focusState?.error_message || 'Lemon DNS firewall offline / blackout.'}</span>
        </div>
      )}

      {/* Countdown and Action Buttons */}
      <div className="flex items-center justify-between gap-4">
        <div className="flex items-baseline gap-3">
          <span className="font-mono text-4xl sm:text-5xl font-extrabold tracking-tight text-stone-900 dark:text-stone-50">
            {formatTime(secondsRemaining)}
          </span>
          <span className="text-2xs font-medium text-stone-500">
            {phase === 'focus'
              ? `${pct}% completed`
              : `${pct}% rest elapsed`}
          </span>
        </div>

        <div className="flex items-center gap-2">
          {phase === 'focus' && (
            <button
              type="button"
              onClick={() => setIsPaused((prev) => !prev)}
              className="btn-secondary h-8 px-3"
            >
              {isPaused ? <Play className="h-3 w-3" /> : <Pause className="h-3 w-3" />}
              <span>{isPaused ? 'Resume' : 'Pause'}</span>
            </button>
          )}

          <button
            type="button"
            onClick={handleStop}
            className="flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-rose-500/15 text-rose-700 dark:text-rose-300 border border-rose-500/25 text-xs font-bold hover:bg-rose-500/25 transition"
          >
            <Square className="h-3 w-3 fill-current" />
            <span>{phase === 'break' ? 'End Break' : 'End Sprint'}</span>
          </button>
        </div>
      </div>

      {/* Progress Bar */}
      <div className="h-1.5 w-full rounded-full bg-stone-200 dark:bg-stone-800 overflow-hidden">
        <div
          className={`h-full rounded-full transition-all duration-1000 ${
            phase === 'break' ? 'bg-emerald-500' : 'bg-cherry-flesh'
          }`}
          style={{ width: `${pct}%` }}
        />
      </div>
    </div>
  );
};
