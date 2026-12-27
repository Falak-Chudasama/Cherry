import React, { useState, useEffect, useMemo } from 'react';
import { Link } from 'react-router-dom';
import {
  Plus,
  Clock,
  Circle,
  CheckCircle2,
  Lock,
  Utensils,
  AlertTriangle,
  KeyRound,
  Check,
  ChevronRight,
  GripVertical,
  Pin,
} from 'lucide-react';
import { api } from '../lib/api';
import {
  isTaskExpiredForToday,
  getTaskDaysLeftBadge,
  getTaskStatusForDate,
  getTaskLastDateStr,
  diffCalendarDays,
} from '../lib/calendar';
import { readCache, writeCache, cacheKeys } from '../lib/cache';
import { playEnter, playNotification, playFailed, playScroll } from '../lib/sound';
import { useToast } from '../components/ui/ToastProvider';
import { useTheme } from '../components/ui/ThemeProvider';
import { Tabs } from '../components/ui/Tabs';
import { useEcosystem } from '../context/EcosystemContext';
import { Task, KanbanStatus, PeriodListItem, PeriodSummary } from '../types';

const TIER_FILTERS = ['ALL', 'Routine', 'Must Do', 'Should Do'] as const;

const KANBAN_COLUMNS: Array<{ status: KanbanStatus; label: string }> = [
  { status: 'Not started', label: 'Not started' },
  { status: 'In progress', label: 'In progress' },
  { status: 'Done', label: 'Done' },
];

function tierShortLabel(tier?: string): string {
  const norm = (tier || '').toLowerCase();
  if (norm.includes('must')) return 'Must';
  if (norm.includes('routine')) return 'Routine';
  return 'Should';
}

function tierColorVar(tier?: string): string {
  const norm = (tier || '').toLowerCase();
  if (norm.includes('must')) return 'var(--tier-must)';
  if (norm.includes('routine')) return 'var(--tier-routine)';
  return 'var(--tier-should)';
}

function getDueUrgencyDays(task: Task, todayStr: string): number {
  if ((task.tier || '').toLowerCase().includes('routine')) return Number.MAX_SAFE_INTEGER;
  const last = getTaskLastDateStr(task);
  if (!last || !todayStr) return Number.MAX_SAFE_INTEGER - 1;
  return diffCalendarDays(todayStr, last);
}

const StatusTagPill: React.FC<{ status: KanbanStatus }> = ({ status }) => {
  if (status === 'In progress') {
    return (
      <span
        className="inline-flex h-[22px] items-center gap-1.5 rounded-[6px] px-2 text-[11px] font-medium whitespace-nowrap shrink-0"
        style={{ backgroundColor: 'var(--status-ip-bg)', color: 'var(--status-ip-text)' }}
      >
        <span
          className="h-[5px] w-[5px] rounded-full shrink-0"
          style={{ backgroundColor: 'var(--status-ip-text)' }}
        />
        In progress
      </span>
    );
  }
  if (status === 'Done') {
    return (
      <span
        className="inline-flex h-[22px] items-center gap-1 rounded-[6px] px-2 text-[11px] font-medium whitespace-nowrap shrink-0"
        style={{ backgroundColor: 'var(--status-done-bg)', color: 'var(--status-done-text)' }}
      >
        <Check className="h-3 w-3 shrink-0" />
        Done
      </span>
    );
  }
  return null;
};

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
  const [statusTab, setStatusTab] = useState<KanbanStatus>('Not started');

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

  const todayTasks = useMemo(
    () => tasks.filter(isTaskForToday),
    [tasks, dayMeta.dayInPeriod, dayMeta.totalDays]
  );

  const hasIncompleteMustToday = useMemo(
    () =>
      todayTasks.some(
        (t) =>
          (t.tier || '').toLowerCase() === 'must do' &&
          getTaskStatusForDate(t, todayStr) !== 'Done'
      ),
    [todayTasks, todayStr]
  );

  const urgencyById = useMemo(() => {
    const map = new Map<string, number>();
    for (const t of todayTasks) {
      map.set(t.task_id, getDueUrgencyDays(t, todayStr));
    }
    return map;
  }, [todayTasks, todayStr]);

  const getStatusPriority = (st: KanbanStatus): number => {
    if (st === 'In progress') return 0;
    if (st === 'Not started') return 1;
    return 2;
  };

  const sortTasks = (taskList: Task[]): Task[] => {
    const now = Date.now();
    return [...taskList].sort((a, b) => {
      const aDelay = delayedSortMap[a.task_id];
      const bDelay = delayedSortMap[b.task_id];

      const aEff =
        aDelay && aDelay.expireAt > now
          ? aDelay.sortStatus
          : getTaskStatusForDate(a, todayStr);
      const bEff =
        bDelay && bDelay.expireAt > now
          ? bDelay.sortStatus
          : getTaskStatusForDate(b, todayStr);

      const prioDiff = getStatusPriority(aEff) - getStatusPriority(bEff);
      if (prioDiff !== 0) return prioDiff;

      const urgDiff =
        (urgencyById.get(a.task_id) ?? Number.MAX_SAFE_INTEGER) -
        (urgencyById.get(b.task_id) ?? Number.MAX_SAFE_INTEGER);
      if (urgDiff !== 0) return urgDiff;

      const orderDiff = (a.order_index ?? 0) - (b.order_index ?? 0);
      if (orderDiff !== 0) return orderDiff;

      const createdDiff = (a.created_at || '').localeCompare(b.created_at || '');
      if (createdDiff !== 0) return createdDiff;
      return (a.title || '').localeCompare(b.title || '');
    });
  };

  const sortedAllTasks = useMemo(
    () => sortTasks(todayTasks),
    [todayTasks, urgencyById, delayedSortMap, todayStr]
  );

  const selectedTierTasks = useMemo(() => {
    if (tierFilter === 'ALL') return sortedAllTasks;
    return sortedAllTasks.filter(
      (t) => (t.tier || '').toLowerCase() === tierFilter.toLowerCase()
    );
  }, [sortedAllTasks, tierFilter]);

  const cycleTaskStatus = async (
    task: Task,
    e: React.MouseEvent,
    directComplete = false
  ) => {
    e.stopPropagation();

    const curStatus = getTaskStatusForDate(task, todayStr);
    if (curStatus === 'Done') return;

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
      toast('error', 'Complete open Must Do tasks to unlock');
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

  const clearDragState = () => {
    setDraggingTaskId(null);
    setDragOverStatus(null);
    setDragOverTaskId(null);
    setDragOverPosition(null);
  };

  const handleDragStart = (e: React.DragEvent, taskId: string) => {
    e.dataTransfer.setData('text/plain', taskId);
    e.dataTransfer.effectAllowed = 'move';
    setDraggingTaskId(taskId);
  };

  const handleRowDragOver = (
    e: React.DragEvent,
    targetTask: Task,
    mode: 'unified' | 'kanban'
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

    if (!sameStatus) {
      if (dragOverTaskId) {
        setDragOverTaskId(null);
        setDragOverPosition(null);
      }
      return;
    }

    if (mode === 'unified' && getTaskStatusForDate(targetTask, todayStr) === 'Done') {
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

  const handleRowDrop = async (
    e: React.DragEvent,
    targetTask: Task,
    listTasks: Task[],
    mode: 'unified' | 'kanban'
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

    const targetStatus = getTaskStatusForDate(targetTask, todayStr);
    const sameStatus = getTaskStatusForDate(draggedTask, todayStr) === targetStatus;

    if (mode === 'kanban' && !sameStatus) {
      await handleKanbanDrop(e, targetStatus);
      return;
    }
    if (!sameStatus) return;

    e.preventDefault();
    e.stopPropagation();

    const groupOrder: KanbanStatus[] = ['In progress', 'Not started', 'Done'];
    const rebuilt: Task[] = [];
    for (const st of groupOrder) {
      const bucket = listTasks.filter((t) => getTaskStatusForDate(t, todayStr) === st);
      if (st === targetStatus) {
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
    if (
      draggedTask &&
      getTaskStatusForDate(draggedTask, todayStr) === 'Done' &&
      status !== 'Done'
    ) {
      return;
    }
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
      toast('error', 'Complete open Must Do tasks to unlock');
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

  const renderDaysBadge = (task: Task, isDone: boolean) => {
    if (isDone) return null;
    const info = getTaskDaysLeftBadge(task, todayStr);
    if (!info) return null;
    const isUrgent = info.tone === 'overdue' || info.tone === 'urgent';
    return (
      <span
        className={`inline-flex items-center rounded-full px-2 py-0.5 tabular-nums text-[11px] font-medium whitespace-nowrap ${
          isUrgent
            ? 'bg-accent-soft text-accent-text dark:text-accent'
            : 'bg-surface-icon-btn text-ink-secondary'
        }`}
      >
        {info.label}
      </span>
    );
  };

  const renderCheckbox = (
    task: Task,
    effectiveStatus: KanbanStatus,
    isLockedShould: boolean,
    directComplete: boolean
  ) => {
    const isDone = effectiveStatus === 'Done';
    const isInProgress = effectiveStatus === 'In progress';
    const tierColor = tierColorVar(task.tier);

    return (
      <button
        type="button"
        disabled={isDone}
        onClick={(e) => cycleTaskStatus(task, e, directComplete)}
        aria-label={
          isDone
            ? `${task.title}, completed`
            : isLockedShould
            ? `${task.title}, locked until Must Do tasks are completed`
            : directComplete
            ? `Mark ${task.title} done`
            : `Cycle ${task.title} status`
        }
        className="flex h-10 w-10 -ml-1.5 items-center justify-center rounded-full hover:bg-surface-hover/70 transition-colors shrink-0 disabled:hover:bg-transparent disabled:cursor-default"
      >
        <span
          className="flex h-[21px] w-[21px] items-center justify-center rounded-full border-[1.6px] transition-colors"
          style={{
            borderColor: isDone
              ? 'var(--positive)'
              : isLockedShould
              ? 'var(--tier-should)'
              : tierColor,
            backgroundColor: isDone
              ? 'var(--positive-soft)'
              : isLockedShould
              ? 'rgba(21, 128, 61, 0.08)'
              : isInProgress
              ? `color-mix(in srgb, ${tierColor} 14%, transparent)`
              : 'transparent',
            opacity: isLockedShould ? 0.78 : 1,
          }}
        >
          {isDone ? (
            <Check className="h-3 w-3" style={{ color: 'var(--positive)' }} strokeWidth={2.5} />
          ) : isLockedShould ? (
            <Lock className="h-2.5 w-2.5" style={{ color: 'var(--tier-should)' }} />
          ) : isInProgress ? (
            <span
              className="h-1.5 w-1.5 rounded-full"
              style={{ backgroundColor: tierColor }}
            />
          ) : null}
        </span>
      </button>
    );
  };

  const renderUnifiedTaskRow = (task: Task, idx: number, listTasks: Task[]) => {
    const effectiveStatus = getTaskStatusForDate(task, todayStr);
    const isDone = effectiveStatus === 'Done';
    const isInProgress = effectiveStatus === 'In progress';
    const isLockedShould =
      !isDone && (task.tier || '').toLowerCase() === 'should do' && hasIncompleteMustToday;
    const isDay1Pending = task.routine_carry_status === 'day1_pending';
    const subtasks = task.subtasks || [];
    const doneSubtasks = subtasks.filter((s) => s.is_completed).length;
    const isDragging = draggingTaskId === task.task_id;
    const dropPos = dragOverTaskId === task.task_id ? dragOverPosition : null;
    const sameStatusCount = listTasks.filter(
      (t) => getTaskStatusForDate(t, todayStr) === effectiveStatus
    ).length;
    const canDrag = !isDone && sameStatusCount > 1;
    const daysBadge = renderDaysBadge(task, isDone);

    return (
      <div
        key={task.task_id}
        draggable={canDrag}
        onDragStart={(e) => canDrag && handleDragStart(e, task.task_id)}
        onDragOver={(e) => handleRowDragOver(e, task, 'unified')}
        onDrop={(e) => handleRowDrop(e, task, listTasks, 'unified')}
        onDragEnd={clearDragState}
        onClick={() => openTaskDrawer({ task, mode: 'edit' })}
        className={`relative group select-none cursor-pointer transition-colors hover:bg-surface-hover/50 ${
          isDragging ? 'opacity-45 bg-surface-control' : ''
        }`}
      >
        {dropPos === 'before' && (
          <div className="absolute top-0 left-4 right-4 h-0.5 rounded-full bg-accent pointer-events-none z-10" />
        )}
        {dropPos === 'after' && (
          <div className="absolute bottom-0 left-4 right-4 h-0.5 rounded-full bg-accent pointer-events-none z-10" />
        )}

        <div
          className={`flex items-center gap-1.5 min-h-[60px] px-4 py-2.5 ${
            isDone ? 'opacity-60' : ''
          }`}
        >
          {renderCheckbox(task, effectiveStatus, isLockedShould, true)}

          <div className="flex-1 min-w-0 py-0.5 space-y-1">
            <h4
              className={`text-[14px] font-medium leading-snug break-words ${
                isDone ? 'line-through text-ink-primary' : 'text-ink-primary'
              }`}
            >
              {task.title}
            </h4>

            <div className="flex items-center flex-wrap gap-x-2 gap-y-1">
              <span
                className="text-[11px] font-medium"
                style={{ color: isDone ? 'var(--text-muted)' : tierColorVar(task.tier) }}
              >
                {tierShortLabel(task.tier)}
              </span>
              {daysBadge}
              {subtasks.length > 0 && (
                <span className="tabular-nums text-[12px] text-ink-muted">
                  {doneSubtasks}/{subtasks.length}
                </span>
              )}
              {isDay1Pending && (
                <div
                  onClick={(e) => e.stopPropagation()}
                  className="inline-flex items-center gap-1.5 ml-1"
                >
                  <button
                    type="button"
                    onClick={(e) => handleDay1RoutineDecision(task, 'keep', e)}
                    className="h-5 px-2 rounded-full text-[11px] font-medium bg-[var(--positive-soft)] text-[var(--positive)] hover:opacity-85 transition-opacity"
                  >
                    Keep
                  </button>
                  <button
                    type="button"
                    onClick={(e) => handleDay1RoutineDecision(task, 'remove', e)}
                    className="h-5 px-2 rounded-full text-[11px] font-medium bg-surface-icon-btn text-ink-secondary hover:text-accent-text transition-colors"
                  >
                    Drop
                  </button>
                </div>
              )}
            </div>
          </div>

          {(isInProgress || isDone) && (
            <div className="pl-2 shrink-0">
              <StatusTagPill status={effectiveStatus} />
            </div>
          )}

          {canDrag && (
            <GripVertical className="ml-1 h-4 w-4 text-ink-muted/45 opacity-0 group-hover:opacity-100 transition-opacity shrink-0" />
          )}
        </div>

        {idx < listTasks.length - 1 && (
          <div className="ml-[58px] mr-4 h-px bg-divider" aria-hidden="true" />
        )}
      </div>
    );
  };

  const renderKanbanCard = (task: Task, colTasks: Task[]) => {
    const effectiveStatus = getTaskStatusForDate(task, todayStr);
    const isDone = effectiveStatus === 'Done';
    const isLockedShould =
      !isDone && (task.tier || '').toLowerCase() === 'should do' && hasIncompleteMustToday;
    const subtasks = task.subtasks || [];
    const doneSubtasks = subtasks.filter((s) => s.is_completed).length;
    const isDragging = draggingTaskId === task.task_id;
    const dropPos = dragOverTaskId === task.task_id ? dragOverPosition : null;
    const daysBadge = renderDaysBadge(task, isDone);

    return (
      <div
        key={task.task_id}
        draggable
        onDragStart={(e) => handleDragStart(e, task.task_id)}
        onDragOver={(e) => handleRowDragOver(e, task, 'kanban')}
        onDrop={(e) => handleRowDrop(e, task, colTasks, 'kanban')}
        onDragEnd={clearDragState}
        onClick={() => openTaskDrawer({ task, mode: 'edit' })}
        className={`relative box-well rounded-[14px] px-3 py-2.5 cursor-pointer select-none transition-colors hover:bg-surface-hover ${
          isDone ? 'opacity-60' : ''
        } ${isDragging ? 'opacity-40' : ''}`}
      >
        {dropPos === 'before' && (
          <div className="absolute -top-[5px] left-2 right-2 h-0.5 rounded-full bg-accent pointer-events-none" />
        )}
        {dropPos === 'after' && (
          <div className="absolute -bottom-[5px] left-2 right-2 h-0.5 rounded-full bg-accent pointer-events-none" />
        )}
        <div className="flex items-start gap-1">
          {renderCheckbox(task, effectiveStatus, isLockedShould, false)}
          <div className="flex-1 min-w-0 pt-2 space-y-1">
            <h4
              className={`text-[13.5px] font-medium leading-snug break-words ${
                isDone ? 'line-through text-ink-primary' : 'text-ink-primary'
              }`}
            >
              {task.title}
            </h4>
            {(daysBadge || subtasks.length > 0) && (
              <div className="flex items-center gap-2 flex-wrap">
                {daysBadge}
                {subtasks.length > 0 && (
                  <span className="tabular-nums text-[12px] text-ink-muted">
                    {doneSubtasks}/{subtasks.length}
                  </span>
                )}
              </div>
            )}
          </div>
        </div>
      </div>
    );
  };

  const remainingKeys = periodAccountability?.remaining_keys ?? 3;
  const initialKeys = periodAccountability?.initial_keys ?? 3;
  const violationsCount = periodAccountability?.violations?.length ?? 0;
  const jpOver = junkPoints > junkPointLimit;
  const jpRatio = junkPointLimit > 0 ? Math.min(100, Math.max(0, (junkPoints / junkPointLimit) * 100)) : 0;

  return (
    <main className="mx-auto w-full max-w-6xl px-4 sm:px-6 py-6 sm:py-8 space-y-5">
      {/* 1. Clean Date Header (No day-ending timer) */}
      <div className="flex items-end justify-between gap-4">
        <div className="space-y-1">
          <h1 className="font-display text-[28px] sm:text-[32px] font-semibold tracking-[-0.025em] leading-tight text-ink-primary">
            {dayMeta.formattedDate}
          </h1>
          <p className="text-[12.5px] text-ink-muted tabular-nums">
            {dayMeta.periodName} · Day {dayMeta.dayInPeriod}
          </p>
        </div>

        <button
          type="button"
          onClick={() => {
            playEnter();
            openTaskDrawer({
              mode: 'create',
              tier: tierFilter === 'ALL' ? undefined : tierFilter,
            });
          }}
          className="focus-ring btn-primary shrink-0"
        >
          <Plus className="h-4 w-4" />
          <span>New task</span>
        </button>
      </div>

      {/* 2. Color-Coded Unified Telemetry Bar (Emerald / Amber / Rose) */}
      <section className="box-panel rounded-[20px] grid grid-cols-3 divide-x divide-divider overflow-hidden">
        {/* Quarter keys */}
        <div className="p-3.5 sm:px-4 sm:py-3.5 flex flex-col justify-between gap-2 min-w-0">
          <div
            className="h-6 w-6 rounded-[7px] flex items-center justify-center shrink-0"
            style={{ backgroundColor: 'var(--telemetry-keys-well)' }}
          >
            <KeyRound className="h-3.5 w-3.5" style={{ color: 'var(--telemetry-keys)' }} />
          </div>
          <div className="space-y-0.5 min-w-0">
            <span className="block text-[10px] sm:text-[11px] font-medium uppercase tracking-[0.04em] text-ink-muted truncate">
              Quarter keys
            </span>
            <span
              className="block tabular-nums text-[15.5px] sm:text-[17px] font-semibold leading-tight"
              style={{ color: 'var(--telemetry-keys)' }}
            >
              {remainingKeys}/{initialKeys}
            </span>
          </div>
        </div>

        {/* JP Log */}
        <button
          type="button"
          onClick={() => {
            playEnter();
            openQuickCapture('diet');
          }}
          className="focus-ring p-3.5 sm:px-4 sm:py-3.5 flex flex-col justify-between gap-2 min-w-0 text-left hover:bg-surface-hover/50 transition-colors"
          style={{
            backgroundColor: jpOver ? 'var(--accent-soft)' : undefined,
          }}
        >
          <div
            className="h-6 w-6 rounded-[7px] flex items-center justify-center shrink-0"
            style={{
              backgroundColor: jpOver ? 'var(--accent-soft)' : 'var(--telemetry-jp-well)',
            }}
          >
            <Utensils
              className="h-3.5 w-3.5"
              style={{ color: jpOver ? 'var(--tier-must)' : 'var(--telemetry-jp)' }}
            />
          </div>
          <div className="w-full space-y-1 min-w-0">
            <span className="block text-[10px] sm:text-[11px] font-medium uppercase tracking-[0.04em] text-ink-muted truncate">
              JP Log
            </span>
            <span
              className="block tabular-nums text-[15.5px] sm:text-[17px] font-semibold leading-tight"
              style={{ color: jpOver ? 'var(--tier-must)' : 'var(--telemetry-jp)' }}
            >
              {junkPoints}/{junkPointLimit}
            </span>
            <div className="h-[3px] w-full rounded-full bg-divider overflow-hidden">
              <div
                className="h-full rounded-full transition-all duration-300"
                style={{
                  width: `${jpRatio}%`,
                  backgroundColor: jpOver ? 'var(--tier-must)' : 'var(--telemetry-jp-bar)',
                }}
              />
            </div>
          </div>
        </button>

        {/* Violations */}
        <button
          type="button"
          onClick={() => {
            playEnter();
            openQuickCapture('violation');
          }}
          className="focus-ring p-3.5 sm:px-4 sm:py-3.5 flex flex-col justify-between gap-2 min-w-0 text-left hover:bg-surface-hover/50 transition-colors"
          style={{
            backgroundColor: violationsCount > 0 ? 'var(--telemetry-viol-well)' : undefined,
          }}
        >
          <div
            className="h-6 w-6 rounded-[7px] flex items-center justify-center shrink-0"
            style={{ backgroundColor: 'var(--telemetry-viol-well)' }}
          >
            <AlertTriangle className="h-3.5 w-3.5" style={{ color: 'var(--telemetry-viol)' }} />
          </div>
          <div className="space-y-0.5 min-w-0">
            <span className="block text-[10px] sm:text-[11px] font-medium uppercase tracking-[0.04em] text-ink-muted truncate">
              Violations
            </span>
            <span
              className="block tabular-nums text-[15.5px] sm:text-[17px] font-semibold leading-tight"
              style={{ color: 'var(--telemetry-viol)' }}
            >
              {violationsCount}
            </span>
          </div>
        </button>
      </section>

      {/* 3. Distinctive Pinned Notes Bullet Card (warm parchment tint, subtle border, left bar) */}
      {periodNotices.length > 0 && (
        <Link
          to="/quarter#period-notes"
          onClick={() => playScroll()}
          className="focus-ring block rounded-[20px] px-4 py-3.5 transition-opacity hover:opacity-95 group"
          style={{
            backgroundColor: 'var(--notes-bg)',
            border: '1px solid var(--notes-border)',
            boxShadow: isDark ? 'none' : '0 2px 8px -2px rgba(0, 0, 0, 0.05)',
          }}
        >
          <div className="flex gap-3">
            <span
              className="w-[3px] rounded-full self-stretch shrink-0 my-0.5"
              style={{ backgroundColor: 'var(--notes-accent)' }}
              aria-hidden="true"
            />
            <div className="flex-1 min-w-0 space-y-2">
              <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-1.5">
                  <Pin className="h-3.5 w-3.5 shrink-0" style={{ color: 'var(--notes-accent)' }} />
                  <span
                    className="text-[11px] font-semibold uppercase tracking-[0.06em]"
                    style={{ color: 'var(--notes-accent)' }}
                  >
                    Notes
                  </span>
                </div>
                <ChevronRight className="h-4 w-4 text-ink-secondary group-hover:text-ink-primary transition-colors shrink-0" />
              </div>
              <ul className="space-y-1.5">
                {periodNotices.slice(0, 3).map((n) => (
                  <li
                    key={n.id}
                    className="flex items-start gap-2.5 text-[13.5px] text-ink-primary leading-snug"
                  >
                    <span
                      className="mt-[7px] h-[5px] w-[5px] rounded-full shrink-0"
                      style={{ backgroundColor: 'var(--notes-accent)' }}
                    />
                    <span className="break-words min-w-0">{n.text}</span>
                  </li>
                ))}
              </ul>
              {periodNotices.length > 3 && (
                <p className="text-[11.5px] text-ink-secondary tabular-nums pl-3.5">
                  +{periodNotices.length - 3} more
                </p>
              )}
            </div>
          </div>
        </Link>
      )}

      {/* 4. Sliding Segmented Controls (Purple Routine, Red Must, Orange Should / Gray Not started, Yellow In progress, Green Done) */}
      <div className="space-y-2.5 pt-0.5">
        <div className="flex items-center justify-between gap-3 flex-wrap">
          <Tabs
            ariaLabel="Filter tasks by tier"
            value={tierFilter}
            onChange={(val) => {
              playScroll();
              setTierFilter(val as (typeof TIER_FILTERS)[number]);
            }}
            options={[
              {
                value: 'ALL',
                label: 'All',
                activeColor: isDark ? '#F4F3EF' : '#222222',
                activeTextColor: isDark ? '#121211' : '#FFFFFF',
              },
              {
                value: 'Routine',
                label: 'Routine',
                activeColor: isDark ? '#A855F7' : '#9333EA',
                activeTextColor: isDark ? '#121211' : '#FFFFFF',
              },
              {
                value: 'Must Do',
                label: 'Must',
                activeColor: isDark ? '#FF2E2E' : '#DC2626',
                activeTextColor: '#FFFFFF',
              },
              {
                value: 'Should Do',
                label: 'Should',
                activeColor: isDark ? '#FB923C' : '#F97316',
                activeTextColor: isDark ? '#121211' : '#FFFFFF',
              },
            ]}
          />

          {hasIncompleteMustToday &&
            todayTasks.some((t) => (t.tier || '').toLowerCase() === 'should do') && (
              <span
                className="inline-flex h-8 items-center gap-1.5 rounded-full px-3 text-[12px] font-medium"
                style={{
                  backgroundColor: 'rgba(194, 65, 12, 0.10)',
                  color: 'var(--tier-should-active)',
                }}
              >
                <Lock className="h-3 w-3 shrink-0" />
                Must Do first
              </span>
            )}
        </div>

        {tierFilter !== 'ALL' && (
          <div className="md:hidden">
            <Tabs
              ariaLabel="Filter tasks by status"
              value={statusTab}
              onChange={(val) => {
                playScroll();
                setStatusTab(val as KanbanStatus);
              }}
              options={[
                {
                  value: 'Not started',
                  label: 'Not started',
                  activeColor: isDark ? '#9CA3AF' : '#52525B',
                  activeTextColor: isDark ? '#121211' : '#FFFFFF',
                },
                {
                  value: 'In progress',
                  label: 'In progress',
                  activeColor: isDark ? '#FACC15' : '#EAB308',
                  activeTextColor: '#121211',
                },
                {
                  value: 'Done',
                  label: 'Done',
                  activeColor: isDark ? '#4ADE80' : '#15803D',
                  activeTextColor: isDark ? '#121211' : '#FFFFFF',
                },
              ]}
            />
          </div>
        )}
      </div>

      {/* 5. Task List: ONE flattened soft-shadow 20px card in All mode; status slider on mobile / Kanban on desktop */}
      {tierFilter === 'ALL' ? (
        sortedAllTasks.length === 0 ? (
          <div className="box-panel rounded-[20px] py-12 px-6 text-center space-y-3">
            <p className="text-[14px] text-ink-secondary">Nothing scheduled today.</p>
            <button
              type="button"
              onClick={() => {
                playEnter();
                openTaskDrawer({ mode: 'create' });
              }}
              className="focus-ring btn-secondary"
            >
              <Plus className="h-3.5 w-3.5" />
              Add task
            </button>
          </div>
        ) : (
          <section className="box-panel rounded-[20px] overflow-hidden">
            {sortedAllTasks.map((task, idx) => renderUnifiedTaskRow(task, idx, sortedAllTasks))}
          </section>
        )
      ) : (
        <>
          <div className="md:hidden">
            {selectedTierTasks.filter((t) => getTaskStatusForDate(t, todayStr) === statusTab).length === 0 ? (
              <div className="box-panel rounded-[20px] py-10 px-6 text-center text-[13.5px] text-ink-muted">
                Nothing in {statusTab}
              </div>
            ) : (
              <section className="box-panel rounded-[20px] overflow-hidden">
                {selectedTierTasks
                  .filter((t) => getTaskStatusForDate(t, todayStr) === statusTab)
                  .map((task, idx, arr) => renderUnifiedTaskRow(task, idx, arr))}
              </section>
            )}
          </div>

          <div className="hidden md:grid grid-cols-3 gap-4 items-start">
          {KANBAN_COLUMNS.map((col) => {
            const colTasks = selectedTierTasks.filter(
              (t) => getTaskStatusForDate(t, todayStr) === col.status
            );
            const isDragTarget = dragOverStatus === col.status && draggingTaskId !== null;
            return (
              <div
                key={col.status}
                onDragOver={(e) => handleKanbanDragOver(e, col.status)}
                onDragLeave={() => {
                  if (dragOverStatus === col.status) setDragOverStatus(null);
                }}
                onDrop={(e) => handleKanbanDrop(e, col.status)}
                className={`box-panel rounded-[20px] overflow-hidden flex flex-col min-h-[240px] min-w-0 transition-all ${
                  isDragTarget ? 'ring-2 ring-accent/50' : ''
                }`}
              >
                <div className="px-4 py-3 border-b border-divider flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2 min-w-0">
                    {col.status === 'Done' ? (
                      <CheckCircle2 className="h-4 w-4 shrink-0" style={{ color: 'var(--positive)' }} />
                    ) : col.status === 'In progress' ? (
                      <Clock className="h-4 w-4 shrink-0" style={{ color: 'var(--status-ip-text)' }} />
                    ) : (
                      <Circle className="h-4 w-4 text-ink-muted shrink-0" />
                    )}
                    <h3 className="text-[13.5px] font-semibold text-ink-primary truncate">
                      {col.label}
                    </h3>
                    <span className="tabular-nums text-[12px] text-ink-muted">
                      {colTasks.length}
                    </span>
                  </div>

                  {col.status === 'Not started' && (
                    <button
                      type="button"
                      onClick={() => {
                        playEnter();
                        openTaskDrawer({ mode: 'create', tier: tierFilter });
                      }}
                      className="flex h-7 w-7 items-center justify-center rounded-full bg-surface-icon-btn text-ink-secondary hover:text-ink-primary hover:bg-surface-hover transition-colors shrink-0"
                      title={`Add ${tierFilter} task`}
                    >
                      <Plus className="h-3.5 w-3.5" />
                    </button>
                  )}
                </div>

                <div className="flex-1 p-3 space-y-2.5 overflow-y-auto overflow-x-hidden">
                  {colTasks.length === 0 ? (
                    <div className="h-20 flex items-center justify-center text-ink-muted text-[12.5px]">
                      Empty
                    </div>
                  ) : (
                    colTasks.map((task) => renderKanbanCard(task, colTasks))
                  )}
                </div>
              </div>
            );
          })}
          </div>
        </>
      )}
    </main>
  );
};
