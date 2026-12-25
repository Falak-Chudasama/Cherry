import { useEffect } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { playPageNav } from '../lib/sound';
import { PRIMARY_NAV_PAGES, normalizeNavPath } from '../lib/routes';

/**
 * Global Keyboard Navigation Hook for Cherry.
 * Only Ctrl+Arrow (primary tab switching) is bound globally.
 * Shift+Arrow (tier/day filters) is handled within DayPage and QuarterPage.
 */
export function useKeyboardNav() {
  const location = useLocation();
  const navigate = useNavigate();

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      const isEditingText =
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.isContentEditable);
      if (isEditingText) return;

      // Ctrl+Arrow / Cmd+Arrow cycles primary pages (Today <-> Quarter <-> Profile)
      if ((e.ctrlKey || e.metaKey) && !e.shiftKey && !e.altKey) {
        const isRight = e.key === 'ArrowRight' || e.code === 'ArrowRight';
        const isLeft = e.key === 'ArrowLeft' || e.code === 'ArrowLeft';
        if (!isRight && !isLeft) return;

        e.preventDefault();
        const currentPath = normalizeNavPath(location.pathname);
        const currentIndex = PRIMARY_NAV_PAGES.indexOf(currentPath);

        const nextIndex = isRight
          ? currentIndex === -1
            ? 0
            : (currentIndex + 1) % PRIMARY_NAV_PAGES.length
          : currentIndex === -1
          ? PRIMARY_NAV_PAGES.length - 1
          : (currentIndex - 1 + PRIMARY_NAV_PAGES.length) % PRIMARY_NAV_PAGES.length;

        const targetPath = PRIMARY_NAV_PAGES[nextIndex];
        if (targetPath && targetPath !== location.pathname) {
          playPageNav();
          navigate(targetPath);
        }
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [location.pathname, navigate]);
}
