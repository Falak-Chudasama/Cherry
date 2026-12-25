import React, { useState, useEffect } from 'react';
import {
  X,
  Plus,
  Trash2,
  Loader2,
  CheckSquare,
  Square,
  Calendar,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronUp,
  Flame,
  Clock,
  Repeat,
  CircleDot,
  Play,
  CheckCircle2,
} from 'lucide-react';
import { useEcosystem } from '../../context/EcosystemContext';
import { api } from '../../lib/api';
import { useToast } from '../ui/ToastProvider';
import { useTheme } from '../ui/ThemeProvider';
import { playEnter, playBack, playNotification, playFailed, playScroll } from '../../lib/sound';
import {
  parsePeriodMeta,
  getAdjacentPeriodId,
  comparePeriodIds,
  isTaskExpiredForToday,
} from '../../lib/calendar';
import { useSlidingIndicator } from '../../hooks/useSlidingIndicator';
import { KanbanStatus, PeriodType, TaskTier } from '../../types';

interface SubtaskItem {
  id?: string;
  subtask_id?: string;
  title: string;
  start_day: number;
  end_day: number;
  selected_days?: number[];
  is_completed?: boolean;
}

interface TierOption {
  id: TaskTier;
  label: string;
  icon: React.ComponentType<{ className?: string; style?: React.CSSProperties }>;
}

const TIER_OPTIONS: TierOption[] = [
  { id: 'Routine', label: 'Routine', icon: Repeat },
  { id: 'Must Do', label: 'Must Do', icon: Flame },
  { id: 'Should Do', label: 'Should Do', icon: Clock },
];

interface StatusOption {
  id: KanbanStatus;
  label: string;
  icon: React.ComponentType<{ className?: string }>;
}

const STATUS_OPTIONS: StatusOption[] = [
  { id: 'Not started', label: 'Not started', icon: CircleDot },
  { id: 'In progress', label: 'In progress', icon: Play },
  { id: 'Done', label: 'Done', icon: CheckCircle2 },
];

export const TaskDrawer: React.FC = () => {
  const {
    isTaskDrawerOpen,
    taskDrawerData,
    closeTaskDrawer,
    activeQuarterId,
    todayStr,
    bumpWorkspaceRevision,
  } = useEcosystem();

  const { push: toast } = useToast();
  const { isDark } = useTheme();

  const mode = taskDrawerData?.mode || (taskDrawerData?.task?.task_id ? 'edit' : 'create');
  const existingTask = taskDrawerData?.task;

  const computeDayInPeriod = (dateStr: string): number => {
    try {
      const parts = dateStr.split('-').map(Number);
      const day = parts.length === 3 ? parts[2] : new Date(dateStr).getDate();
      if (day <= 7) return day;
      if (day <= 14) return day - 7;
      if (day <= 21) return day - 14;
      if (day <= 28) return day - 21;
      return day - 28;
    } catch {
      return 1;
    }
  };

  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [tier, setTier] = useState<TaskTier>('Must Do');
  const [status, setStatus] = useState<KanbanStatus>('Not started');
  const [periodId, setPeriodId] = useState('');
  const [periodType, setPeriodType] = useState<PeriodType>('Q4');
  const [taskDays, setTaskDays] = useState<number[]>([1]);
  const [taskAnchorDay, setTaskAnchorDay] = useState<number | null>(null);
  const [subtasks, setSubtasks] = useState<SubtaskItem[]>([]);

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [showDeleteConfirm, setShowDeleteConfirm] = useState(false);
  const [activeDayPickerIdx, setActiveDayPickerIdx] = useState<number | null>(null);
  const [subtaskAnchorDay, setSubtaskAnchorDay] = useState<number | null>(null);

  const [shouldRender, setShouldRender] = useState(false);
  const [isVisible, setIsVisible] = useState(false);

  const effectivePeriodId =
    periodId ||
    existingTask?.period_id ||
    existingTask?.quarter_id ||
    taskDrawerData?.period_id ||
    activeQuarterId;
  const isCompletedLocked = Boolean(mode === 'edit' && existingTask?.status === 'Done');
  const isPastEffectivePeriod = comparePeriodIds(effectivePeriodId, activeQuarterId) < 0;
  const isReadOnly = Boolean(taskDrawerData?.readOnly || isPastEffectivePeriod);
  const canStepPrevPeriod = comparePeriodIds(effectivePeriodId, activeQuarterId) > 0;

  const {
    containerRef: tierContainerRef,
    setItemRef: setTierItemRef,
    pillStyle: tierPillStyle,
    activeDisplayKey: tierDisplayKey,
    getItemTextStyle: getTierTextStyle,
  } = useSlidingIndicator(tier, {
    deps: [isVisible, shouldRender],
    enabled: shouldRender,
    disabled: isReadOnly,
    itemColors: {
      Routine: '#9333EA',
      'Must Do': '#F43F5E',
      'Should Do': '#F97316',
    },
    onSelect: (key) => {
      playScroll();
      setTier(key as TaskTier);
    },
  });

  const {
    containerRef: statusContainerRef,
    setItemRef: setStatusItemRef,
    pillStyle: statusPillStyle,
    activeDisplayKey: statusDisplayKey,
    getItemTextStyle: getStatusTextStyle,
  } = useSlidingIndicator(status, {
    deps: [isVisible, shouldRender],
    enabled: shouldRender,
    disabled: isReadOnly || isCompletedLocked,
    itemColors: {
      'Not started': isDark ? '#F5F5F4' : '#1C1917',
      'In progress': '#0284C7',
      Done: '#059669',
    },
    onSelect: (key) => {
      playScroll();
      setStatus(key as KanbanStatus);
    },
  });

  const isExpiredTask = Boolean(
    mode === 'edit' &&
      existingTask &&
      existingTask.status !== 'Done' &&
      isTaskExpiredForToday(existingTask, todayStr)
  );
  const periodMeta = parsePeriodMeta(effectivePeriodId);
  const isSurplus = periodMeta.type === 'SURPLUS' || periodType === 'SURPLUS';
  const totalDays = effectivePeriodId ? periodMeta.totalDays : isSurplus ? 3 : 7;
  const dayPills = Array.from({ length: totalDays }, (_, i) => i + 1);

  useEffect(() => {
    if (isTaskDrawerOpen) {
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
  }, [isTaskDrawerOpen]);

  useEffect(() => {
    if (!isTaskDrawerOpen) return;

    setShowDeleteConfirm(false);
    setActiveDayPickerIdx(null);
    setSubtaskAnchorDay(null);
    setTaskAnchorDay(null);

    const todayDayNum = computeDayInPeriod(todayStr);

    const initDays = (st: any, maxDays: number) => {
      if (Array.isArray(st.selected_days) && st.selected_days.length > 0) {
        return st.selected_days;
      }
      const s = st.start_day ?? 1;
      const e = st.end_day ?? maxDays;
      return Array.from({ length: Math.max(1, e - s + 1) }, (_, i) => s + i);
    };

    if (mode === 'edit' && existingTask) {
      setTitle(existingTask.title || '');
      setDescription(existingTask.description || '');
      setTier((existingTask.tier as TaskTier) || 'Must Do');
      setStatus(existingTask.status || 'Not started');
      const pid = existingTask.period_id || existingTask.quarter_id || activeQuarterId;
      const pidMeta = parsePeriodMeta(pid);
      setPeriodId(pid);
      setPeriodType(existingTask.period_type || pidMeta.type);
      const tDays = pidMeta.totalDays;

      if (Array.isArray(existingTask.scheduled_days) && existingTask.scheduled_days.length > 0) {
        setTaskDays(existingTask.scheduled_days);
      } else if (existingTask.start_day !== undefined && existingTask.end_day !== undefined) {
        setTaskDays(
          Array.from(
            { length: existingTask.end_day - existingTask.start_day + 1 },
            (_, i) => existingTask.start_day! + i
          )
        );
      } else {
        setTaskDays([Math.min(todayDayNum, tDays)]);
      }

      setSubtasks(
        (existingTask.subtasks || []).map((st: any, idx: number) => {
          const days = initDays(st, tDays);
          return {
            id: st.subtask_id || st.id || `st-${idx}`,
            title: st.title || '',
            start_day: Math.min(...days),
            end_day: Math.max(...days),
            selected_days: days,
            is_completed: st.is_completed ?? false,
          };
        })
      );
    } else {
      setTitle(taskDrawerData?.title || '');
      setDescription(taskDrawerData?.description || '');
      setTier((taskDrawerData?.tier as TaskTier) || 'Must Do');
      setStatus('Not started');
      const pid = taskDrawerData?.period_id || activeQuarterId;
      const pidMeta = parsePeriodMeta(pid);
      setPeriodId(pid);
      setPeriodType(taskDrawerData?.period_type || pidMeta.type);
      const tDays = pidMeta.totalDays;

      if (taskDrawerData?.scheduled_days && taskDrawerData.scheduled_days.length > 0) {
        const clamped = taskDrawerData.scheduled_days
          .map((d) => Math.max(1, Math.min(tDays, d)))
          .filter((v, i, arr) => arr.indexOf(v) === i)
          .sort((a, b) => a - b);
        setTaskDays(clamped.length > 0 ? clamped : [1]);
      } else {
        setTaskDays(pid === activeQuarterId ? [Math.min(todayDayNum, tDays)] : [1]);
      }

      setSubtasks(
        taskDrawerData?.subtasks && taskDrawerData.subtasks.length > 0
          ? taskDrawerData.subtasks.map((st: any, idx: number) => {
              const days = initDays(st, tDays);
              return {
                id: st.subtask_id || st.id || `st-${idx}`,
                title: st.title || '',
                start_day: Math.min(...days),
                end_day: Math.max(...days),
                selected_days: days,
                is_completed: st.is_completed ?? false,
              };
            })
          : []
      );
    }
  }, [isTaskDrawerOpen, taskDrawerData, mode, existingTask, activeQuarterId, todayStr]);

  const handleAnimatedClose = () => {
    if (!isVisible) return;
    playBack();
    setIsVisible(false);
    window.setTimeout(() => {
      closeTaskDrawer();
    }, 250);
  };

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && isVisible) {
        handleAnimatedClose();
        return;
      }

      if (!isVisible || isReadOnly || isCompletedLocked) return;

      const target = e.target as HTMLElement | null;
      const isEditingText =
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.isContentEditable);
      if (isEditingText) return;

      if (e.shiftKey && (e.key === 'ArrowRight' || e.key === 'ArrowLeft')) {
        e.preventDefault();
        const statusOrder: KanbanStatus[] = ['Not started', 'In progress', 'Done'];
        const currentIdx = statusOrder.indexOf(status);
        const nextIdx =
          e.key === 'ArrowRight'
            ? (currentIdx + 1) % statusOrder.length
            : (currentIdx - 1 + statusOrder.length) % statusOrder.length;
        playScroll();
        setStatus(statusOrder[nextIdx]);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isVisible, isReadOnly, isCompletedLocked, status]);

  const handleTaskDayClick = (dayNum: number, e: React.MouseEvent) => {
    if (isReadOnly) return;
    playScroll();
    let nextDays: number[];

    if (e.shiftKey) {
      const anchor = taskAnchorDay ?? (taskDays.length > 0 ? taskDays[0] : 1);
      const min = Math.min(anchor, dayNum);
      const max = Math.max(anchor, dayNum);
      nextDays = Array.from({ length: max - min + 1 }, (_, i) => min + i);
    } else if (e.ctrlKey || e.metaKey) {
      if (taskDays.includes(dayNum)) {
        nextDays = taskDays.filter((d) => d !== dayNum);
        if (nextDays.length === 0) nextDays = [dayNum];
      } else {
        nextDays = [...taskDays, dayNum].sort((a, b) => a - b);
      }
      setTaskAnchorDay(dayNum);
    } else {
      nextDays = [dayNum];
      setTaskAnchorDay(dayNum);
    }

    setTaskDays(nextDays);
  };

  const handleAddSubtask = () => {
    if (isReadOnly) return;
    playScroll();
    const defaultDays = taskDays.length > 0 ? [...taskDays] : [1];
    setSubtasks([
      ...subtasks,
      {
        id: `st-${Date.now()}`,
        title: '',
        start_day: Math.min(...defaultDays),
        end_day: Math.max(...defaultDays),
        selected_days: defaultDays,
        is_completed: false,
      },
    ]);
  };

  const handleRemoveSubtask = (index: number) => {
    if (isReadOnly) return;
    playScroll();
    setSubtasks(subtasks.filter((_, i) => i !== index));
    if (activeDayPickerIdx === index) setActiveDayPickerIdx(null);
  };

  const handleUpdateSubtaskTitle = (index: number, newTitle: string) => {
    if (isReadOnly) return;
    const updated = [...subtasks];
    updated[index].title = newTitle;
    setSubtasks(updated);
  };

  const handleToggleSubtaskCompletion = (index: number) => {
    if (isReadOnly) return;
    playScroll();
    const updated = [...subtasks];
    updated[index].is_completed = !updated[index].is_completed;
    setSubtasks(updated);

    const allDone = updated.length > 0 && updated.every((s) => s.is_completed);
    const anyDone = updated.some((s) => s.is_completed);
    if (allDone) {
      setStatus('Done');
    } else if (anyDone) {
      setStatus('In progress');
    } else {
      setStatus('Not started');
    }
  };

  const handleDayPillClick = (index: number, dayNum: number, e: React.MouseEvent) => {
    e.stopPropagation();
    if (isReadOnly) return;
    playScroll();
    const updated = [...subtasks];
    const current = updated[index];
    const currentDays =
      current.selected_days ||
      Array.from({ length: current.end_day - current.start_day + 1 }, (_, i) => current.start_day + i);

    let nextDays: number[];
    if (e.shiftKey) {
      const anchor = subtaskAnchorDay ?? (currentDays.length > 0 ? currentDays[0] : 1);
      const min = Math.min(anchor, dayNum);
      const max = Math.max(anchor, dayNum);
      nextDays = Array.from({ length: max - min + 1 }, (_, i) => min + i);
    } else if (e.ctrlKey || e.metaKey) {
      if (currentDays.includes(dayNum)) {
        nextDays = currentDays.filter((d) => d !== dayNum);
        if (nextDays.length === 0) nextDays = [dayNum];
      } else {
        nextDays = [...currentDays, dayNum].sort((a, b) => a - b);
      }
      setSubtaskAnchorDay(dayNum);
    } else {
      nextDays = [dayNum];
      setSubtaskAnchorDay(dayNum);
    }

    current.selected_days = nextDays;
    current.start_day = Math.min(...nextDays);
    current.end_day = Math.max(...nextDays);
    setSubtasks(updated);
  };

  const getSubtaskDayLabel = (st: SubtaskItem) => {
    const days =
      st.selected_days ||
      Array.from({ length: st.end_day - st.start_day + 1 }, (_, i) => st.start_day + i);
    if (days.length === totalDays) return 'All Days';
    if (days.length === 1) return `Day ${days[0]}`;
    const isContiguous = days.every((d, i, arr) => i === 0 || d === arr[i - 1] + 1);
    if (isContiguous) {
      return `D${days[0]}–${days[days.length - 1]}`;
    }
    return `D${days.join(', ')}`;
  };

  const handleShiftPeriod = (delta: -1 | 1) => {
    if (isReadOnly) return;
    if (delta === -1 && !canStepPrevPeriod) return;
    playScroll();
    const nextPid = getAdjacentPeriodId(effectivePeriodId, delta);
    const nextMeta = parsePeriodMeta(nextPid);
    const nextMaxDays = nextMeta.totalDays;
    setPeriodId(nextPid);
    setPeriodType(nextMeta.type);
    setTaskDays((prev) => {
      const clamped = Array.from(
        new Set(prev.map((d) => Math.max(1, Math.min(nextMaxDays, d))))
      ).sort((a, b) => a - b);
      return clamped.length > 0 ? clamped : [1];
    });
    setSubtasks((prev) =>
      prev.map((st) => {
        const days = st.selected_days || [st.start_day];
        const clamped = Array.from(
          new Set(days.map((d) => Math.max(1, Math.min(nextMaxDays, d))))
        ).sort((a, b) => a - b);
        return {
          ...st,
          selected_days: clamped.length > 0 ? clamped : [1],
          start_day: clamped.length > 0 ? Math.min(...clamped) : 1,
          end_day: clamped.length > 0 ? Math.max(...clamped) : 1,
        };
      })
    );
  };

  const handleSave = async (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    if (isReadOnly) return;
    if (!title.trim()) {
      toast('error', 'Task title cannot be empty');
      return;
    }

    setIsSubmitting(true);
    try {
      const priority = tier === 'Must Do' ? 'High' : tier === 'Should Do' ? 'Normal' : 'Low';
      const cleanSubtasks = subtasks
        .filter((st) => st.title.trim().length > 0)
        .map((st) => ({
          subtask_id: st.subtask_id || st.id,
          title: st.title.trim(),
          start_day: st.start_day,
          end_day: st.end_day,
          selected_days: st.selected_days,
          scheduled_days: st.selected_days,
          is_completed: st.is_completed ?? false,
        }));

      const pad2 = (n: number) => String(n).padStart(2, '0');
      const firstSelectedDay = Math.min(...taskDays);
      const computedCalDay =
        periodMeta.startDay + Math.max(1, Math.min(totalDays, firstSelectedDay)) - 1;
      const computedTargetDate = `${periodMeta.year}-${pad2(periodMeta.month)}-${pad2(computedCalDay)}`;

      const category = tier === 'Must Do' ? 'MUST' : tier === 'Should Do' ? 'SHOULD' : 'ROUTINE';
      const payload: any = {
        title: title.trim(),
        description: description.trim(),
        tier,
        category,
        priority,
        status,
        period_id: effectivePeriodId,
        quarter_id: effectivePeriodId,
        period_type: periodType,
        target_date: computedTargetDate,
        start_day: firstSelectedDay,
        end_day: Math.max(...taskDays),
        scheduled_days: taskDays,
        subtasks: cleanSubtasks,
      };
      if (mode === 'edit' && existingTask?.routine_carry_status === 'day1_pending') {
        payload.routine_carry_status = 'kept';
      }

      if (mode === 'edit' && existingTask?.task_id) {
        await api.updateTask(existingTask.task_id, payload);
        toast('success', `Updated "${title.trim()}"`);
      } else {
        await api.createTask(payload);
        toast('success', `Created "${title.trim()}"`);
      }

      playEnter();
      bumpWorkspaceRevision();
      handleAnimatedClose();
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to save task');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleDelete = async () => {
    if (isReadOnly || !existingTask?.task_id) return;
    setIsSubmitting(true);
    try {
      await api.deleteTask(existingTask.task_id);
      playNotification();
      toast('success', 'Task deleted');
      bumpWorkspaceRevision();
      handleAnimatedClose();
    } catch (err: any) {
      playFailed();
      toast('error', err.message || 'Failed to delete task');
    } finally {
      setIsSubmitting(false);
    }
  };

  if (!shouldRender) return null;

  return (
    <div
      className={`fixed inset-0 z-50 flex items-start justify-center px-4 pt-14 sm:pt-16 pb-6 transition-colors duration-250 ${
        isVisible ? 'bg-black/45 pointer-events-auto' : 'bg-black/0 pointer-events-none'
      }`}
      onClick={handleAnimatedClose}
    >
      <div
        className={`island-modal w-full max-w-[490px] max-h-[calc(100vh-5rem)] bg-white dark:bg-[#1B1B19] border border-stone-200 dark:border-[#2C2C29] shadow-2xl flex flex-col overflow-hidden ${
          isVisible ? 'island-modal-open pointer-events-auto' : 'island-modal-closed pointer-events-none'
        }`}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-label={isReadOnly ? 'Task Details' : mode === 'edit' ? 'Edit Task' : 'New Task'}
      >
        {/* Header */}
        <div className="px-5 py-3.5 border-b border-stone-200 dark:border-[#2C2C29] flex items-center justify-between shrink-0">
          <div className="flex items-center gap-2 min-w-0">
            <h2 className="text-sm font-bold text-stone-900 dark:text-stone-50 tracking-tight truncate">
              {isReadOnly ? 'Task Details' : mode === 'edit' ? 'Edit Task' : 'New Task'}
            </h2>
          </div>

          <div className="flex items-center gap-1 shrink-0">
            {!isReadOnly && mode === 'edit' && existingTask && (
              <button
                type="button"
                onClick={() => setShowDeleteConfirm(true)}
                className="h-7 w-7 flex items-center justify-center rounded-md text-stone-400 hover:text-rose-600 dark:hover:text-rose-400 hover:bg-rose-500/10 transition-colors"
                title="Delete Task"
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            )}
            <button
              type="button"
              onClick={handleAnimatedClose}
              className="h-7 w-7 flex items-center justify-center rounded-md text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
              title="Close (Esc)"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </div>

        {/* Form Body */}
        <form
          onSubmit={(e) => {
            e.preventDefault();
            handleSave();
          }}
          className="flex flex-col flex-1 min-h-0 overflow-hidden"
        >
          <div className="no-scrollbar flex-1 overflow-y-auto overflow-x-hidden p-5 space-y-4">
            {/* 1. Title */}
            <div className="space-y-1.5">
              <label className="block text-xs font-medium text-stone-500 dark:text-stone-400">
                Title
              </label>
              <input
                type="text"
                autoFocus={!isReadOnly}
                disabled={isReadOnly}
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                placeholder="What needs to get done?"
                className="w-full h-10 px-3.5 rounded-lg bg-white dark:bg-[#141413] border border-stone-200 dark:border-[#2E2E2B] text-sm font-medium text-stone-900 dark:text-stone-100 placeholder:text-stone-400 dark:placeholder:text-stone-500 focus:outline-none focus:border-stone-400 dark:focus:border-stone-500 transition-colors disabled:opacity-75"
              />
            </div>

            {/* 2. Sliding Tier Selector */}
            <div className="space-y-1.5">
              <label className="block text-xs font-medium text-stone-500 dark:text-stone-400">
                Tier
              </label>
              <div
                ref={tierContainerRef}
                className="relative grid grid-cols-3 gap-1 p-1 rounded-full bg-white dark:bg-[#141413] border border-stone-200 dark:border-[#2C2C29]"
              >
                <div
                  className="absolute top-0 left-0 rounded-full pointer-events-none"
                  style={tierPillStyle}
                  aria-hidden="true"
                />

                {TIER_OPTIONS.map((opt) => {
                  const isSelected = tierDisplayKey === opt.id;
                  const Icon = opt.icon;
                  const unselectedIconHex =
                    opt.id === 'Must Do'
                      ? '#F43F5E'
                      : opt.id === 'Should Do'
                      ? '#F97316'
                      : '#A855F7';
                  return (
                    <button
                      key={opt.id}
                      type="button"
                      disabled={isReadOnly}
                      ref={setTierItemRef(opt.id)}
                      style={getTierTextStyle(opt.id, '#FFFFFF', isDark ? '#E7E5E4' : '#000000')}
                      onClick={() => {
                        playScroll();
                        setTier(opt.id);
                      }}
                      className={`relative z-10 h-8 px-2.5 rounded-full text-xs font-semibold flex items-center justify-center gap-1.5 transition-colors duration-300 ease-out select-none disabled:cursor-default ${
                        isSelected
                          ? 'text-white'
                          : 'text-black dark:text-stone-200 hover:text-black/75 dark:hover:text-white'
                      }`}
                    >
                      <Icon
                        style={getTierTextStyle(opt.id, '#FFFFFF', unselectedIconHex)}
                        className={`h-3.5 w-3.5 shrink-0 transition-colors duration-300 ease-out ${
                          isSelected
                            ? 'text-white'
                            : opt.id === 'Must Do'
                            ? 'text-rose-500'
                            : opt.id === 'Should Do'
                            ? 'text-orange-500'
                            : 'text-purple-500'
                        }`}
                      />
                      <span>{opt.label}</span>
                    </button>
                  );
                })}
              </div>
            </div>

            {/* 3. Sliding Status Selector */}
            <div className="space-y-1.5">
              <div className="flex items-center justify-between gap-2">
                <label className="block text-xs font-medium text-stone-500 dark:text-stone-400">
                  Status
                </label>
                {isCompletedLocked && (
                  <span className="text-[11px] font-medium text-emerald-600 dark:text-emerald-400">
                    Locked (Done)
                  </span>
                )}
              </div>
              <div
                ref={statusContainerRef}
                className="relative grid grid-cols-3 gap-1 p-1 rounded-full bg-white dark:bg-[#141413] border border-stone-200 dark:border-[#2C2C29]"
              >
                <div
                  className="absolute top-0 left-0 rounded-full pointer-events-none"
                  style={statusPillStyle}
                  aria-hidden="true"
                />

                {STATUS_OPTIONS.map((opt) => {
                  const isSelected = statusDisplayKey === opt.id;
                  const Icon = opt.icon;
                  const activeText =
                    opt.id === 'Not started' ? 'text-white dark:text-stone-900' : 'text-white';
                  const activeHex =
                    opt.id === 'Not started' && isDark ? '#1C1917' : '#FFFFFF';

                  return (
                    <button
                      key={opt.id}
                      type="button"
                      disabled={
                        isReadOnly ||
                        (isCompletedLocked && opt.id !== 'Done') ||
                        (isExpiredTask && opt.id === 'Done')
                      }
                      ref={setStatusItemRef(opt.id)}
                      style={getStatusTextStyle(opt.id, activeHex, isDark ? '#E7E5E4' : '#000000')}
                      onClick={() => {
                        if (isCompletedLocked && opt.id !== 'Done') return;
                        if (isExpiredTask && opt.id === 'Done') return;
                        playScroll();
                        setStatus(opt.id);
                      }}
                      title={
                        isCompletedLocked && opt.id !== 'Done'
                          ? 'Completed tasks stay Done and cannot be reopened'
                          : isExpiredTask && opt.id === 'Done'
                          ? 'Expired past-day tasks cannot be marked Done from the future'
                          : undefined
                      }
                      className={`relative z-10 h-8 px-2 rounded-full text-xs font-semibold flex items-center justify-center gap-1.5 transition-colors duration-300 ease-out select-none disabled:opacity-45 disabled:cursor-not-allowed ${
                        isSelected
                          ? activeText
                          : 'text-black dark:text-stone-200 hover:text-black/75 dark:hover:text-white'
                      }`}
                    >
                      <Icon className="w-3.5 h-3.5 shrink-0" />
                      <span>{opt.label}</span>
                    </button>
                  );
                })}
              </div>
            </div>

            {/* 4. Schedule (Period stepper + Days + All days inline) */}
            <div className="space-y-2">
              <div className="flex items-center justify-between gap-2">
                <label className="block text-xs font-medium text-stone-500 dark:text-stone-400">
                  Schedule
                </label>

                <div className="inline-flex items-center gap-1 rounded-full bg-stone-100/90 dark:bg-[#141413] border border-stone-200 dark:border-[#2C2C29] p-0.5">
                  <button
                    type="button"
                    disabled={isReadOnly || !canStepPrevPeriod}
                    onClick={() => handleShiftPeriod(-1)}
                    className="h-6 w-6 rounded-full flex items-center justify-center text-stone-600 dark:text-stone-300 hover:bg-white dark:hover:bg-[#242421] disabled:opacity-35 disabled:cursor-not-allowed transition-colors"
                    title="Move to previous period"
                    aria-label="Move to previous period"
                  >
                    <ChevronLeft className="h-3.5 w-3.5" />
                  </button>
                  <span className="px-2 text-[11.5px] font-medium text-stone-700 dark:text-stone-200 tabular-nums select-none">
                    {periodMeta.label} · {periodMeta.dateRange}
                  </span>
                  <button
                    type="button"
                    disabled={isReadOnly}
                    onClick={() => handleShiftPeriod(1)}
                    className="h-6 w-6 rounded-full flex items-center justify-center text-stone-600 dark:text-stone-300 hover:bg-white dark:hover:bg-[#242421] disabled:opacity-35 disabled:cursor-not-allowed transition-colors"
                    title="Postpone to next period"
                    aria-label="Postpone to next period"
                  >
                    <ChevronRight className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>
              <div className="flex items-center justify-between gap-2 flex-wrap">
                <div className="inline-flex items-center gap-1 p-1 rounded-full bg-white dark:bg-[#141413] border border-stone-200 dark:border-[#2C2C29]">
                  {dayPills.map((dayNum) => {
                    const isSelected = taskDays.includes(dayNum);
                    return (
                      <button
                        key={dayNum}
                        type="button"
                        disabled={isReadOnly}
                        onClick={(e) => handleTaskDayClick(dayNum, e)}
                        className={`w-7 h-7 rounded-md flex items-center justify-center tabular-nums text-[11px] font-medium transition-colors select-none disabled:cursor-default ${
                          isSelected
                            ? 'bg-cherry-flesh text-white'
                            : 'text-black dark:text-stone-300 hover:bg-stone-100 dark:hover:bg-[#252522]'
                        }`}
                        title={
                          isReadOnly
                            ? `Day ${dayNum}`
                            : `Tag Day ${dayNum} (Shift+click for range, Ctrl+click for multi)`
                        }
                      >
                        D{dayNum}
                      </button>
                    );
                  })}
                </div>

                {!isReadOnly && (
                  <button
                    type="button"
                    onClick={() => {
                      playScroll();
                      if (taskDays.length === totalDays) {
                        setTaskDays([Math.min(computeDayInPeriod(todayStr), totalDays)]);
                      } else {
                        setTaskDays(Array.from({ length: totalDays }, (_, i) => i + 1));
                      }
                    }}
                    className={`h-8 px-3 rounded-full text-xs font-semibold border transition-colors ${
                      taskDays.length === totalDays
                        ? 'bg-cherry-flesh text-white border-transparent'
                        : 'bg-white dark:bg-[#141413] text-stone-700 dark:text-stone-300 border-stone-200 dark:border-[#2C2C29] hover:bg-stone-50 dark:hover:bg-[#222220]'
                    }`}
                  >
                    {taskDays.length === totalDays ? 'Single day' : 'All days'}
                  </button>
                )}
              </div>
            </div>

            {/* 5. Notes */}
            <div className="space-y-1.5">
              <label className="block text-xs font-medium text-stone-500 dark:text-stone-400">
                Notes
              </label>
              <textarea
                rows={2}
                disabled={isReadOnly}
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="Optional context or links..."
                className="w-full p-3 rounded-lg bg-white dark:bg-[#141413] border border-stone-200 dark:border-[#2E2E2B] text-xs text-stone-900 dark:text-stone-100 placeholder:text-stone-400 dark:placeholder:text-stone-500 focus:outline-none focus:border-stone-400 dark:focus:border-stone-500 resize-none transition-colors leading-relaxed disabled:opacity-75"
              />
            </div>

            {/* 6. Subtasks Checklist (no divider line above) */}
            {(subtasks.length > 0 || !isReadOnly) && (
              <div className="space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <h4 className="text-xs font-medium text-stone-500 dark:text-stone-400 truncate">
                    Subtasks {subtasks.length > 0 && `(${subtasks.length})`}
                  </h4>

                  {!isReadOnly && (
                    <button
                      type="button"
                      onClick={handleAddSubtask}
                      className="h-7 px-2.5 rounded-full flex items-center gap-1 text-xs font-semibold text-cherry-flesh hover:bg-cherry-500/10 transition-colors shrink-0"
                    >
                      <Plus className="h-3.5 w-3.5" />
                      <span>Add subtask</span>
                    </button>
                  )}
                </div>

                {subtasks.length > 0 && (
                  <div className="space-y-1.5">
                    {subtasks.map((st, idx) => {
                      const isDayPickerOpen = !isReadOnly && activeDayPickerIdx === idx;
                      const isDone = st.is_completed;
                      const dayLabel = getSubtaskDayLabel(st);
                      const currentDays =
                        st.selected_days ||
                        Array.from(
                          { length: st.end_day - st.start_day + 1 },
                          (_, i) => st.start_day + i
                        );

                      return (
                        <div key={st.id || idx} className="box-card rounded-lg p-2.5 space-y-2">
                          <div className="flex items-center gap-2">
                            <button
                              type="button"
                              disabled={isReadOnly || isCompletedLocked}
                              onClick={() => handleToggleSubtaskCompletion(idx)}
                              className="text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 transition-colors shrink-0 disabled:cursor-default"
                              title="Toggle subtask completion"
                            >
                              {isDone ? (
                                <CheckSquare className="h-3.5 w-3.5 text-emerald-500" />
                              ) : (
                                <Square className="h-3.5 w-3.5" />
                              )}
                            </button>

                            <input
                              type="text"
                              disabled={isReadOnly}
                              value={st.title}
                              onChange={(e) => handleUpdateSubtaskTitle(idx, e.target.value)}
                              placeholder={`Subtask ${idx + 1}...`}
                              className={`flex-1 bg-transparent text-xs font-medium focus:outline-none placeholder:text-stone-400 dark:placeholder:text-stone-500 ${
                                isDone
                                  ? 'line-through text-stone-400 dark:text-stone-500'
                                  : 'text-stone-900 dark:text-stone-100'
                              }`}
                            />

                            <button
                              type="button"
                              disabled={isReadOnly}
                              onClick={() => {
                                playScroll();
                                setActiveDayPickerIdx(isDayPickerOpen ? null : idx);
                              }}
                              className={`h-6 px-2 rounded-md shrink-0 flex items-center gap-1 text-[11px] tabular-nums font-medium transition-colors disabled:cursor-default ${
                                isDayPickerOpen
                                  ? 'bg-cherry-flesh text-white'
                                  : 'bg-stone-200/70 dark:bg-[#2C2C28] text-stone-600 dark:text-stone-400'
                              }`}
                            >
                              <Calendar className="h-3 w-3 shrink-0" />
                              <span>{dayLabel}</span>
                              {!isReadOnly &&
                                (isDayPickerOpen ? (
                                  <ChevronUp className="h-3 w-3 shrink-0" />
                                ) : (
                                  <ChevronDown className="h-3 w-3 shrink-0" />
                                ))}
                            </button>

                            {!isReadOnly && (
                              <button
                                type="button"
                                onClick={() => handleRemoveSubtask(idx)}
                                className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-rose-500 hover:bg-rose-500/10 transition-colors shrink-0"
                                title="Remove subtask"
                              >
                                <Trash2 className="h-3.5 w-3.5" />
                              </button>
                            )}
                          </div>

                          {isDayPickerOpen && (
                            <div className="pt-2 border-t border-stone-200 dark:border-[#30302C]">
                              <div className="inline-flex items-center gap-1 flex-wrap p-1 rounded-full bg-stone-100 dark:bg-[#141413]">
                                {dayPills.map((dayNum) => {
                                  const isSelected = currentDays.includes(dayNum);
                                  return (
                                    <button
                                      key={dayNum}
                                      type="button"
                                      onClick={(e) => handleDayPillClick(idx, dayNum, e)}
                                      className={`w-6 h-6 rounded-md flex items-center justify-center tabular-nums text-[11px] font-medium transition-colors select-none ${
                                        isSelected
                                          ? 'bg-cherry-flesh text-white'
                                          : 'text-stone-600 dark:text-stone-400 hover:bg-stone-200/80 dark:hover:bg-[#252522]'
                                      }`}
                                    >
                                      D{dayNum}
                                    </button>
                                  );
                                })}
                              </div>
                            </div>
                          )}
                        </div>
                      );
                    })}
                  </div>
                )}
              </div>
            )}
          </div>

          {/* Delete Confirmation Bar */}
          {!isReadOnly && showDeleteConfirm && (
            <div className="px-5 py-2.5 border-t border-rose-500/30 bg-rose-500/10 flex items-center justify-between gap-3">
              <span className="text-xs font-semibold text-rose-700 dark:text-rose-300">
                Delete this task permanently?
              </span>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => setShowDeleteConfirm(false)}
                  className="btn-secondary h-7 px-3"
                >
                  Cancel
                </button>
                <button
                  type="button"
                  onClick={handleDelete}
                  disabled={isSubmitting}
                  className="h-7 px-3 rounded-full bg-rose-600 hover:bg-rose-700 text-white text-xs font-semibold transition-colors"
                >
                  Delete
                </button>
              </div>
            </div>
          )}

          {/* Docked Footer */}
          <div className="px-5 py-3.5 border-t border-stone-200 dark:border-[#2C2C29] bg-stone-50/70 dark:bg-[#151514] flex items-center justify-end gap-2 shrink-0">
            <button
              type="button"
              onClick={handleAnimatedClose}
              className="btn-secondary h-8 px-3.5"
            >
              {isReadOnly ? 'Close' : 'Cancel'}
            </button>
            {!isReadOnly && (
              <button
                type="submit"
                disabled={isSubmitting}
                className="btn-primary h-8 px-4"
              >
                {isSubmitting ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin text-white" />
                ) : (
                  <span>{mode === 'edit' ? 'Save Changes' : 'Create Task'}</span>
                )}
              </button>
            )}
          </div>
        </form>
      </div>
    </div>
  );
};
