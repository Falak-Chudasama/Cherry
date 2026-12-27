import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';
import { CheckCircle2, AlertCircle, Info, X } from 'lucide-react';
import { playFailed, playNotification } from '../../lib/sound';

type ToastKind = 'success' | 'error' | 'info';

interface Toast {
  id: string;
  kind: ToastKind;
  message: string;
}

interface ToastContextValue {
  push: (kind: ToastKind, message: string) => void;
}

const ToastContext = createContext<ToastContextValue | null>(null);

export function useToast() {
  const ctx = useContext(ToastContext);
  if (!ctx) throw new Error('useToast must be used within ToastProvider');
  return ctx;
}

const iconByKind: Record<ToastKind, ReactNode> = {
  success: <CheckCircle2 className="h-4 w-4 text-[#22C55E] dark:text-[#4ADE80] shrink-0" />,
  error: <AlertCircle className="h-4 w-4 text-accent-text dark:text-accent shrink-0" />,
  info: <Info className="h-4 w-4 text-ink-secondary shrink-0" />,
};

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([]);

  const dismiss = useCallback((id: string) => {
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

  const push = useCallback(
    (kind: ToastKind, message: string) => {
      setToasts((prev) => {
        if (prev.some((t) => t.message === message && t.kind === kind)) {
          return prev;
        }
        const id = crypto.randomUUID();
        window.setTimeout(() => dismiss(id), 3500);
        return [...prev.slice(-2), { id, kind, message }];
      });
      if (kind === 'error') {
        playFailed();
      } else {
        playNotification();
      }
    },
    [dismiss]
  );

  const contextValue = useMemo(() => ({ push }), [push]);

  return (
    <ToastContext.Provider value={contextValue}>
      {children}
      <div
        className="pointer-events-none fixed bottom-5 right-5 z-[70] flex w-full max-w-sm flex-col gap-2.5 px-4 sm:px-0"
        aria-live="polite"
      >
        {toasts.map((toast) => (
          <div
            key={toast.id}
            role="alert"
            className="pointer-events-auto flex items-start gap-3 rounded-lg border border-border-strong bg-surface px-4 py-3 text-sm text-ink-primary shadow-overlay animate-slide-up"
          >
            {iconByKind[toast.kind]}
            <span className="flex-1 text-xs font-medium leading-relaxed">{toast.message}</span>
            <button
              type="button"
              onClick={() => dismiss(toast.id)}
              aria-label="Dismiss notice"
              className="rounded-sm p-1 text-ink-muted transition hover:bg-surface-hover hover:text-ink-primary"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}
