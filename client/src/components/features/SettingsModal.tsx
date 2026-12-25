import React, { useEffect, useState } from 'react';
import { X, Settings, Shield, Plus, Trash2, Check, Loader2, Info } from 'lucide-react';
import { useEcosystem } from '../../context/EcosystemContext';
import { useToast } from '../ui/ToastProvider';
import { api } from '../../lib/api';
import { playEnter, playBack, playFailed, playScroll } from '../../lib/sound';
import { Rule } from '../../types';

export const SettingsModal: React.FC = () => {
  const { isSettingsOpen, closeSettings, appSettings, refreshEcosystem } = useEcosystem();
  const { push: toast } = useToast();

  const [quarterJpLimit, setQuarterJpLimit] = useState<string>('50');
  const [quarterKeys, setQuarterKeys] = useState<number>(3);
  const [surplusJpLimit, setSurplusJpLimit] = useState<string>('20');
  const [surplusKeys, setSurplusKeys] = useState<number>(1);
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
      setQuarterKeys(cfg.quarter_initial_keys);
      setSurplusJpLimit(String(cfg.surplus_jp_limit));
      setSurplusKeys(cfg.surplus_initial_keys);
      setRules(fetchedRules || []);
    } catch {
      if (appSettings) {
        setQuarterJpLimit(String(appSettings.quarter_jp_limit));
        setQuarterKeys(appSettings.quarter_initial_keys);
        setSurplusJpLimit(String(appSettings.surplus_jp_limit));
        setSurplusKeys(appSettings.surplus_initial_keys);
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
        quarter_initial_keys: quarterKeys,
        surplus_jp_limit: sLimit,
        surplus_initial_keys: surplusKeys,
      });
      playEnter();
      toast('success', 'Settings saved. Changes apply starting next Quarter / Surplus.');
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

  const KeySelector = ({
    value,
    onChange,
  }: {
    value: number;
    onChange: (n: number) => void;
  }) => (
    <div className="inline-flex items-center gap-0.5 p-0.5 rounded-full bg-stone-100 dark:bg-[#141413] border border-stone-200 dark:border-[#2C2C29]">
      {[1, 2, 3, 4, 5].map((n) => (
        <button
          key={n}
          type="button"
          onClick={() => {
            playScroll();
            onChange(n);
          }}
          className={`w-7 h-7 rounded-full text-xs tabular-nums font-semibold transition-colors ${
            value === n
              ? 'bg-cherry-flesh text-white'
              : 'text-stone-600 dark:text-stone-400 hover:bg-stone-200/80 dark:hover:bg-[#242421]'
          }`}
        >
          {n}
        </button>
      ))}
    </div>
  );

  return (
    <div
      className={`fixed inset-0 z-50 flex items-start justify-center px-4 pt-14 sm:pt-16 pb-6 transition-colors duration-250 ${
        isVisible ? 'bg-black/45 pointer-events-auto' : 'bg-black/0 pointer-events-none'
      }`}
      onClick={handleAnimatedClose}
    >
      <div
        className={`island-modal w-full max-w-lg max-h-[calc(100vh-5rem)] bg-white dark:bg-[#1B1B19] border border-stone-200 dark:border-[#2C2C29] shadow-2xl flex flex-col overflow-hidden ${
          isVisible ? 'island-modal-open pointer-events-auto' : 'island-modal-closed pointer-events-none'
        }`}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-label="Cherry Settings"
      >
        <div className="px-5 py-3.5 border-b border-stone-200 dark:border-[#2C2C29] flex items-center justify-between shrink-0">
          <div className="flex items-center gap-2.5">
            <div className="flex h-7 w-7 items-center justify-center rounded-lg bg-cherry-500/10 border border-cherry-500/20 text-cherry-flesh">
              <Settings className="h-3.5 w-3.5" />
            </div>
            <h2 className="text-sm font-bold text-stone-900 dark:text-stone-50">
              System Settings & Rules
            </h2>
          </div>
          <button
            type="button"
            onClick={handleAnimatedClose}
            className="h-7 w-7 flex items-center justify-center rounded-md text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="no-scrollbar flex-1 overflow-y-auto p-5 space-y-6">
          {/* Next-Period Scope Banner */}
          <div className="flex items-start gap-2.5 p-3 rounded-lg bg-amber-500/10 border border-amber-500/25 text-xs text-amber-800 dark:text-amber-300">
            <Info className="h-4 w-4 shrink-0 mt-0.5" />
            <span>
              JP limits and Quarter Key counts updated here apply starting the{' '}
              <strong>next Quarter or Surplus Period</strong> — the current active period stays locked.
            </span>
          </div>

          {/* Period Allowance & Keys Form */}
          <form onSubmit={handleSaveSettings} className="space-y-4">
            <h3 className="text-xs font-semibold text-stone-600 dark:text-stone-300">
              Quarter & surplus allowances
            </h3>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div className="box-card rounded-lg p-3.5 space-y-3">
                <span className="text-xs font-bold text-stone-800 dark:text-stone-200 block">
                  Standard Quarter (7 days)
                </span>
                <div className="space-y-1">
                  <label className="text-[11px] font-medium text-stone-500 dark:text-stone-400 block">
                    JP Limit
                  </label>
                  <input
                    type="number"
                    min="0"
                    step="1"
                    value={quarterJpLimit}
                    onChange={(e) => setQuarterJpLimit(e.target.value)}
                    className="box-input w-full h-9 px-3 rounded-lg text-sm tabular-nums font-semibold focus:outline-none focus:border-cherry-flesh"
                  />
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] font-medium text-stone-500 dark:text-stone-400 block">
                    Quarter Keys (max 5)
                  </label>
                  <KeySelector value={quarterKeys} onChange={setQuarterKeys} />
                </div>
              </div>

              <div className="box-card rounded-lg p-3.5 space-y-3">
                <span className="text-xs font-bold text-stone-800 dark:text-stone-200 block">
                  Surplus Period (Days 29–31)
                </span>
                <div className="space-y-1">
                  <label className="text-[11px] font-medium text-stone-500 dark:text-stone-400 block">
                    Surplus JP Limit
                  </label>
                  <input
                    type="number"
                    min="0"
                    step="1"
                    value={surplusJpLimit}
                    onChange={(e) => setSurplusJpLimit(e.target.value)}
                    className="box-input w-full h-9 px-3 rounded-lg text-sm tabular-nums font-semibold focus:outline-none focus:border-cherry-flesh"
                  />
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] font-medium text-stone-500 dark:text-stone-400 block">
                    Surplus Keys (max 5)
                  </label>
                  <KeySelector value={surplusKeys} onChange={setSurplusKeys} />
                </div>
              </div>
            </div>

            <div className="flex justify-end">
              <button type="submit" disabled={savingSettings} className="btn-primary h-8 px-4">
                {savingSettings ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin" />
                ) : (
                  <span>Save Period Settings</span>
                )}
              </button>
            </div>
          </form>

          {/* Manual Rules Manager */}
          <div className="space-y-3 pt-4 border-t border-stone-200 dark:border-[#2C2C29]">
            <div className="flex items-center gap-2">
              <Shield className="h-3.5 w-3.5 text-cherry-flesh" />
              <h3 className="text-xs font-semibold text-stone-600 dark:text-stone-300">
                Personal rules (manual reference)
              </h3>
            </div>

            <form onSubmit={handleAddRule} className="flex flex-col sm:flex-row gap-2">
              <input
                type="text"
                value={newRuleName}
                onChange={(e) => setNewRuleName(e.target.value)}
                placeholder="Rule name (e.g. No Movies, No RDR2)..."
                className="box-input flex-1 h-9 px-3 rounded-lg text-xs font-medium focus:outline-none focus:border-cherry-flesh"
              />
              <input
                type="text"
                value={newRuleDesc}
                onChange={(e) => setNewRuleDesc(e.target.value)}
                placeholder="Short note..."
                className="box-input flex-1 h-9 px-3 rounded-lg text-xs focus:outline-none focus:border-cherry-flesh"
              />
              <button
                type="submit"
                disabled={!newRuleName.trim() || addingRule}
                className="btn-secondary h-9 px-3 shrink-0"
              >
                <Plus className="h-3.5 w-3.5" />
                <span>Add</span>
              </button>
            </form>

            {loadingRules ? (
              <div className="py-4 flex justify-center">
                <Loader2 className="h-4 w-4 animate-spin text-stone-400" />
              </div>
            ) : (
              <div className="space-y-1.5">
                {rules.map((rule) => (
                  <div
                    key={rule.rule_id}
                    className={`box-card rounded-lg px-3 py-2.5 flex items-center justify-between gap-2 ${
                      !rule.is_active ? 'opacity-55' : ''
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => handleToggleRule(rule)}
                      className="flex items-start gap-2.5 text-left flex-1 min-w-0"
                      title={rule.is_active ? 'Disable rule' : 'Enable rule'}
                    >
                      <span
                        className={`mt-0.5 h-4 w-4 rounded flex items-center justify-center border shrink-0 transition-colors ${
                          rule.is_active
                            ? 'bg-emerald-500 border-emerald-500 text-white'
                            : 'border-stone-300 dark:border-stone-600'
                        }`}
                      >
                        {rule.is_active && <Check className="h-3 w-3" />}
                      </span>
                      <div className="min-w-0">
                        <div className="text-xs font-semibold text-stone-900 dark:text-stone-100 truncate">
                          {rule.name}
                        </div>
                        {rule.description && (
                          <div className="text-[11px] text-stone-500 dark:text-stone-400 truncate">
                            {rule.description}
                          </div>
                        )}
                      </div>
                    </button>

                    {!rule.is_system && (
                      <button
                        type="button"
                        onClick={() => handleDeleteRule(rule.rule_id, rule.name)}
                        className="h-7 w-7 flex items-center justify-center rounded-md text-stone-400 hover:text-rose-500 hover:bg-rose-500/10 transition-colors shrink-0"
                        title="Delete rule"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </button>
                    )}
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
