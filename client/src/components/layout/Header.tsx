import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import { Moon, Sun, HelpCircle, Settings } from 'lucide-react';
import { useTheme } from '../ui/ThemeProvider';
import { useEcosystem } from '../../context/EcosystemContext';
import { playPageNav, playEnter } from '../../lib/sound';
import { NAV_ROUTES, normalizeNavPath } from '../../lib/routes';
import { useSlidingIndicator } from '../../hooks/useSlidingIndicator';

interface HeaderProps {
  onOpenShortcuts?: () => void;
}

export function Header({ onOpenShortcuts }: HeaderProps) {
  const { isDark, toggleTheme } = useTheme();
  const location = useLocation();
  const navigate = useNavigate();
  const { activePeriodType, openSettings } = useEcosystem();

  const activePath = normalizeNavPath(location.pathname);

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
    <header className="sticky top-0 z-30 h-14 w-full bg-white dark:bg-[#161615] border-b border-stone-200 dark:border-[#2C2C29]">
      <div className="mx-auto grid h-full w-full max-w-6xl grid-cols-[1fr_auto_1fr] items-center gap-3 px-4 sm:px-6">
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
            <span className="font-display text-sm font-bold text-stone-900 dark:text-stone-50 tracking-tight">
              Cherry
            </span>
          </Link>
        </div>

        {/* Center: Clean White/Dark Pill Container + Red Sliding Pill */}
        <nav
          ref={containerRef}
          className="justify-self-center relative inline-flex items-center gap-0.5 p-1 rounded-full bg-white dark:bg-[#1B1B19] border border-stone-200 dark:border-[#2C2C29]"
          aria-label="Primary Navigation"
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
                style={getItemTextStyle(to, '#FFFFFF', isDark ? '#F5F5F4' : '#000000')}
                onClick={(e) => {
                  playPageNav();
                  if (to === '/quarter' && location.search) {
                    e.preventDefault();
                    navigate('/quarter');
                  }
                }}
                className={`relative z-10 focus-ring flex h-7 items-center gap-1.5 rounded-full px-3.5 text-xs font-semibold transition-colors duration-300 ease-out ${
                  isRouteActive
                    ? 'text-white'
                    : 'text-black dark:text-stone-100 hover:text-black/75 dark:hover:text-white'
                }`}
              >
                <Icon className="h-3.5 w-3.5 shrink-0" />
                <span>{displayLabel}</span>
              </NavLink>
            );
          })}
        </nav>

        {/* Right: Utility Controls */}
        <div className="justify-self-end flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={() => {
              playEnter();
              openSettings();
            }}
            className="focus-ring flex h-8 w-8 items-center justify-center rounded-lg text-stone-500 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
            aria-label="Settings"
            title="Settings & Rules"
          >
            <Settings className="h-4 w-4" />
          </button>

          {onOpenShortcuts && (
            <button
              type="button"
              onClick={onOpenShortcuts}
              className="focus-ring hidden sm:flex h-8 w-8 items-center justify-center rounded-lg text-stone-500 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
              aria-label="Keyboard shortcuts"
              title="Keyboard shortcuts (?)"
            >
              <HelpCircle className="h-4 w-4" />
            </button>
          )}

          <button
            type="button"
            onClick={toggleTheme}
            className="focus-ring flex h-8 w-8 items-center justify-center rounded-lg text-stone-600 dark:text-stone-300 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
            aria-label={isDark ? 'Switch to light mode' : 'Switch to dark mode'}
            title={isDark ? 'Switch to light mode (t)' : 'Switch to dark mode (t)'}
          >
            {isDark ? (
              <Sun className="h-4 w-4 text-cherry-flesh" />
            ) : (
              <Moon className="h-4 w-4 text-cherry-flesh" />
            )}
          </button>
        </div>
      </div>
    </header>
  );
}
