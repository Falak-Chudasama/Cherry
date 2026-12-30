import { Suspense } from 'react';
import { BrowserRouter, Routes, Route, Navigate, useLocation } from 'react-router-dom';
import { ToastProvider } from './components/ui/ToastProvider';
import { ThemeProvider, useTheme } from './components/ui/ThemeProvider';
import { EcosystemProvider, useEcosystem } from './context/EcosystemContext';
import { Header } from './components/layout/Header';
import { DirectionalPageTransition } from './components/layout/DirectionalPageTransition';
import { TaskDrawer } from './components/features/TaskDrawer';
import { QuickCaptureModal } from './components/features/QuickCaptureModal';
import { SettingsModal } from './components/features/SettingsModal';
import { useKeyboardNav } from './hooks/useKeyboardNav';
import { normalizeTier } from './lib/tier';
import type { TierName } from './types';

import { DayPage } from './pages/DayPage';
import { QuarterPage } from './pages/QuarterPage';
import { ProfilePage } from './pages/ProfilePage';
import { TemperamentHud } from './components/features/TemperamentHud';

const PROFILE_PAGE_BG: Record<'light' | 'dark', Record<TierName, string>> = {
  light: {
    Psycho: '#F4F4F6',
    Violent: '#FAF6FD',
    Hardened: '#FFF9F3',
    Professional: '#FFFBF2',
  },
  dark: {
    Psycho: '#1A1A1B',
    Violent: '#1B171D',
    Hardened: '#1D1914',
    Professional: '#1C1B17',
  },
};

function LoadingFallback() {
  return (
    <div className="flex min-h-[40vh] items-center justify-center">
      <div className="h-5 w-5 animate-spin rounded-full border-2 border-stone-300 dark:border-stone-700 border-t-cherry-flesh" />
    </div>
  );
}

function MainAppLayout() {
  // Bind global keyboard navigation (Ctrl+Left/Right only)
  useKeyboardNav();
  const location = useLocation();
  const { isDark } = useTheme();
  const { profileState } = useEcosystem();
  const isProfile = location.pathname === '/profile';
  const activeTier: TierName = normalizeTier(profileState?.current_tier);
  const profileBg = isProfile ? PROFILE_PAGE_BG[isDark ? 'dark' : 'light'][activeTier] : undefined;

  return (
    <div
      className="min-h-screen bg-[#FAFAFA] dark:bg-[#141413] text-stone-900 dark:text-stone-100 font-sans transition-colors duration-200 overflow-x-hidden flex flex-col"
      style={profileBg ? { backgroundColor: profileBg } : undefined}
    >
      <Header />

      <div className="flex-1">
        <Suspense fallback={<LoadingFallback />}>
          <DirectionalPageTransition>
            <Routes>
              <Route path="/" element={<DayPage />} />
              <Route path="/day" element={<Navigate to="/" replace />} />
              <Route path="/quarter" element={<QuarterPage />} />
              <Route path="/profile" element={<ProfilePage />} />
              <Route path="*" element={<Navigate to="/" replace />} />
            </Routes>
          </DirectionalPageTransition>
        </Suspense>
      </div>

      <TaskDrawer />
      <QuickCaptureModal />
      <SettingsModal />
      <TemperamentHud />
    </div>
  );
}

export default function App() {
  return (
    <ThemeProvider>
      <ToastProvider>
        <EcosystemProvider>
          <BrowserRouter>
            <MainAppLayout />
          </BrowserRouter>
        </EcosystemProvider>
      </ToastProvider>
    </ThemeProvider>
  );
}

export { App };
