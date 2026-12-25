import React, { useState, useEffect } from 'react';
import { X, Plus } from 'lucide-react';
import { useEcosystem, type QuickCaptureTab } from '../../context/EcosystemContext';
import { useToast } from '../ui/ToastProvider';
import { CustomSelect } from '../ui/CustomSelect';
import { api } from '../../lib/api';
import { playEnter, playBack, playFailed, playScroll } from '../../lib/sound';
import { Rule } from '../../types';

export const QuickCaptureModal: React.FC = () => {
  const {
    isQuickCaptureOpen,
    quickCaptureTab,
    closeQuickCapture,
    activeQuarterId,
    todayStr,
    junkPoints,
    junkPointLimit,
    periodAccountability,
    profileState,
    bumpWorkspaceRevision,
  } = useEcosystem();

  const { push: toast } = useToast();
  const [activeTab, setActiveTab] = useState<QuickCaptureTab>(quickCaptureTab);
  const [shouldRender, setShouldRender] = useState(false);
  const [isVisible, setIsVisible] = useState(false);

  useEffect(() => {
    if (isQuickCaptureOpen) {
      setShouldRender(true);
      let r2 = 0;
      const r1 = requestAnimationFrame(() => {
        r2 = requestAnimationFrame(() => setIsVisible(true));
      });
      return () => {
        cancelAnimationFrame(r1);
        cancelAnimationFrame(r2);
      };
    } else {
      setIsVisible(false);
      const timer = window.setTimeout(() => setShouldRender(false), 260);
      return () => window.clearTimeout(timer);
    }
  }, [isQuickCaptureOpen]);

  const handleAnimatedClose = () => {
    if (!isVisible) return;
    playBack();
    setIsVisible(false);
    window.setTimeout(() => closeQuickCapture(), 250);
  };

  useEffect(() => {
    setActiveTab(quickCaptureTab);
  }, [quickCaptureTab]);

  // Junk Points state
  const [foodItem, setFoodItem] = useState('');
  const [baseScore, setBaseScore] = useState<string>('5');
  const [modifiers, setModifiers] = useState<string>('0');
  const [servings, setServings] = useState<string>('1');
  const [jpNotes, setJpNotes] = useState('');

  // Violation state
  const [rules, setRules] = useState<Rule[]>([]);
  const [ruleId, setRuleId] = useState('');
  const [violationEvidence, setViolationEvidence] = useState('');
  const [showAddRule, setShowAddRule] = useState(false);
  const [newRuleName, setNewRuleName] = useState('');
  const [addingRule, setAddingRule] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    if (!isQuickCaptureOpen) return;
    api
      .getSettingsRules(false)
      .then((list) => {
        const items = list || [];
        setRules(items);
        if (items.length === 0) {
          setRuleId('');
          setShowAddRule(true);
        } else if (!items.some((r) => r.rule_id === ruleId)) {
          setRuleId(items[0].rule_id);
        }
      })
      .catch(() => {});
  }, [isQuickCaptureOpen, activeTab]);

  if (!shouldRender) return null;

  const remainingKeys = periodAccountability?.remaining_keys ?? 3;
  const zeroQkPenaltyPct =
    profileState?.current_tier === 'Professional'
      ? 10
      : profileState?.current_tier === 'Soldier'
      ? 6
      : profileState?.current_tier === 'Reckless'
      ? 4
      : 2;

  const parsedBase = parseFloat(baseScore) || 0;
  const parsedMods = parseFloat(modifiers) || 0;
  const parsedServings = parseFloat(servings) || 0;
  const previewJp = Math.round(Math.max(0, (parsedBase + parsedMods) * parsedServings) * 100) / 100;
  const willExceedLimit = junkPoints + previewJp > junkPointLimit;

  const handleLogDiet = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!foodItem.trim()) return;
    if (isNaN(parsedBase) || parsedBase < 0 || parsedBase > 10) {
      toast('error', 'Base score must be between 0 and 10.');
      return;
    }
    if (isNaN(parsedServings) || parsedServings <= 0) {
      toast('error', 'Servings must be greater than 0.');
      return;
    }

    setIsSubmitting(true);
    try {
      const res = await api.addJunkPoint({
        food_item: foodItem.trim(),
        base_score: parsedBase,
        modifiers: parsedMods,
        servings: parsedServings,
        date_str: todayStr,
        period_id: activeQuarterId,
        notes: jpNotes.trim(),
      });
      playEnter();
      const loggedJp = res?.entry?.jp_value ?? previewJp;
      if (res?.entry?.exceeded_limit) {
        toast(
          'error',
          remainingKeys > 0
            ? `${foodItem.trim()} (+${loggedJp} JP) — 1 key spent.`
            : `${foodItem.trim()} (+${loggedJp} JP) — -${zeroQkPenaltyPct}% rating.`
        );
      } else {
        toast('success', `Logged ${foodItem.trim()} (+${loggedJp} JP)`);
      }
      bumpWorkspaceRevision();
      setFoodItem('');
      setBaseScore('5');
      setModifiers('0');
      setServings('1');
      setJpNotes('');
      closeQuickCapture();
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to log JP');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleQuickAddRule = async () => {
    const trimmed = newRuleName.trim();
    if (!trimmed) return;
    setAddingRule(true);
    try {
      const created = await api.createRule({
        name: trimmed,
        description: '',
        is_active: true,
      });
      setRules((prev) => [...prev, created]);
      setRuleId(created.rule_id);
      setNewRuleName('');
      setShowAddRule(false);
      playEnter();
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to add rule');
    } finally {
      setAddingRule(false);
    }
  };

  const handleRecordViolation = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!ruleId) {
      toast('error', 'Select or add a rule first.');
      return;
    }
    setIsSubmitting(true);
    try {
      const matched = rules.find((r) => r.rule_id === ruleId);
      const res = await api.recordViolation({
        rule_id: ruleId,
        rule_name: matched?.name || ruleId,
        evidence: violationEvidence.trim() || 'Logged',
        date_str: todayStr,
        period_id: activeQuarterId,
      });
      playEnter();
      if (res.qk_spent && res.qk_spent > 0) {
        toast('info', `${res.rule_name} — 1 key spent.`);
      } else if (res.rating_penalty && res.rating_penalty > 0) {
        toast('error', `${res.rule_name} — -${res.rating_penalty} pts.`);
      } else {
        toast('info', `Recorded "${res.rule_name}".`);
      }
      bumpWorkspaceRevision();
      setViolationEvidence('');
      closeQuickCapture();
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to record violation');
    } finally {
      setIsSubmitting(false);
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
        className={`island-modal w-full max-w-[400px] bg-white dark:bg-[#1E1E1C] border border-stone-200 dark:border-white/10 shadow-2xl overflow-visible ${
          isVisible ? 'island-modal-open pointer-events-auto' : 'island-modal-closed pointer-events-none'
        }`}
        onClick={(e) => e.stopPropagation()}
      >
        {/* Minimal Linear-style header */}
        <div className="px-4 pt-3 pb-2 flex items-center justify-between gap-2">
          <div className="inline-flex items-center gap-0.5 p-0.5 rounded-lg bg-stone-100 dark:bg-white/[0.05]">
            {(['diet', 'violation'] as const).map((tab) => {
              const active = activeTab === tab;
              return (
                <button
                  key={tab}
                  type="button"
                  onClick={() => {
                    playScroll();
                    setActiveTab(tab);
                  }}
                  className={`h-6 px-2.5 rounded-md text-xs font-medium transition-colors ${
                    active
                      ? 'bg-white dark:bg-white/10 text-stone-900 dark:text-stone-50 shadow-xs'
                      : 'text-stone-500 dark:text-stone-400 hover:text-stone-800 dark:hover:text-stone-200'
                  }`}
                >
                  {tab === 'diet' ? 'Junk Points' : 'Violation'}
                </button>
              );
            })}
          </div>

          <div className="flex items-center gap-2">
            <span
              className={`text-[11px] tabular-nums font-medium ${
                activeTab === 'diet'
                  ? junkPoints > junkPointLimit
                    ? 'text-rose-500 dark:text-rose-400'
                    : 'text-stone-400 dark:text-stone-500'
                  : remainingKeys > 0
                  ? 'text-stone-400 dark:text-stone-500'
                  : 'text-rose-500 dark:text-rose-400'
              }`}
            >
              {activeTab === 'diet'
                ? `${junkPoints} / ${junkPointLimit} JP`
                : `${remainingKeys} ${remainingKeys === 1 ? 'key' : 'keys'}`}
            </span>
            <button
              type="button"
              onClick={handleAnimatedClose}
              className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-white/[0.06] transition-colors"
              aria-label="Close"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>

        {/* Tab 1: Junk Points */}
        {activeTab === 'diet' && (
          <form onSubmit={handleLogDiet}>
            <div className="px-4 pt-2 pb-4 space-y-2.5">
              <div className="space-y-2">
                <input
                  type="text"
                  autoFocus
                  value={foodItem}
                  onChange={(e) => setFoodItem(e.target.value)}
                  placeholder="Food item"
                  className="w-full h-9 px-3 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-sm font-medium text-stone-900 dark:text-stone-50 placeholder:text-stone-400 dark:placeholder:text-stone-500 focus:outline-none focus:border-cherry-flesh"
                />
                <input
                  type="text"
                  value={jpNotes}
                  onChange={(e) => setJpNotes(e.target.value)}
                  placeholder="Note (optional)"
                  className="w-full h-8 px-3 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs text-stone-700 dark:text-stone-200 placeholder:text-stone-400 dark:placeholder:text-stone-500 focus:outline-none focus:border-cherry-flesh"
                />
              </div>

              <div className="grid grid-cols-3 gap-2 pt-1">
                <div className="space-y-1">
                  <label className="text-[11px] text-stone-400 dark:text-stone-500 block">
                    Base
                  </label>
                  <input
                    type="number"
                    min="0"
                    max="10"
                    step="0.5"
                    value={baseScore}
                    onChange={(e) => setBaseScore(e.target.value)}
                    className="w-full h-8 px-2.5 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs tabular-nums font-medium text-stone-900 dark:text-stone-100 focus:outline-none focus:border-cherry-flesh"
                  />
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] text-stone-400 dark:text-stone-500 block">
                    Extra
                  </label>
                  <input
                    type="number"
                    min="0"
                    step="0.5"
                    value={modifiers}
                    onChange={(e) => setModifiers(e.target.value)}
                    className="w-full h-8 px-2.5 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs tabular-nums font-medium text-stone-900 dark:text-stone-100 focus:outline-none focus:border-cherry-flesh"
                  />
                </div>
                <div className="space-y-1">
                  <label className="text-[11px] text-stone-400 dark:text-stone-500 block">
                    Servings
                  </label>
                  <input
                    type="number"
                    min="0.25"
                    step="0.25"
                    value={servings}
                    onChange={(e) => setServings(e.target.value)}
                    className="w-full h-8 px-2.5 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs tabular-nums font-medium text-stone-900 dark:text-stone-100 focus:outline-none focus:border-cherry-flesh"
                  />
                </div>
              </div>

              {willExceedLimit && previewJp > 0 && (
                <p className="text-[11.5px] font-medium text-rose-500 dark:text-rose-400">
                  {remainingKeys > 0
                    ? `Over limit — consumes 1 key`
                    : `Over limit — -${zeroQkPenaltyPct}% rating`}
                </p>
              )}
            </div>

            <div className="px-4 py-2.5 border-t border-stone-200/80 dark:border-white/[0.08] flex items-center justify-between gap-2">
              <span className="text-[11.5px] tabular-nums text-stone-400 dark:text-stone-500">
                ({parsedBase} + {parsedMods}) × {parsedServings} ={' '}
                <strong className="font-semibold text-stone-800 dark:text-stone-100">
                  {previewJp} JP
                </strong>
              </span>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={handleAnimatedClose}
                  className="h-7 px-2.5 rounded-lg text-xs font-medium text-stone-500 dark:text-stone-400 hover:bg-stone-100 dark:hover:bg-white/[0.06] transition-colors"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={!foodItem.trim() || isSubmitting}
                  className="btn-primary h-7 px-3"
                >
                  {isSubmitting ? 'Saving...' : 'Log'}
                </button>
              </div>
            </div>
          </form>
        )}

        {/* Tab 2: Violation */}
        {activeTab === 'violation' && (
          <form onSubmit={handleRecordViolation}>
            <div className="px-4 pt-2 pb-4 space-y-3">
              <div className="space-y-2">
                <div className="flex items-center gap-2">
                  <div className="flex-1 min-w-0">
                    <CustomSelect
                      value={ruleId}
                      onChange={setRuleId}
                      options={rules.map((r) => ({ value: r.rule_id, label: r.name }))}
                      placeholder="Select rule..."
                      emptyLabel="No rules yet"
                      disabled={rules.length === 0}
                    />
                  </div>
                  <button
                    type="button"
                    onClick={() => {
                      playScroll();
                      setShowAddRule((v) => !v);
                    }}
                    className="h-8 px-2.5 rounded-lg inline-flex items-center gap-1 text-xs font-medium text-stone-500 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100 hover:bg-stone-100 dark:hover:bg-white/[0.06] transition-colors shrink-0"
                  >
                    <Plus className="h-3.5 w-3.5" />
                    <span>{showAddRule ? 'Done' : 'Rule'}</span>
                  </button>
                </div>

                {showAddRule && (
                  <div className="flex items-center gap-1.5">
                    <input
                      type="text"
                      value={newRuleName}
                      onChange={(e) => setNewRuleName(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter') {
                          e.preventDefault();
                          handleQuickAddRule();
                        }
                      }}
                      placeholder="New rule name..."
                      className="flex-1 h-8 px-2.5 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs text-stone-900 dark:text-stone-100 placeholder:text-stone-400 dark:placeholder:text-stone-600 focus:outline-none focus:border-cherry-flesh"
                      autoFocus
                    />
                    <button
                      type="button"
                      disabled={!newRuleName.trim() || addingRule}
                      onClick={handleQuickAddRule}
                      className="btn-secondary h-8 px-2.5 shrink-0"
                    >
                      {addingRule ? '...' : 'Add'}
                    </button>
                  </div>
                )}
              </div>

              <textarea
                rows={2}
                value={violationEvidence}
                onChange={(e) => setViolationEvidence(e.target.value)}
                placeholder="Note (optional)"
                className="w-full px-3 py-2 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs text-stone-700 dark:text-stone-200 placeholder:text-stone-400 dark:placeholder:text-stone-500 focus:outline-none focus:border-cherry-flesh resize-none leading-relaxed"
              />
            </div>

            <div className="px-4 py-2.5 border-t border-stone-200/80 dark:border-white/[0.08] flex items-center justify-between gap-2">
              <span className="text-[11.5px] font-medium text-rose-500 dark:text-rose-400">
                {remainingKeys === 0 ? `-${zeroQkPenaltyPct}% rating` : ''}
              </span>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={handleAnimatedClose}
                  className="h-7 px-2.5 rounded-lg text-xs font-medium text-stone-500 dark:text-stone-400 hover:bg-stone-100 dark:hover:bg-white/[0.06] transition-colors"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={isSubmitting || !ruleId}
                  className="btn-primary h-7 px-3"
                >
                  {isSubmitting ? 'Saving...' : 'Record'}
                </button>
              </div>
            </div>
          </form>
        )}
      </div>
    </div>
  );
};
