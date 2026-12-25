import React from 'react';
import { X, TrendingUp, TrendingDown } from 'lucide-react';
import { useEcosystem } from '../../context/EcosystemContext';
import { TierName } from '../../types';

const TIER_COLORS: Record<TierName, string> = {
  Professional: '#FFE7AE',
  Soldier: '#FFAF5D',
  Reckless: '#A662D4',
  Rogue: '#79788D',
};

export const TemperamentHud: React.FC = () => {
  const { hudActiveItem, morningPopup, dismissMorningPopup } = useEcosystem();

  const gifLower = hudActiveItem ? hudActiveItem.gifTier.toLowerCase() : 'professional';
  const imgSrc = hudActiveItem
    ? hudActiveItem.gifFinished
      ? `/profile-icons/${gifLower}.png`
      : `/gifs/${gifLower}-gif.gif?run=${hudActiveItem.id}`
    : '';

  const deltaLabel = hudActiveItem
    ? `${hudActiveItem.delta > 0 ? '+' : ''}${hudActiveItem.delta}`
    : '';
  const accentColor = hudActiveItem ? TIER_COLORS[hudActiveItem.gifTier] : '#FFE7AE';

  return (
    <>
      {/* Left-Side Overnight / Morning Settlement Popup Notification */}
      {morningPopup && morningPopup.has_pending && (
        <aside
          className="fixed left-3 sm:left-5 top-20 z-40 w-72 sm:w-80 rounded-xl bg-white dark:bg-[#1B1B19] border border-stone-200 dark:border-[#2C2C29] shadow-2xl p-3.5 space-y-2.5 animate-slide-up"
          role="status"
          aria-live="polite"
        >
          <div className="flex items-start justify-between gap-2">
            <div>
              <div className="text-[11px] font-semibold uppercase tracking-wider text-stone-400">
                Overnight Settlement
              </div>
              <div className="flex items-center gap-2 mt-0.5">
                {morningPopup.gain_total > 0 && (
                  <span className="inline-flex items-center gap-1 text-xs font-mono font-bold text-emerald-600 dark:text-emerald-400">
                    <TrendingUp className="h-3.5 w-3.5" />
                    +{morningPopup.gain_total}
                  </span>
                )}
                {morningPopup.loss_total < 0 && (
                  <span className="inline-flex items-center gap-1 text-xs font-mono font-bold text-rose-600 dark:text-rose-400">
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
                  className={`font-mono font-bold shrink-0 ${
                    ev.delta >= 0
                      ? 'text-emerald-600 dark:text-emerald-400'
                      : 'text-rose-600 dark:text-rose-400'
                  }`}
                >
                  {ev.delta >= 0 ? `+${ev.delta}` : ev.delta}
                </span>
              </div>
            ))}
          </div>
        </aside>
      )}

      {/* Middle-Right GTA-Style Temperament GIF + Point Delta (no fade/slide transitions) */}
      {hudActiveItem && (
        <div
          className="fixed right-3 sm:right-5 top-1/2 -translate-y-1/2 z-50 pointer-events-none select-none flex items-center gap-2"
          aria-live="polite"
        >
          <span
            className="px-2.5 py-1 rounded-full font-mono text-xs sm:text-sm font-extrabold bg-[#141413]/90 border shadow-lg"
            style={{
              color: accentColor,
              borderColor: accentColor,
            }}
          >
            {deltaLabel}
          </span>

          <div
            className="h-12 w-12 sm:h-14 sm:w-14 rounded-full bg-[#141413]/85 border-2 flex items-center justify-center overflow-hidden shadow-xl"
            style={{ borderColor: accentColor }}
          >
            <img
              src={imgSrc}
              alt={`${hudActiveItem.gifTier} temperament`}
              className="h-10 w-10 sm:h-12 sm:w-12 object-contain"
            />
          </div>
        </div>
      )}
    </>
  );
};
