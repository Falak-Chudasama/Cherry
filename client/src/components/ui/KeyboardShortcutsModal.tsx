import React from 'react';
import { X, Command } from 'lucide-react';

interface KeyboardShortcutsModalProps {
  isOpen: boolean;
  onClose: () => void;
}

const SHORTCUT_GROUPS = [
  {
    title: 'Navigation',
    shortcuts: [
      { key: '1 - 2', desc: 'Jump to view (Today, Quarter)' },
      { key: '3', desc: 'Utility view (Notes)' },
      { key: 'Ctrl + →', desc: 'Next view' },
      { key: 'Ctrl + ←', desc: 'Previous view' },
      { key: 'Shift + ← / →', desc: 'Navigate sub-menu filters (Tier, Day, Status)' },
    ],
  },
  {
    title: 'Actions',
    shortcuts: [
      { key: 'n', desc: 'Create New Task' },
      { key: 't', desc: 'Toggle Dark / Light mode' },
      { key: 'm', desc: 'Toggle Audio SFX mute' },
      { key: '?', desc: 'Show shortcuts' },
      { key: 'Esc', desc: 'Close dialog / drawer / blur input' },
    ],
  },
];

export const KeyboardShortcutsModal: React.FC<KeyboardShortcutsModalProps> = ({ isOpen, onClose }) => {
  if (!isOpen) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/50 animate-fade-in"
      onClick={onClose}
    >
      <div
        className="w-full max-w-sm rounded-xl bg-white dark:bg-[#181816] border border-stone-200 dark:border-[#2C2C29] shadow-2xl overflow-hidden animate-scale-in"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="px-5 py-4 border-b border-stone-200 dark:border-[#2C2C29] flex items-center justify-between">
          <div className="flex items-center gap-2.5">
            <div className="flex h-7 w-7 items-center justify-center rounded-lg bg-cherry-500/10 border border-cherry-500/20 text-cherry-flesh">
              <Command className="h-3.5 w-3.5" />
            </div>
            <h2 className="text-sm font-bold text-stone-900 dark:text-stone-50">
              Keyboard Shortcuts
            </h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="h-7 w-7 flex items-center justify-center rounded-md text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="p-5 space-y-5">
          {SHORTCUT_GROUPS.map((group) => (
            <div key={group.title} className="space-y-2">
              <h3 className="text-[11px] font-semibold uppercase tracking-wider text-stone-500 dark:text-stone-400">
                {group.title}
              </h3>
              <div className="space-y-1.5">
                {group.shortcuts.map((sc) => (
                  <div
                    key={sc.key}
                    className="flex items-center justify-between py-1 text-xs"
                  >
                    <span className="text-stone-600 dark:text-stone-300 font-medium">
                      {sc.desc}
                    </span>
                    <kbd className="px-2 py-0.5 rounded-md text-[11px] font-semibold font-mono bg-stone-100 dark:bg-[#242421] text-stone-800 dark:text-stone-200 border border-stone-200 dark:border-[#343430]">
                      {sc.key}
                    </kbd>
                  </div>
                ))}
              </div>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};
