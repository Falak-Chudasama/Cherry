import React, { useEffect, useState } from 'react';
import { X } from 'lucide-react';

export interface DialogProps {
  open: boolean;
  onClose: () => void;
  title?: React.ReactNode;
  description?: React.ReactNode;
  maxWidthClassName?: string;
  className?: string;
  children: React.ReactNode;
  footer?: React.ReactNode;
  showCloseButton?: boolean;
}

/**
 * Standardized Level 3 overlay dialog (radius-xl 16px, hairline strong border, subtle ambient shadow).
 */
export const Dialog: React.FC<DialogProps> = ({
  open,
  onClose,
  title,
  description,
  maxWidthClassName = 'max-w-[440px]',
  className = '',
  children,
  footer,
  showCloseButton = true,
}) => {
  const [shouldRender, setShouldRender] = useState(open);
  const [isVisible, setIsVisible] = useState(open);

  useEffect(() => {
    if (open) {
      setShouldRender(true);
      let r2 = 0;
      const r1 = requestAnimationFrame(() => {
        r2 = requestAnimationFrame(() => setIsVisible(true));
      });
      return () => {
        cancelAnimationFrame(r1);
        cancelAnimationFrame(r2);
      };
    }
    setIsVisible(false);
    const timer = window.setTimeout(() => setShouldRender(false), 240);
    return () => window.clearTimeout(timer);
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    document.addEventListener('keydown', handleKey);
    return () => document.removeEventListener('keydown', handleKey);
  }, [open, onClose]);

  if (!shouldRender) return null;

  return (
    <div
      className={`fixed inset-0 z-50 flex items-start justify-center px-4 pt-20 pb-6 transition-opacity duration-200 ${
        isVisible ? 'bg-black/45 pointer-events-auto' : 'bg-black/0 pointer-events-none'
      }`}
      onClick={onClose}
      role="dialog"
      aria-modal="true"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className={`island-modal w-full ${maxWidthClassName} max-h-[calc(100vh-6rem)] bg-surface border border-border-strong shadow-overlay flex flex-col overflow-hidden ${
          isVisible ? 'island-modal-open' : 'island-modal-closed'
        } ${className}`}
      >
        {(title || showCloseButton) && (
          <div className="px-5 py-4 border-b border-divider flex items-start justify-between gap-3">
            <div className="min-w-0">
              {title && (
                <h2 className="text-[15px] font-semibold leading-snug tracking-[-0.015em] text-ink-primary">
                  {title}
                </h2>
              )}
              {description && (
                <p className="mt-0.5 text-[12px] text-ink-muted leading-snug">{description}</p>
              )}
            </div>
            {showCloseButton && (
              <button
                type="button"
                onClick={onClose}
                aria-label="Close dialog"
                className="focus-ring flex h-8 w-8 shrink-0 items-center justify-center rounded-sm text-ink-secondary hover:text-ink-primary hover:bg-surface-hover transition-colors"
              >
                <X className="h-4 w-4" />
              </button>
            )}
          </div>
        )}

        <div className="no-scrollbar flex-1 overflow-y-auto px-5 py-4">{children}</div>

        {footer && (
          <div className="px-5 py-3 border-t border-divider flex items-center justify-end gap-2">
            {footer}
          </div>
        )}
      </div>
    </div>
  );
};
