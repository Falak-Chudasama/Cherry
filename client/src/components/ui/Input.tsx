import React from 'react';

export interface InputProps extends React.InputHTMLAttributes<HTMLInputElement> {
  invalid?: boolean;
}

export const Input = React.forwardRef<HTMLInputElement, InputProps>(
  ({ invalid = false, className = '', ...props }, ref) => {
    return (
      <input
        ref={ref}
        aria-invalid={invalid || undefined}
        className={`w-full h-9 px-3 rounded-md bg-surface-subtle text-[13.5px] text-ink-primary placeholder:text-ink-muted border transition-colors duration-150 focus:outline-none disabled:opacity-50 disabled:cursor-not-allowed ${
          invalid
            ? 'border-accent focus:border-accent'
            : 'border-divider hover:border-border-strong focus:border-border-strong'
        } ${className}`}
        {...props}
      />
    );
  }
);

Input.displayName = 'Input';

export interface TextareaProps extends React.TextareaHTMLAttributes<HTMLTextAreaElement> {
  invalid?: boolean;
}

export const Textarea = React.forwardRef<HTMLTextAreaElement, TextareaProps>(
  ({ invalid = false, className = '', ...props }, ref) => {
    return (
      <textarea
        ref={ref}
        aria-invalid={invalid || undefined}
        className={`w-full px-3 py-2 rounded-md bg-surface-subtle text-[13.5px] leading-relaxed text-ink-primary placeholder:text-ink-muted border transition-colors duration-150 focus:outline-none resize-none disabled:opacity-50 disabled:cursor-not-allowed ${
          invalid
            ? 'border-accent focus:border-accent'
            : 'border-divider hover:border-border-strong focus:border-border-strong'
        } ${className}`}
        {...props}
      />
    );
  }
);

Textarea.displayName = 'Textarea';
