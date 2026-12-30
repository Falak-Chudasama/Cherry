import React from 'react';
import { X, TrendingUp, TrendingDown } from 'lucide-react';
import { useEcosystem } from '../../context/EcosystemContext';
import { useTheme } from '../ui/ThemeProvider';
import { normalizeTier } from '../../lib/tier';
import { TierName } from '../../types';

const TIER_COLORS: Record<TierName, string> = {
  Professional: '#FFE7AE',
  Hardened: '#FFAF5D',
  Violent: '#A662D4',
  Psycho: '#79788D',
};

// High-contrast ink colors for readability against light backgrounds
const TIER_TEXT_LIGHT: Record<TierName, string> = {
  Professional: '#D9A726',
  Hardened: '#F07F14',
  Violent: '#9333EA',
  Psycho: '#63627A',
};

function formatDelta(delta: number): string {
  const rounded = Math.round(delta * 100) / 100;
  return `${rounded > 0 ? '+' : ''}${rounded}`;
}

function getTierTransitionCopy(to: TierName, isPromotion: boolean): string {
  if (isPromotion) {
    if (to === 'Professional') return 'Promoted to Professional — stay sharp at the top.';
    if (to === 'Hardened') return 'Climbed to Hardened — momentum is building.';
    if (to === 'Violent') return 'Climbed to Violent — keep pushing back up.';
    return `Moved to ${to}.`;
  }
  if (to === 'Hardened') return 'Dropped to Hardened — tighten up to reclaim Professional.';
  if (to === 'Violent') return 'Dropped to Violent — lock in before you slip further.';
  if (to === 'Psycho') return "You've fallen to Psycho — rebuild your routine to climb back.";
  return `Moved to ${to}.`;
}

export const TemperamentHud: React.FC = () => {
  const { hudActiveItem, morningPopup, dismissMorningPopup } = useEcosystem();
  const { isDark } = useTheme();

  const gifTier = hudActiveItem ? normalizeTier(hudActiveItem.gifTier) : 'Professional';
  const tierBefore = hudActiveItem ? normalizeTier(hudActiveItem.tierBefore) : 'Hardened';
  const tierAfter = hudActiveItem ? normalizeTier(hudActiveItem.tierAfter) : 'Hardened';
  const gifLower = gifTier.toLowerCase();
  const imgSrc = hudActiveItem ? `/gifs/${gifLower}-gif.gif?run=${hudActiveItem.id}` : '';

  const deltaLabel = hudActiveItem ? formatDelta(hudActiveItem.delta) : '';
  const textColor = hudActiveItem
    ? isDark
      ? TIER_COLORS[gifTier]
      : TIER_TEXT_LIGHT[gifTier]
    : '#FFE7AE';
  const haloColor = isDark ? 'rgba(20, 20, 19, 0.9)' : 'rgba(255, 255, 255, 0.95)';

  return (
    <>
      {/* Left-Side Overnight / Morning Settlement Popup Notification */}
      {morningPopup && morningPopup.has_pending && (
        <aside
          className="box-panel fixed left-3 sm:left-5 top-20 z-40 w-72 sm:w-80 rounded-[20px] shadow-overlay p-4 space-y-2.5 animate-slide-up"
          role="status"
          aria-live="polite"
        >
          <div className="flex items-start justify-between gap-2">
            <div>
              <div className="text-xs font-semibold text-stone-500 dark:text-stone-400">
                Overnight settlement
              </div>
              <div className="flex items-center gap-2 mt-0.5">
                {morningPopup.gain_total > 0 && (
                  <span className="inline-flex items-center gap-1 text-xs tabular-nums font-semibold text-emerald-600 dark:text-emerald-400">
                    <TrendingUp className="h-3.5 w-3.5" />
                    +{morningPopup.gain_total}
                  </span>
                )}
                {morningPopup.loss_total < 0 && (
                  <span className="inline-flex items-center gap-1 text-xs tabular-nums font-semibold text-rose-600 dark:text-rose-400">
                    <TrendingDown className="h-3.5 w-3.5" />
                    {morningPopup.loss_total}
                  </span>
                )}
              </div>
            </div>

            <button
              type="button"
              onClick={dismissMorningPopup}
              className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-[#242421]"
              aria-label="Dismiss settlement summary"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>

          <div className="max-h-44 overflow-y-auto space-y-1.5 border-t border-stone-200 dark:border-[#2C2C29] pt-2">
            {morningPopup.events.map((ev) => (
              <div
                key={ev.event_id}
                className="flex items-start justify-between gap-2 text-xs leading-snug"
              >
                <span className="text-stone-600 dark:text-stone-300 flex-1 min-w-0">
                  {ev.description}
                </span>
                <span
                  className={`tabular-nums font-semibold shrink-0 ${
                    ev.delta >= 0
                      ? 'text-emerald-600 dark:text-emerald-400'
                      : 'text-rose-600 dark:text-rose-400'
                  }`}
                >
                  {ev.delta >= 0 ? `+${ev.delta}` : `${ev.delta}`}
                </span>
              </div>
            ))}
          </div>
        </aside>
      )}

      {/* Special In-App Tier Change Banner — ALL promotions & demotions */}
      {hudActiveItem && hudActiveItem.tierChanged && (
        <div
          className="box-panel fixed left-1/2 top-16 z-50 pointer-events-none select-none flex items-center gap-3 px-4 py-2.5 rounded-[20px] shadow-overlay max-w-[92vw]"
          style={{
            borderColor: TIER_COLORS[tierAfter],
            opacity: hudActiveItem.isVisible ? 1 : 0,
            transform: `translate3d(-50%, ${hudActiveItem.isVisible ? '0px' : '-10px'}, 0)`,
            transition: hudActiveItem.isVisible
              ? 'opacity 450ms ease-out, transform 450ms cubic-bezier(0.22, 1, 0.36, 1)'
              : 'opacity 480ms ease-in, transform 480ms cubic-bezier(0.4, 0, 1, 1)',
            willChange: 'opacity, transform',
          }}
          role="alert"
          aria-live="assertive"
        >
          <img
            src={`/gifs/${tierAfter.toLowerCase()}-gif.gif?banner=${hudActiveItem.id}`}
            alt={tierAfter}
            className="h-7 w-7 object-contain shrink-0"
          />
          <div className="min-w-0 leading-snug">
            <div
              className="text-[11px] font-semibold"
              style={{
                color: isDark
                  ? TIER_COLORS[tierAfter]
                  : TIER_TEXT_LIGHT[tierAfter],
              }}
            >
              {tierBefore} → {tierAfter}
            </div>
            <div className="text-xs font-medium text-stone-800 dark:text-stone-100">
              {getTierTransitionCopy(tierAfter, hudActiveItem.isPromotion)}
            </div>
          </div>
        </div>
      )}

      {/* Middle-Right Floating Temperament Emote + Outlined Host Grotesk Delta (no bg, no circle) */}
      {hudActiveItem && Math.abs(hudActiveItem.delta) >= 0.01 && (
        <div
          className="fixed right-3 sm:right-5 top-1/2 z-50 pointer-events-none select-none flex items-center gap-1"
          style={{
            opacity: hudActiveItem.isVisible ? 1 : 0,
            transform: `translate3d(0, ${hudActiveItem.isVisible ? '-50%' : 'calc(-50% + 12px)'}, 0)`,
            transition: hudActiveItem.isVisible
              ? 'opacity 450ms ease-out, transform 450ms cubic-bezier(0.22, 1, 0.36, 1)'
              : 'opacity 480ms ease-in, transform 480ms cubic-bezier(0.4, 0, 1, 1)',
            willChange: 'opacity, transform',
          }}
          aria-live="polite"
        >
          <span
            className="font-sans text-[15px] sm:text-base font-bold leading-none tabular-nums"
            style={{
              color: textColor,
              textShadow: `0 0 6px ${haloColor}, 0 0 3px ${haloColor}`,
            }}
          >
            {deltaLabel}
          </span>

          <img
            src={imgSrc}
            alt={`${gifTier} temperament`}
            className="h-[30px] w-[30px] sm:h-[34px] sm:w-[34px] object-contain"
          />
        </div>
      )}
    </>
  );
};
