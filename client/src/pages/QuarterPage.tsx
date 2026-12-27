import React, { useState, useEffect, useMemo, useRef } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  Plus,
  CheckSquare,
  Square,
  Clock,
  Circle,
  CheckCircle2,
  Trash2,
  ChevronLeft,
  ChevronRight,
  RotateCcw,
} from 'lucide-react';
import { api } from '../lib/api';
import {
  parsePeriodMeta,
  getBoundedAdjacentPeriods,
  getAdjacentPeriodId,
  comparePeriodIds,
  isTaskExpiredForToday,
  getTaskDaysLeftBadge,
  getTaskStatusForDate,
  getTaskLastDateStr,
  diffCalendarDays,
} from '../lib/calendar';
import { readCache, writeCache, hasCacheKey, cacheKeys } from '../lib/cache';
import { playEnter, playNotification, playFailed, playScroll } from '../lib/sound';
import { useToast } from '../components/ui/ToastProvider';
import { useTheme } from '../components/ui/ThemeProvider';
import { useEcosystem } from '../context/EcosystemContext';
import { useSlidingIndicator } from '../hooks/useSlidingIndicator';
import { PeriodSummaryNotes } from '../components/features/PeriodSummaryNotes';
import { Task, KanbanStatus, TaskTier, PeriodType } from '../types';

const KANBAN_COLUMNS: Array<{ status: KanbanStatus; label: string }> = [
  { status: 'Not started', label: 'Not started' },
  { status: 'In progress', label: 'In progress' },
  { status: 'Done', label: 'Done' },
];

export const QuarterPage: React.FC = () => {
  const {
    todayStr,
    activeQuarterId,
    availablePeriods,
    openTaskDrawer,
    isTaskDrawerOpen,
    workspaceRevision,
    bumpWorkspaceRevision,
    cachedPeriodTasks,
    setCachedPeriodTasks,
  } = useEcosystem();

  const [searchParams, setSearchParams] = useSearchParams();
  const periodIdParam = searchParams.get('period_id');
  const currentPeriodId = periodIdParam || activeQuarterId;
  const isActiveQuarter = currentPeriodId === activeQuarterId;
  const isPastPeriod = comparePeriodIds(currentPeriodId, activeQuarterId) < 0;
  const isFuturePeriod = comparePeriodIds(currentPeriodId, activeQuarterId) > 0;
  const canEditPeriod = !isPastPeriod;

  const periodMeta = useMemo(() => parsePeriodMeta(currentPeriodId), [currentPeriodId]);
  const currentCalendarYear = useMemo(() => new Date().getFullYear(), []);
  const currentPeriodType: PeriodType = periodMeta.type;

  const { prevPeriodId } = useMemo(
    () => getBoundedAdjacentPeriods(currentPeriodId, availablePeriods),
    [currentPeriodId, availablePeriods]
  );
  // Always allow navigating forward into upcoming quarters/surplus periods for preplanning
  const nextPeriodId = useMemo(() => getAdjacentPeriodId(currentPeriodId, 1), [currentPeriodId]);
  const hasPrev = Boolean(prevPeriodId);
  const hasNext = Boolean(nextPeriodId);

  const todayDayNum = useMemo(() => {
    try {
      const parts = (todayStr || '').split('-').map(Number);
      if (parts.length === 3) {
        const [y, m, d] = parts;
        if (y === periodMeta.year && m === periodMeta.month) {
          if (d >= periodMeta.startDay && d <= periodMeta.endDay) {
            return d - periodMeta.startDay + 1;
          }
        }
      }
    } catch {
      // fallback
    }
    return null;
  }, [todayStr, periodMeta]);

  const { push: toast } = useToast();
  const { isDark } = useTheme();
  const periodCacheRef = useRef<Record<string, Task[]>>({});
  const lastRevisionRef = useRef<number>(workspaceRevision);
  const lastPeriodRef = useRef<string>(currentPeriodId);
  const hasUserSelectedDayRef = useRef<boolean>(false);

  const [tasks, setTasks] = useState<Task[]>(() => {
    const disk = readCache<Task[]>(cacheKeys.periodTasks(currentPeriodId));
    if (disk) return disk;
    return isActiveQuarter ? cachedPeriodTasks || [] : [];
  });
  const [selectedDayFilter, setSelectedDayFilter] = useState<number | 'ALL'>('ALL');
  const [draggingTaskId, setDraggingTaskId] = useState<string | null>(null);
  const [dragOverStatus, setDragOverStatus] = useState<KanbanStatus | null>(null);
  const [dragOverTaskId, setDragOverTaskId] = useState<string | null>(null);
  const [dragOverPosition, setDragOverPosition] = useState<'before' | 'after' | null>(null);

  const dayColors = useMemo(() => {
    const defaultPillHex = isDark ? '#F5F5F4' : '#1C1917';
    const map: Record<string, string> = { ALL: defaultPillHex };
    for (const d of periodMeta.days) {
      map[String(d.dayNum)] = todayDayNum === d.dayNum ? '#FF5252' : defaultPillHex;
    }
    return map;
  }, [periodMeta.days, todayDayNum, isDark]);

  const {
    containerRef: dayFilterContainerRef,
    setItemRef: setDayFilterItemRef,
    pillStyle: dayPillStyle,
    activeDisplayKey: dayDisplayKey,
    getItemTextStyle: getDayTextStyle,
  } = useSlidingIndicator(String(selectedDayFilter), {
    deps: [periodMeta.days.length, currentPeriodId],
    itemColors: dayColors,
    onSelect: (key) => {
      playScroll();
      handleSelectDayFilter(key === 'ALL' ? 'ALL' : Number(key));
    },
  });

  const handleSelectDayFilter = (val: number | 'ALL') => {
    hasUserSelectedDayRef.current = true;
    setSelectedDayFilter(val);
  };

  const handleNavigateQuarter = (delta: -1 | 1) => {
    const targetId = delta === -1 ? prevPeriodId : nextPeriodId;
    if (!targetId) return;
    playScroll();
    hasUserSelectedDayRef.current = false;
    setSearchParams(targetId === activeQuarterId ? {} : { period_id: targetId });
  };

  const handleJumpToCurrentQuarter = () => {
    playScroll();
    hasUserSelectedDayRef.current = false;
    setSelectedDayFilter('ALL');
    setSearchParams({});
  };

  // Default to All Days on quarter switch / initial load,
  // while preserving deliberate user day switches within the current quarter.
  useEffect(() => {
    if (lastPeriodRef.current !== currentPeriodId) {
      lastPeriodRef.current = currentPeriodId;
      hasUserSelectedDayRef.current = false;
      setSelectedDayFilter('ALL');
      return;
    }

    if (!hasUserSelectedDayRef.current) {
      setSelectedDayFilter('ALL');
    }
  }, [currentPeriodId]);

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
        const dayOptions: (number | 'ALL')[] = ['ALL', ...periodMeta.days.map((d) => d.dayNum)];
        const currentIdx = dayOptions.indexOf(selectedDayFilter);
        const nextIdx =
          e.key === 'ArrowRight'
            ? currentIdx === -1
              ? 0
              : (currentIdx + 1) % dayOptions.length
            : currentIdx === -1
            ? dayOptions.length - 1
            : (currentIdx - 1 + dayOptions.length) % dayOptions.length;
        playScroll();
        handleSelectDayFilter(dayOptions[nextIdx]);
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [selectedDayFilter, periodMeta.days, isTaskDrawerOpen]);

  const loadPeriodTasks = async (isCancelled?: () => boolean) => {
    try {
      const data = await api.getPeriodTasks(currentPeriodId);
      if (isCancelled?.()) return;
      const fetched = data || [];
      periodCacheRef.current[currentPeriodId] = fetched;
      writeCache(cacheKeys.periodTasks(currentPeriodId), fetched);
      setTasks(fetched);
      if (isActiveQuarter) {
        setCachedPeriodTasks(fetched);
      }
    } catch (err) {
      if (!isCancelled?.()) {
        console.debug('Failed to load period tasks', err);
      }
    }
  };

  useEffect(() => {
    let cancelled = false;

    if (lastRevisionRef.current !== workspaceRevision) {
      periodCacheRef.current = {};
      lastRevisionRef.current = workspaceRevision;
    }

    const diskCached = hasCacheKey(cacheKeys.periodTasks(currentPeriodId))
      ? readCache<Task[]>(cacheKeys.periodTasks(currentPeriodId))
      : null;

    const cachedForPeriod =
      periodCacheRef.current[currentPeriodId] ??
      diskCached ??
      (isActiveQuarter && hasCacheKey(cacheKeys.periodTasks(activeQuarterId))
        ? cachedPeriodTasks
        : null);

    if (cachedForPeriod !== null) {
      setTasks(cachedForPeriod);
    }
    loadPeriodTasks(() => cancelled);

    return () => {
      cancelled = true;
    };
  }, [currentPeriodId, workspaceRevision, isActiveQuarter]);

  const clearDragState = () => {
    setDraggingTaskId(null);
    setDragOverStatus(null);
    setDragOverTaskId(null);
    setDragOverPosition(null);
  };

  const handleDragStart = (e: React.DragEvent, taskId: string) => {
    if (!canEditPeriod) {
      e.preventDefault();
      return;
    }
    e.dataTransfer.setData('text/plain', taskId);
    e.dataTransfer.effectAllowed = 'move';
    setDraggingTaskId(taskId);
  };

  const handleCardDragOver = (e: React.DragEvent, targetTask: Task) => {
    if (!canEditPeriod) return;
    const draggedId = draggingTaskId;
    if (!draggedId || draggedId === targetTask.task_id) {
      if (dragOverTaskId) {
        setDragOverTaskId(null);
        setDragOverPosition(null);
      }
      return;
    }
    const draggedTask = tasks.find((t) => t.task_id === draggedId);
    if (
      !draggedTask ||
      getTaskStatusForDate(draggedTask, statusDateStr) !==
        getTaskStatusForDate(targetTask, statusDateStr)
    ) {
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

  const handleCardDrop = async (
    e: React.DragEvent,
    targetTask: Task,
    colTasks: Task[]
  ) => {
    if (!canEditPeriod) return;
    const draggedId = e.dataTransfer.getData('text/plain') || draggingTaskId;
    const pos: 'before' | 'after' =
      dragOverTaskId === targetTask.task_id && dragOverPosition
        ? dragOverPosition
        : 'after';
    clearDragState();

    if (!draggedId || draggedId === targetTask.task_id) return;
    const draggedTask = tasks.find((t) => t.task_id === draggedId);
    if (!draggedTask) return;

    if (
      getTaskStatusForDate(draggedTask, statusDateStr) !==
      getTaskStatusForDate(targetTask, statusDateStr)
    ) {
      await handleDrop(e, getTaskStatusForDate(targetTask, statusDateStr));
      return;
    }

    e.preventDefault();
    e.stopPropagation();

    const withoutDragged = colTasks.filter((t) => t.task_id !== draggedId);
    const targetIdx = withoutDragged.findIndex((t) => t.task_id === targetTask.task_id);
    if (targetIdx === -1) return;
    const insertIdx = pos === 'before' ? targetIdx : targetIdx + 1;
    withoutDragged.splice(insertIdx, 0, draggedTask);

    const orderedIds = withoutDragged.map((t) => t.task_id);
    const indexMap = new Map(orderedIds.map((id, idx) => [id, idx]));
    const applyOrder = (list: Task[]) =>
      list.map((t) =>
        indexMap.has(t.task_id) ? { ...t, order_index: indexMap.get(t.task_id)! } : t
      );

    playScroll();
    setTasks(applyOrder);
    if (periodCacheRef.current[currentPeriodId]) {
      const nextList = applyOrder(periodCacheRef.current[currentPeriodId]);
      periodCacheRef.current[currentPeriodId] = nextList;
      writeCache(cacheKeys.periodTasks(currentPeriodId), nextList);
    }
    if (isActiveQuarter) {
      setCachedPeriodTasks(applyOrder);
    }

    try {
      await api.reorderTasks(orderedIds);
    } catch {
      playFailed();
      toast('error', 'Failed to save task order.');
      loadPeriodTasks();
    }
  };

  const handleDragOver = (e: React.DragEvent, status: KanbanStatus) => {
    if (!canEditPeriod) return;
    const draggedTask = draggingTaskId ? tasks.find((t) => t.task_id === draggingTaskId) : null;
    if (draggedTask && getTaskStatusForDate(draggedTask, statusDateStr) === 'Done' && status !== 'Done') return;
    e.preventDefault();
    e.dataTransfer.dropEffect = 'move';
    if (dragOverStatus !== status) setDragOverStatus(status);
  };

  const handleDrop = async (e: React.DragEvent, targetStatus: KanbanStatus) => {
    if (!canEditPeriod) return;
    e.preventDefault();
    const taskId = e.dataTransfer.getData('text/plain') || draggingTaskId;
    clearDragState();

    if (!taskId) return;
    const task = tasks.find((t) => t.task_id === taskId);
    const curStatus = task ? getTaskStatusForDate(task, statusDateStr) : null;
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

    playScroll();
    const updateStatus = (list: Task[]) =>
      list.map((t) =>
        t.task_id !== taskId
          ? t
          : isRoutine
          ? { ...t, daily_statuses: { ...(t.daily_statuses || {}), [statusDateStr]: targetStatus } }
          : { ...t, status: targetStatus }
      );

    setTasks(updateStatus);
    if (periodCacheRef.current[currentPeriodId]) {
      const nextList = updateStatus(periodCacheRef.current[currentPeriodId]);
      periodCacheRef.current[currentPeriodId] = nextList;
      writeCache(cacheKeys.periodTasks(currentPeriodId), nextList);
    }
    if (isActiveQuarter) {
      setCachedPeriodTasks(updateStatus);
    }

    try {
      await api.updateTaskStatus(taskId, targetStatus, statusDateStr);
      playNotification();
      bumpWorkspaceRevision();
    } catch (err: any) {
      playFailed();
      toast('error', err?.message || 'Failed to update task column.');
      loadPeriodTasks();
    }
  };

  const handleToggleSubtask = async (
    taskId: string,
    subtaskId: string,
    currentVal: boolean,
    e: React.MouseEvent
  ) => {
    e.stopPropagation();
    if (!canEditPeriod) return;
    const parentTask = tasks.find((t) => t.task_id === taskId);
    if (parentTask?.status === 'Done') return;
    playScroll();
    try {
      const updated = await api.toggleSubtask(taskId, subtaskId, !currentVal);
      const replaceTask = (list: Task[]) => list.map((t) => (t.task_id === taskId ? updated : t));
      setTasks(replaceTask);
      if (periodCacheRef.current[currentPeriodId]) {
        const nextList = replaceTask(periodCacheRef.current[currentPeriodId]);
        periodCacheRef.current[currentPeriodId] = nextList;
        writeCache(cacheKeys.periodTasks(currentPeriodId), nextList);
      }
      if (isActiveQuarter) {
        setCachedPeriodTasks(replaceTask);
      }
      playNotification();
      bumpWorkspaceRevision();
    } catch {
      playFailed();
      toast('error', 'Failed to update subtask.');
    }
  };

  const handleDeleteTask = async (taskId: string, taskTitle: string, e: React.MouseEvent) => {
    e.stopPropagation();
    if (!canEditPeriod) return;
    try {
      await api.deleteTask(taskId);
      const removeTask = (list: Task[]) => list.filter((t) => t.task_id !== taskId);
      setTasks(removeTask);
      if (periodCacheRef.current[currentPeriodId]) {
        const nextList = removeTask(periodCacheRef.current[currentPeriodId]);
        periodCacheRef.current[currentPeriodId] = nextList;
        writeCache(cacheKeys.periodTasks(currentPeriodId), nextList);
      }
      if (isActiveQuarter) {
        setCachedPeriodTasks(removeTask);
      }
      playNotification();
      toast('info', `Deleted "${taskTitle}"`);
      bumpWorkspaceRevision();
    } catch {
      playFailed();
      toast('error', 'Failed to delete task.');
    }
  };

  const filteredTasks = useMemo(() => {
    if (selectedDayFilter === 'ALL') return tasks;

    const dayNum = Number(selectedDayFilter);
    return tasks.filter((t) => {
      if (t.scheduled_days && t.scheduled_days.length > 0) {
        return t.scheduled_days.includes(dayNum);
      }
      if (t.start_day !== undefined && t.end_day !== undefined) {
        if (dayNum >= t.start_day && dayNum <= t.end_day) return true;
      }
      if (t.subtasks && t.subtasks.length > 0) {
        return t.subtasks.some((st) => {
          if (st.selected_days && st.selected_days.length > 0) {
            return st.selected_days.includes(dayNum);
          }
          if (st.start_day !== undefined && st.end_day !== undefined) {
            return dayNum >= st.start_day && dayNum <= st.end_day;
          }
          return false;
        });
      }
      return false;
    });
  }, [tasks, selectedDayFilter]);

  const statusDateStr = useMemo(() => {
    if (selectedDayFilter === 'ALL') return todayStr;
    const dayNum = Number(selectedDayFilter);
    const calDay = periodMeta.startDay + dayNum - 1;
    const mm = String(periodMeta.month).padStart(2, '0');
    const dd = String(calDay).padStart(2, '0');
    return `${periodMeta.year}-${mm}-${dd}`;
  }, [selectedDayFilter, periodMeta, todayStr]);

  const notStartedCount = useMemo(
    () => tasks.filter((t) => getTaskStatusForDate(t, statusDateStr) === 'Not started').length,
    [tasks, statusDateStr]
  );
  const inProgressCount = useMemo(
    () => tasks.filter((t) => getTaskStatusForDate(t, statusDateStr) === 'In progress').length,
    [tasks, statusDateStr]
  );
  const completedCount = useMemo(
    () => tasks.filter((t) => getTaskStatusForDate(t, statusDateStr) === 'Done').length,
    [tasks, statusDateStr]
  );

  const progressPercent = useMemo(() => {
    if (tasks.length === 0) return 0;
    return Math.round((completedCount / tasks.length) * 100);
  }, [tasks, completedCount]);

  const activeDateDisplay = useMemo(() => {
    const yearSuffix = periodMeta.year !== currentCalendarYear ? `, ${periodMeta.year}` : '';
    if (selectedDayFilter === 'ALL') {
      return `${periodMeta.dateRange}${yearSuffix}`;
    }
    const dayNum = Number(selectedDayFilter);
    const targetDay = periodMeta.startDay + dayNum - 1;
    return `${periodMeta.monthStr} ${targetDay}${yearSuffix}`;
  }, [selectedDayFilter, periodMeta, currentCalendarYear]);

  const getTierBadge = (tier?: TaskTier | string) => {
    const norm = (tier || '').toLowerCase();
    if (norm.includes('must')) {
      return (
        <span
          className="inline-flex items-center gap-1 text-[11px] font-medium px-2 py-0.5 rounded-[6px] shrink-0"
          style={{ backgroundColor: 'rgba(220, 38, 38, 0.11)', color: 'var(--tier-must-active)' }}
        >
          <span className="h-1.5 w-1.5 rounded-full shrink-0" style={{ backgroundColor: 'var(--tier-must)' }} />
          <span>Must</span>
        </span>
      );
    }
    if (norm.includes('should')) {
      return (
        <span
          className="inline-flex items-center gap-1 text-[11px] font-medium px-2 py-0.5 rounded-[6px] shrink-0"
          style={{ backgroundColor: 'rgba(249, 115, 22, 0.13)', color: 'var(--tier-should-active)' }}
        >
          <span className="h-1.5 w-1.5 rounded-full shrink-0" style={{ backgroundColor: 'var(--tier-should)' }} />
          <span>Should</span>
        </span>
      );
    }
    return (
      <span
        className="inline-flex items-center gap-1 text-[11px] font-medium px-2 py-0.5 rounded-[6px] shrink-0"
        style={{ backgroundColor: 'rgba(147, 51, 234, 0.12)', color: 'var(--tier-routine)' }}
      >
        <span className="h-1.5 w-1.5 rounded-full shrink-0" style={{ backgroundColor: 'var(--tier-routine)' }} />
        <span>Routine</span>
      </span>
    );
  };

  const getTaskDaysBadge = (task: Task) => {
    const info = getTaskDaysLeftBadge(task, todayStr);
    if (!info) return null;

    const toneClass =
      info.tone === 'overdue' || info.tone === 'urgent'
        ? 'bg-accent-soft text-accent-text dark:text-accent'
        : 'bg-surface-icon-btn text-ink-muted';

    return (
      <span
        className={`text-[11px] tabular-nums font-medium px-2 py-0.5 rounded-full shrink-0 whitespace-nowrap ${toneClass}`}
      >
        {info.label}
      </span>
    );
  };

  return (
    <main className="mx-auto w-full max-w-6xl px-4 sm:px-6 py-6 sm:py-8 space-y-5">
      {/* Page Header Row */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-3">
        <div>
          <div className="flex items-center gap-2 flex-wrap">
            <div className="box-panel inline-flex items-center rounded-full overflow-hidden p-0.5">
              <button
                type="button"
                disabled={!hasPrev}
                onClick={() => handleNavigateQuarter(-1)}
                aria-label="Previous quarter"
                className="focus-ring h-8 w-8 rounded-full flex items-center justify-center text-ink-secondary hover:bg-surface-hover disabled:opacity-30 disabled:cursor-not-allowed transition-colors"
              >
                <ChevronLeft className="h-4 w-4" />
              </button>

              <span className="h-8 inline-flex items-center px-3 text-[12.5px] font-medium tabular-nums text-ink-primary select-none">
                {activeDateDisplay}
              </span>

              <button
                type="button"
                disabled={!hasNext}
                onClick={() => handleNavigateQuarter(1)}
                aria-label="Next quarter"
                className="focus-ring h-8 w-8 rounded-full flex items-center justify-center text-ink-secondary hover:bg-surface-hover disabled:opacity-30 disabled:cursor-not-allowed transition-colors"
              >
                <ChevronRight className="h-4 w-4" />
              </button>
            </div>

            {isFuturePeriod && (
              <span
                className="h-8 inline-flex items-center text-[11.5px] font-medium px-3 rounded-full select-none"
                style={{ backgroundColor: 'rgba(29, 78, 216, 0.10)', color: 'var(--tier-routine)' }}
              >
                Upcoming
              </span>
            )}

            {!isActiveQuarter && (
              <button
                type="button"
                onClick={handleJumpToCurrentQuarter}
                className="focus-ring btn-secondary h-8 px-3"
              >
                <RotateCcw className="h-3.5 w-3.5" />
                <span>Current</span>
              </button>
            )}
          </div>

          <h1 className="font-display text-[28px] sm:text-[32px] font-semibold tracking-[-0.025em] text-ink-primary mt-2.5">
            {periodMeta.label} Kanban
          </h1>
        </div>

        {canEditPeriod && (
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={() => {
                playEnter();
                openTaskDrawer({
                  period_id: currentPeriodId,
                  period_type: currentPeriodType,
                  scheduled_days:
                    selectedDayFilter !== 'ALL' ? [Number(selectedDayFilter)] : undefined,
                  mode: 'create',
                });
              }}
              className="focus-ring btn-primary"
            >
              <Plus className="h-4 w-4" />
              <span>New task</span>
            </button>
          </div>
        )}
      </div>

      {/* Unified Soft-Shadow Summary Strip */}
      <div className="box-panel rounded-[20px] grid grid-cols-2 lg:grid-cols-4 divide-y lg:divide-y-0 lg:divide-x divide-divider overflow-hidden">
        <div className="p-4 flex flex-col justify-between gap-2">
          <div className="flex items-center justify-between text-[11.5px] font-medium text-ink-muted">
            <span>Progress</span>
            <span className="tabular-nums font-semibold text-ink-primary">
              {progressPercent}%
            </span>
          </div>
          <div className="space-y-2">
            <div className="text-2xl font-semibold tracking-tight tabular-nums text-ink-primary">
              {completedCount}
              <span className="text-sm font-medium text-ink-muted">
                {' '}
                / {tasks.length}
              </span>
            </div>
            <div className="h-1.5 w-full bg-divider rounded-full overflow-hidden">
              <div
                className="h-full bg-accent rounded-full transition-all duration-300 ease-out"
                style={{ width: `${progressPercent}%` }}
              />
            </div>
          </div>
        </div>

        <div className="p-4 flex flex-col justify-between gap-2">
          <div className="flex items-center justify-between text-[11.5px] font-medium text-ink-muted">
            <span>Not started</span>
            <span className="h-2 w-2 rounded-full bg-ink-muted/60" />
          </div>
          <div>
            <div className="text-2xl font-semibold tracking-tight tabular-nums text-ink-primary">
              {notStartedCount}
            </div>
            <p className="text-[12px] text-ink-muted mt-0.5">Queued</p>
          </div>
        </div>

        <div className="p-4 flex flex-col justify-between gap-2">
          <div className="flex items-center justify-between text-[11.5px] font-medium text-ink-muted">
            <span>In progress</span>
            <span className="h-2.5 w-2.5 rounded-full" style={{ backgroundColor: 'var(--status-ip-dot)' }} />
          </div>
          <div>
            <div className="text-2xl font-semibold tracking-tight tabular-nums text-ink-primary">
              {inProgressCount}
            </div>
            <p className="text-[12px] text-ink-muted mt-0.5">Active</p>
          </div>
        </div>

        <div className="p-4 flex flex-col justify-between gap-2">
          <div className="flex items-center justify-between text-[11.5px] font-medium text-ink-muted">
            <span>Done</span>
            <span className="h-2.5 w-2.5 rounded-full" style={{ backgroundColor: 'var(--positive)' }} />
          </div>
          <div>
            <div className="text-2xl font-semibold tracking-tight tabular-nums text-ink-primary">
              {completedCount}
            </div>
            <p className="text-[12px] text-ink-muted mt-0.5">Completed</p>
          </div>
        </div>
      </div>

      {/* Sliding Day Filter Strip */}
      <div className="flex items-center justify-between gap-2 overflow-x-auto pb-0.5">
        <div
          ref={dayFilterContainerRef}
          className="box-well relative inline-flex items-center gap-0.5 p-1 rounded-full"
        >
          <div
            className="absolute top-0 left-0 rounded-full pointer-events-none"
            style={dayPillStyle}
            aria-hidden="true"
          />

          <button
            type="button"
            ref={setDayFilterItemRef('ALL')}
            style={getDayTextStyle('ALL', isDark ? '#121211' : '#FFFFFF', isDark ? '#F4F3EF' : '#171715')}
            onClick={() => {
              playScroll();
              handleSelectDayFilter('ALL');
            }}
            className="relative z-10 h-8 px-3.5 rounded-full text-[13px] font-medium transition-colors duration-300 ease-out select-none"
          >
            All days
          </button>

          {periodMeta.days.map((d) => {
            const key = String(d.dayNum);
            const isSelected = dayDisplayKey === key;
            const isToday = todayDayNum === d.dayNum;
            const activeHex = isToday ? '#FFFFFF' : isDark ? '#121211' : '#FFFFFF';
            return (
              <button
                key={d.dayNum}
                type="button"
                ref={setDayFilterItemRef(key)}
                style={getDayTextStyle(key, activeHex, isDark ? '#F4F3EF' : '#171715')}
                onClick={() => {
                  playScroll();
                  handleSelectDayFilter(d.dayNum);
                }}
                className="relative z-10 h-8 px-3 rounded-full text-[13px] font-medium tabular-nums transition-colors duration-300 ease-out select-none"
              >
                {d.dateLabel}
                {isToday && !isSelected && (
                  <span
                    className="absolute top-1.5 right-1.5 w-1.5 h-1.5 rounded-full bg-accent pointer-events-none"
                    title="Today"
                    aria-label="Today"
                  />
                )}
              </button>
            );
          })}
        </div>
      </div>

      {/* Kanban Board Columns — soft-shadow 20px columns with flat borderless inner cards */}
      <div className="grid grid-cols-1 md:grid-cols-3 gap-4 items-start pt-0.5">
          {KANBAN_COLUMNS.map((col) => {
            const colTasks = filteredTasks
              .filter((t) => getTaskStatusForDate(t, statusDateStr) === col.status)
              .sort((a, b) => {
                const aRoutine = (a.tier || '').toLowerCase().includes('routine');
                const bRoutine = (b.tier || '').toLowerCase().includes('routine');
                const aLast = aRoutine ? null : getTaskLastDateStr(a);
                const bLast = bRoutine ? null : getTaskLastDateStr(b);
                const aUrg = aRoutine ? Number.MAX_SAFE_INTEGER : aLast ? diffCalendarDays(todayStr, aLast) : Number.MAX_SAFE_INTEGER - 1;
                const bUrg = bRoutine ? Number.MAX_SAFE_INTEGER : bLast ? diffCalendarDays(todayStr, bLast) : Number.MAX_SAFE_INTEGER - 1;
                if (aUrg !== bUrg) return aUrg - bUrg;
                const orderDiff = (a.order_index ?? 0) - (b.order_index ?? 0);
                if (orderDiff !== 0) return orderDiff;
                const createdDiff = (a.created_at || '').localeCompare(b.created_at || '');
                if (createdDiff !== 0) return createdDiff;
                return (a.title || '').localeCompare(b.title || '');
              });
            const isDragTarget =
              canEditPeriod && dragOverStatus === col.status && draggingTaskId !== null;
            return (
              <div
                key={col.status}
                onDragOver={(e) => handleDragOver(e, col.status)}
                onDragLeave={() => {
                  if (dragOverStatus === col.status) setDragOverStatus(null);
                }}
                onDrop={(e) => handleDrop(e, col.status)}
                className={`box-panel rounded-[20px] overflow-hidden flex flex-col min-h-[260px] min-w-0 transition-all ${
                  isDragTarget ? 'ring-2 ring-accent/50' : ''
                }`}
              >
                <div className="px-4 py-3 border-b border-divider flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2 min-w-0">
                    {col.status === 'Done' ? (
                      <CheckCircle2 className="h-4 w-4 shrink-0" style={{ color: 'var(--positive)' }} />
                    ) : col.status === 'In progress' ? (
                      <Clock className="h-4 w-4 shrink-0" style={{ color: 'var(--status-ip-dot)' }} />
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
                </div>

                <div className="flex-1 p-3 space-y-2.5 overflow-y-auto overflow-x-hidden">
                  {colTasks.length === 0 ? (
                    <div className="h-24 flex items-center justify-center text-ink-muted text-[12.5px]">
                      Empty
                    </div>
                  ) : (
                    colTasks.map((task) => {
                      const isDone = getTaskStatusForDate(task, statusDateStr) === 'Done';
                      const subtasks = task.subtasks || [];
                      const doneSubtasks = subtasks.filter((s) => s.is_completed).length;

                      const isDragging = draggingTaskId === task.task_id;
                      const dropPos = dragOverTaskId === task.task_id ? dragOverPosition : null;

                      return (
                        <div
                          key={task.task_id}
                          draggable={canEditPeriod}
                          onDragStart={(e) => handleDragStart(e, task.task_id)}
                          onDragOver={(e) => handleCardDragOver(e, task)}
                          onDrop={(e) => handleCardDrop(e, task, colTasks)}
                          onDragEnd={clearDragState}
                          onClick={() =>
                            openTaskDrawer({
                              task,
                              mode: 'edit',
                              readOnly: isPastPeriod,
                            })
                          }
                          className={`relative box-well rounded-[14px] p-3.5 transition-colors cursor-pointer group select-none hover:bg-surface-hover ${
                            isDone ? 'opacity-60' : ''
                          } ${isDragging ? 'opacity-40' : ''}`}
                        >
                          {dropPos === 'before' && (
                            <div className="absolute -top-[5px] left-2 right-2 h-0.5 rounded-full bg-accent pointer-events-none" />
                          )}
                          {dropPos === 'after' && (
                            <div className="absolute -bottom-[5px] left-2 right-2 h-0.5 rounded-full bg-accent pointer-events-none" />
                          )}
                          <div className="space-y-2">
                            <div className="flex items-start justify-between gap-2">
                              <h4
                                className={`text-[13.5px] font-medium leading-snug break-words min-w-0 flex-1 ${
                                  isDone
                                    ? 'line-through text-ink-primary'
                                    : 'text-ink-primary'
                                }`}
                              >
                                {task.title}
                              </h4>
                              {canEditPeriod && (
                                <button
                                  type="button"
                                  onClick={(e) => handleDeleteTask(task.task_id, task.title, e)}
                                  title="Delete task"
                                  className="h-6 w-6 flex items-center justify-center rounded-full text-ink-muted hover:text-accent-text hover:bg-accent-soft opacity-0 group-hover:opacity-100 transition-opacity shrink-0"
                                >
                                  <Trash2 className="h-3.5 w-3.5" />
                                </button>
                              )}
                            </div>

                            <div className="flex items-center gap-1.5 flex-wrap">
                              {getTierBadge(task.tier)}
                              {getTaskDaysBadge(task)}
                              {getTaskStatusForDate(task, statusDateStr) !== 'Done' &&
                                !(task.tier || '').toLowerCase().includes('routine') &&
                                isTaskExpiredForToday(task, todayStr) && (
                                <span className="text-[11px] font-medium px-2 py-0.5 rounded-[6px] bg-accent-soft text-accent-text dark:text-accent">
                                  Expired
                                </span>
                              )}
                            </div>

                            {task.description && (
                              <p className="text-[12px] text-ink-secondary line-clamp-2 leading-relaxed">
                                {task.description}
                              </p>
                            )}

                            {subtasks.length > 0 && (
                              <div className="pt-2 mt-2 border-t border-divider space-y-1">
                                <div className="flex items-center justify-between text-[11px] text-ink-muted tabular-nums pb-0.5">
                                  <span>Subtasks</span>
                                  <span>
                                    {doneSubtasks}/{subtasks.length}
                                  </span>
                                </div>
                                {subtasks.slice(0, 3).map((st) => (
                                  <div
                                    key={st.subtask_id}
                                    onClick={(e) => {
                                      if (!canEditPeriod) return;
                                      handleToggleSubtask(
                                        task.task_id,
                                        st.subtask_id,
                                        st.is_completed,
                                        e
                                      );
                                    }}
                                    className={`flex items-center justify-between px-1.5 py-1 rounded-[8px] text-[12px] select-none gap-2 min-w-0 ${
                                      canEditPeriod
                                        ? 'hover:bg-surface-active/60 transition-colors'
                                        : ''
                                    }`}
                                  >
                                    <div className="flex items-center gap-2 min-w-0 flex-1">
                                      {st.is_completed ? (
                                        <CheckSquare className="h-3.5 w-3.5 shrink-0" style={{ color: 'var(--positive)' }} />
                                      ) : (
                                        <Square className="h-3.5 w-3.5 text-ink-muted shrink-0" />
                                      )}
                                      <span
                                        className={`truncate ${
                                          st.is_completed
                                            ? 'line-through text-ink-muted'
                                            : 'text-ink-secondary'
                                        }`}
                                      >
                                        {st.title}
                                      </span>
                                    </div>
                                    {(st.start_day !== undefined || st.end_day !== undefined) && (
                                      <span className="tabular-nums text-[11px] text-ink-muted shrink-0">
                                        D{st.start_day ?? 1}–{st.end_day ?? 7}
                                      </span>
                                    )}
                                  </div>
                                ))}
                                {subtasks.length > 3 && (
                                  <span className="text-[11px] text-ink-muted pl-1.5 block">
                                    +{subtasks.length - 3} more
                                  </span>
                                )}
                              </div>
                            )}
                          </div>
                        </div>
                      );
                    })
                  )}
                </div>
              </div>
            );
          })}
      </div>

      <PeriodSummaryNotes periodId={currentPeriodId} isActivePeriod={isActiveQuarter} />
    </main>
  );
};
