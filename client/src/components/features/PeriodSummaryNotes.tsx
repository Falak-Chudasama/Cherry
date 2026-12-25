import React, { useEffect, useState } from 'react';
import {
  FileText,
  KeyRound,
  Utensils,
  AlertTriangle,
  Save,
  Loader2,
  Trash2,
  ChevronDown,
  ChevronUp,
} from 'lucide-react';
import { api } from '../../lib/api';
import { useToast } from '../ui/ToastProvider';
import { useEcosystem } from '../../context/EcosystemContext';
import { playEnter, playBack, playFailed, playScroll } from '../../lib/sound';
import { PeriodAccountability, PeriodSummary } from '../../types';

interface PeriodSummaryNotesProps {
  periodId: string;
  isActivePeriod: boolean;
}

export const PeriodSummaryNotes: React.FC<PeriodSummaryNotesProps> = ({
  periodId,
  isActivePeriod,
}) => {
  const { workspaceRevision, bumpWorkspaceRevision, openQuickCapture } = useEcosystem();
  const { push: toast } = useToast();

  const [summary, setSummary] = useState<PeriodSummary | null>(null);
  const [accountability, setAccountability] = useState<PeriodAccountability | null>(null);
  const [loading, setLoading] = useState(true);
  const [summaryNotes, setSummaryNotes] = useState('');
  const [notes, setNotes] = useState('');
  const [savingNotes, setSavingNotes] = useState(false);
  const [showLogs, setShowLogs] = useState(false);

  const loadSummary = async () => {
    setLoading(true);
    try {
      const [sumRes, accRes] = await Promise.allSettled([
        api.getPeriodSummary(periodId),
        api.getPeriodAccountability(periodId),
      ]);
      if (sumRes.status === 'fulfilled') {
        setSummary(sumRes.value);
        setSummaryNotes(sumRes.value.summary_notes || '');
        setNotes(sumRes.value.notes || '');
      }
      if (accRes.status === 'fulfilled') {
        setAccountability(accRes.value);
      }
    } catch {
      // ignore offline
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadSummary();
  }, [periodId, workspaceRevision]);

  const handleSaveNotes = async () => {
    setSavingNotes(true);
    try {
      const updated = await api.updatePeriodNotes(periodId, {
        summary_notes: summaryNotes,
        notes,
      });
      setSummary(updated);
      playEnter();
      toast('success', `Saved notes for ${periodId}`);
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to save notes');
    } finally {
      setSavingNotes(false);
    }
  };

  const handleDeleteJp = async (entryId: string, item: string) => {
    try {
      await api.deleteJunkPoint(entryId);
      playBack();
      toast('info', `Removed JP entry "${item}"`);
      bumpWorkspaceRevision();
    } catch {
      playFailed();
      toast('error', 'Failed to delete JP entry');
    }
  };

  const handleDeleteViolation = async (violationId: string) => {
    try {
      await api.deleteViolation(violationId);
      playBack();
      toast('info', 'Removed violation record');
      bumpWorkspaceRevision();
    } catch {
      playFailed();
      toast('error', 'Failed to delete violation');
    }
  };

  const jpEntries = accountability?.jp_summary?.entries || [];
  const violations = accountability?.violations || [];
  const hasNotesChanges =
    summary !== null &&
    (summaryNotes !== (summary.summary_notes || '') || notes !== (summary.notes || ''));

  return (
    <section className="box-panel rounded-xl overflow-hidden">
      <div className="px-4 py-3 border-b border-stone-200 dark:border-[#2C2C29] bg-stone-50/70 dark:bg-[#171715] flex items-center justify-between gap-2 flex-wrap">
        <div className="flex items-center gap-2">
          <FileText className="h-3.5 w-3.5 text-cherry-flesh" />
          <h2 className="text-xs font-semibold uppercase tracking-wider text-stone-800 dark:text-stone-200">
            Period Summary, Accountability & Notes
          </h2>
        </div>

        <div className="flex items-center gap-2">
          {isActivePeriod && (
            <>
              <button
                type="button"
                onClick={() => {
                  playEnter();
                  openQuickCapture('diet');
                }}
                className="btn-secondary h-7 px-3 text-[11px]"
              >
                <Utensils className="h-3 w-3 text-amber-600" />
                <span>+ Log JP</span>
              </button>
              <button
                type="button"
                onClick={() => {
                  playEnter();
                  openQuickCapture('violation');
                }}
                className="btn-secondary h-7 px-3 text-[11px]"
              >
                <AlertTriangle className="h-3 w-3 text-rose-500" />
                <span>+ Violation</span>
              </button>
            </>
          )}

          <button
            type="button"
            onClick={() => {
              playScroll();
              setShowLogs((v) => !v);
            }}
            className="btn-secondary h-7 px-3 text-[11px]"
          >
            <span>Logs ({jpEntries.length + violations.length})</span>
            {showLogs ? <ChevronUp className="h-3 w-3" /> : <ChevronDown className="h-3 w-3" />}
          </button>
        </div>
      </div>

      {loading && !summary ? (
        <div className="p-6 flex justify-center">
          <Loader2 className="h-5 w-5 animate-spin text-stone-400" />
        </div>
      ) : summary ? (
        <div className="p-4 space-y-4">
          {/* Summary Stats Row */}
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
            <div className="box-card rounded-lg p-3">
              <div className="text-[11px] font-medium text-stone-500 dark:text-stone-400 flex items-center justify-between">
                <span>Junk Points</span>
                <Utensils className="h-3 w-3 text-amber-600" />
              </div>
              <div
                className={`mt-1 text-lg font-bold font-mono ${
                  summary.jp_exceeded
                    ? 'text-rose-600 dark:text-rose-400'
                    : 'text-stone-900 dark:text-stone-100'
                }`}
              >
                {summary.jp_total}
                <span className="text-xs font-normal text-stone-400"> / {summary.jp_limit}</span>
              </div>
              <div className="text-[11px] text-stone-400">
                {summary.jp_exceeded ? 'Limit exceeded' : `${summary.jp_remaining} JP left`}
              </div>
            </div>

            <div className="box-card rounded-lg p-3">
              <div className="text-[11px] font-medium text-stone-500 dark:text-stone-400 flex items-center justify-between">
                <span>Quarter Keys</span>
                <KeyRound className="h-3 w-3 text-cherry-flesh" />
              </div>
              <div className="mt-1 text-lg font-bold font-mono text-stone-900 dark:text-stone-100">
                {summary.remaining_keys}
                <span className="text-xs font-normal text-stone-400"> / {summary.initial_keys}</span>
              </div>
              <div className="text-[11px] text-stone-400">
                {summary.violations_count} violation{summary.violations_count === 1 ? '' : 's'}
              </div>
            </div>

            <div className="box-card rounded-lg p-3">
              <div className="text-[11px] font-medium text-stone-500 dark:text-stone-400">
                Bad Days & Missed
              </div>
              <div className="mt-1 text-lg font-bold font-mono text-stone-900 dark:text-stone-100">
                {summary.bad_days_count}
                <span className="text-xs font-normal text-stone-400">
                  {' '}
                  · {summary.tasks_missed} missed
                </span>
              </div>
              <div className="text-[11px] text-stone-400">
                {summary.tasks_done}/{summary.tasks_total} tasks done
              </div>
            </div>

            <div className="box-card rounded-lg p-3">
              <div className="text-[11px] font-medium text-stone-500 dark:text-stone-400">
                Period Rating
              </div>
              <div className="mt-1 text-lg font-bold font-mono text-stone-900 dark:text-stone-100">
                {summary.end_percent !== null && summary.end_percent !== undefined
                  ? `${summary.end_percent}%`
                  : summary.start_rating !== null && summary.start_rating !== undefined
                  ? `${summary.start_rating} (Start)`
                  : 'In Progress'}
              </div>
              <div className="text-[11px] text-stone-400">
                {summary.end_tier || (summary.status === 'closed' ? 'Settled' : 'Active')}
              </div>
            </div>
          </div>

          {/* Expandable JP & Violation Audit Logs */}
          {showLogs && (
            <div className="grid grid-cols-1 md:grid-cols-2 gap-3 pt-1">
              <div className="box-card rounded-lg p-3 space-y-2">
                <h4 className="text-[11px] font-semibold uppercase tracking-wider text-stone-500 dark:text-stone-400">
                  JP Entries ({jpEntries.length})
                </h4>
                {jpEntries.length === 0 ? (
                  <p className="text-xs text-stone-400">No junk food entries logged this period.</p>
                ) : (
                  <div className="space-y-1.5 max-h-48 overflow-y-auto">
                    {jpEntries.map((entry) => (
                      <div
                        key={entry.entry_id}
                        className="flex items-center justify-between gap-2 text-xs py-1 border-b border-stone-200/60 dark:border-[#2E2E2B] last:border-0"
                      >
                        <div className="min-w-0">
                          <span className="font-semibold text-stone-800 dark:text-stone-200 truncate block">
                            {entry.food_item}
                          </span>
                          <span className="text-[11px] font-mono text-stone-400">
                            {entry.date_str}
                            {entry.base_score !== null && entry.base_score !== undefined
                              ? ` · (${entry.base_score}+${entry.modifiers ?? 0})×${entry.servings ?? 1}`
                              : ''}
                          </span>
                        </div>
                        <div className="flex items-center gap-2 shrink-0">
                          <span
                            className={`font-mono font-bold ${
                              entry.exceeded_limit
                                ? 'text-rose-600 dark:text-rose-400'
                                : 'text-amber-700 dark:text-amber-300'
                            }`}
                          >
                            +{entry.jp_value} JP
                          </span>
                          {isActivePeriod && (
                            <button
                              type="button"
                              onClick={() => handleDeleteJp(entry.entry_id, entry.food_item)}
                              className="text-stone-400 hover:text-rose-500"
                              title="Delete JP entry"
                            >
                              <Trash2 className="h-3.5 w-3.5" />
                            </button>
                          )}
                        </div>
                      </div>
                    ))}
                  </div>
                )}
              </div>

              <div className="box-card rounded-lg p-3 space-y-2">
                <h4 className="text-[11px] font-semibold uppercase tracking-wider text-stone-500 dark:text-stone-400">
                  Violations ({violations.length})
                </h4>
                {violations.length === 0 ? (
                  <p className="text-xs text-stone-400">Clean period — zero violations recorded.</p>
                ) : (
                  <div className="space-y-1.5 max-h-48 overflow-y-auto">
                    {violations.map((v) => (
                      <div
                        key={v.violation_id}
                        className="flex items-center justify-between gap-2 text-xs py-1 border-b border-stone-200/60 dark:border-[#2E2E2B] last:border-0"
                      >
                        <div className="min-w-0">
                          <span className="font-semibold text-stone-800 dark:text-stone-200 truncate block">
                            {v.rule_name}
                          </span>
                          <span className="text-[11px] text-stone-400 truncate block">
                            {v.date_str} · {v.evidence}
                          </span>
                        </div>
                        <div className="flex items-center gap-2 shrink-0">
                          <span className="font-mono text-[11px] font-semibold px-2 py-0.5 rounded-full bg-rose-500/10 text-rose-600 dark:text-rose-400">
                            {v.qk_spent && v.qk_spent > 0
                              ? `-${v.qk_spent} QK`
                              : v.rating_penalty && v.rating_penalty > 0
                              ? `-${v.rating_penalty} pts`
                              : 'Logged'}
                          </span>
                          {isActivePeriod && (
                            <button
                              type="button"
                              onClick={() => handleDeleteViolation(v.violation_id)}
                              className="text-stone-400 hover:text-rose-500"
                              title="Delete violation"
                            >
                              <Trash2 className="h-3.5 w-3.5" />
                            </button>
                          )}
                        </div>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            </div>
          )}

          {/* Summary & Notes Editors */}
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3 pt-1">
            <div className="space-y-1.5">
              <label className="block text-[11px] font-semibold uppercase tracking-wider text-stone-500 dark:text-stone-400">
                Quarter Summary
              </label>
              <textarea
                rows={3}
                value={summaryNotes}
                onChange={(e) => setSummaryNotes(e.target.value)}
                placeholder="How did this Quarter go? Key wins, misses, discipline verdict..."
                className="box-input w-full p-3 rounded-lg text-xs leading-relaxed resize-y focus:outline-none focus:border-cherry-flesh"
              />
            </div>

            <div className="space-y-1.5">
              <label className="block text-[11px] font-semibold uppercase tracking-wider text-stone-500 dark:text-stone-400">
                Quarter Notes & Observations
              </label>
              <textarea
                rows={3}
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
                placeholder="Scratchpad, adjustments for next Quarter, habits to fix..."
                className="box-input w-full p-3 rounded-lg text-xs leading-relaxed resize-y focus:outline-none focus:border-cherry-flesh"
              />
            </div>
          </div>

          <div className="flex justify-end">
            <button
              type="button"
              onClick={handleSaveNotes}
              disabled={savingNotes || !hasNotesChanges}
              className="btn-primary h-8 px-4"
            >
              {savingNotes ? (
                <Loader2 className="h-3.5 w-3.5 animate-spin" />
              ) : (
                <>
                  <Save className="h-3.5 w-3.5" />
                  <span>Save Notes</span>
                </>
              )}
            </button>
          </div>
        </div>
      ) : null}
    </section>
  );
};
