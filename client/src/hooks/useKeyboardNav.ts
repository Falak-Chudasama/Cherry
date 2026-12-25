import { useEffect } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { playPageNav, toggleSound } from '../lib/sound';
import { useTheme } from '../components/ui/ThemeProvider';
import { useEcosystem } from '../context/EcosystemContext';
import { PRIMARY_NAV_PAGES, normalizeNavPath } from '../lib/routes';

interface UseKeyboardNavOptions {
  onToggleShortcutsModal?: () => void;
  isShortcutsOpen?: boolean;
}

/**
 * Global Keyboard Navigation Hook for Cherry.
 * - Ctrl+Left / Ctrl+Right: Cycle primary tabs (Today <-> Quarter)
 * - n: Create Task
 * - t: Toggle Theme
 * - m: Toggle Audio SFX
 * - ?: Show Keyboard Shortcuts Modal
 * - Esc: Close active modals/drawers or blur inputs
 */
export function useKeyboardNav(options?: UseKeyboardNavOptions) {
  const location = useLocation();
  const navigate = useNavigate();
  const { toggleTheme } = useTheme();
  const {
    activeQuarterId,
    isTaskDrawerOpen,
    openTaskDrawer,
    closeTaskDrawer,
    isQuickCaptureOpen,
    closeQuickCapture,
    isSettingsOpen,
    closeSettings,
  } = useEcosystem();

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      const isEditingText =
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.isContentEditable);

      // Handle Escape: Close topmost overlay or blur active input
      if (e.key === 'Escape') {
        if (isEditingText) {
          (target as HTMLElement).blur();
          return;
        }
        if (options?.isShortcutsOpen) {
          options.onToggleShortcutsModal?.();
          return;
        }
        if (isSettingsOpen) {
          closeSettings();
          return;
        }
        if (isQuickCaptureOpen) {
          closeQuickCapture();
          return;
        }
        if (isTaskDrawerOpen) {
          closeTaskDrawer();
          return;
        }
        return;
      }

      // Handle '?' for shortcuts modal
      if ((e.key === '?' || (e.shiftKey && e.key === '/')) && !isEditingText) {
        e.preventDefault();
        options?.onToggleShortcutsModal?.();
        return;
      }

      // Handle 'n' for Create Task in TaskDrawer (only on Today or active Quarter)
      if (e.key === 'n' && !e.ctrlKey && !e.metaKey && !e.altKey && !isEditingText) {
        const periodIdParam = new URLSearchParams(location.search).get('period_id');
        const isNonCurrentQuarter =
          normalizeNavPath(location.pathname) === '/quarter' &&
          Boolean(periodIdParam) &&
          periodIdParam !== activeQuarterId;
        if (isNonCurrentQuarter) return;

        e.preventDefault();
        if (isTaskDrawerOpen) {
          closeTaskDrawer();
        } else {
          openTaskDrawer({ mode: 'create' });
        }
        return;
      }

      // Handle 't' for theme toggle
      if (e.key === 't' && !e.ctrlKey && !e.metaKey && !e.altKey && !isEditingText) {
        e.preventDefault();
        toggleTheme();
        return;
      }

      // Handle 'm' for sound toggle
      if (e.key === 'm' && !e.ctrlKey && !e.metaKey && !e.altKey && !isEditingText) {
        e.preventDefault();
        toggleSound();
        return;
      }

      // Handle Ctrl+Arrow / Cmd+Arrow cycling
      if ((e.ctrlKey || e.metaKey) && !e.shiftKey && !e.altKey) {
        const isRight = e.key === 'ArrowRight' || e.code === 'ArrowRight';
        const isLeft = e.key === 'ArrowLeft' || e.code === 'ArrowLeft';

        if (!isRight && !isLeft) return;

        e.preventDefault();
        const currentPath = normalizeNavPath(location.pathname);
        const currentIndex = PRIMARY_NAV_PAGES.indexOf(currentPath);

        let nextIndex = 0;
        if (isRight) {
          nextIndex = currentIndex === -1 ? 0 : (currentIndex + 1) % PRIMARY_NAV_PAGES.length;
        } else if (isLeft) {
          nextIndex =
            currentIndex === -1
              ? PRIMARY_NAV_PAGES.length - 1
              : (currentIndex - 1 + PRIMARY_NAV_PAGES.length) % PRIMARY_NAV_PAGES.length;
        }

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
  }, [
    location.pathname,
    location.search,
    activeQuarterId,
    navigate,
    toggleTheme,
    options,
    isTaskDrawerOpen,
    isQuickCaptureOpen,
    isSettingsOpen,
    openTaskDrawer,
    closeTaskDrawer,
    closeQuickCapture,
    closeSettings,
  ]);
}
