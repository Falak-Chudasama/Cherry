import React, { useState, useEffect, useMemo } from 'react';
import {
  X,
  Plus,
  Trash2,
  CheckCircle2,
  Loader2,
  Calendar,
  Layers,
  ChevronDown,
  ChevronUp,
} from 'lucide-react';
import { useEcosystem } from '../../context/EcosystemContext';
import { api } from '../../lib/api';
import { useToast } from '../ui/ToastProvider';
import { playEnter, playFailed } from '../../lib/sound';
import { DeliverableDraft, PeriodType } from '../../types';

export const PlanWorkbenchModal: React.FC = () => {
  const {
    isPlanModalOpen,
    planModalData,
    closePlanModal,
    activeQuarterId,
    activePeriodType,
    bumpWorkspaceRevision,
  } = useEcosystem();

  const { push: toast } = useToast();

  const targetPeriodId = planModalData?.period_id || activeQuarterId;
  const targetPeriodType: PeriodType =
    planModalData?.period_type || (targetPeriodId.includes('SURPLUS') ? 'SURPLUS' : activePeriodType);

  const isSurplus = targetPeriodId.includes('SURPLUS') || targetPeriodType === 'SURPLUS';
  const totalDays = isSurplus ? 3 : 7;
  const dayPills = Array.from({ length: totalDays }, (_, i) => i + 1);

  const dateRangeDisplay = useMemo(() => {
    try {
      const parts = targetPeriodId.split('-');
      const year = parseInt(parts[0], 10);
      const month = parseInt(parts[1], 10);
      const type = parts[2];
      if (type === 'Q1') return `${year}-${month}-01 to ${year}-${month}-07`;
      if (type === 'Q2') return `${year}-${month}-08 to ${year}-${month}-14`;
      if (type === 'Q3') return `${year}-${month}-15 to ${year}-${month}-21`;
      if (type === 'Q4') return `${year}-${month}-22 to ${year}-${month}-28`;
      if (type === 'SURPLUS') return `${year}-${month}-29 to End of Month`;
    } catch {}
    return targetPeriodId;
  }, [targetPeriodId]);

  const [quarterGoal, setQuarterGoal] = useState<string>('');
  const [tasks, setTasks] = useState<DeliverableDraft[]>([]);
  const [selectedTaskIndex, setSelectedTaskIndex] = useState<number>(0);
  const [expandedTaskIndices, setExpandedTaskIndices] = useState<Set<number>>(new Set([0]));
  const [isCommitting, setIsCommitting] = useState<boolean>(false);

  useEffect(() => {
    if (!isPlanModalOpen) return;

    setSelectedTaskIndex(0);
    setExpandedTaskIndices(new Set([0]));

    const initial = planModalData?.initialDraft;
    setQuarterGoal(initial?.quarter_goal || `Accomplish key deliverables for ${targetPeriodId}`);

    if (initial?.deliverables && initial.deliverables.length > 0) {
      setTasks(
        initial.deliverables.map((d: any) => ({
          title: d.title || 'Deliverable',
          description: d.description || '',
          priority: d.priority || 'P2',
          subtasks: (d.subtasks || []).map((st: any) => ({
            title: st.title || 'Step',
            start_day: st.start_day ?? 1,
            end_day: st.end_day ?? totalDays,
          })),
        }))
      );
    } else {
      setTasks([
        {
          title: 'Core Milestone Deliverable',
          description: 'Primary objective for this quarter',
          priority: 'P1',
          subtasks: [
            { title: 'Planning & initial research', start_day: 1, end_day: Math.min(2, totalDays) },
            { title: 'Core architecture & execution', start_day: Math.min(3, totalDays), end_day: Math.min(5, totalDays) },
            { title: 'End-to-end verification & polish', start_day: Math.min(6, totalDays), end_day: totalDays },
          ],
        },
        {
          title: 'Secondary System Alignment',
          description: 'Maintenance, tests, and cleanup',
          priority: 'P2',
          subtasks: [
            { title: 'Integration tests & telemetry check', start_day: Math.min(4, totalDays), end_day: totalDays },
          ],
        },
      ]);
    }
  }, [isPlanModalOpen, planModalData, targetPeriodId, targetPeriodType, totalDays]);

  const dayLoads = useMemo(() => {
    const loads = new Array(totalDays).fill(0);
    tasks.forEach((t) => {
      (t.subtasks || []).forEach((st) => {
        const start = Math.max(1, Math.min(totalDays, st.start_day || 1));
        const end = Math.max(1, Math.min(totalDays, st.end_day || totalDays));
        for (let d = start; d <= end; d++) {
          loads[d - 1]++;
        }
      });
    });
    return loads;
  }, [tasks, totalDays]);

  const handleAddTask = () => {
    const newIdx = tasks.length;
    setTasks([
      ...tasks,
      {
        title: `Task ${newIdx + 1}`,
        description: '',
        priority: 'P2',
        subtasks: [{ title: 'Initial action item', start_day: 1, end_day: totalDays }],
      },
    ]);
    setSelectedTaskIndex(newIdx);
    setExpandedTaskIndices((prev) => new Set([...prev, newIdx]));
  };

  const handleRemoveTask = (idx: number) => {
    const updated = tasks.filter((_, i) => i !== idx);
    setTasks(updated);
    if (selectedTaskIndex >= updated.length) {
      setSelectedTaskIndex(Math.max(0, updated.length - 1));
    }
  };

  const handleAddSubtask = (taskIdx: number) => {
    const updated = [...tasks];
    updated[taskIdx].subtasks.push({
      title: `Subtask ${updated[taskIdx].subtasks.length + 1}`,
      start_day: 1,
      end_day: totalDays,
    });
    setTasks(updated);
  };

  const handleRemoveSubtask = (taskIdx: number, subIdx: number) => {
    const updated = [...tasks];
    updated[taskIdx].subtasks = updated[taskIdx].subtasks.filter((_, i) => i !== subIdx);
    setTasks(updated);
  };

  const handleToggleDayPill = (taskIdx: number, subIdx: number, dayNum: number) => {
    const updated = [...tasks];
    const st = updated[taskIdx].subtasks[subIdx];

    if (st.start_day === dayNum && st.end_day === dayNum) {
      st.start_day = 1;
      st.end_day = totalDays;
    } else if (dayNum < st.start_day) {
      st.start_day = dayNum;
    } else if (dayNum > st.end_day) {
      st.end_day = dayNum;
    } else {
      st.start_day = dayNum;
      st.end_day = dayNum;
    }
    setTasks(updated);
  };

  const toggleTaskExpanded = (idx: number) => {
    setExpandedTaskIndices((prev) => {
      const next = new Set(prev);
      if (next.has(idx)) next.delete(idx);
      else next.add(idx);
      return next;
    });
  };

  const handleCommitPlan = async () => {
    if (!quarterGoal.trim()) {
      toast('error', 'Please enter a goal for this period');
      return;
    }
    if (tasks.length === 0) {
      toast('error', 'Add at least one task to this plan');
      return;
    }

    setIsCommitting(true);
    try {
      await api.commitQuarterPlan({
        period_id: targetPeriodId,
        quarter_goal: quarterGoal.trim(),
        deliverables: tasks.map((t) => ({
          title: t.title.trim(),
          description: t.description?.trim() || '',
          priority: t.priority || 'P2',
          subtasks: (t.subtasks || []).map((st) => ({
            title: st.title.trim(),
            start_day: st.start_day,
            end_day: st.end_day,
          })),
        })),
      });

      playEnter();
      toast('success', `Plan committed to ${targetPeriodId}!`);
      bumpWorkspaceRevision();
      closePlanModal();
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to commit plan');
    } finally {
      setIsCommitting(false);
    }
  };

  if (!isPlanModalOpen) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 sm:p-6 bg-black/55 animate-fade-in"
      onClick={closePlanModal}
    >
      <div
        className="w-full max-w-4xl max-h-[90vh] rounded-xl bg-white dark:bg-[#181816] border border-stone-200 dark:border-[#2C2C29] shadow-2xl flex flex-col justify-between overflow-hidden animate-scale-in"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Top Header */}
        <div className="px-5 py-4 border-b border-stone-200 dark:border-[#2C2C29] flex items-center justify-between">
          <div className="flex items-center gap-3">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-cherry-500/10 border border-cherry-500/20 text-cherry-flesh">
              <Layers className="h-4 w-4" />
            </div>
            <div className="flex items-center gap-2.5">
              <h2 className="text-base font-bold text-stone-900 dark:text-stone-50">
                {isSurplus ? 'Surplus Plan' : 'Quarter Plan'}
              </h2>
              <span className="text-xs font-mono text-stone-400 dark:text-stone-500">
                · {dateRangeDisplay}
              </span>
            </div>
          </div>

          <button
            type="button"
            onClick={closePlanModal}
            className="h-8 w-8 flex items-center justify-center rounded-lg text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {/* Live 7-Day Load Bar */}
        <div className="px-5 py-3 bg-stone-50 dark:bg-[#151514] border-b border-stone-200 dark:border-[#2C2C29] flex items-center justify-between gap-2 overflow-x-auto">
          <div className="flex items-center gap-1.5 shrink-0">
            <Calendar className="h-3.5 w-3.5 text-stone-400" />
            <span className="text-[11px] font-mono font-semibold uppercase text-stone-500">
              Day Load
            </span>
          </div>

          <div className="flex items-center gap-1.5 flex-1 justify-end">
            {dayPills.map((dayNum) => {
              const count = dayLoads[dayNum - 1];
              const isOverloaded = count >= 5;
              const isModerate = count >= 3 && count < 5;
              return (
                <div
                  key={dayNum}
                  className={`flex items-center gap-1 px-2.5 py-1 rounded-md text-[11px] font-mono font-semibold border transition-colors ${
                    isOverloaded
                      ? 'bg-amber-500/15 border-amber-500/35 text-amber-800 dark:text-amber-200'
                      : isModerate
                      ? 'bg-cherry-500/10 border-cherry-500/25 text-cherry-700 dark:text-cherry-300'
                      : 'bg-white dark:bg-[#222220] border-stone-200 dark:border-[#32322E] text-stone-600 dark:text-stone-400'
                  }`}
                  title={`Day ${dayNum}: ${count} active subtasks`}
                >
                  <span>D{dayNum}</span>
                  <span className="opacity-50">·</span>
                  <span>{count}</span>
                </div>
              );
            })}
          </div>
        </div>

        {/* Main Workbench */}
        <div className="flex-1 overflow-y-auto p-5 space-y-5">
          <div>
            <label className="block text-[11px] font-semibold uppercase tracking-wider text-stone-500 dark:text-stone-400 mb-1.5">
              Quarter Goal
            </label>
            <input
              type="text"
              value={quarterGoal}
              onChange={(e) => setQuarterGoal(e.target.value)}
              placeholder="What is the overarching mission for this 7-day period?"
              className="box-input w-full h-10 px-3.5 rounded-lg text-sm font-semibold focus:outline-none focus:border-cherry-flesh transition-colors"
            />
          </div>

          <div className="space-y-3">
            <div className="flex items-center justify-between">
              <h3 className="text-xs font-semibold uppercase tracking-wider text-stone-600 dark:text-stone-400">
                Deliverables ({tasks.length})
              </h3>
              <button
                type="button"
                onClick={handleAddTask}
                className="h-7 px-2.5 rounded-md flex items-center gap-1 text-xs font-semibold text-cherry-flesh border border-cherry-500/25 bg-cherry-500/10 hover:bg-cherry-500/15 transition-colors"
              >
                <Plus className="h-3.5 w-3.5" />
                <span>Add Task</span>
              </button>
            </div>

            <div className="space-y-3">
              {tasks.map((task, tIdx) => {
                const isSelected = selectedTaskIndex === tIdx;
                const isExpanded = expandedTaskIndices.has(tIdx);

                return (
                  <div
                    key={tIdx}
                    onClick={() => setSelectedTaskIndex(tIdx)}
                    className={`box-card rounded-xl border transition-colors p-4 space-y-3 ${
                      isSelected
                        ? '!border-cherry-500/50'
                        : 'hover:border-stone-300 dark:hover:border-[#44443E]'
                    }`}
                  >
                    <div className="flex items-center gap-2.5">
                      <div className="flex items-center gap-2 flex-1 min-w-0">
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            toggleTaskExpanded(tIdx);
                          }}
                          className="h-7 w-7 flex items-center justify-center rounded-md hover:bg-stone-200/60 dark:hover:bg-[#2C2C29] text-stone-400 shrink-0"
                        >
                          {isExpanded ? (
                            <ChevronUp className="h-4 w-4" />
                          ) : (
                            <ChevronDown className="h-4 w-4" />
                          )}
                        </button>

                        <input
                          type="text"
                          value={task.title}
                          onChange={(e) => {
                            const updated = [...tasks];
                            updated[tIdx].title = e.target.value;
                            setTasks(updated);
                          }}
                          placeholder={`Task ${tIdx + 1}`}
                          className="flex-1 bg-transparent text-sm font-semibold focus:outline-none text-stone-900 dark:text-stone-100 min-w-0"
                        />
                      </div>

                      <div className="flex items-center gap-2 shrink-0">
                        <div className="flex items-center gap-1">
                          {['P1', 'P2', 'P3'].map((p) => (
                            <button
                              key={p}
                              type="button"
                              onClick={(e) => {
                                e.stopPropagation();
                                const updated = [...tasks];
                                updated[tIdx].priority = p;
                                setTasks(updated);
                              }}
                              className={`h-6 px-2 rounded-full text-[11px] font-mono font-semibold transition-colors ${
                                task.priority === p
                                  ? 'bg-cherry-flesh text-white'
                                  : 'bg-stone-200/70 dark:bg-[#2C2C28] text-stone-600 dark:text-stone-400'
                              }`}
                            >
                              {p}
                            </button>
                          ))}
                        </div>

                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            handleRemoveTask(tIdx);
                          }}
                          className="h-7 w-7 flex items-center justify-center rounded-md text-stone-400 hover:text-rose-500 hover:bg-rose-500/10 transition-colors"
                          title="Remove task"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>

                    {isExpanded && (
                      <div className="pt-3 border-t border-stone-200 dark:border-[#2E2E2B] space-y-2.5">
                        <input
                          type="text"
                          value={task.description || ''}
                          onChange={(e) => {
                            const updated = [...tasks];
                            updated[tIdx].description = e.target.value;
                            setTasks(updated);
                          }}
                          placeholder="Brief description or outcome goals..."
                          className="w-full bg-transparent text-xs text-stone-600 dark:text-stone-400 focus:outline-none placeholder-stone-400"
                        />

                        <div className="space-y-2">
                          {(task.subtasks || []).map((st, sIdx) => (
                            <div
                              key={sIdx}
                              className="flex flex-wrap sm:flex-nowrap items-center gap-2 p-2.5 rounded-lg bg-white dark:bg-[#191917] border border-stone-200 dark:border-[#2E2E2B] text-xs"
                            >
                              <input
                                type="text"
                                value={st.title}
                                onChange={(e) => {
                                  const updated = [...tasks];
                                  updated[tIdx].subtasks[sIdx].title = e.target.value;
                                  setTasks(updated);
                                }}
                                placeholder={`Step ${sIdx + 1}`}
                                className="flex-1 bg-transparent font-medium focus:outline-none text-stone-800 dark:text-stone-200 min-w-[140px]"
                              />

                              <div className="flex items-center gap-1">
                                {dayPills.map((dNum) => {
                                  const isSelected = dNum >= st.start_day && dNum <= st.end_day;
                                  const isEdge = dNum === st.start_day || dNum === st.end_day;
                                  return (
                                    <button
                                      key={dNum}
                                      type="button"
                                      onClick={() => handleToggleDayPill(tIdx, sIdx, dNum)}
                                      className={`h-6 min-w-[26px] px-1 rounded-md text-[11px] font-mono font-semibold transition-colors ${
                                        isSelected
                                          ? isEdge
                                            ? 'bg-cherry-flesh text-white'
                                            : 'bg-cherry-500/15 text-cherry-700 dark:text-cherry-200'
                                          : 'bg-stone-100 dark:bg-[#222220] text-stone-500 hover:bg-stone-200/80 dark:hover:bg-[#2C2C29]'
                                      }`}
                                    >
                                      D{dNum}
                                    </button>
                                  );
                                })}
                              </div>

                              <button
                                type="button"
                                onClick={() => handleRemoveSubtask(tIdx, sIdx)}
                                className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-rose-500 hover:bg-rose-500/10"
                              >
                                <X className="h-3.5 w-3.5" />
                              </button>
                            </div>
                          ))}

                          <button
                            type="button"
                            onClick={() => handleAddSubtask(tIdx)}
                            className="flex items-center gap-1 text-xs font-semibold text-stone-500 hover:text-cherry-flesh transition-colors pt-1"
                          >
                            <Plus className="h-3.5 w-3.5" />
                            <span>Add Subtask</span>
                          </button>
                        </div>
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          </div>
        </div>

        {/* Docked Footer */}
        <div className="px-5 py-4 border-t border-stone-200 dark:border-[#2C2C29] bg-stone-50/70 dark:bg-[#151514] flex items-center justify-end gap-2">
          <button
            type="button"
            onClick={closePlanModal}
            className="btn-secondary"
          >
            Cancel
          </button>
          <button
            type="button"
            onClick={handleCommitPlan}
            disabled={isCommitting || tasks.length === 0}
            className="btn-primary"
          >
            {isCommitting ? (
              <Loader2 className="h-3.5 w-3.5 animate-spin" />
            ) : (
              <CheckCircle2 className="h-3.5 w-3.5" />
            )}
            <span>Commit Plan</span>
          </button>
        </div>
      </div>
    </div>
  );
};
