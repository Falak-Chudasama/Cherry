import React, { useEffect, useRef, useState } from 'react';
import {
  Pin,
  Lightbulb,
  FileText,
  Utensils,
  AlertTriangle,
  Plus,
  Trash2,
  Loader2,
  ChevronDown,
  ChevronUp,
  Check,
} from 'lucide-react';
import { api } from '../../lib/api';
import { readCache, writeCache, hasCacheKey, cacheKeys } from '../../lib/cache';
import { useToast } from '../ui/ToastProvider';
import { useEcosystem } from '../../context/EcosystemContext';
import { playEnter, playBack, playFailed, playScroll } from '../../lib/sound';
import { PeriodAccountability, PeriodListItem, PeriodSummary } from '../../types';

interface PeriodSummaryNotesProps {
  periodId: string;
  isActivePeriod: boolean;
}

function makeItemId(): string {
  return typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

export const PeriodSummaryNotes: React.FC<PeriodSummaryNotesProps> = ({
  periodId,
  isActivePeriod,
}) => {
  const { workspaceRevision, bumpWorkspaceRevision, openQuickCapture } = useEcosystem();
  const { push: toast } = useToast();

  const bootSum = readCache<PeriodSummary>(cacheKeys.periodSummary(periodId));
  const bootAcc = readCache<PeriodAccountability>(cacheKeys.periodAccountability(periodId));

  const [summary, setSummary] = useState<PeriodSummary | null>(bootSum);
  const [accountability, setAccountability] = useState<PeriodAccountability | null>(bootAcc);
  const [loading, setLoading] = useState(!bootSum);

  const [noticeItems, setNoticeItems] = useState<PeriodListItem[]>(bootSum?.notice_items || []);
  const [insightItems, setInsightItems] = useState<PeriodListItem[]>(bootSum?.insight_items || []);
  const [summaryNotes, setSummaryNotes] = useState(bootSum?.summary_notes || '');

  const [newNotice, setNewNotice] = useState('');
  const [newInsight, setNewInsight] = useState('');
  const [savingSummary, setSavingSummary] = useState(false);
  const [showLogs, setShowLogs] = useState(false);

  // Guard against stale in-flight fetches overwriting newer optimistic edits
  const loadSeqRef = useRef(0);
  const mutatingNoticesRef = useRef(false);
  const mutatingInsightsRef = useRef(false);
  const noticeItemsRef = useRef<PeriodListItem[]>(noticeItems);
  const insightItemsRef = useRef<PeriodListItem[]>(insightItems);
  noticeItemsRef.current = noticeItems;
  insightItemsRef.current = insightItems;

  const syncFromSummary = (data: PeriodSummary, respectInFlight = false) => {
    setSummary(data);
    if (Array.isArray(data.notice_items) && !(respectInFlight && mutatingNoticesRef.current)) {
      setNoticeItems(data.notice_items);
      noticeItemsRef.current = data.notice_items;
    }
    if (Array.isArray(data.insight_items) && !(respectInFlight && mutatingInsightsRef.current)) {
      setInsightItems(data.insight_items);
      insightItemsRef.current = data.insight_items;
    }
    setSummaryNotes(data.summary_notes || '');
  };

  const loadSummary = async (showSpinner = false) => {
    const seq = ++loadSeqRef.current;
    if (showSpinner) setLoading(true);
    try {
      const [sumRes, accRes] = await Promise.allSettled([
        api.getPeriodSummary(periodId),
        api.getPeriodAccountability(periodId),
      ]);
      if (seq !== loadSeqRef.current) return;
      if (sumRes.status === 'fulfilled') {
        syncFromSummary(sumRes.value, true);
        writeCache(cacheKeys.periodSummary(periodId), sumRes.value);
      }
      if (accRes.status === 'fulfilled') {
        setAccountability(accRes.value);
        writeCache(cacheKeys.periodAccountability(periodId), accRes.value);
      }
    } catch {
      // ignore offline
    } finally {
      if (seq === loadSeqRef.current) setLoading(false);
    }
  };

  useEffect(() => {
    const cachedSum = hasCacheKey(cacheKeys.periodSummary(periodId))
      ? readCache<PeriodSummary>(cacheKeys.periodSummary(periodId))
      : null;
    const cachedAcc = hasCacheKey(cacheKeys.periodAccountability(periodId))
      ? readCache<PeriodAccountability>(cacheKeys.periodAccountability(periodId))
      : null;
    if (cachedSum) {
      syncFromSummary(cachedSum, true);
      setLoading(false);
    }
    if (cachedAcc) {
      setAccountability(cachedAcc);
    }
    loadSummary(!cachedSum);
  }, [periodId, workspaceRevision]);

  const persistNotices = async (next: PeriodListItem[]) => {
    const prev = noticeItemsRef.current;
    loadSeqRef.current += 1;
    mutatingNoticesRef.current = true;
    noticeItemsRef.current = next;
    setNoticeItems(next);
    try {
      const updated = await api.updatePeriodNotes(periodId, { notice_items: next });
      if (!Array.isArray(updated.notice_items)) {
        noticeItemsRef.current = prev;
        setNoticeItems(prev);
        playFailed();
        toast('error', 'Restart fruit-cherry backend to enable Notes.');
        return;
      }
      setSummary(updated);
      setNoticeItems(updated.notice_items);
      noticeItemsRef.current = updated.notice_items;
      writeCache(cacheKeys.periodSummary(periodId), updated);
    } catch (err: any) {
      noticeItemsRef.current = prev;
      setNoticeItems(prev);
      playFailed();
      toast('error', err.message || 'Failed to save note');
    } finally {
      mutatingNoticesRef.current = false;
    }
  };

  const persistInsights = async (next: PeriodListItem[]) => {
    const prev = insightItemsRef.current;
    loadSeqRef.current += 1;
    mutatingInsightsRef.current = true;
    insightItemsRef.current = next;
    setInsightItems(next);
    try {
      const updated = await api.updatePeriodNotes(periodId, { insight_items: next });
      if (!Array.isArray(updated.insight_items)) {
        insightItemsRef.current = prev;
        setInsightItems(prev);
        playFailed();
        toast('error', 'Restart fruit-cherry backend to enable Insights.');
        return;
      }
      setSummary(updated);
      setInsightItems(updated.insight_items);
      insightItemsRef.current = updated.insight_items;
      writeCache(cacheKeys.periodSummary(periodId), updated);
    } catch (err: any) {
      insightItemsRef.current = prev;
      setInsightItems(prev);
      playFailed();
      toast('error', err.message || 'Failed to save insight');
    } finally {
      mutatingInsightsRef.current = false;
    }
  };

  const handleAddNotice = async (e: React.FormEvent) => {
    e.preventDefault();
    const text = newNotice.trim();
    if (!text) return;
    setNewNotice('');
    playEnter();
    await persistNotices([
      ...noticeItemsRef.current,
      { id: makeItemId(), text, created_at: new Date().toISOString() },
    ]);
  };

  const handleRemoveNotice = async (id: string) => {
    playBack();
    await persistNotices(noticeItemsRef.current.filter((item) => item.id !== id));
  };

  const handleAddInsight = async (e: React.FormEvent) => {
    e.preventDefault();
    const text = newInsight.trim();
    if (!text) return;
    setNewInsight('');
    playEnter();
    await persistInsights([
      ...insightItemsRef.current,
      { id: makeItemId(), text, created_at: new Date().toISOString() },
    ]);
  };

  const handleRemoveInsight = async (id: string) => {
    playBack();
    await persistInsights(insightItemsRef.current.filter((item) => item.id !== id));
  };

  const handleSaveSummary = async () => {
    setSavingSummary(true);
    try {
      const updated = await api.updatePeriodNotes(periodId, { summary_notes: summaryNotes });
      syncFromSummary(updated);
      writeCache(cacheKeys.periodSummary(periodId), updated);
      playEnter();
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to save summary');
    } finally {
      setSavingSummary(false);
    }
  };

  const handleDeleteJp = async (entryId: string, item: string) => {
    try {
      await api.deleteJunkPoint(entryId);
      playBack();
      toast('info', `Removed "${item}"`);
      bumpWorkspaceRevision();
    } catch {
      playFailed();
      toast('error', 'Failed to delete entry');
    }
  };

  const handleDeleteViolation = async (violationId: string) => {
    try {
      await api.deleteViolation(violationId);
      playBack();
      toast('info', 'Removed violation');
      bumpWorkspaceRevision();
    } catch {
      playFailed();
      toast('error', 'Failed to delete violation');
    }
  };

  const jpEntries = accountability?.jp_summary?.entries || [];
  const violations = accountability?.violations || [];
  const totalLogs = jpEntries.length + violations.length;
  const summaryDirty = summary !== null && summaryNotes !== (summary.summary_notes || '');

  return (
    <section id="period-notes" className="box-panel rounded-xl overflow-hidden">
      {/* Compact inline metrics & action bar */}
      <div className="px-4 py-2.5 border-b border-stone-200 dark:border-[#2C2C29] bg-stone-50/60 dark:bg-[#171715] flex items-center justify-between gap-3 flex-wrap">
        <div className="flex items-center gap-4 flex-wrap text-xs tabular-nums">
          <div className="flex items-center gap-1.5">
            <span className="text-stone-400 dark:text-stone-500">JP</span>
            <span
              className={`font-semibold ${
                summary?.jp_exceeded
                  ? 'text-rose-600 dark:text-rose-400'
                  : 'text-stone-800 dark:text-stone-100'
              }`}
            >
              {summary ? `${summary.jp_total}/${summary.jp_limit}` : '—'}
            </span>
          </div>
          <span className="h-3 w-px bg-stone-200 dark:bg-[#2E2E2B]" aria-hidden="true" />
          <div className="flex items-center gap-1.5">
            <span className="text-stone-400 dark:text-stone-500">Keys</span>
            <span className="font-semibold text-stone-800 dark:text-stone-100">
              {summary ? `${summary.remaining_keys}/${summary.initial_keys}` : '—'}
            </span>
          </div>
          <span className="h-3 w-px bg-stone-200 dark:bg-[#2E2E2B]" aria-hidden="true" />
          <div className="flex items-center gap-1.5">
            <span className="text-stone-400 dark:text-stone-500">Violations</span>
            <span className="font-semibold text-stone-800 dark:text-stone-100">
              {summary ? summary.violations_count : '—'}
            </span>
          </div>
          <span className="h-3 w-px bg-stone-200 dark:bg-[#2E2E2B] hidden sm:block" aria-hidden="true" />
          <div className="hidden sm:flex items-center gap-1.5">
            <span className="text-stone-400 dark:text-stone-500">Bad days</span>
            <span className="font-semibold text-stone-800 dark:text-stone-100">
              {summary ? summary.bad_days_count : '—'}
            </span>
          </div>
          {summary && summary.end_percent !== null && summary.end_percent !== undefined && (
            <>
              <span className="h-3 w-px bg-stone-200 dark:bg-[#2E2E2B] hidden sm:block" aria-hidden="true" />
              <div className="hidden sm:flex items-center gap-1.5">
                <span className="text-stone-400 dark:text-stone-500">Close</span>
                <span className="font-semibold text-stone-800 dark:text-stone-100">
                  {summary.end_percent}%
                </span>
              </div>
            </>
          )}
        </div>

        <div className="flex items-center gap-1.5">
          {isActivePeriod && (
            <>
              <button
                type="button"
                onClick={() => {
                  playEnter();
                  openQuickCapture('diet');
                }}
                className="btn-secondary h-7 px-2.5"
              >
                <Utensils className="h-3 w-3 text-amber-500" />
                <span>Log JP</span>
              </button>
              <button
                type="button"
                onClick={() => {
                  playEnter();
                  openQuickCapture('violation');
                }}
                className="btn-secondary h-7 px-2.5"
              >
                <AlertTriangle className="h-3 w-3 text-rose-500" />
                <span>Violation</span>
              </button>
            </>
          )}

          {totalLogs > 0 && (
            <button
              type="button"
              onClick={() => {
                playScroll();
                setShowLogs((v) => !v);
              }}
              className="btn-secondary h-7 px-2.5 tabular-nums"
            >
              <span>Logs ({totalLogs})</span>
              {showLogs ? <ChevronUp className="h-3 w-3" /> : <ChevronDown className="h-3 w-3" />}
            </button>
          )}
        </div>
      </div>

      {/* Expandable minimal audit logs */}
      {showLogs && totalLogs > 0 && (
        <div className="grid grid-cols-1 md:grid-cols-2 divide-y md:divide-y-0 md:divide-x divide-stone-200 dark:divide-[#2C2C29] border-b border-stone-200 dark:border-[#2C2C29] bg-stone-50/40 dark:bg-[#151514]">
          <div className="p-3.5 space-y-1.5">
            <div className="text-[11px] font-medium text-stone-400 dark:text-stone-500 pb-0.5">
              JP entries ({jpEntries.length})
            </div>
            {jpEntries.length === 0 ? (
              <div className="text-xs text-stone-400 dark:text-stone-500 py-1">—</div>
            ) : (
              <div className="divide-y divide-stone-200/70 dark:divide-[#282825] max-h-44 overflow-y-auto">
                {jpEntries.map((entry) => (
                  <div
                    key={entry.entry_id}
                    className="py-1.5 flex items-center justify-between gap-2 text-xs group"
                  >
                    <div className="min-w-0 flex items-center gap-2">
                      <span className="font-medium text-stone-800 dark:text-stone-200 truncate">
                        {entry.food_item}
                      </span>
                      <span className="text-[11px] tabular-nums text-stone-400 shrink-0">
                        {entry.date_str.slice(5)}
                      </span>
                    </div>
                    <div className="flex items-center gap-2 shrink-0">
                      <span
                        className={`tabular-nums font-semibold ${
                          entry.exceeded_limit
                            ? 'text-rose-600 dark:text-rose-400'
                            : 'text-amber-600 dark:text-amber-400'
                        }`}
                      >
                        +{entry.jp_value}
                      </span>
                      {isActivePeriod && (
                        <button
                          type="button"
                          onClick={() => handleDeleteJp(entry.entry_id, entry.food_item)}
                          className="text-stone-400 hover:text-rose-500 opacity-0 group-hover:opacity-100 transition-opacity"
                          aria-label="Delete JP entry"
                        >
                          <Trash2 className="h-3 w-3" />
                        </button>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>

          <div className="p-3.5 space-y-1.5">
            <div className="text-[11px] font-medium text-stone-400 dark:text-stone-500 pb-0.5">
              Violations ({violations.length})
            </div>
            {violations.length === 0 ? (
              <div className="text-xs text-stone-400 dark:text-stone-500 py-1">—</div>
            ) : (
              <div className="divide-y divide-stone-200/70 dark:divide-[#282825] max-h-44 overflow-y-auto">
                {violations.map((v) => (
                  <div
                    key={v.violation_id}
                    className="py-1.5 flex items-center justify-between gap-2 text-xs group"
                  >
                    <div className="min-w-0 flex items-center gap-2">
                      <span className="font-medium text-stone-800 dark:text-stone-200 truncate">
                        {v.rule_name || v.rule_id}
                      </span>
                      <span className="text-[11px] tabular-nums text-stone-400 shrink-0">
                        {v.date_str.slice(5)}
                      </span>
                    </div>
                    <div className="flex items-center gap-2 shrink-0">
                      <span className="tabular-nums font-semibold text-rose-600 dark:text-rose-400">
                        {(v.qk_spent ?? 0) > 0
                          ? `-${v.qk_spent} key`
                          : (v.rating_penalty ?? 0) > 0
                          ? `-${v.rating_penalty}`
                          : '—'}
                      </span>
                      {isActivePeriod && (
                        <button
                          type="button"
                          onClick={() => handleDeleteViolation(v.violation_id)}
                          className="text-stone-400 hover:text-rose-500 opacity-0 group-hover:opacity-100 transition-opacity"
                          aria-label="Delete violation"
                        >
                          <Trash2 className="h-3 w-3" />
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

      {/* 3-Column Notion Board: Notes | Insights | Summary */}
      {loading && !summary ? (
        <div className="p-6 flex justify-center">
          <Loader2 className="h-4 w-4 animate-spin text-stone-400" />
        </div>
      ) : (
        <div className="grid grid-cols-1 lg:grid-cols-3 divide-y lg:divide-y-0 lg:divide-x divide-stone-200 dark:divide-[#2C2C29]">
          {/* Column 1: Notes (Notice board shown across all Quarter days) */}
          <div className="p-4 flex flex-col gap-3 min-w-0">
            <div className="flex items-center gap-1.5">
              <Pin className="h-3.5 w-3.5 text-cherry-flesh shrink-0" />
              <h3 className="text-[13px] font-semibold text-stone-900 dark:text-stone-100">
                Notes
              </h3>
            </div>

            <form onSubmit={handleAddNotice} className="flex items-center gap-1.5">
              <input
                type="text"
                value={newNotice}
                onChange={(e) => setNewNotice(e.target.value)}
                placeholder="Add notice..."
                className="box-input flex-1 min-w-0 h-8 px-2.5 rounded-lg text-xs focus:outline-none focus:border-cherry-flesh"
              />
              <button
                type="submit"
                disabled={!newNotice.trim()}
                className="btn-secondary h-8 w-8 px-0 shrink-0"
                aria-label="Add note"
              >
                <Plus className="h-3.5 w-3.5" />
              </button>
            </form>

            {noticeItems.length === 0 ? (
              <div className="py-3 text-xs text-stone-400 dark:text-stone-500">
                No notes yet.
              </div>
            ) : (
              <ul className="divide-y divide-stone-200/70 dark:divide-[#282825]">
                {noticeItems.map((item) => (
                  <li
                    key={item.id}
                    className="py-2 flex items-start justify-between gap-2 text-xs group"
                  >
                    <span className="text-stone-700 dark:text-stone-200 leading-relaxed break-words min-w-0">
                      {item.text}
                    </span>
                    <button
                      type="button"
                      onClick={() => handleRemoveNotice(item.id)}
                      className="mt-0.5 text-stone-400 hover:text-rose-500 opacity-50 group-hover:opacity-100 transition-opacity shrink-0"
                      aria-label="Remove note"
                    >
                      <Trash2 className="h-3 w-3" />
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </div>

          {/* Column 2: Insights (List of learnings added one by one) */}
          <div className="p-4 flex flex-col gap-3 min-w-0">
            <div className="flex items-center gap-1.5">
              <Lightbulb className="h-3.5 w-3.5 text-amber-500 shrink-0" />
              <h3 className="text-[13px] font-semibold text-stone-900 dark:text-stone-100">
                Insights
              </h3>
            </div>

            <form onSubmit={handleAddInsight} className="flex items-center gap-1.5">
              <input
                type="text"
                value={newInsight}
                onChange={(e) => setNewInsight(e.target.value)}
                placeholder="Add insight..."
                className="box-input flex-1 min-w-0 h-8 px-2.5 rounded-lg text-xs focus:outline-none focus:border-cherry-flesh"
              />
              <button
                type="submit"
                disabled={!newInsight.trim()}
                className="btn-secondary h-8 w-8 px-0 shrink-0"
                aria-label="Add insight"
              >
                <Plus className="h-3.5 w-3.5" />
              </button>
            </form>

            {insightItems.length === 0 ? (
              <div className="py-3 text-xs text-stone-400 dark:text-stone-500">
                No insights yet.
              </div>
            ) : (
              <ul className="divide-y divide-stone-200/70 dark:divide-[#282825]">
                {insightItems.map((item) => (
                  <li
                    key={item.id}
                    className="py-2 flex items-start justify-between gap-2 text-xs group"
                  >
                    <span className="text-stone-700 dark:text-stone-200 leading-relaxed break-words min-w-0">
                      {item.text}
                    </span>
                    <button
                      type="button"
                      onClick={() => handleRemoveInsight(item.id)}
                      className="mt-0.5 text-stone-400 hover:text-rose-500 opacity-50 group-hover:opacity-100 transition-opacity shrink-0"
                      aria-label="Remove insight"
                    >
                      <Trash2 className="h-3 w-3" />
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </div>

          {/* Column 3: Summary (Simple text block) */}
          <div className="p-4 flex flex-col gap-3 min-w-0">
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-1.5">
                <FileText className="h-3.5 w-3.5 text-stone-400 shrink-0" />
                <h3 className="text-[13px] font-semibold text-stone-900 dark:text-stone-100">
                  Summary
                </h3>
              </div>

              {summaryDirty && (
                <button
                  type="button"
                  onClick={handleSaveSummary}
                  disabled={savingSummary}
                  className="btn-primary h-6 px-2 text-[11px]"
                >
                  {savingSummary ? (
                    <Loader2 className="h-3 w-3 animate-spin" />
                  ) : (
                    <>
                      <Check className="h-3 w-3" />
                      <span>Save</span>
                    </>
                  )}
                </button>
              )}
            </div>

            <textarea
              rows={5}
              value={summaryNotes}
              onChange={(e) => setSummaryNotes(e.target.value)}
              placeholder="Write summary..."
              className="flex-1 w-full p-2.5 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs leading-relaxed text-stone-800 dark:text-stone-200 placeholder:text-stone-400 dark:placeholder:text-stone-500 focus:outline-none focus:border-cherry-flesh resize-none"
            />
          </div>
        </div>
      )}
    </section>
  );
};
