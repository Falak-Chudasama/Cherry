import React, { useState, useEffect } from 'react';
import { X, CheckSquare, Utensils, AlertTriangle, ArrowRight, KeyRound } from 'lucide-react';
import { useEcosystem, type QuickCaptureTab } from '../../context/EcosystemContext';
import { useToast } from '../ui/ToastProvider';
import { useTheme } from '../ui/ThemeProvider';
import { api } from '../../lib/api';
import { playEnter, playBack, playFailed, playScroll } from '../../lib/sound';
import { useSlidingIndicator } from '../../hooks/useSlidingIndicator';
import { Rule } from '../../types';

export const QuickCaptureModal: React.FC = () => {
  const {
    isQuickCaptureOpen,
    quickCaptureTab,
    closeQuickCapture,
    openTaskDrawer,
    activeQuarterId,
    activePeriodType,
    todayStr,
    junkPoints,
    junkPointLimit,
    periodAccountability,
    bumpWorkspaceRevision,
  } = useEcosystem();

  const { push: toast } = useToast();
  const { isDark } = useTheme();
  const [activeTab, setActiveTab] = useState<QuickCaptureTab>(quickCaptureTab);
  const [shouldRender, setShouldRender] = useState(false);
  const [isVisible, setIsVisible] = useState(false);

  const {
    containerRef: tabContainerRef,
    setItemRef: setTabItemRef,
    pillStyle: tabPillStyle,
    activeDisplayKey: tabDisplayKey,
    getItemTextStyle: getTabTextStyle,
  } = useSlidingIndicator(activeTab, {
    deps: [isVisible, shouldRender],
    enabled: shouldRender,
    onSelect: (key) => {
      playScroll();
      setActiveTab(key as QuickCaptureTab);
    },
  });

  useEffect(() => {
    if (isQuickCaptureOpen) {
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
  }, [isQuickCaptureOpen]);

  const handleAnimatedClose = () => {
    if (!isVisible) return;
    playBack();
    setIsVisible(false);
    window.setTimeout(() => {
      closeQuickCapture();
    }, 250);
  };

  useEffect(() => {
    setActiveTab(quickCaptureTab);
  }, [quickCaptureTab]);

  // Task quick capture state
  const [taskTitle, setTaskTitle] = useState('');
  const [taskPriority, setTaskPriority] = useState<string>('P2');

  // 4-field JP form state (no presets)
  const [foodItem, setFoodItem] = useState('');
  const [baseScore, setBaseScore] = useState<string>('5');
  const [modifiers, setModifiers] = useState<string>('0');
  const [servings, setServings] = useState<string>('1');
  const [jpNotes, setJpNotes] = useState('');

  // Violation state
  const [rules, setRules] = useState<Rule[]>([]);
  const [ruleId, setRuleId] = useState('no_games');
  const [violationEvidence, setViolationEvidence] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    if (!isQuickCaptureOpen) return;
    api
      .getSettingsRules(false)
      .then((list) => {
        setRules(list || []);
        if (list && list.length > 0 && !list.some((r) => r.rule_id === ruleId)) {
          setRuleId(list[0].rule_id);
        }
      })
      .catch(() => {});
  }, [isQuickCaptureOpen]);

  if (!shouldRender) return null;

  const remainingJp = Math.max(0, Math.round((junkPointLimit - junkPoints) * 100) / 100);
  const remainingKeys = periodAccountability?.remaining_keys ?? 3;

  const parsedBase = parseFloat(baseScore) || 0;
  const parsedMods = parseFloat(modifiers) || 0;
  const parsedServings = parseFloat(servings) || 0;
  const previewJp = Math.round(Math.max(0, (parsedBase + parsedMods) * parsedServings) * 100) / 100;
  const willExceedLimit = junkPoints + previewJp > junkPointLimit;

  const handleCreateTask = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!taskTitle.trim()) return;
    setIsSubmitting(true);
    try {
      await api.createTask({
        title: taskTitle.trim(),
        period_id: activeQuarterId,
        quarter_id: activeQuarterId,
        period_type: activePeriodType,
        tier: 'Must Do',
        category: 'MUST',
        priority: taskPriority || undefined,
        status: 'Not started',
        target_date: todayStr,
      });
      playEnter();
      toast('success', `Created task: "${taskTitle.trim()}"`);
      bumpWorkspaceRevision();
      setTaskTitle('');
      closeQuickCapture();
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to create task');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleOpenFullTaskDrawer = () => {
    const title = taskTitle.trim();
    closeQuickCapture();
    openTaskDrawer({
      title,
      priority: taskPriority,
      period_id: activeQuarterId,
      period_type: activePeriodType,
      mode: 'create',
    });
  };

  const handleLogDiet = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!foodItem.trim()) return;
    if (isNaN(parsedBase) || parsedBase < 0 || parsedBase > 10) {
      toast('error', 'Base Score must be between 0 and 10.');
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
            ? `Logged ${foodItem.trim()} (+${loggedJp} JP). Exceeded ${junkPointLimit} JP limit — 1 QK spent.`
            : `Logged ${foodItem.trim()} (+${loggedJp} JP). 0 QKs left — -5% rating penalty applied.`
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
      toast('error', err.message || 'Failed to log JP entry');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleRecordViolation = async (e: React.FormEvent) => {
    e.preventDefault();
    setIsSubmitting(true);
    try {
      const matched = rules.find((r) => r.rule_id === ruleId);
      const res = await api.recordViolation({
        rule_id: ruleId,
        rule_name: matched?.name || ruleId,
        evidence: violationEvidence.trim() || 'Logged via Quick Capture',
        date_str: todayStr,
        period_id: activeQuarterId,
      });
      playEnter();
      if (res.qk_spent && res.qk_spent > 0) {
        toast('info', `Recorded violation "${res.rule_name}" — 1 Quarter Key spent.`);
      } else if (res.rating_penalty && res.rating_penalty > 0) {
        toast('error', `Recorded violation "${res.rule_name}" (0 QKs left: -${res.rating_penalty} pts).`);
      } else {
        toast('info', `Recorded violation "${res.rule_name}".`);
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
      className={`fixed inset-0 z-50 flex items-start justify-center px-4 pt-14 sm:pt-16 pb-6 transition-colors duration-250 ${
        isVisible ? 'bg-black/45 pointer-events-auto' : 'bg-black/0 pointer-events-none'
      }`}
      onClick={handleAnimatedClose}
    >
      <div
        className={`island-modal w-full max-w-md max-h-[calc(100vh-5rem)] overflow-y-auto bg-white dark:bg-[#1B1B19] border border-stone-200 dark:border-[#2C2C29] p-5 shadow-2xl ${
          isVisible ? 'island-modal-open pointer-events-auto' : 'island-modal-closed pointer-events-none'
        }`}
        onClick={(e) => e.stopPropagation()}
      >
        {/* Header with Tabs */}
        <div className="flex items-center justify-between pb-4 border-b border-stone-200 dark:border-[#2C2C29]">
          <div
            ref={tabContainerRef}
            className="relative flex items-center gap-0.5 p-0.5 rounded-full bg-stone-100 dark:bg-[#141413] border border-stone-200 dark:border-[#2C2C29]"
          >
            <div
              className="absolute top-0 left-0 rounded-full bg-white dark:bg-[#262623] border border-stone-200 dark:border-[#363631] pointer-events-none"
              style={tabPillStyle}
              aria-hidden="true"
            />

            <button
              type="button"
              ref={setTabItemRef('task')}
              style={getTabTextStyle('task', isDark ? '#FAFAF9' : '#1C1917', isDark ? '#A8A29E' : '#57534E')}
              onClick={() => {
                playScroll();
                setActiveTab('task');
              }}
              className={`relative z-10 flex items-center gap-1.5 h-7 px-2.5 rounded-full text-xs font-medium transition-colors duration-300 ease-out ${
                tabDisplayKey === 'task'
                  ? 'text-stone-900 dark:text-stone-50'
                  : 'text-stone-600 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-200'
              }`}
            >
              <CheckSquare className="h-3.5 w-3.5" />
              <span>Task</span>
            </button>

            <button
              type="button"
              ref={setTabItemRef('diet')}
              style={getTabTextStyle('diet', isDark ? '#FAFAF9' : '#1C1917', isDark ? '#A8A29E' : '#57534E')}
              onClick={() => {
                playScroll();
                setActiveTab('diet');
              }}
              className={`relative z-10 flex items-center gap-1.5 h-7 px-2.5 rounded-full text-xs font-medium transition-colors duration-300 ease-out ${
                tabDisplayKey === 'diet'
                  ? 'text-stone-900 dark:text-stone-50'
                  : 'text-stone-600 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-200'
              }`}
            >
              <Utensils className="h-3.5 w-3.5" />
              <span>Junk Points</span>
            </button>

            <button
              type="button"
              ref={setTabItemRef('violation')}
              style={getTabTextStyle('violation', isDark ? '#FAFAF9' : '#1C1917', isDark ? '#A8A29E' : '#57534E')}
              onClick={() => {
                playScroll();
                setActiveTab('violation');
              }}
              className={`relative z-10 flex items-center gap-1.5 h-7 px-2.5 rounded-full text-xs font-medium transition-colors duration-300 ease-out ${
                tabDisplayKey === 'violation'
                  ? 'text-stone-900 dark:text-stone-50'
                  : 'text-stone-600 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-200'
              }`}
            >
              <AlertTriangle className="h-3.5 w-3.5" />
              <span>Violation</span>
            </button>
          </div>

          <button
            type="button"
            onClick={handleAnimatedClose}
            className="h-7 w-7 flex items-center justify-center rounded-md text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {/* Tab 1: Task Quick Capture */}
        {activeTab === 'task' && (
          <form onSubmit={handleCreateTask} className="mt-4 space-y-4">
            <div>
              <label className="block text-xs font-medium text-stone-500 dark:text-stone-400 mb-1">
                Task title
              </label>
              <input
                type="text"
                autoFocus
                value={taskTitle}
                onChange={(e) => setTaskTitle(e.target.value)}
                placeholder="What needs to get done?"
                className="box-input w-full h-10 px-3.5 rounded-lg text-sm font-medium focus:outline-none focus:border-cherry-flesh"
              />
            </div>

            <div className="flex items-center justify-between gap-3">
              <div>
                <label className="block text-xs font-medium text-stone-500 dark:text-stone-400 mb-1">
                  Priority
                </label>
                <div className="flex items-center gap-1">
                  {['P1', 'P2', 'P3'].map((p) => (
                    <button
                      key={p}
                      type="button"
                      onClick={() => setTaskPriority(p)}
                      className={`h-7 px-2.5 rounded-md text-xs font-medium tabular-nums transition ${
                        taskPriority === p
                          ? 'bg-cherry-flesh text-white shadow-xs'
                          : 'bg-stone-100 dark:bg-stone-800 text-stone-600 dark:text-stone-400 hover:bg-stone-200 dark:hover:bg-stone-700'
                      }`}
                    >
                      {p}
                    </button>
                  ))}
                </div>
              </div>

              <div className="text-right">
                <span className="block text-xs font-medium text-stone-500 dark:text-stone-400 mb-1">
                  Target period
                </span>
                <span className="inline-block px-2.5 py-1 rounded-md text-xs tabular-nums font-medium bg-stone-100 dark:bg-stone-800 text-stone-700 dark:text-stone-300">
                  {activeQuarterId}
                </span>
              </div>
            </div>

            <div className="pt-2 flex items-center justify-between gap-2 border-t border-black/5 dark:border-white/10">
              <button
                type="button"
                onClick={handleOpenFullTaskDrawer}
                className="flex items-center gap-1 text-xs font-semibold text-cherry-600 dark:text-cherry-300 hover:underline"
              >
                <span>More options → Open Drawer</span>
                <ArrowRight className="h-3.5 w-3.5" />
              </button>

              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={closeQuickCapture}
                  className="btn-secondary h-8 px-3.5"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={!taskTitle.trim() || isSubmitting}
                  className="btn-primary h-8 px-4"
                >
                  {isSubmitting ? 'Adding...' : 'Add Task'}
                </button>
              </div>
            </div>
          </form>
        )}

        {/* Tab 2: 4-Field Junk Points Capture */}
        {activeTab === 'diet' && (
          <form onSubmit={handleLogDiet} className="mt-4 space-y-3.5">
            <div
              className={`flex items-center justify-between p-3 rounded-lg border text-xs ${
                junkPoints > junkPointLimit
                  ? 'bg-rose-500/10 border-rose-500/25 text-rose-700 dark:text-rose-300'
                  : 'bg-amber-500/10 border-amber-500/25 text-amber-800 dark:text-amber-300'
              }`}
            >
              <span className="font-medium">
                {activeQuarterId} Budget: {junkPointLimit} JP
              </span>
              <span className="font-semibold tabular-nums">
                {junkPoints} / {junkPointLimit} ({remainingJp} left)
              </span>
            </div>

            <div>
              <label className="block text-xs font-medium text-stone-500 dark:text-stone-400 mb-1">
                Item
              </label>
              <input
                type="text"
                autoFocus
                value={foodItem}
                onChange={(e) => setFoodItem(e.target.value)}
                placeholder="e.g. Loaded Fries, Soda, Pizza..."
                className="box-input w-full h-9 px-3 rounded-lg text-sm font-medium focus:outline-none focus:border-cherry-flesh"
              />
            </div>

            <div className="grid grid-cols-3 gap-2.5">
              <div>
                <label className="block text-xs font-medium text-stone-500 dark:text-stone-400 mb-1">
                  Base score (0–10)
                </label>
                <input
                  type="number"
                  min="0"
                  max="10"
                  step="0.5"
                  value={baseScore}
                  onChange={(e) => setBaseScore(e.target.value)}
                  className="box-input w-full h-9 px-3 rounded-lg text-sm tabular-nums font-semibold focus:outline-none focus:border-cherry-flesh"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-stone-500 dark:text-stone-400 mb-1">
                  Modifiers (+N)
                </label>
                <input
                  type="number"
                  min="0"
                  step="0.5"
                  value={modifiers}
                  onChange={(e) => setModifiers(e.target.value)}
                  className="box-input w-full h-9 px-3 rounded-lg text-sm tabular-nums font-semibold focus:outline-none focus:border-cherry-flesh"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-stone-500 dark:text-stone-400 mb-1">
                  Servings (×N)
                </label>
                <input
                  type="number"
                  min="0.25"
                  step="0.25"
                  value={servings}
                  onChange={(e) => setServings(e.target.value)}
                  className="box-input w-full h-9 px-3 rounded-lg text-sm tabular-nums font-semibold focus:outline-none focus:border-cherry-flesh"
                />
              </div>
            </div>

            <div className="box-card rounded-lg px-3 py-2 flex items-center justify-between text-xs">
              <span className="text-stone-500 dark:text-stone-400 tabular-nums">
                ({parsedBase} + {parsedMods}) × {parsedServings}
              </span>
              <span className="tabular-nums font-semibold text-stone-900 dark:text-stone-100">
                = {previewJp} JP
              </span>
            </div>

            {willExceedLimit && previewJp > 0 && (
              <div className="text-[11px] font-medium text-rose-600 dark:text-rose-400 flex items-center gap-1.5">
                <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
                <span>
                  {remainingKeys > 0
                    ? `Exceeds period limit — logs a violation & spends 1 QK (${remainingKeys} left).`
                    : 'Exceeds limit with 0 QKs left — deducts -5% rating.'}
                </span>
              </div>
            )}

            <div>
              <input
                type="text"
                value={jpNotes}
                onChange={(e) => setJpNotes(e.target.value)}
                placeholder="Optional note (extra salty, sugary, colors...)"
                className="box-input w-full h-8 px-3 rounded-lg text-xs focus:outline-none focus:border-cherry-flesh"
              />
            </div>

            <div className="pt-2 flex items-center justify-end gap-2 border-t border-black/5 dark:border-white/10">
              <button
                type="button"
                onClick={closeQuickCapture}
                className="btn-secondary h-8 px-3.5"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={!foodItem.trim() || isSubmitting}
                className="h-7 px-2.5 rounded-[7px] text-xs font-medium bg-amber-600 hover:bg-amber-700 text-white disabled:opacity-45 transition-colors"
              >
                {isSubmitting ? 'Logging...' : `Log +${previewJp} JP`}
              </button>
            </div>
          </form>
        )}

        {/* Tab 3: Violation / Bad Habit Capture */}
        {activeTab === 'violation' && (
          <form onSubmit={handleRecordViolation} className="mt-4 space-y-4">
            <div className="flex items-center justify-between p-3 rounded-lg bg-stone-100 dark:bg-[#141413] border border-stone-200 dark:border-[#2C2C29] text-xs">
              <span className="inline-flex items-center gap-1.5 font-medium text-stone-700 dark:text-stone-300">
                <KeyRound className="h-3.5 w-3.5 text-cherry-flesh" />
                <span>Quarter Keys Remaining</span>
              </span>
              <span className="tabular-nums font-semibold text-stone-900 dark:text-stone-100">
                {remainingKeys} {remainingKeys > 0 ? '(Shield active)' : '(0 left: -5% rating)'}
              </span>
            </div>

            <div>
              <label className="block text-xs font-medium text-stone-500 dark:text-stone-400 mb-1">
                Rule or bad habit violated
              </label>
              <select
                value={ruleId}
                onChange={(e) => setRuleId(e.target.value)}
                className="box-input w-full h-10 px-3 rounded-lg text-xs font-medium focus:outline-none focus:border-cherry-flesh"
              >
                {rules.map((r) => (
                  <option key={r.rule_id} value={r.rule_id}>
                    {r.name}
                  </option>
                ))}
                <option value="custom">Other unproductive habit / rule breach</option>
              </select>
            </div>

            <div>
              <label className="block text-xs font-medium text-stone-500 dark:text-stone-400 mb-1">
                Evidence or what happened
              </label>
              <textarea
                rows={2}
                value={violationEvidence}
                onChange={(e) => setViolationEvidence(e.target.value)}
                placeholder="e.g. Watched a movie, broke No Games..."
                className="box-input w-full p-3 rounded-lg text-xs font-medium focus:outline-none focus:border-cherry-flesh"
              />
            </div>

            <div className="pt-2 flex items-center justify-end gap-2 border-t border-black/5 dark:border-white/10">
              <button
                type="button"
                onClick={closeQuickCapture}
                className="btn-secondary h-8 px-3.5"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={isSubmitting}
                className="btn-primary h-8 px-4"
              >
                {isSubmitting ? 'Recording...' : 'Record Violation'}
              </button>
            </div>
          </form>
        )}
      </div>
    </div>
  );
};
