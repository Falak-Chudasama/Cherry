import React, { useState, useEffect, useMemo } from 'react';
import {
  CheckSquare,
  Square,
  Plus,
  Clock,
  Flame,
  Repeat,
  Trash2,
  Lock,
  Utensils,
  AlertTriangle,
  KeyRound,
  Check,
  X,
} from 'lucide-react';
import { api } from '../lib/api';
import { isTaskExpiredForToday } from '../lib/calendar';
import { playEnter, playNotification, playFailed, playScroll } from '../lib/sound';
import { useToast } from '../components/ui/ToastProvider';
import { useTheme } from '../components/ui/ThemeProvider';
import { useEcosystem } from '../context/EcosystemContext';
import { useSlidingIndicator } from '../hooks/useSlidingIndicator';
import { Task, KanbanStatus, TaskTier } from '../types';

const TIER_FILTERS = ['ALL', 'Routine', 'Must Do', 'Should Do'] as const;

export const DayPage: React.FC = () => {
  const {
    todayStr,
    openTaskDrawer,
    openQuickCapture,
    isTaskDrawerOpen,
    workspaceRevision,
    bumpWorkspaceRevision,
    cachedDayTasks,
    setCachedDayTasks,
    junkPoints,
    junkPointLimit,
    periodAccountability,
  } = useEcosystem();

  const { push: toast } = useToast();
  const { isDark } = useTheme();
  const [tasks, setTasks] = useState<Task[]>(() => cachedDayTasks || []);
  const [loading, setLoading] = useState(() => !cachedDayTasks || cachedDayTasks.length === 0);
  const [tierFilter, setTierFilter] = useState<(typeof TIER_FILTERS)[number]>('ALL');

  const {
    containerRef: tierContainerRef,
    setItemRef: setTierItemRef,
    pillStyle: tierPillStyle,
    activeDisplayKey: tierDisplayKey,
    getItemTextStyle: getTierTextStyle,
  } = useSlidingIndicator(tierFilter, {
    itemColors: {
      ALL: '#FF5252',
      Routine: '#9333EA',
      'Must Do': '#F43F5E',
      'Should Do': '#F97316',
    },
    onSelect: (key) => {
      playScroll();
      setTierFilter(key as (typeof TIER_FILTERS)[number]);
    },
  });

  const [delayedSortMap, setDelayedSortMap] = useState<
    Record<string, { sortStatus: KanbanStatus; expireAt: number }>
  >({});

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (isTaskDrawerOpen) return;
      const target = e.target as HTMLElement | null;
      const isEditingText =
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.isContentEditable);
      if (isEditingText) return;

      if (e.shiftKey && (e.key === 'ArrowRight' || e.key === 'ArrowLeft')) {
        e.preventDefault();
        const currentIdx = TIER_FILTERS.indexOf(tierFilter);
        const nextIdx =
          e.key === 'ArrowRight'
            ? (currentIdx + 1) % TIER_FILTERS.length
            : (currentIdx - 1 + TIER_FILTERS.length) % TIER_FILTERS.length;
        playScroll();
        setTierFilter(TIER_FILTERS[nextIdx]);
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [tierFilter, isTaskDrawerOpen]);

  const dayMeta = useMemo(() => {
    try {
      const parts = (todayStr || '').split('-').map(Number);
      const d =
        parts.length === 3 && !parts.some(Number.isNaN)
          ? new Date(parts[0], parts[1] - 1, parts[2])
          : new Date(todayStr);
      const dayOfMonth = d.getDate();
      let dayInPeriod = 1;
      let totalDays = 7;
      let periodName = 'Quarter 1';

      if (dayOfMonth >= 1 && dayOfMonth <= 7) {
        dayInPeriod = dayOfMonth;
        periodName = 'Quarter 1';
      } else if (dayOfMonth >= 8 && dayOfMonth <= 14) {
        dayInPeriod = dayOfMonth - 7;
        periodName = 'Quarter 2';
      } else if (dayOfMonth >= 15 && dayOfMonth <= 21) {
        dayInPeriod = dayOfMonth - 14;
        periodName = 'Quarter 3';
      } else if (dayOfMonth >= 22 && dayOfMonth <= 28) {
        dayInPeriod = dayOfMonth - 21;
        periodName = 'Quarter 4';
      } else {
        dayInPeriod = dayOfMonth - 28;
        totalDays = 3;
        periodName = 'Surplus Period';
      }

      const currentYear = new Date().getFullYear();
      const includeYear = d.getFullYear() !== currentYear;
      const formattedDate = d.toLocaleDateString('en-US', {
        weekday: 'long',
        month: 'short',
        day: 'numeric',
        ...(includeYear ? { year: 'numeric' } : {}),
      });

      return { formattedDate, dayInPeriod, totalDays, periodName };
    } catch {
      return {
        formattedDate: todayStr,
        dayInPeriod: 1,
        totalDays: 7,
        periodName: 'Quarter',
      };
    }
  }, [todayStr]);

  const loadTasks = async (showLoadingSpinner = false) => {
    try {
      if (showLoadingSpinner) setLoading(true);
      const data = await api.getDayTasks(todayStr);
      const fetchedTasks = data.tasks || [];
      setTasks(fetchedTasks);
      setCachedDayTasks(fetchedTasks);
    } catch (err) {
      console.debug('Failed to load day tasks', err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    const hasCached = cachedDayTasks && cachedDayTasks.length > 0;
    loadTasks(!hasCached);
  }, [todayStr, workspaceRevision]);

  const isTaskForToday = (t: Task): boolean => {
    const totalDays = dayMeta.totalDays;
    const currentDay = dayMeta.dayInPeriod;
    const days =
      t.scheduled_days && t.scheduled_days.length > 0
        ? t.scheduled_days
        : t.start_day !== undefined && t.end_day !== undefined
        ? Array.from({ length: t.end_day - t.start_day + 1 }, (_, i) => t.start_day! + i)
        : [];

    if (days.length === 0) {
      if (t.subtasks && t.subtasks.length > 0) {
        const subDays = t.subtasks.flatMap((st) =>
          st.selected_days && st.selected_days.length > 0
            ? st.selected_days
            : st.start_day !== undefined && st.end_day !== undefined
            ? Array.from({ length: st.end_day - st.start_day + 1 }, (_, i) => st.start_day! + i)
            : []
        );
        if (subDays.length > 0) {
          return subDays.length >= totalDays || subDays.includes(currentDay);
        }
      }
      return true;
    }

    return days.length >= totalDays || days.includes(currentDay);
  };

  const cycleTaskStatus = async (task: Task, e: React.MouseEvent) => {
    e.stopPropagation();

    if (task.status !== 'Done' && isTaskExpiredForToday(task, todayStr)) {
      playFailed();
      toast('error', 'Expired past-day tasks cannot be marked Done from the future.');
      return;
    }

    const nextStatus: KanbanStatus =
      task.status === 'Not started'
        ? 'In progress'
        : task.status === 'In progress'
        ? 'Done'
        : 'Not started';

    if (
      nextStatus === 'Done' &&
      (task.tier || '').toLowerCase() === 'should do' &&
      hasIncompleteMustToday
    ) {
      playFailed();
      toast('error', "Finish today's Must Do tasks before completing Should Do tasks.");
      return;
    }

    playScroll();

    setDelayedSortMap((prev) => ({
      ...prev,
      [task.task_id]: {
        sortStatus: task.status,
        expireAt: Date.now() + 3000,
      },
    }));

    setTimeout(() => {
      setDelayedSortMap((prev) => {
        const next = { ...prev };
        delete next[task.task_id];
        return next;
      });
    }, 3000);

    setTasks((prev) =>
      prev.map((t) => (t.task_id === task.task_id ? { ...t, status: nextStatus } : t))
    );

    try {
      const updated = await api.updateTaskStatus(task.task_id, nextStatus);
      setTasks((prev) => prev.map((t) => (t.task_id === task.task_id ? updated : t)));
      setCachedDayTasks((prev) => prev.map((t) => (t.task_id === task.task_id ? updated : t)));
      playNotification();
      bumpWorkspaceRevision();
    } catch (err: any) {
      playFailed();
      toast('error', err?.message || 'Failed to update task status.');
      loadTasks();
    }
  };

  const handleDay1RoutineDecision = async (
    task: Task,
    action: 'keep' | 'remove',
    e: React.MouseEvent
  ) => {
    e.stopPropagation();
    try {
      await api.decideDay1Routine(task.task_id, { action });
      if (action === 'keep') {
        playNotification();
        toast('success', `Kept "${task.title}" for this period.`);
      } else {
        playNotification();
        toast('info', `Removed "${task.title}" from this period.`);
      }
      bumpWorkspaceRevision();
    } catch (err: any) {
      playFailed();
      toast('error', err?.message || 'Failed to update routine.');
    }
  };

  const handleToggleSubtask = async (
    taskId: string,
    subtaskId: string,
    currentVal: boolean,
    e: React.MouseEvent
  ) => {
    e.stopPropagation();
    playScroll();
    try {
      const updated = await api.toggleSubtask(taskId, subtaskId, !currentVal);
      setTasks((prev) => prev.map((t) => (t.task_id === taskId ? updated : t)));
      setCachedDayTasks((prev) => prev.map((t) => (t.task_id === taskId ? updated : t)));
      playNotification();
      bumpWorkspaceRevision();
    } catch {
      playFailed();
      toast('error', 'Failed to update subtask.');
    }
  };

  const handleDeleteTask = async (taskId: string, taskTitle: string, e: React.MouseEvent) => {
    e.stopPropagation();
    try {
      await api.deleteTask(taskId);
      setTasks((prev) => prev.filter((t) => t.task_id !== taskId));
      setCachedDayTasks((prev) => prev.filter((t) => t.task_id !== taskId));
      playNotification();
      toast('info', `Deleted "${taskTitle}"`);
      bumpWorkspaceRevision();
    } catch {
      playFailed();
      toast('error', 'Failed to delete task.');
    }
  };

  const getStatusPriority = (st: KanbanStatus): number => {
    if (st === 'In progress') return 0;
    if (st === 'Not started') return 1;
    return 2;
  };

  const sortTasks = (taskList: Task[]): Task[] => {
    return [...taskList].sort((a, b) => {
      const aDelay = delayedSortMap[a.task_id];
      const bDelay = delayedSortMap[b.task_id];

      const aEffectiveStatus =
        aDelay && aDelay.expireAt > Date.now() ? aDelay.sortStatus : a.status;
      const bEffectiveStatus =
        bDelay && bDelay.expireAt > Date.now() ? bDelay.sortStatus : b.status;

      const prioA = getStatusPriority(aEffectiveStatus);
      const prioB = getStatusPriority(bEffectiveStatus);

      if (prioA !== prioB) return prioA - prioB;
      return (a.title || '').localeCompare(b.title || '');
    });
  };

  const todayTasks = useMemo(() => tasks.filter(isTaskForToday), [
    tasks,
    dayMeta.dayInPeriod,
    dayMeta.totalDays,
  ]);

  const routineTasks = useMemo(
    () => sortTasks(todayTasks.filter((t) => (t.tier || '').toLowerCase() === 'routine')),
    [todayTasks, delayedSortMap]
  );

  const mustDoTasks = useMemo(
    () => sortTasks(todayTasks.filter((t) => (t.tier || '').toLowerCase() === 'must do')),
    [todayTasks, delayedSortMap]
  );

  const shouldDoTasks = useMemo(
    () => sortTasks(todayTasks.filter((t) => (t.tier || '').toLowerCase() === 'should do')),
    [todayTasks, delayedSortMap]
  );

  const hasIncompleteMustToday = useMemo(
    () => mustDoTasks.some((t) => t.status !== 'Done'),
    [mustDoTasks]
  );

  const completedCount = useMemo(
    () => todayTasks.filter((t) => t.status === 'Done').length,
    [todayTasks]
  );

  const progressPercent = useMemo(() => {
    if (todayTasks.length === 0) return 0;
    return Math.round((completedCount / todayTasks.length) * 100);
  }, [todayTasks, completedCount]);

  const getTaskDaysBadge = (task: Task) => {
    const days =
      task.scheduled_days ||
      (task.start_day !== undefined && task.end_day !== undefined
        ? Array.from({ length: task.end_day - task.start_day + 1 }, (_, i) => task.start_day! + i)
        : null);
    if (!days || days.length === 0) return null;
    const isSurplus = (task.period_id || '').includes('SURPLUS');
    const tDays = isSurplus ? 3 : 7;
    if (days.length >= tDays) return null;
    const label = days.length === 1 ? `D${days[0]}` : `D${days[0]}–${days[days.length - 1]}`;

    return (
      <span className="px-2 py-0.5 rounded-full bg-stone-200/70 dark:bg-[#2C2C28] font-mono text-[10px] font-medium text-stone-600 dark:text-stone-400 shrink-0 whitespace-nowrap">
        {label}
      </span>
    );
  };

  const renderTaskCard = (task: Task) => {
    const isDone = task.status === 'Done';
    const isInProgress = task.status === 'In progress';
    const isShouldLocked =
      !isDone && (task.tier || '').toLowerCase() === 'should do' && hasIncompleteMustToday;
    const isDay1Pending = task.routine_carry_status === 'day1_pending';
    const subtasks = task.subtasks || [];
    const doneSubtasks = subtasks.filter((s) => s.is_completed).length;
    const daysBadge = getTaskDaysBadge(task);

    return (
      <div
        key={task.task_id}
        onClick={() => openTaskDrawer({ task, mode: 'edit' })}
        className={`box-card rounded-lg p-3.5 transition-colors cursor-pointer group select-none hover:border-stone-300 dark:hover:border-[#464640] ${
          isDone ? 'opacity-65' : ''
        }`}
      >
        <div className="space-y-2">
          <div className="flex items-start justify-between gap-2">
            <div className="flex items-start gap-2.5 flex-1 min-w-0">
              <button
                type="button"
                onClick={(e) => cycleTaskStatus(task, e)}
                className="mt-0.5 text-stone-400 hover:text-stone-800 dark:hover:text-stone-100 transition-colors shrink-0"
                title={
                  isShouldLocked
                    ? "Finish today's Must Do tasks before completing Should Do"
                    : 'Cycle status'
                }
              >
                {isDone ? (
                  <CheckSquare className="h-4 w-4 text-emerald-500" />
                ) : isShouldLocked ? (
                  <Lock className="h-4 w-4 text-orange-400" />
                ) : isInProgress ? (
                  <Clock className="h-4 w-4 text-sky-500" />
                ) : (
                  <Square className="h-4 w-4" />
                )}
              </button>

              <h4
                className={`text-[13px] font-semibold leading-snug break-words min-w-0 flex-1 ${
                  isDone
                    ? 'line-through text-stone-400 dark:text-stone-500'
                    : 'text-stone-900 dark:text-stone-100'
                }`}
              >
                {task.title}
              </h4>
            </div>

            <div className="flex items-center gap-1.5 shrink-0">
              {isInProgress && (
                <span className="text-[10px] font-semibold px-2 py-0.5 rounded-full bg-sky-500/12 text-sky-700 dark:text-sky-300">
                  In Progress
                </span>
              )}
              {daysBadge}
              <button
                type="button"
                onClick={(e) => handleDeleteTask(task.task_id, task.title, e)}
                title="Delete task"
                className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-rose-500 hover:bg-rose-500/10 opacity-0 group-hover:opacity-100 transition-opacity shrink-0"
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>

          {task.description && (
            <p className="text-xs text-stone-500 dark:text-stone-400 line-clamp-2 pl-6 leading-relaxed">
              {task.description}
            </p>
          )}

          {isDay1Pending && (
            <div
              onClick={(e) => e.stopPropagation()}
              className="mt-2 ml-6 flex items-center justify-between gap-2 px-2.5 py-1.5 rounded-md bg-purple-500/10 border border-purple-500/20"
            >
              <span className="text-[11px] font-medium text-purple-700 dark:text-purple-300">
                Day 1 Carry-Over
              </span>
              <div className="flex items-center gap-1">
                <button
                  type="button"
                  onClick={(e) => handleDay1RoutineDecision(task, 'keep', e)}
                  className="h-6 px-2 rounded text-[11px] font-semibold bg-emerald-500 text-white hover:bg-emerald-600 inline-flex items-center gap-1"
                  title="Keep for this period"
                >
                  <Check className="h-3 w-3" />
                  <span>Keep</span>
                </button>
                <button
                  type="button"
                  onClick={(e) => handleDay1RoutineDecision(task, 'remove', e)}
                  className="h-6 px-2 rounded text-[11px] font-semibold bg-stone-200 dark:bg-[#2C2C29] text-stone-700 dark:text-stone-200 hover:bg-rose-500 hover:text-white inline-flex items-center gap-1"
                  title="Remove for this period"
                >
                  <X className="h-3 w-3" />
                  <span>Drop</span>
                </button>
              </div>
            </div>
          )}

          {subtasks.length > 0 && (
            <div className="pt-2.5 mt-2 border-t border-stone-200/80 dark:border-[#30302C] space-y-1">
              <div className="flex items-center justify-between text-[10px] text-stone-400 font-mono pb-0.5">
                <span>Subtasks</span>
                <span>
                  {doneSubtasks}/{subtasks.length}
                </span>
              </div>

              <div className="space-y-0.5">
                {subtasks.map((st) => (
                  <div
                    key={st.subtask_id}
                    onClick={(e) =>
                      handleToggleSubtask(
                        task.task_id,
                        st.subtask_id,
                        st.is_completed,
                        e
                      )
                    }
                    className="flex items-center justify-between px-1.5 py-1 rounded-md hover:bg-stone-200/50 dark:hover:bg-[#2B2B28] transition-colors text-xs select-none gap-2"
                  >
                    <div className="flex items-center gap-2 min-w-0">
                      {st.is_completed ? (
                        <CheckSquare className="h-3.5 w-3.5 text-emerald-500 shrink-0" />
                      ) : (
                        <Square className="h-3.5 w-3.5 text-stone-400 shrink-0" />
                      )}
                      <span
                        className={`truncate ${
                          st.is_completed
                            ? 'line-through text-stone-400 dark:text-stone-500'
                            : 'text-stone-700 dark:text-stone-300'
                        }`}
                      >
                        {st.title}
                      </span>
                    </div>

                    {(st.start_day !== undefined || st.end_day !== undefined) && (
                      <span className="font-mono text-[10px] text-stone-400 shrink-0">
                        D{st.start_day ?? 1}–{st.end_day ?? 7}
                      </span>
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      </div>
    );
  };

  const renderSectionColumn = (
    title: string,
    tier: TaskTier,
    icon: React.ReactNode,
    taskList: Task[]
  ) => {
    return (
      <div className="box-panel rounded-xl overflow-hidden flex flex-col min-w-0">
        <div className="px-4 py-3 border-b border-stone-200 dark:border-[#2C2C29] bg-stone-50/70 dark:bg-[#171715] flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 min-w-0">
            {icon}
            <h3 className="text-xs font-semibold uppercase tracking-wider text-stone-800 dark:text-stone-200 truncate">
              {title}
            </h3>
          </div>
          <div className="flex items-center gap-1.5 shrink-0">
            <span className="font-mono text-xs font-semibold text-stone-400 dark:text-stone-500 px-1">
              {taskList.length}
            </span>
            <button
              type="button"
              onClick={() => {
                playEnter();
                openTaskDrawer({ mode: 'create', tier });
              }}
              className="h-7 w-7 flex items-center justify-center rounded-md text-stone-400 hover:text-cherry-flesh hover:bg-cherry-500/10 transition-colors"
              title={`Add ${title} task`}
            >
              <Plus className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>

        <div className="p-3 space-y-2.5">
          {taskList.length === 0 ? (
            <div className="py-5 flex items-center justify-center">
              <button
                type="button"
                onClick={() => {
                  playEnter();
                  openTaskDrawer({ mode: 'create', tier });
                }}
                className="h-8 px-4 rounded-full border border-dashed border-stone-300 dark:border-[#363631] text-xs font-medium text-stone-500 dark:text-stone-400 hover:text-cherry-flesh hover:border-cherry-500/50 transition-colors inline-flex items-center gap-1.5"
              >
                <Plus className="h-3.5 w-3.5" />
                <span>Add task</span>
              </button>
            </div>
          ) : (
            taskList.map(renderTaskCard)
          )}
        </div>
      </div>
    );
  };

  const countDone = (list: Task[]) => list.filter((t) => t.status === 'Done').length;

  return (
    <main className="mx-auto w-full max-w-6xl px-4 sm:px-6 py-6 sm:py-8 space-y-6">
      {/* Page Header Row */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
        <div>
          <p className="text-xs font-mono font-medium text-stone-500 dark:text-stone-400">
            {dayMeta.periodName} · Day {dayMeta.dayInPeriod}
          </p>
          <h1 className="font-display text-3xl sm:text-4xl font-bold tracking-tight text-stone-900 dark:text-stone-50 mt-1">
            {dayMeta.formattedDate}
          </h1>
        </div>

        <div className="flex items-center gap-2 flex-wrap self-start sm:self-auto">
          <button
            type="button"
            onClick={() => {
              playEnter();
              openQuickCapture('diet');
            }}
            className="focus-ring btn-secondary"
            title="Log Junk Points"
          >
            <Utensils className="h-3.5 w-3.5 text-amber-600" />
            <span>Log JP</span>
          </button>

          <button
            type="button"
            onClick={() => {
              playEnter();
              openQuickCapture('violation');
            }}
            className="focus-ring btn-secondary"
            title="Log Violation / Bad Habit"
          >
            <AlertTriangle className="h-3.5 w-3.5 text-rose-500" />
            <span>Violation</span>
          </button>

          <button
            type="button"
            onClick={() => {
              playEnter();
              openTaskDrawer({ mode: 'create' });
            }}
            className="focus-ring btn-primary"
          >
            <Plus className="h-3.5 w-3.5" />
            <span>New Task</span>
          </button>
        </div>
      </div>

      {/* Period Accountability Strip (JP Budget + Quarter Keys + Violations) */}
      <div className="box-panel rounded-xl px-4 py-2.5 flex items-center justify-between gap-4 flex-wrap text-xs">
        <div className="flex items-center gap-4 flex-wrap">
          <button
            type="button"
            onClick={() => {
              playEnter();
              openQuickCapture('diet');
            }}
            className="inline-flex items-center gap-2 hover:opacity-80 transition-opacity"
          >
            <Utensils className="h-3.5 w-3.5 text-amber-600 shrink-0" />
            <span className="text-stone-500 dark:text-stone-400 font-medium">Period JP:</span>
            <span
              className={`font-mono font-bold ${
                junkPoints > junkPointLimit
                  ? 'text-rose-600 dark:text-rose-400'
                  : 'text-stone-900 dark:text-stone-100'
              }`}
            >
              {junkPoints} / {junkPointLimit}
            </span>
          </button>

          <span className="h-3.5 w-px bg-stone-200 dark:bg-[#2C2C29] hidden sm:block" />

          <div className="inline-flex items-center gap-2">
            <KeyRound className="h-3.5 w-3.5 text-cherry-flesh shrink-0" />
            <span className="text-stone-500 dark:text-stone-400 font-medium">Quarter Keys:</span>
            <span className="font-mono font-bold text-stone-900 dark:text-stone-100">
              {periodAccountability?.remaining_keys ?? 3} / {periodAccountability?.initial_keys ?? 3}
            </span>
          </div>

          <span className="h-3.5 w-px bg-stone-200 dark:bg-[#2C2C29] hidden sm:block" />

          <button
            type="button"
            onClick={() => {
              playEnter();
              openQuickCapture('violation');
            }}
            className="inline-flex items-center gap-1.5 hover:opacity-80 transition-opacity"
          >
            <AlertTriangle className="h-3.5 w-3.5 text-rose-500 shrink-0" />
            <span className="text-stone-500 dark:text-stone-400 font-medium">Violations:</span>
            <span className="font-mono font-bold text-stone-900 dark:text-stone-100">
              {periodAccountability?.violations?.length ?? 0}
            </span>
          </button>
        </div>

        {hasIncompleteMustToday && shouldDoTasks.length > 0 && (
          <span className="inline-flex items-center gap-1.5 text-[11px] font-medium text-orange-600 dark:text-orange-400">
            <Lock className="h-3 w-3 shrink-0" />
            <span>Must-First active: finish Must Dos to unlock Should Dos</span>
          </span>
        )}
      </div>

      {/* Unified Divided Summary Strip */}
      <div className="box-panel rounded-xl grid grid-cols-2 lg:grid-cols-4 divide-y lg:divide-y-0 lg:divide-x divide-stone-200 dark:divide-[#2C2C29] overflow-hidden">
        <div className="p-4 flex flex-col justify-between gap-2.5">
          <div className="flex items-center justify-between text-xs font-medium text-stone-500 dark:text-stone-400">
            <span>Completion</span>
            <span className="font-mono font-semibold text-stone-900 dark:text-stone-100">
              {progressPercent}%
            </span>
          </div>
          <div className="space-y-2">
            <div className="text-2xl font-bold tracking-tight tabular-nums text-stone-900 dark:text-stone-50">
              {completedCount}
              <span className="text-sm font-medium text-stone-400 dark:text-stone-500">
                {' '}
                / {todayTasks.length}
              </span>
            </div>
            <div className="h-1.5 w-full bg-stone-100 dark:bg-[#282825] rounded-full overflow-hidden">
              <div
                className="h-full bg-cherry-flesh rounded-full transition-all duration-300 ease-out"
                style={{ width: `${progressPercent}%` }}
              />
            </div>
          </div>
        </div>

        <div className="p-4 flex flex-col justify-between gap-2.5">
          <div className="flex items-center justify-between text-xs font-medium text-stone-500 dark:text-stone-400">
            <span>Routine</span>
            <span className="h-2 w-2 rounded-full bg-purple-500" />
          </div>
          <div>
            <div className="text-2xl font-bold tracking-tight tabular-nums text-stone-900 dark:text-stone-50">
              {countDone(routineTasks)}
              <span className="text-sm font-medium text-stone-400 dark:text-stone-500">
                {' '}
                / {routineTasks.length}
              </span>
            </div>
            <p className="text-xs text-stone-400 mt-0.5">Daily adherence</p>
          </div>
        </div>

        <div className="p-4 flex flex-col justify-between gap-2.5">
          <div className="flex items-center justify-between text-xs font-medium text-stone-500 dark:text-stone-400">
            <span>Must Do</span>
            <span className="h-2 w-2 rounded-full bg-rose-500" />
          </div>
          <div>
            <div className="text-2xl font-bold tracking-tight tabular-nums text-stone-900 dark:text-stone-50">
              {countDone(mustDoTasks)}
              <span className="text-sm font-medium text-stone-400 dark:text-stone-500">
                {' '}
                / {mustDoTasks.length}
              </span>
            </div>
            <p className="text-xs text-stone-400 mt-0.5">Core priorities</p>
          </div>
        </div>

        <div className="p-4 flex flex-col justify-between gap-2.5">
          <div className="flex items-center justify-between text-xs font-medium text-stone-500 dark:text-stone-400">
            <span>Should Do</span>
            <span className="h-2 w-2 rounded-full bg-orange-500" />
          </div>
          <div>
            <div className="text-2xl font-bold tracking-tight tabular-nums text-stone-900 dark:text-stone-50">
              {countDone(shouldDoTasks)}
              <span className="text-sm font-medium text-stone-400 dark:text-stone-500">
                {' '}
                / {shouldDoTasks.length}
              </span>
            </div>
            <p className="text-xs text-stone-400 mt-0.5">Secondary tasks</p>
          </div>
        </div>
      </div>

      {/* Sliding Tier Filter Bar */}
      <div className="flex items-center justify-between gap-3 overflow-x-auto">
        <div
          ref={tierContainerRef}
          className="relative inline-flex items-center gap-1 p-1 rounded-full bg-white dark:bg-[#1B1B19] border border-stone-200 dark:border-[#2C2C29]"
        >
          <div
            className="absolute top-0 left-0 rounded-full pointer-events-none"
            style={tierPillStyle}
            aria-hidden="true"
          />

          {TIER_FILTERS.map((t) => {
            const isSelected = tierDisplayKey === t;
            return (
              <button
                key={t}
                type="button"
                ref={setTierItemRef(t)}
                style={getTierTextStyle(t, '#FFFFFF', isDark ? '#F5F5F4' : '#000000')}
                onClick={() => {
                  playScroll();
                  setTierFilter(t);
                }}
                className={`relative z-10 h-7 px-3.5 rounded-full text-xs font-semibold transition-colors duration-300 ease-out select-none ${
                  isSelected
                    ? 'text-white'
                    : 'text-black dark:text-stone-100 hover:text-black/75 dark:hover:text-white'
                }`}
              >
                {t === 'ALL' ? 'All' : t}
              </button>
            );
          })}
        </div>
      </div>

      {/* Tasks Grid */}
      {loading ? (
        <div className="flex min-h-[30vh] items-center justify-center">
          <div className="h-6 w-6 animate-spin rounded-full border-2 border-stone-300 dark:border-stone-700 border-t-cherry-flesh" />
        </div>
      ) : (
        <div
          className={
            tierFilter === 'ALL'
              ? 'grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4 items-start'
              : 'grid grid-cols-1 max-w-2xl gap-4 items-start'
          }
        >
          {(tierFilter === 'ALL' || tierFilter === 'Routine') &&
            renderSectionColumn(
              'Routine',
              'Routine',
              <Repeat className="h-3.5 w-3.5 text-purple-500 shrink-0" />,
              routineTasks
            )}

          {(tierFilter === 'ALL' || tierFilter === 'Must Do') &&
            renderSectionColumn(
              'Must Do',
              'Must Do',
              <Flame className="h-3.5 w-3.5 text-rose-500 shrink-0" />,
              mustDoTasks
            )}

          {(tierFilter === 'ALL' || tierFilter === 'Should Do') &&
            renderSectionColumn(
              'Should Do',
              'Should Do',
              <Clock className="h-3.5 w-3.5 text-orange-500 shrink-0" />,
              shouldDoTasks
            )}
        </div>
      )}
    </main>
  );
};
