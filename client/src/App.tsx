import { Suspense } from 'react';
import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom';
import { ToastProvider } from './components/ui/ToastProvider';
import { ThemeProvider } from './components/ui/ThemeProvider';
import { EcosystemProvider } from './context/EcosystemContext';
import { Header } from './components/layout/Header';
import { DirectionalPageTransition } from './components/layout/DirectionalPageTransition';
import { TaskDrawer } from './components/features/TaskDrawer';
import { QuickCaptureModal } from './components/features/QuickCaptureModal';
import { SettingsModal } from './components/features/SettingsModal';
import { useKeyboardNav } from './hooks/useKeyboardNav';

import { DayPage } from './pages/DayPage';
import { QuarterPage } from './pages/QuarterPage';
import { ProfilePage } from './pages/ProfilePage';
import { TemperamentHud } from './components/features/TemperamentHud';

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

  return (
    <div className="min-h-screen bg-[#FAFAFA] dark:bg-[#141413] text-stone-900 dark:text-stone-100 font-sans transition-colors duration-200 overflow-x-hidden flex flex-col">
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
