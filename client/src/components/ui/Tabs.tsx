import React from 'react';
import { useSlidingIndicator } from '../../hooks/useSlidingIndicator';
import { useTheme } from './ThemeProvider';

export interface TabOption {
  value: string;
  label: React.ReactNode;
  activeColor?: string;
  activeTextColor?: string;
}

export interface TabsProps {
  options: TabOption[];
  value: string;
  onChange: (value: string) => void;
  ariaLabel?: string;
  className?: string;
}

/**
 * Standardized pill segmented control wrapping useSlidingIndicator.
 * Uses neutral high-contrast active thumb by default; pass activeColor only for locked accent indicators.
 */
export const Tabs: React.FC<TabsProps> = ({
  options,
  value,
  onChange,
  ariaLabel,
  className = '',
}) => {
  const { isDark } = useTheme();
  const defaultActiveBg = isDark ? '#F4F3EF' : '#171715';
  const defaultActiveFg = isDark ? '#121211' : '#FFFFFF';
  const inactiveFg = isDark ? '#B3B0A8' : '#55534D';

  const itemColors: Record<string, string> = {};
  for (const opt of options) {
    itemColors[opt.value] = opt.activeColor ?? defaultActiveBg;
  }

  const { containerRef, setItemRef, pillStyle, activeDisplayKey, getItemTextStyle } =
    useSlidingIndicator(value, {
      deps: [options.length, isDark],
      itemColors,
      onSelect: onChange,
    });

  return (
    <div
      ref={containerRef}
      role="tablist"
      aria-label={ariaLabel}
      className={`relative inline-flex items-center gap-0.5 p-1 rounded-full bg-surface-subtle border border-divider ${className}`}
    >
      <div
        className="absolute top-0 left-0 rounded-full pointer-events-none"
        style={pillStyle}
        aria-hidden="true"
      />

      {options.map((opt) => {
        const isSelected = activeDisplayKey === opt.value;
        const activeFg =
          opt.activeTextColor ??
          (opt.activeColor ? (isDark ? '#121211' : '#FFFFFF') : defaultActiveFg);

        return (
          <button
            key={opt.value}
            type="button"
            role="tab"
            aria-selected={isSelected}
            ref={setItemRef(opt.value)}
            style={getItemTextStyle(opt.value, activeFg, inactiveFg)}
            onClick={() => onChange(opt.value)}
            className="focus-ring relative z-10 h-8 px-3.5 rounded-full text-[13px] font-medium whitespace-nowrap select-none transition-colors duration-200 cursor-pointer"
          >
            {opt.label}
          </button>
        );
      })}
    </div>
  );
};
