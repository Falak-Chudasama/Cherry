import React, { useEffect, useState } from 'react';
import { X, Plus, Trash2, Check, Loader2 } from 'lucide-react';
import { useEcosystem } from '../../context/EcosystemContext';
import { useToast } from '../ui/ToastProvider';
import { api } from '../../lib/api';
import { playEnter, playBack, playFailed, playScroll } from '../../lib/sound';
import { Rule } from '../../types';

export const SettingsModal: React.FC = () => {
  const { isSettingsOpen, closeSettings, appSettings, refreshEcosystem } = useEcosystem();
  const { push: toast } = useToast();

  const [quarterJpLimit, setQuarterJpLimit] = useState<string>('50');
  const [surplusJpLimit, setSurplusJpLimit] = useState<string>('20');
  const [savingSettings, setSavingSettings] = useState(false);

  const [rules, setRules] = useState<Rule[]>([]);
  const [loadingRules, setLoadingRules] = useState(false);
  const [newRuleName, setNewRuleName] = useState('');
  const [newRuleDesc, setNewRuleDesc] = useState('');
  const [addingRule, setAddingRule] = useState(false);
  const [shouldRender, setShouldRender] = useState(false);
  const [isVisible, setIsVisible] = useState(false);

  useEffect(() => {
    if (isSettingsOpen) {
      setShouldRender(true);
      let r2 = 0;
      const r1 = requestAnimationFrame(() => {
        r2 = requestAnimationFrame(() => {
          setIsVisible(true);
        });
      });
      return () => {
        cancelAnimationFrame(r1);
        cancelAnimationFrame(r2);
      };
    } else {
      setIsVisible(false);
      const timer = window.setTimeout(() => {
        setShouldRender(false);
      }, 260);
      return () => window.clearTimeout(timer);
    }
  }, [isSettingsOpen]);

  const handleAnimatedClose = () => {
    if (!isVisible) return;
    playBack();
    setIsVisible(false);
    window.setTimeout(() => {
      closeSettings();
    }, 250);
  };

  const loadSettingsAndRules = async () => {
    setLoadingRules(true);
    try {
      const [cfg, fetchedRules] = await Promise.all([
        api.getSettings(),
        api.getSettingsRules(true),
      ]);
      setQuarterJpLimit(String(cfg.quarter_jp_limit));
      setSurplusJpLimit(String(cfg.surplus_jp_limit));
      setRules(fetchedRules || []);
    } catch {
      if (appSettings) {
        setQuarterJpLimit(String(appSettings.quarter_jp_limit));
        setSurplusJpLimit(String(appSettings.surplus_jp_limit));
      }
    } finally {
      setLoadingRules(false);
    }
  };

  useEffect(() => {
    if (isSettingsOpen) {
      loadSettingsAndRules();
    }
  }, [isSettingsOpen]);

  if (!shouldRender) return null;

  const handleSaveSettings = async (e: React.FormEvent) => {
    e.preventDefault();
    const qLimit = parseFloat(quarterJpLimit);
    const sLimit = parseFloat(surplusJpLimit);
    if (isNaN(qLimit) || qLimit < 0 || isNaN(sLimit) || sLimit < 0) {
      toast('error', 'JP limits must be 0 or greater.');
      return;
    }
    setSavingSettings(true);
    try {
      await api.updateSettings({
        quarter_jp_limit: qLimit,
        surplus_jp_limit: sLimit,
      });
      playEnter();
      toast('success', 'JP limits saved.');
      await refreshEcosystem();
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to save settings.');
    } finally {
      setSavingSettings(false);
    }
  };

  const handleAddRule = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newRuleName.trim()) return;
    setAddingRule(true);
    try {
      const created = await api.createRule({
        name: newRuleName.trim(),
        description: newRuleDesc.trim(),
        is_active: true,
      });
      setRules((prev) => [...prev, created]);
      setNewRuleName('');
      setNewRuleDesc('');
      playEnter();
      toast('success', `Added rule "${created.name}"`);
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to create rule.');
    } finally {
      setAddingRule(false);
    }
  };

  const handleToggleRule = async (rule: Rule) => {
    playScroll();
    try {
      const updated = await api.updateRule(rule.rule_id, { is_active: !rule.is_active });
      setRules((prev) => prev.map((r) => (r.rule_id === rule.rule_id ? updated : r)));
    } catch {
      playFailed();
      toast('error', 'Failed to update rule.');
    }
  };

  const handleDeleteRule = async (ruleId: string, name: string) => {
    try {
      await api.deleteRule(ruleId);
      setRules((prev) => prev.filter((r) => r.rule_id !== ruleId));
      playBack();
      toast('info', `Removed rule "${name}"`);
    } catch {
      playFailed();
      toast('error', 'Failed to delete rule.');
    }
  };

  return (
    <div
      className={`fixed inset-0 z-50 flex items-start justify-center px-4 pt-20 pb-6 transition-all duration-200 ${
        isVisible ? 'bg-black/60 backdrop-blur-[2px] pointer-events-auto' : 'bg-black/0 pointer-events-none'
      }`}
      onClick={handleAnimatedClose}
    >
      <div
        className={`island-modal w-full max-w-[420px] max-h-[calc(100vh-6rem)] bg-white dark:bg-[#1E1E1C] border border-stone-200 dark:border-white/10 shadow-2xl flex flex-col overflow-hidden ${
          isVisible ? 'island-modal-open pointer-events-auto' : 'island-modal-closed pointer-events-none'
        }`}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-label="Settings"
      >
        <div className="px-4 py-3 flex items-center justify-between border-b border-stone-200/80 dark:border-white/[0.08] shrink-0">
          <h2 className="text-[13px] font-semibold text-stone-900 dark:text-stone-50">
            Settings
          </h2>
          <button
            type="button"
            onClick={handleAnimatedClose}
            className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-white/[0.06] transition-colors"
            aria-label="Close"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        </div>

        <div className="no-scrollbar flex-1 overflow-y-auto p-4 space-y-5">
          {/* JP limits */}
          <form onSubmit={handleSaveSettings} className="space-y-2.5">
            <div className="flex items-center justify-between">
              <h3 className="text-[11px] font-medium text-stone-400 dark:text-stone-500">
                JP limits
              </h3>
              <button
                type="submit"
                disabled={savingSettings}
                className="btn-primary h-6 px-2.5 text-[11px]"
              >
                {savingSettings ? (
                  <Loader2 className="h-3 w-3 animate-spin" />
                ) : (
                  <span>Save</span>
                )}
              </button>
            </div>

            <div className="grid grid-cols-2 gap-2.5">
              <div className="space-y-1">
                <label className="text-[11px] text-stone-500 dark:text-stone-400 block">
                  Quarter
                </label>
                <input
                  type="number"
                  min="0"
                  step="1"
                  value={quarterJpLimit}
                  onChange={(e) => setQuarterJpLimit(e.target.value)}
                  className="w-full h-8 px-2.5 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs tabular-nums font-medium text-stone-900 dark:text-stone-100 focus:outline-none focus:border-cherry-flesh"
                />
              </div>

              <div className="space-y-1">
                <label className="text-[11px] text-stone-500 dark:text-stone-400 block">
                  Surplus
                </label>
                <input
                  type="number"
                  min="0"
                  step="1"
                  value={surplusJpLimit}
                  onChange={(e) => setSurplusJpLimit(e.target.value)}
                  className="w-full h-8 px-2.5 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs tabular-nums font-medium text-stone-900 dark:text-stone-100 focus:outline-none focus:border-cherry-flesh"
                />
              </div>
            </div>
          </form>

          {/* Rules */}
          <div className="space-y-2.5 pt-4 border-t border-stone-200/80 dark:border-white/[0.08]">
            <h3 className="text-[11px] font-medium text-stone-400 dark:text-stone-500">
              Rules
            </h3>

            <form onSubmit={handleAddRule} className="flex gap-1.5">
              <input
                type="text"
                value={newRuleName}
                onChange={(e) => setNewRuleName(e.target.value)}
                placeholder="Rule name"
                className="flex-1 min-w-0 h-8 px-2.5 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs text-stone-900 dark:text-stone-100 placeholder:text-stone-400 dark:placeholder:text-stone-600 focus:outline-none focus:border-cherry-flesh"
              />
              <input
                type="text"
                value={newRuleDesc}
                onChange={(e) => setNewRuleDesc(e.target.value)}
                placeholder="Note"
                className="flex-1 min-w-0 h-8 px-2.5 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs text-stone-900 dark:text-stone-100 placeholder:text-stone-400 dark:placeholder:text-stone-600 focus:outline-none focus:border-cherry-flesh"
              />
              <button
                type="submit"
                disabled={!newRuleName.trim() || addingRule}
                className="btn-secondary h-8 w-8 px-0 shrink-0"
                aria-label="Add rule"
              >
                <Plus className="h-3.5 w-3.5" />
              </button>
            </form>

            {loadingRules ? (
              <div className="py-3 flex justify-center">
                <Loader2 className="h-4 w-4 animate-spin text-stone-400" />
              </div>
            ) : rules.length === 0 ? (
              <div className="py-2 text-xs text-stone-400 dark:text-stone-500">
                No rules yet.
              </div>
            ) : (
              <div className="divide-y divide-stone-200/70 dark:divide-white/[0.06]">
                {rules.map((rule) => (
                  <div
                    key={rule.rule_id}
                    className={`py-2 flex items-center justify-between gap-2 group ${
                      !rule.is_active ? 'opacity-45' : ''
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => handleToggleRule(rule)}
                      className="flex items-start gap-2.5 text-left flex-1 min-w-0"
                      title={rule.is_active ? 'Disable' : 'Enable'}
                    >
                      <span
                        className={`mt-0.5 h-3.5 w-3.5 rounded flex items-center justify-center border shrink-0 transition-colors ${
                          rule.is_active
                            ? 'bg-stone-900 dark:bg-stone-100 border-stone-900 dark:border-stone-100 text-white dark:text-stone-900'
                            : 'border-stone-300 dark:border-stone-600'
                        }`}
                      >
                        {rule.is_active && <Check className="h-2.5 w-2.5" />}
                      </span>
                      <div className="min-w-0">
                        <div className="text-xs font-medium text-stone-900 dark:text-stone-100 truncate">
                          {rule.name}
                        </div>
                        {rule.description && (
                          <div className="text-[11px] text-stone-500 dark:text-stone-400 truncate">
                            {rule.description}
                          </div>
                        )}
                      </div>
                    </button>

                    <button
                      type="button"
                      onClick={() => handleDeleteRule(rule.rule_id, rule.name)}
                      className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-rose-500 hover:bg-rose-500/10 opacity-0 group-hover:opacity-100 transition-all shrink-0"
                      aria-label="Delete rule"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};
