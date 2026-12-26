import React from 'react';

export interface PanelProps extends React.HTMLAttributes<HTMLDivElement> {}

/**
 * Single-level elevated container with a hairline 1px divider and zero shadow.
 * Never nest another bordered Panel inside a Panel — use PanelRow with divide-y instead.
 */
export const Panel = React.forwardRef<HTMLDivElement, PanelProps>(
  ({ className = '', ...props }, ref) => {
    return (
      <div
        ref={ref}
        className={`box-panel rounded-[20px] overflow-hidden ${className}`}
        {...props}
      />
    );
  }
);

Panel.displayName = 'Panel';

export interface PanelHeaderProps extends React.HTMLAttributes<HTMLDivElement> {}

export const PanelHeader = React.forwardRef<HTMLDivElement, PanelHeaderProps>(
  ({ className = '', ...props }, ref) => {
    return (
      <div
        ref={ref}
        className={`px-4 py-3 border-b border-divider flex items-center justify-between gap-2 ${className}`}
        {...props}
      />
    );
  }
);

PanelHeader.displayName = 'PanelHeader';

export interface PanelRowProps extends React.HTMLAttributes<HTMLDivElement> {
  interactive?: boolean;
}

/**
 * Borderless inner row designed to sit inside a Panel with `divide-y divide-divider`.
 */
export const PanelRow = React.forwardRef<HTMLDivElement, PanelRowProps>(
  ({ interactive = false, className = '', ...props }, ref) => {
    return (
      <div
        ref={ref}
        className={`min-h-[44px] px-4 py-2.5 flex items-center gap-3 ${
          interactive ? 'hover:bg-surface-hover transition-colors duration-150 cursor-pointer' : ''
        } ${className}`}
        {...props}
      />
    );
  }
);

PanelRow.displayName = 'PanelRow';
