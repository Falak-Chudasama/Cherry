import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import { Moon, Sun, Settings } from 'lucide-react';
import { useTheme } from '../ui/ThemeProvider';
import { useEcosystem } from '../../context/EcosystemContext';
import { playPageNav, playEnter } from '../../lib/sound';
import { NAV_ROUTES, normalizeNavPath } from '../../lib/routes';
import { useSlidingIndicator } from '../../hooks/useSlidingIndicator';
import type { TierName } from '../../types';

const TIER_COLORS: Record<TierName, string> = {
  Professional: '#FFE7AE',
  Soldier: '#FFAF5D',
  Reckless: '#A662D4',
  Rogue: '#79788D',
};

export function Header() {
  const { isDark, toggleTheme } = useTheme();
  const location = useLocation();
  const navigate = useNavigate();
  const { activePeriodType, openSettings, profileState } = useEcosystem();

  const activePath = normalizeNavPath(location.pathname);
  const currentTier: TierName = profileState?.current_tier || 'Soldier';
  const tierColor = TIER_COLORS[currentTier];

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
    <header className="sticky top-0 z-30 h-12 w-full bg-white dark:bg-[#161615] border-b border-stone-200 dark:border-[#2C2C29]">
      <div className="mx-auto grid h-12 w-full max-w-6xl grid-cols-[1fr_auto_1fr] items-center gap-3 px-4 sm:px-6">
        {/* Left: Brand */}
        <div className="justify-self-start">
          <Link
            to="/"
            onClick={() => playPageNav()}
            className="focus-ring inline-flex items-center gap-2 rounded-lg pr-1 transition-opacity hover:opacity-85 shrink-0"
          >
            <img
              src="/icons/cherry-icon.svg"
              alt="Cherry"
              onError={(e) => {
                (e.target as HTMLImageElement).src = '/cherry-icon.svg';
              }}
              className="h-5 w-5 object-contain"
            />
            <span className="font-display text-[17px] font-bold leading-none translate-y-[3px] text-stone-900 dark:text-stone-50">
              Cherry
            </span>
          </Link>
        </div>

        {/* Center: Clean borderless sliding nav pills (Today <-> Quarter) */}
        <nav
          ref={containerRef}
          className="justify-self-center relative inline-flex items-center gap-0.5 p-0.5 rounded-full"
          aria-label="Primary navigation"
        >
          <div
            className="absolute top-0 left-0 rounded-full bg-cherry-flesh pointer-events-none"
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
                style={getItemTextStyle(to, '#FFFFFF', isDark ? '#F5F5F4' : '#141413')}
                onClick={(e) => {
                  playPageNav();
                  if (to === '/quarter' && location.search) {
                    e.preventDefault();
                    navigate('/quarter');
                  }
                }}
                className={`relative z-10 focus-ring flex h-7 items-center gap-1.5 rounded-full px-3 text-[12.5px] font-medium transition-colors duration-300 ease-out ${
                  isRouteActive
                    ? 'text-white'
                    : 'text-stone-700 dark:text-stone-200 hover:text-stone-950 dark:hover:text-white'
                }`}
              >
                <Icon className="h-3.5 w-3.5 shrink-0" />
                <span>{displayLabel}</span>
              </NavLink>
            );
          })}
        </nav>

        {/* Right: Utility Controls + Profile Circle */}
        <div className="justify-self-end flex items-center gap-1.5 shrink-0">
          <button
            type="button"
            onClick={() => {
              playEnter();
              openSettings();
            }}
            className="focus-ring flex h-8 w-8 items-center justify-center rounded-full text-stone-500 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
            aria-label="Settings"
            title="Settings & rules"
          >
            <Settings className="h-4 w-4" />
          </button>

          <button
            type="button"
            onClick={toggleTheme}
            className="focus-ring relative flex h-8 w-8 items-center justify-center rounded-full text-stone-600 dark:text-stone-300 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors overflow-hidden"
            aria-label={isDark ? 'Switch to light mode' : 'Switch to dark mode'}
            title={isDark ? 'Switch to light mode' : 'Switch to dark mode'}
          >
            <Sun
              className={`absolute h-4 w-4 text-cherry-flesh transition-all duration-300 ease-out hover:rotate-45 ${
                isDark
                  ? 'opacity-0 -rotate-90 scale-50 pointer-events-none'
                  : 'opacity-100 rotate-0 scale-100'
              }`}
            />
            <Moon
              className={`absolute h-4 w-4 text-cherry-flesh transition-all duration-300 ease-out hover:-rotate-12 ${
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
            className="focus-ring ml-0.5 flex h-8 w-8 items-center justify-center rounded-full bg-transparent border-2 transition-transform hover:scale-105 shrink-0 overflow-hidden"
            style={{
              borderColor: tierColor,
            }}
          >
            <img
              src={`/profile-icons/${currentTier.toLowerCase()}.png`}
              alt={currentTier}
              className="h-[19px] w-[19px] object-contain translate-y-[1px]"
            />
          </Link>
        </div>
      </div>
    </header>
  );
}
