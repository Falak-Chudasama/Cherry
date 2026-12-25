import { useState, useRef, useEffect, type ReactNode } from 'react';
import { ChevronDown, Check } from 'lucide-react';
import { playScroll } from '../../lib/sound';

export interface SelectOption {
  value: string;
  label: string;
  sublabel?: string;
  icon?: ReactNode;
}

interface CustomSelectProps {
  value: string;
  onChange: (value: string) => void;
  options: SelectOption[];
  placeholder?: string;
  emptyLabel?: string;
  disabled?: boolean;
  className?: string;
  buttonClassName?: string;
}

export function CustomSelect({
  value,
  onChange,
  options,
  placeholder = 'Select...',
  emptyLabel = 'No options',
  disabled = false,
  className = '',
  buttonClassName = '',
}: CustomSelectProps) {
  const [isOpen, setIsOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement>(null);

  const selectedOption = options.find((opt) => opt.value === value);

  useEffect(() => {
    if (!isOpen) return;
    const handleClickOutside = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setIsOpen(false);
      }
    };
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.stopPropagation();
        setIsOpen(false);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    document.addEventListener('keydown', handleKeyDown);
    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
      document.removeEventListener('keydown', handleKeyDown);
    };
  }, [isOpen]);

  const handleSelect = (val: string) => {
    onChange(val);
    setIsOpen(false);
    playScroll();
  };

  return (
    <div ref={containerRef} className={`relative text-left ${className}`}>
      <button
        type="button"
        disabled={disabled}
        onClick={() => {
          playScroll();
          setIsOpen((prev) => !prev);
        }}
        aria-haspopup="listbox"
        aria-expanded={isOpen}
        className={`box-input w-full h-8 px-2.5 rounded-lg flex items-center justify-between gap-2 text-xs font-medium hover:border-stone-300 dark:hover:border-[#44443E] focus:outline-none focus:border-cherry-flesh transition-colors disabled:opacity-50 disabled:cursor-not-allowed cursor-pointer ${buttonClassName}`}
      >
        <span className="flex items-center gap-1.5 truncate min-w-0">
          {selectedOption?.icon && <span className="shrink-0">{selectedOption.icon}</span>}
          <span
            className={`truncate ${
              selectedOption ? 'text-stone-900 dark:text-stone-100' : 'text-stone-400 dark:text-stone-500'
            }`}
          >
            {selectedOption ? selectedOption.label : placeholder}
          </span>
        </span>
        <ChevronDown
          className={`h-3.5 w-3.5 shrink-0 text-stone-400 dark:text-stone-500 transition-transform duration-150 ${
            isOpen ? 'rotate-180 text-stone-700 dark:text-stone-200' : ''
          }`}
        />
      </button>

      {isOpen && (
        <div
          role="listbox"
          tabIndex={-1}
          className="no-scrollbar absolute left-0 right-0 z-[80] mt-1 max-h-48 overflow-y-auto rounded-lg bg-white dark:bg-[#1E1E1C] border border-stone-200 dark:border-[#343430] p-1 shadow-xl animate-scale-in"
        >
          {options.length === 0 ? (
            <div className="px-2.5 py-2 text-[11px] text-stone-400 dark:text-stone-500 text-center">
              {emptyLabel}
            </div>
          ) : (
            options.map((opt) => {
              const isSelected = opt.value === value;
              return (
                <button
                  key={opt.value}
                  type="button"
                  role="option"
                  aria-selected={isSelected}
                  onClick={() => handleSelect(opt.value)}
                  className={`flex w-full items-center justify-between gap-2 rounded-md px-2 py-1.5 text-xs transition-colors text-left cursor-pointer ${
                    isSelected
                      ? 'bg-stone-100 dark:bg-[#2A2A27] text-stone-900 dark:text-stone-50 font-semibold'
                      : 'text-stone-700 dark:text-stone-300 hover:bg-stone-100/70 dark:hover:bg-[#252522]'
                  }`}
                >
                  <span className="flex items-center gap-1.5 min-w-0 flex-1">
                    {opt.icon && <span className="shrink-0">{opt.icon}</span>}
                    <span className="truncate">{opt.label}</span>
                  </span>
                  {isSelected && <Check className="h-3 w-3 shrink-0 text-cherry-flesh" />}
                </button>
              );
            })
          )}
        </div>
      )}
    </div>
  );
}
