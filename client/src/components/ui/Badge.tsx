import React from 'react';
import type { TaskCategory } from '../../types';

export type BadgeTone = 'neutral' | 'positive' | 'warning' | 'critical';

export interface BadgeProps extends React.HTMLAttributes<HTMLSpanElement> {
  tone?: BadgeTone;
  dot?: boolean;
}

const DOT_COLORS: Record<BadgeTone, string> = {
  neutral: 'bg-ink-muted',
  positive: 'bg-[#22C55E] dark:bg-[#4ADE80]',
  warning: 'bg-[#B45309] dark:bg-[#F59E0B]',
  critical: 'bg-accent-text dark:bg-accent',
};

const TONE_CLASSES: Record<BadgeTone, string> = {
  neutral: 'bg-surface-subtle text-ink-secondary',
  positive: 'bg-surface-subtle text-ink-secondary',
  warning: 'bg-surface-subtle text-ink-secondary',
  critical: 'bg-accent-soft text-accent-text',
};

/**
 * Restrained pill badge: neutral background + 6px dot by default.
 * Soft red tint is reserved strictly for `tone="critical"` (overdue / violation).
 */
export const Badge: React.FC<BadgeProps> = ({
  tone = 'neutral',
  dot = false,
  className = '',
  children,
  ...props
}) => {
  return (
    <span
      className={`inline-flex items-center gap-1.5 px-2 py-0.5 rounded-full text-2xs font-medium whitespace-nowrap ${TONE_CLASSES[tone]} ${className}`}
      {...props}
    >
      {dot && <span className={`h-1.5 w-1.5 rounded-full shrink-0 ${DOT_COLORS[tone]}`} />}
      {children}
    </span>
  );
};

interface CategoryBadgeProps {
  category: TaskCategory;
  className?: string;
}

export const CategoryBadge: React.FC<CategoryBadgeProps> = ({ category, className = '' }) => {
  switch (category) {
    case 'ROUTINE':
      return (
        <Badge dot tone="neutral" className={className}>
          Routine
        </Badge>
      );
    case 'MUST':
      return (
        <Badge dot tone="critical" className={className}>
          Must
        </Badge>
      );
    case 'SHOULD':
      return (
        <Badge dot tone="warning" className={className}>
          Should
        </Badge>
      );
    default:
      return null;
  }
};
