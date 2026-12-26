import React, { useState, useEffect, useMemo } from 'react';
import { Link } from 'react-router-dom';
import {
  CheckSquare,
  Square,
  Plus,
  Clock,
  Circle,
  CheckCircle2,
  Flame,
  Repeat,
  Lock,
  Utensils,
  AlertTriangle,
  KeyRound,
  Check,
  X,
  Pin,
} from 'lucide-react';
import { api } from '../lib/api';
import { isTaskExpiredForToday, getTaskDaysLeftBadge, getTaskStatusForDate } from '../lib/calendar';
import { readCache, writeCache, cacheKeys } from '../lib/cache';
import { playEnter, playNotification, playFailed, playScroll } from '../lib/sound';
import { useToast } from '../components/ui/ToastProvider';
import { useTheme } from '../components/ui/ThemeProvider';
import { useEcosystem } from '../context/EcosystemContext';
import { useSlidingIndicator } from '../hooks/useSlidingIndicator';
import { Task, KanbanStatus, TaskTier, PeriodListItem, PeriodSummary } from '../types';

const TIER_FILTERS = ['ALL', 'Routine', 'Must Do', 'Should Do'] as const;

const KANBAN_COLUMNS: Array<{ status: KanbanStatus; label: string }> = [
  { status: 'Not started', label: 'Not started' },
  { status: 'In progress', label: 'In progress' },
  { status: 'Done', label: 'Done' },
];

export const DayPage: React.FC = () => {
  const {
    todayStr,
    activeQuarterId,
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

  const [periodNotices, setPeriodNotices] = useState<PeriodListItem[]>(() => {
    const cached = readCache<PeriodSummary>(cacheKeys.periodSummary(activeQuarterId));
    return cached?.notice_items || [];
  });

  useEffect(() => {
    let cancelled = false;
    const cached = readCache<PeriodSummary>(cacheKeys.periodSummary(activeQuarterId));
    if (cached?.notice_items) {
      setPeriodNotices(cached.notice_items);
    }
    api
      .getPeriodSummary(activeQuarterId)
      .then((sum) => {
        if (cancelled) return;
        writeCache(cacheKeys.periodSummary(activeQuarterId), sum);
        setPeriodNotices(sum.notice_items || []);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [activeQuarterId, workspaceRevision]);

  const { push: toast } = useToast();
  const { isDark } = useTheme();
  const [tasks, setTasks] = useState<Task[]>(() => {
    const disk = readCache<Task[]>(cacheKeys.dayTasks(todayStr));
    return disk ?? cachedDayTasks ?? [];
  });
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
  const [draggingTaskId, setDraggingTaskId] = useState<string | null>(null);
  const [dragOverStatus, setDragOverStatus] = useState<KanbanStatus | null>(null);
  const [dragOverTaskId, setDragOverTaskId] = useState<string | null>(null);
  const [dragOverPosition, setDragOverPosition] = useState<'before' | 'after' | null>(null);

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

  const loadTasks = async () => {
    try {
      const data = await api.getDayTasks(todayStr);
      const fetchedTasks = data.tasks || [];
      setTasks(fetchedTasks);
      setCachedDayTasks(fetchedTasks);
    } catch (err) {
      console.debug('Failed to load day tasks', err);
    }
  };

  useEffect(() => {
    const disk = readCache<Task[]>(cacheKeys.dayTasks(todayStr));
    if (disk !== null) {
      setTasks(disk);
    } else if (cachedDayTasks.length > 0) {
      setTasks(cachedDayTasks);
    }
    loadTasks();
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

  const cycleTaskStatus = async (
    task: Task,
    e: React.MouseEvent,
    directComplete = false
  ) => {
    e.stopPropagation();

    const curStatus = getTaskStatusForDate(task, todayStr);
    if (curStatus === 'Done') {
      return;
    }

    const isRoutine = (task.tier || '').toLowerCase().includes('routine');
    if (!isRoutine && isTaskExpiredForToday(task, todayStr)) {
      playFailed();
      toast('error', 'Expired past-day tasks cannot be marked Done from the future.');
      return;
    }

    const nextStatus: KanbanStatus = directComplete
      ? 'Done'
      : curStatus === 'Not started'
      ? 'In progress'
      : 'Done';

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
        sortStatus: curStatus,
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

    const applyLocalStatus = (t: Task): Task =>
      t.task_id !== task.task_id
        ? t
        : isRoutine
        ? { ...t, daily_statuses: { ...(t.daily_statuses || {}), [todayStr]: nextStatus } }
        : { ...t, status: nextStatus };

    setTasks((prev) => prev.map(applyLocalStatus));

    try {
      const updated = await api.updateTaskStatus(task.task_id, nextStatus, todayStr);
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
    const parentTask = tasks.find((t) => t.task_id === taskId);
    if (parentTask?.status === 'Done') return;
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
        aDelay && aDelay.expireAt > Date.now()
          ? aDelay.sortStatus
          : getTaskStatusForDate(a, todayStr);
      const bEffectiveStatus =
        bDelay && bDelay.expireAt > Date.now()
          ? bDelay.sortStatus
          : getTaskStatusForDate(b, todayStr);

      const prioA = getStatusPriority(aEffectiveStatus);
      const prioB = getStatusPriority(bEffectiveStatus);

      if (prioA !== prioB) return prioA - prioB;
      const orderDiff = (a.order_index ?? 0) - (b.order_index ?? 0);
      if (orderDiff !== 0) return orderDiff;
      const createdDiff = (a.created_at || '').localeCompare(b.created_at || '');
      if (createdDiff !== 0) return createdDiff;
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

  const selectedTierTasks = useMemo(() => {
    if (tierFilter === 'Routine') return routineTasks;
    if (tierFilter === 'Must Do') return mustDoTasks;
    if (tierFilter === 'Should Do') return shouldDoTasks;
    return todayTasks;
  }, [tierFilter, routineTasks, mustDoTasks, shouldDoTasks, todayTasks]);

  const clearDragState = () => {
    setDraggingTaskId(null);
    setDragOverStatus(null);
    setDragOverTaskId(null);
    setDragOverPosition(null);
  };

  const handleKanbanDragStart = (e: React.DragEvent, taskId: string) => {
    e.dataTransfer.setData('text/plain', taskId);
    e.dataTransfer.effectAllowed = 'move';
    setDraggingTaskId(taskId);
  };

  const handleCardDragOver = (
    e: React.DragEvent,
    targetTask: Task,
    mode: 'tier' | 'kanban'
  ) => {
    const draggedId = draggingTaskId;
    if (!draggedId || draggedId === targetTask.task_id) {
      if (dragOverTaskId) {
        setDragOverTaskId(null);
        setDragOverPosition(null);
      }
      return;
    }
    const draggedTask = tasks.find((t) => t.task_id === draggedId);
    if (!draggedTask) return;

    const sameStatus =
      getTaskStatusForDate(draggedTask, todayStr) ===
      getTaskStatusForDate(targetTask, todayStr);
    const sameTier =
      (draggedTask.tier || '').toLowerCase() === (targetTask.tier || '').toLowerCase();

    if (mode === 'tier') {
      // Keep In progress, Not started, and Done grouped separately
      if (!sameTier || !sameStatus) {
        if (dragOverTaskId) {
          setDragOverTaskId(null);
          setDragOverPosition(null);
        }
        return;
      }
    } else if (!sameStatus) {
      // Cross-column drag in Kanban view: let column drop zone handle status change
      if (dragOverTaskId) {
        setDragOverTaskId(null);
        setDragOverPosition(null);
      }
      return;
    }

    e.preventDefault();
    e.stopPropagation();
    e.dataTransfer.dropEffect = 'move';
    const rect = (e.currentTarget as HTMLElement).getBoundingClientRect();
    const pos: 'before' | 'after' = e.clientY < rect.top + rect.height / 2 ? 'before' : 'after';
    if (dragOverTaskId !== targetTask.task_id) setDragOverTaskId(targetTask.task_id);
    if (dragOverPosition !== pos) setDragOverPosition(pos);
    if (dragOverStatus !== null) setDragOverStatus(null);
  };

  const persistReorder = async (orderedIds: string[]) => {
    const indexMap = new Map(orderedIds.map((id, idx) => [id, idx]));
    const applyOrder = (list: Task[]) =>
      list.map((t) =>
        indexMap.has(t.task_id) ? { ...t, order_index: indexMap.get(t.task_id)! } : t
      );
    setTasks(applyOrder);
    setCachedDayTasks(applyOrder);
    try {
      await api.reorderTasks(orderedIds);
    } catch {
      playFailed();
      toast('error', 'Failed to save task order.');
      loadTasks();
    }
  };

  const handleCardDrop = async (
    e: React.DragEvent,
    targetTask: Task,
    listTasks: Task[],
    mode: 'tier' | 'kanban'
  ) => {
    const draggedId = e.dataTransfer.getData('text/plain') || draggingTaskId;
    const pos: 'before' | 'after' =
      dragOverTaskId === targetTask.task_id && dragOverPosition
        ? dragOverPosition
        : 'after';
    clearDragState();

    if (!draggedId || draggedId === targetTask.task_id) return;
    const draggedTask = tasks.find((t) => t.task_id === draggedId);
    if (!draggedTask) return;

    const sameStatus =
      getTaskStatusForDate(draggedTask, todayStr) ===
      getTaskStatusForDate(targetTask, todayStr);
    const sameTier =
      (draggedTask.tier || '').toLowerCase() === (targetTask.tier || '').toLowerCase();

    if (mode === 'tier' && (!sameTier || !sameStatus)) {
      return;
    }
    if (mode === 'kanban' && !sameStatus) {
      await handleKanbanDrop(e, targetTask.status);
      return;
    }

    e.preventDefault();
    e.stopPropagation();

    // Reorder strictly within the matching status group while keeping status order intact
    const groupOrder: KanbanStatus[] = ['In progress', 'Not started', 'Done'];
    const targetEffectiveStatus = getTaskStatusForDate(targetTask, todayStr);
    const rebuilt: Task[] = [];
    for (const st of groupOrder) {
      const bucket = listTasks.filter((t) => getTaskStatusForDate(t, todayStr) === st);
      if (st === targetEffectiveStatus) {
        const withoutDragged = bucket.filter((t) => t.task_id !== draggedId);
        const targetIdx = withoutDragged.findIndex((t) => t.task_id === targetTask.task_id);
        if (targetIdx === -1) {
          rebuilt.push(...bucket);
          continue;
        }
        const insertIdx = pos === 'before' ? targetIdx : targetIdx + 1;
        withoutDragged.splice(insertIdx, 0, draggedTask);
        rebuilt.push(...withoutDragged);
      } else {
        rebuilt.push(...bucket);
      }
    }

    playScroll();
    await persistReorder(rebuilt.map((t) => t.task_id));
  };

  const handleKanbanDragOver = (e: React.DragEvent, status: KanbanStatus) => {
    const draggedTask = draggingTaskId ? tasks.find((t) => t.task_id === draggingTaskId) : null;
    if (draggedTask && getTaskStatusForDate(draggedTask, todayStr) === 'Done' && status !== 'Done') return;
    e.preventDefault();
    e.dataTransfer.dropEffect = 'move';
    if (dragOverStatus !== status) setDragOverStatus(status);
  };

  const handleKanbanDrop = async (e: React.DragEvent, targetStatus: KanbanStatus) => {
    e.preventDefault();
    const taskId = e.dataTransfer.getData('text/plain') || draggingTaskId;
    clearDragState();
    if (!taskId) return;

    const task = tasks.find((t) => t.task_id === taskId);
    const curStatus = task ? getTaskStatusForDate(task, todayStr) : null;
    if (!task || curStatus === targetStatus) return;

    if (curStatus === 'Done') {
      playFailed();
      toast('info', 'Completed tasks stay Done and cannot be reopened.');
      return;
    }

    const isRoutine = (task.tier || '').toLowerCase().includes('routine');
    if (targetStatus === 'Done' && !isRoutine && isTaskExpiredForToday(task, todayStr)) {
      playFailed();
      toast('error', 'Expired past-day tasks cannot be marked Done from the future.');
      return;
    }

    if (
      targetStatus === 'Done' &&
      (task.tier || '').toLowerCase() === 'should do' &&
      hasIncompleteMustToday
    ) {
      playFailed();
      toast('error', "Finish today's Must Do tasks before completing Should Do tasks.");
      return;
    }

    playScroll();
    const applyLocalStatus = (t: Task): Task =>
      t.task_id !== taskId
        ? t
        : isRoutine
        ? { ...t, daily_statuses: { ...(t.daily_statuses || {}), [todayStr]: targetStatus } }
        : { ...t, status: targetStatus };
    setTasks((prev) => prev.map(applyLocalStatus));
    setCachedDayTasks((prev) => prev.map(applyLocalStatus));

    try {
      const updated = await api.updateTaskStatus(taskId, targetStatus, todayStr);
      setTasks((prev) => prev.map((t) => (t.task_id === taskId ? updated : t)));
      setCachedDayTasks((prev) => prev.map((t) => (t.task_id === taskId ? updated : t)));
      playNotification();
      bumpWorkspaceRevision();
    } catch (err: any) {
      playFailed();
      toast('error', err?.message || 'Failed to update task status.');
      loadTasks();
    }
  };

  const getTaskDaysBadge = (task: Task) => {
    const info = getTaskDaysLeftBadge(task, todayStr);
    if (!info) return null;

    const toneClass =
      info.tone === 'overdue' || info.tone === 'urgent'
        ? 'bg-rose-500/10 text-rose-600 dark:text-rose-400'
        : 'bg-stone-100 dark:bg-[#2C2C28] text-stone-600 dark:text-stone-400';

    return (
      <span
        className={`px-2 py-0.5 rounded-md tabular-nums text-[11px] font-medium shrink-0 whitespace-nowrap ${toneClass}`}
      >
        {info.label}
      </span>
    );
  };

  const renderTaskCard = (task: Task, listTasks: Task[], mode: 'tier' | 'kanban') => {
    const effectiveStatus = getTaskStatusForDate(task, todayStr);
    const isDone = effectiveStatus === 'Done';
    const isInProgress = effectiveStatus === 'In progress';
    const isShouldLocked =
      !isDone && (task.tier || '').toLowerCase() === 'should do' && hasIncompleteMustToday;
    const isDay1Pending = task.routine_carry_status === 'day1_pending';
    const subtasks = task.subtasks || [];
    const doneSubtasks = subtasks.filter((s) => s.is_completed).length;
    const daysBadge = getTaskDaysBadge(task);
    const isDragging = draggingTaskId === task.task_id;
    const dropPos = dragOverTaskId === task.task_id ? dragOverPosition : null;

    return (
      <div
        key={task.task_id}
        draggable
        onDragStart={(e) => handleKanbanDragStart(e, task.task_id)}
        onDragOver={(e) => handleCardDragOver(e, task, mode)}
        onDrop={(e) => handleCardDrop(e, task, listTasks, mode)}
        onDragEnd={clearDragState}
        onClick={() => openTaskDrawer({ task, mode: 'edit' })}
        className={`relative box-card rounded-lg p-3.5 transition-colors cursor-pointer group select-none hover:border-stone-300 dark:hover:border-[#464640] ${
          isDone ? 'opacity-65' : ''
        } ${isDragging ? 'opacity-40' : ''}`}
      >
        {dropPos === 'before' && (
          <div className="absolute -top-[7px] left-1 right-1 h-0.5 rounded-full bg-cherry-flesh pointer-events-none" />
        )}
        {dropPos === 'after' && (
          <div className="absolute -bottom-[7px] left-1 right-1 h-0.5 rounded-full bg-cherry-flesh pointer-events-none" />
        )}
        <div className="space-y-2">
          <div className="flex items-start justify-between gap-2">
            <div className="flex items-start gap-2.5 flex-1 min-w-0">
              <button
                type="button"
                disabled={isDone}
                onClick={(e) => cycleTaskStatus(task, e, mode === 'tier')}
                className={`mt-0.5 transition-colors shrink-0 ${
                  isDone
                    ? 'cursor-default'
                    : 'text-stone-400 hover:text-stone-800 dark:hover:text-stone-100'
                }`}
                title={
                  isDone
                    ? 'Completed (locked)'
                    : isShouldLocked
                    ? "Finish today's Must Do tasks before completing Should Do"
                    : mode === 'tier'
                    ? 'Mark Done'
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
                <span className="text-[11px] font-medium px-2 py-0.5 rounded-md bg-sky-500/12 text-sky-700 dark:text-sky-300">
                  In progress
                </span>
              )}
              {daysBadge}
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
              <div className="flex items-center justify-between text-[11px] text-stone-400 tabular-nums pb-0.5">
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
                      <span className="tabular-nums text-[11px] text-stone-400 shrink-0">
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
        <div className="px-3.5 py-2.5 border-b border-stone-200 dark:border-[#2C2C29] bg-stone-50/70 dark:bg-[#171715] flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 min-w-0">
            {icon}
            <h3 className="text-[13px] font-semibold text-stone-800 dark:text-stone-200 truncate">
              {title}
            </h3>
          </div>
          <button
            type="button"
            onClick={() => {
              playEnter();
              openTaskDrawer({ mode: 'create', tier });
            }}
            className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-cherry-flesh hover:bg-cherry-500/10 transition-colors shrink-0"
            title={`Add ${title} task`}
          >
            <Plus className="h-3.5 w-3.5" />
          </button>
        </div>

        <div className="p-4 space-y-3">
          {taskList.length === 0 ? (
            <div className="py-5 flex items-center justify-center">
              <button
                type="button"
                onClick={() => {
                  playEnter();
                  openTaskDrawer({ mode: 'create', tier });
                }}
                className="h-6 px-2.5 rounded-md border border-dashed border-stone-300 dark:border-[#363631] text-[11.5px] font-medium text-stone-500 dark:text-stone-400 hover:text-cherry-flesh hover:border-cherry-500/50 transition-colors inline-flex items-center gap-1"
              >
                <Plus className="h-3.5 w-3.5" />
                <span>Add task</span>
              </button>
            </div>
          ) : (
            taskList.map((task) => renderTaskCard(task, taskList, 'tier'))
          )}
        </div>
      </div>
    );
  };

  return (
    <main className="mx-auto w-full max-w-6xl px-5 sm:px-6 py-7 sm:py-9 space-y-6">
      {/* Page Header Row */}
      <div className="flex flex-col md:flex-row md:items-end justify-between gap-4">
        <div>
          <p className="text-xs font-medium text-stone-500 dark:text-stone-400">
            {dayMeta.periodName} · Day {dayMeta.dayInPeriod}
          </p>
          <h1 className="font-display text-3xl sm:text-4xl font-bold tracking-tight text-stone-900 dark:text-stone-50 mt-1">
            {dayMeta.formattedDate}
          </h1>
        </div>

        {/* Period Accountability Pills (Quarter Keys + JP Log + Violations) */}
        <div className="flex items-center gap-2.5 flex-wrap text-xs self-start md:self-auto">
          <div className="rounded-full h-7 px-3 inline-flex items-center gap-1.5 border bg-emerald-50/70 dark:bg-emerald-500/10 border-emerald-200/70 dark:border-emerald-500/20">
            <KeyRound className="h-3.5 w-3.5 text-emerald-600 dark:text-emerald-400 shrink-0" />
            <span className="text-emerald-900/70 dark:text-emerald-200/75 font-medium">Quarter keys</span>
            <span className="tabular-nums font-semibold text-emerald-950 dark:text-emerald-100">
              {periodAccountability?.remaining_keys ?? 3} / {periodAccountability?.initial_keys ?? 3}
            </span>
          </div>

          <button
            type="button"
            onClick={() => {
              playEnter();
              openQuickCapture('diet');
            }}
            className={`rounded-full h-7 px-3 inline-flex items-center gap-1.5 border transition-colors ${
              junkPoints > junkPointLimit
                ? 'bg-rose-50/80 dark:bg-rose-500/10 border-rose-200/80 dark:border-rose-500/25 hover:border-rose-300 dark:hover:border-rose-500/40'
                : 'bg-amber-50/75 dark:bg-amber-500/10 border-amber-200/70 dark:border-amber-500/20 hover:border-amber-300/80 dark:hover:border-amber-500/35'
            }`}
          >
            <Utensils className="h-3.5 w-3.5 text-amber-600 dark:text-amber-400 shrink-0" />
            <span className="text-amber-900/70 dark:text-amber-200/75 font-medium">JP Log</span>
            <span
              className={`tabular-nums font-semibold ${
                junkPoints > junkPointLimit
                  ? 'text-rose-600 dark:text-rose-400'
                  : 'text-amber-950 dark:text-amber-100'
              }`}
            >
              {junkPoints} / {junkPointLimit}
            </span>
          </button>

          <button
            type="button"
            onClick={() => {
              playEnter();
              openQuickCapture('violation');
            }}
            className="rounded-full h-7 px-3 inline-flex items-center gap-1.5 border bg-rose-50/70 dark:bg-rose-500/10 border-rose-200/70 dark:border-rose-500/20 hover:border-rose-300/80 dark:hover:border-rose-500/35 transition-colors"
          >
            <AlertTriangle className="h-3.5 w-3.5 text-rose-500 dark:text-rose-400 shrink-0" />
            <span className="text-rose-900/70 dark:text-rose-200/75 font-medium">Violations</span>
            <span className="tabular-nums font-semibold text-rose-950 dark:text-rose-100">
              {periodAccountability?.violations?.length ?? 0}
            </span>
          </button>
        </div>
      </div>

      {/* Pinned Quarter Notices (only rendered when at least one note exists) */}
      {periodNotices.length > 0 && (
        <section className="w-fit max-w-full sm:max-w-md rounded-xl border border-stone-200 dark:border-white/[0.08] bg-stone-50/80 dark:bg-[#1B1B19] px-5 py-3.5 space-y-2 group">
          <div className="flex items-center justify-between gap-8">
            <div className="flex items-center gap-1.5 text-[11px] font-medium text-stone-500 dark:text-stone-400">
              <Pin className="h-3 w-3 text-cherry-flesh shrink-0" />
              <span>Notes</span>
            </div>
            <Link
              to="/quarter#period-notes"
              onClick={() => playScroll()}
              className="text-[11px] font-medium text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 opacity-60 group-hover:opacity-100 transition-opacity shrink-0"
            >
              Edit
            </Link>
          </div>
          <ul className="space-y-1.5">
            {periodNotices.map((n) => (
              <li
                key={n.id}
                className="flex items-start gap-2 text-xs text-stone-800 dark:text-stone-200 leading-relaxed"
              >
                <span className="mt-[7px] h-1 w-1 rounded-full bg-stone-400 dark:bg-stone-500 shrink-0" />
                <span className="break-words min-w-0">{n.text}</span>
              </li>
            ))}
          </ul>
        </section>
      )}

      {/* Sliding Tier Filter Bar (+ Must-First hint when active) */}
      <div className="flex items-center justify-between gap-3 flex-wrap pt-1">
        <div
          ref={tierContainerRef}
          className="relative inline-flex items-center gap-0.5 p-0.5 rounded-full bg-stone-100/90 dark:bg-[#1B1B19] border border-stone-200 dark:border-[#2C2C29]"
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
                style={getTierTextStyle(t, '#FFFFFF', isDark ? '#F5F5F4' : '#141413')}
                onClick={() => {
                  playScroll();
                  setTierFilter(t);
                }}
                className={`relative z-10 h-7 px-3 rounded-full text-[12.5px] font-medium transition-colors duration-300 ease-out select-none ${
                  isSelected
                    ? 'text-white'
                    : 'text-stone-700 dark:text-stone-200 hover:text-stone-950 dark:hover:text-white'
                }`}
              >
                {t === 'ALL' ? 'All' : t}
              </button>
            );
          })}
        </div>

        {hasIncompleteMustToday && shouldDoTasks.length > 0 && (
          <span className="rounded-full h-7 px-3 bg-orange-500/10 border border-orange-500/20 inline-flex items-center gap-1.5 text-[11px] font-medium text-orange-600 dark:text-orange-400">
            <Lock className="h-3 w-3 shrink-0" />
            <span>Must Do first</span>
          </span>
        )}
      </div>

      {/* Tasks Grid: 3 tier columns on All, 3-column Kanban on specific tier */}
      {tierFilter === 'ALL' ? (
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-5 items-start pt-1">
          {renderSectionColumn(
            'Routine',
            'Routine',
            <Repeat className="h-3.5 w-3.5 text-purple-500 shrink-0" />,
            routineTasks
          )}

          {renderSectionColumn(
            'Must Do',
            'Must Do',
            <Flame className="h-3.5 w-3.5 text-rose-500 shrink-0" />,
            mustDoTasks
          )}

          {renderSectionColumn(
            'Should Do',
            'Should Do',
            <Clock className="h-3.5 w-3.5 text-orange-500 shrink-0" />,
            shouldDoTasks
          )}
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-3 gap-5 items-start pt-1">
          {KANBAN_COLUMNS.map((col) => {
            const colTasks = selectedTierTasks.filter((t) => getTaskStatusForDate(t, todayStr) === col.status);
            const isDragTarget = dragOverStatus === col.status && draggingTaskId !== null;
            return (
              <div
                key={col.status}
                onDragOver={(e) => handleKanbanDragOver(e, col.status)}
                onDragLeave={() => {
                  if (dragOverStatus === col.status) setDragOverStatus(null);
                }}
                onDrop={(e) => handleKanbanDrop(e, col.status)}
                className={`box-panel rounded-xl overflow-hidden flex flex-col min-h-[260px] min-w-0 transition-colors ${
                  isDragTarget ? '!border-cherry-flesh' : ''
                }`}
              >
                <div className="px-3.5 py-2.5 border-b border-stone-200 dark:border-[#2C2C29] bg-stone-50/70 dark:bg-[#171715] flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2 min-w-0">
                    {col.status === 'Done' ? (
                      <CheckCircle2 className="h-3.5 w-3.5 text-emerald-500 shrink-0" />
                    ) : col.status === 'In progress' ? (
                      <Clock className="h-3.5 w-3.5 text-sky-500 shrink-0" />
                    ) : (
                      <Circle className="h-3.5 w-3.5 text-stone-400 shrink-0" />
                    )}
                    <h3 className="text-[13px] font-semibold text-stone-800 dark:text-stone-200 truncate">
                      {col.label}
                    </h3>
                  </div>

                  {col.status === 'Not started' && (
                    <button
                      type="button"
                      onClick={() => {
                        playEnter();
                        openTaskDrawer({ mode: 'create', tier: tierFilter });
                      }}
                      className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-cherry-flesh hover:bg-cherry-500/10 transition-colors shrink-0"
                      title={`Add ${tierFilter} task`}
                    >
                      <Plus className="h-3.5 w-3.5" />
                    </button>
                  )}
                </div>

                <div className="flex-1 p-4 space-y-3 overflow-y-auto overflow-x-hidden">
                  {colTasks.length === 0 ? (
                    <div className="h-24 flex items-center justify-center border border-dashed border-stone-200 dark:border-[#32322E] rounded-lg text-stone-400 text-xs">
                      Empty
                    </div>
                  ) : (
                    colTasks.map((task) => renderTaskCard(task, colTasks, 'kanban'))
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}
    </main>
  );
};
