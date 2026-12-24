import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import { Moon, Sun, HelpCircle } from 'lucide-react';
import { useTheme } from '../ui/ThemeProvider';
import { useEcosystem } from '../../context/EcosystemContext';
import { playPageNav } from '../../lib/sound';
import { NAV_ROUTES, normalizeNavPath } from '../../lib/routes';
import { useSlidingIndicator } from '../../hooks/useSlidingIndicator';

interface HeaderProps {
  onOpenShortcuts?: () => void;
}

export function Header({ onOpenShortcuts }: HeaderProps) {
  const { isDark, toggleTheme } = useTheme();
  const location = useLocation();
  const navigate = useNavigate();
  const { activePeriodType } = useEcosystem();

  const activePath = normalizeNavPath(location.pathname);

  const { containerRef, setItemRef, style, isReady } = useSlidingIndicator(activePath, [
    activePeriodType,
  ]);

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
            className={`absolute top-0 left-0 rounded-full bg-cherry-flesh pointer-events-none ${
              isReady ? 'transition-all duration-300 ease-[cubic-bezier(0.2,0.8,0.2,1)]' : ''
            }`}
            style={{
              transform: `translate3d(${style.left}px, ${style.top}px, 0)`,
              width: `${style.width}px`,
              height: `${style.height}px`,
              opacity: style.opacity,
              willChange: 'transform, width',
            }}
            aria-hidden="true"
          />

          {NAV_ROUTES.map(({ to, label, icon: Icon }) => {
            const displayLabel =
              to === '/quarter' && activePeriodType === 'SURPLUS' ? 'Surplus' : label;
            const isRouteActive = activePath === to;

            return (
              <NavLink
                key={to}
                to={to}
                ref={setItemRef(to)}
                onClick={(e) => {
                  playPageNav();
                  if (to === '/quarter' && location.search) {
                    e.preventDefault();
                    navigate('/quarter');
                  }
                }}
                className={`relative z-10 focus-ring flex h-7 items-center gap-1.5 rounded-full px-3.5 text-xs font-semibold transition-colors duration-200 ${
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
