import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import { Moon, Sun, Settings } from 'lucide-react';
import { useTheme } from '../ui/ThemeProvider';
import { useEcosystem } from '../../context/EcosystemContext';
import { playPageNav, playEnter } from '../../lib/sound';
import { NAV_ROUTES, normalizeNavPath } from '../../lib/routes';
import { useSlidingIndicator } from '../../hooks/useSlidingIndicator';
import { normalizeTier } from '../../lib/tier';
import type { TierName } from '../../types';

const TIER_COLORS: Record<TierName, string> = {
  Professional: '#FFE7AE',
  Hardened: '#FFAF5D',
  Violent: '#A662D4',
  Psycho: '#79788D',
};

const PROFILE_HEADER_BG: Record<'light' | 'dark', Record<TierName, string>> = {
  light: {
    Psycho: 'rgba(244, 244, 246, 0.94)',
    Violent: 'rgba(250, 246, 253, 0.94)',
    Hardened: 'rgba(255, 249, 243, 0.94)',
    Professional: 'rgba(255, 251, 242, 0.94)',
  },
  dark: {
    Psycho: 'rgba(26, 26, 27, 0.94)',
    Violent: 'rgba(27, 23, 29, 0.94)',
    Hardened: 'rgba(29, 25, 20, 0.94)',
    Professional: 'rgba(28, 27, 23, 0.94)',
  },
};

export function Header() {
  const { isDark, toggleTheme } = useTheme();
  const location = useLocation();
  const navigate = useNavigate();
  const { activePeriodType, openSettings, profileState } = useEcosystem();

  const activePath = normalizeNavPath(location.pathname);
  const currentTier: TierName = normalizeTier(profileState?.current_tier);
  const tierColor = TIER_COLORS[currentTier];
  const isProfile = activePath === '/profile';

  const {
    containerRef,
    setItemRef,
    pillStyle,
    activeDisplayKey,
    getItemTextStyle,
  } = useSlidingIndicator(activePath, {
    deps: [activePeriodType],
    onSelect: (to) => {
      playPageNav();
      navigate(to);
    },
  });

  return (
    <header
      className="sticky top-0 z-30 h-14 w-full bg-canvas/95 backdrop-blur-sm border-b border-divider"
      style={isProfile ? { backgroundColor: PROFILE_HEADER_BG[isDark ? 'dark' : 'light'][currentTier] } : undefined}
    >
      <div className="mx-auto flex h-14 w-full max-w-6xl items-center justify-between gap-2 px-4 sm:grid sm:grid-cols-[1fr_auto_1fr] sm:gap-3 sm:px-6">
        {/* Left: Brand */}
        <div className="shrink-0 sm:justify-self-start">
          <Link
            to="/"
            onClick={() => playPageNav()}
            className="focus-ring inline-flex items-center gap-2 rounded-lg pr-0.5 sm:pr-1 transition-opacity hover:opacity-85 shrink-0"
            aria-label="Cherry Home"
          >
            <img
              src="/icons/cherry-icon.svg"
              alt="Cherry"
              onError={(e) => {
                (e.target as HTMLImageElement).src = '/cherry-icon.svg';
              }}
              className="h-5 w-5 object-contain"
            />
            <span className="hidden sm:inline font-display text-[17px] font-semibold leading-none translate-y-[3px] text-ink-primary">
              Cherry
            </span>
          </Link>
        </div>

        {/* Center: Clean borderless sliding nav pills (Today <-> Quarter) */}
        <nav
          ref={containerRef}
          className="relative inline-flex shrink-0 items-center gap-0.5 p-0.5 rounded-full sm:justify-self-center"
          aria-label="Primary navigation"
        >
          <div
            className="absolute top-0 left-0 rounded-full bg-accent-text dark:bg-accent pointer-events-none"
            style={pillStyle}
            aria-hidden="true"
          />

          {NAV_ROUTES.map(({ to, label, icon: Icon }) => {
            const displayLabel =
              to === '/quarter' && activePeriodType === 'SURPLUS' ? 'Surplus' : label;
            const isRouteActive = activeDisplayKey === to;

            return (
              <NavLink
                key={to}
                to={to}
                draggable={false}
                ref={setItemRef(to)}
                style={getItemTextStyle(
                  to,
                  isDark ? '#121211' : '#FFFFFF',
                  isDark ? '#B3B0A8' : '#55534D'
                )}
                onClick={(e) => {
                  playPageNav();
                  if (to === '/quarter' && location.search) {
                    e.preventDefault();
                    navigate('/quarter');
                  }
                }}
                className={`relative z-10 focus-ring flex h-7 items-center gap-1.5 whitespace-nowrap rounded-full px-2.5 sm:px-3 text-[12px] sm:text-[12.5px] font-medium transition-colors duration-300 ease-out ${
                  isRouteActive
                    ? 'text-accent-fg'
                    : 'text-ink-secondary hover:text-ink-primary'
                }`}
              >
                <Icon className="h-3.5 w-3.5 shrink-0" />
                <span>{displayLabel}</span>
              </NavLink>
            );
          })}
        </nav>

        {/* Right: Circular Utility Controls (Airbnb 40px) + Profile Circle */}
        <div className="flex items-center gap-2 shrink-0 sm:justify-self-end">
          <button
            type="button"
            onClick={() => {
              playEnter();
              openSettings();
            }}
            className="focus-ring flex h-9 w-9 sm:h-10 sm:w-10 items-center justify-center rounded-full bg-surface-icon-btn text-ink-secondary hover:text-ink-primary hover:bg-surface-hover transition-colors"
            aria-label="Settings"
            title="Settings & rules"
          >
            <Settings className="h-[18px] w-[18px]" />
          </button>

          <button
            type="button"
            onClick={toggleTheme}
            className="focus-ring relative flex h-9 w-9 sm:h-10 sm:w-10 items-center justify-center rounded-full bg-surface-icon-btn text-ink-secondary hover:text-ink-primary hover:bg-surface-hover transition-colors overflow-hidden"
            aria-label={isDark ? 'Switch to light mode' : 'Switch to dark mode'}
            title={isDark ? 'Switch to light mode' : 'Switch to dark mode'}
          >
            <Sun
              className={`absolute h-[18px] w-[18px] text-ink-secondary transition-all duration-300 ease-out hover:rotate-45 ${
                isDark
                  ? 'opacity-0 -rotate-90 scale-50 pointer-events-none'
                  : 'opacity-100 rotate-0 scale-100'
              }`}
            />
            <Moon
              className={`absolute h-[18px] w-[18px] text-ink-secondary transition-all duration-300 ease-out hover:-rotate-12 ${
                isDark
                  ? 'opacity-100 rotate-0 scale-100'
                  : 'opacity-0 rotate-90 scale-50 pointer-events-none'
              }`}
            />
          </button>

          <Link
            to="/profile"
            onClick={() => playPageNav()}
            aria-label={`Profile (${currentTier})`}
            title={`Profile · ${currentTier}`}
            className="focus-ring ml-0.5 flex h-9 w-9 sm:h-10 sm:w-10 items-center justify-center rounded-full bg-surface-icon-btn transition-transform hover:scale-105 shrink-0 overflow-hidden"
            style={{
              boxShadow: `inset 0 0 0 1.5px ${tierColor}`,
            }}
          >
            <img
              src={`/profile-icons/${currentTier.toLowerCase()}.png`}
              alt={currentTier}
              className="h-[22px] w-[22px] sm:h-[24px] sm:w-[24px] object-contain translate-y-[1px]"
            />
          </Link>
        </div>
      </div>
    </header>
  );
}
