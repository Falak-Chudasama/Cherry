import React, { useState, useEffect } from 'react';
import {
  X,
  Plus,
  Trash2,
  Loader2,
  CheckSquare,
  Square,
  Calendar,
  Circle,
  Clock,
  CheckCircle2,
} from 'lucide-react';
import { useEcosystem } from '../../context/EcosystemContext';
import { api } from '../../lib/api';
import { useToast } from '../ui/ToastProvider';
import { CustomSelect } from '../ui/CustomSelect';
import { playEnter, playBack, playNotification, playFailed, playScroll } from '../../lib/sound';
import {
  parsePeriodMeta,
  comparePeriodIds,
  isTaskExpiredForToday,
  getTaskStatusForDate,
} from '../../lib/calendar';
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

const TIER_DOT: Record<TaskTier, string> = {
  Routine: 'bg-purple-500',
  'Must Do': 'bg-rose-500',
  'Should Do': 'bg-amber-500',
};

const TIER_SELECT_OPTIONS = (['Routine', 'Must Do', 'Should Do'] as TaskTier[]).map((t) => ({
  value: t,
  label: t,
  icon: <span className={`inline-block h-2 w-2 rounded-full ${TIER_DOT[t]}`} />,
}));

const STATUS_SELECT_ICON: Record<KanbanStatus, React.ReactNode> = {
  'Not started': <Circle className="h-3 w-3 text-stone-400" />,
  'In progress': <Clock className="h-3 w-3 text-sky-400" />,
  Done: <CheckCircle2 className="h-3 w-3 text-emerald-500" />,
};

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
  const existingEffectiveStatus = existingTask
    ? getTaskStatusForDate(existingTask, todayStr)
    : 'Not started';
  const isCompletedLocked = Boolean(mode === 'edit' && existingEffectiveStatus === 'Done');
  const isPastEffectivePeriod = comparePeriodIds(effectivePeriodId, activeQuarterId) < 0;
  const isReadOnly = Boolean(taskDrawerData?.readOnly || isPastEffectivePeriod);

  const isExpiredTask = Boolean(
    mode === 'edit' &&
      existingTask &&
      !(existingTask.tier || '').toLowerCase().includes('routine') &&
      existingEffectiveStatus !== 'Done' &&
      isTaskExpiredForToday(existingTask, todayStr)
  );
  const statusSelectOptions = (['Not started', 'In progress', 'Done'] as KanbanStatus[])
    .filter((s) => !(isCompletedLocked && s !== 'Done') && !(isExpiredTask && s === 'Done'))
    .map((s) => ({
      value: s,
      label: s,
      icon: STATUS_SELECT_ICON[s],
    }));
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
      setStatus(getTaskStatusForDate(existingTask, todayStr) || 'Not started');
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
      const isRoutineTier = tier === 'Routine';
      const payload: any = {
        title: title.trim(),
        description: description.trim(),
        tier,
        category,
        priority,
        status: isRoutineTier ? 'Not started' : status,
        period_id: effectivePeriodId,
        quarter_id: effectivePeriodId,
        period_type: periodType,
        target_date: computedTargetDate,
        start_day: firstSelectedDay,
        end_day: Math.max(...taskDays),
        scheduled_days: taskDays,
        subtasks: cleanSubtasks,
      };
      if (isRoutineTier) {
        payload.daily_statuses = {
          ...(existingTask?.daily_statuses || {}),
          [todayStr]: status,
        };
      }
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
      className={`fixed inset-0 z-50 flex items-start justify-center px-4 pt-20 pb-6 transition-all duration-200 ${
        isVisible ? 'bg-black/60 backdrop-blur-[2px] pointer-events-auto' : 'bg-black/0 pointer-events-none'
      }`}
      onClick={handleAnimatedClose}
    >
      <div
        className={`island-modal w-full max-w-[480px] bg-white dark:bg-[#1E1E1C] border border-stone-200 dark:border-white/10 shadow-2xl flex flex-col overflow-visible ${
          isVisible ? 'island-modal-open pointer-events-auto' : 'island-modal-closed pointer-events-none'
        }`}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-label={isReadOnly ? 'Task Details' : mode === 'edit' ? 'Edit Task' : 'New Task'}
      >
        {/* Minimal Linear-style header */}
        <div className="px-4 pt-3 pb-1 flex items-center justify-between shrink-0">
          <span className="text-[11.5px] font-medium text-stone-400 dark:text-stone-500">
            {isReadOnly ? 'Task' : mode === 'edit' ? 'Edit task' : 'New task'}
          </span>

          <div className="flex items-center gap-0.5 shrink-0">
            {!isReadOnly && mode === 'edit' && existingTask && (
              <button
                type="button"
                onClick={() => setShowDeleteConfirm(true)}
                className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-rose-500 hover:bg-rose-500/10 transition-colors"
                aria-label="Delete task"
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            )}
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

        {/* Form Body */}
        <form
          onSubmit={(e) => {
            e.preventDefault();
            handleSave();
          }}
          className="flex flex-col flex-1 min-h-0"
        >
          <div className="px-4 pt-1 pb-4 space-y-3.5">
            {/* Primary Focus: Visible, quiet recessed Title + Notes inputs */}
            <div className="space-y-2">
              <input
                type="text"
                autoFocus={!isReadOnly}
                disabled={isReadOnly}
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                placeholder="Task title"
                className="w-full h-9 px-3 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-sm font-semibold text-stone-900 dark:text-stone-50 placeholder:text-stone-400 dark:placeholder:text-stone-500 focus:outline-none focus:border-cherry-flesh disabled:opacity-75"
              />
              <textarea
                rows={2}
                disabled={isReadOnly}
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="Notes (optional)"
                className="w-full px-3 py-2 rounded-lg bg-stone-50 dark:bg-[#141413] border border-stone-200 dark:border-white/[0.08] text-xs text-stone-700 dark:text-stone-200 placeholder:text-stone-400 dark:placeholder:text-stone-500 focus:outline-none focus:border-cherry-flesh resize-none leading-relaxed disabled:opacity-75"
              />
            </div>

            {/* Quiet Horizontal Metadata Toolbar (no loud color blocks, no Period row) */}
            <div className="flex items-center gap-2 flex-wrap">
              <CustomSelect
                value={tier}
                onChange={(v) => setTier(v as TaskTier)}
                options={TIER_SELECT_OPTIONS}
                disabled={isReadOnly}
                className="w-[116px]"
                buttonClassName="h-7 bg-stone-100/80 dark:bg-white/[0.05] border-stone-200/80 dark:border-white/[0.08] text-[11.5px] px-2"
              />

              <CustomSelect
                value={status}
                onChange={(v) => setStatus(v as KanbanStatus)}
                options={statusSelectOptions}
                disabled={isReadOnly || isCompletedLocked}
                className="w-[122px]"
                buttonClassName="h-7 bg-stone-100/80 dark:bg-white/[0.05] border-stone-200/80 dark:border-white/[0.08] text-[11.5px] px-2"
              />

              <div className="inline-flex items-center gap-0.5 p-0.5 h-7 rounded-lg bg-stone-100/80 dark:bg-white/[0.05] border border-stone-200/80 dark:border-white/[0.08]">
                {dayPills.map((dayNum) => {
                  const isSelected = taskDays.includes(dayNum);
                  return (
                    <button
                      key={dayNum}
                      type="button"
                      disabled={isReadOnly}
                      onClick={(e) => handleTaskDayClick(dayNum, e)}
                      className={`w-[22px] h-[22px] rounded-md flex items-center justify-center tabular-nums text-[11px] font-medium transition-colors select-none disabled:cursor-default ${
                        isSelected
                          ? 'bg-stone-800 text-white dark:bg-white/15 dark:text-stone-50'
                          : 'text-stone-400 dark:text-stone-500 hover:text-stone-700 dark:hover:text-stone-200'
                      }`}
                    >
                      {dayNum}
                    </button>
                  );
                })}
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
                    className={`h-[22px] px-1.5 rounded-md text-[10.5px] font-medium transition-colors ${
                      taskDays.length === totalDays
                        ? 'bg-stone-800 text-white dark:bg-white/15 dark:text-stone-50'
                        : 'text-stone-400 dark:text-stone-500 hover:text-stone-700 dark:hover:text-stone-200'
                    }`}
                  >
                    All
                  </button>
                )}
              </div>

              {!isReadOnly && subtasks.length === 0 && (
                <button
                  type="button"
                  onClick={handleAddSubtask}
                  className="h-7 px-2 rounded-lg inline-flex items-center gap-1 text-[11.5px] font-medium text-stone-400 dark:text-stone-500 hover:text-stone-800 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-white/[0.06] transition-colors"
                >
                  <Plus className="h-3 w-3" />
                  <span>Subtask</span>
                </button>
              )}
            </div>

            {/* Subtasks (only shown once at least one exists) */}
            {subtasks.length > 0 && (
              <div className="pt-2.5 border-t border-stone-200/70 dark:border-white/[0.07] space-y-1">
                <div className="flex items-center justify-between gap-2 pb-0.5">
                  <span className="text-[11px] font-medium text-stone-400 dark:text-stone-500">
                    Subtasks · {subtasks.length}
                  </span>
                  {!isReadOnly && (
                    <button
                      type="button"
                      onClick={handleAddSubtask}
                      className="h-6 px-1.5 rounded-md inline-flex items-center gap-1 text-[11px] font-medium text-stone-400 hover:text-stone-800 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-white/[0.06] transition-colors"
                    >
                      <Plus className="h-3 w-3" />
                      <span>Add</span>
                    </button>
                  )}
                </div>

                <div className="divide-y divide-stone-200/60 dark:divide-white/[0.06] max-h-48 overflow-y-auto no-scrollbar">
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
                      <div key={st.id || idx} className="py-1.5 space-y-1.5">
                        <div className="flex items-center gap-2">
                          <button
                            type="button"
                            disabled={isReadOnly || isCompletedLocked}
                            onClick={() => handleToggleSubtaskCompletion(idx)}
                            className="text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 transition-colors shrink-0 disabled:cursor-default"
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
                            placeholder={`Subtask ${idx + 1}`}
                            className={`flex-1 min-w-0 bg-transparent text-xs focus:outline-none placeholder:text-stone-400 dark:placeholder:text-stone-600 ${
                              isDone
                                ? 'line-through text-stone-400 dark:text-stone-500'
                                : 'text-stone-800 dark:text-stone-100'
                            }`}
                          />

                          <button
                            type="button"
                            disabled={isReadOnly}
                            onClick={() => {
                              playScroll();
                              setActiveDayPickerIdx(isDayPickerOpen ? null : idx);
                            }}
                            className={`h-6 px-1.5 rounded-md shrink-0 flex items-center gap-1 text-[10.5px] tabular-nums font-medium transition-colors disabled:cursor-default ${
                              isDayPickerOpen
                                ? 'bg-stone-800 text-white dark:bg-white/15 dark:text-stone-50'
                                : 'text-stone-400 dark:text-stone-500 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-white/[0.06]'
                            }`}
                          >
                            <Calendar className="h-3 w-3 shrink-0" />
                            <span>{dayLabel}</span>
                          </button>

                          {!isReadOnly && (
                            <button
                              type="button"
                              onClick={() => handleRemoveSubtask(idx)}
                              className="h-6 w-6 flex items-center justify-center rounded-md text-stone-400 hover:text-rose-500 hover:bg-rose-500/10 transition-colors shrink-0"
                              aria-label="Remove subtask"
                            >
                              <Trash2 className="h-3 w-3" />
                            </button>
                          )}
                        </div>

                        {isDayPickerOpen && (
                          <div className="pl-5">
                            <div className="inline-flex items-center gap-0.5 flex-wrap p-0.5 rounded-md bg-stone-100 dark:bg-white/[0.05]">
                              {dayPills.map((dayNum) => {
                                const isSelected = currentDays.includes(dayNum);
                                return (
                                  <button
                                    key={dayNum}
                                    type="button"
                                    onClick={(e) => handleDayPillClick(idx, dayNum, e)}
                                    className={`w-5 h-5 rounded flex items-center justify-center tabular-nums text-[10.5px] font-medium transition-colors select-none ${
                                      isSelected
                                        ? 'bg-stone-800 text-white dark:bg-white/15 dark:text-stone-50'
                                        : 'text-stone-400 hover:text-stone-700 dark:hover:text-stone-200'
                                    }`}
                                  >
                                    {dayNum}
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
              </div>
            )}
          </div>

          {/* Delete Confirmation Bar */}
          {!isReadOnly && showDeleteConfirm && (
            <div className="px-4 py-2 border-t border-rose-500/25 bg-rose-500/10 flex items-center justify-between gap-3">
              <span className="text-xs font-medium text-rose-600 dark:text-rose-300">
                Delete this task?
              </span>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => setShowDeleteConfirm(false)}
                  className="h-6 px-2 rounded-md text-xs font-medium text-stone-500 dark:text-stone-300 hover:bg-white/10"
                >
                  Cancel
                </button>
                <button
                  type="button"
                  onClick={handleDelete}
                  disabled={isSubmitting}
                  className="h-6 px-2.5 rounded-md bg-rose-600 hover:bg-rose-700 text-white text-xs font-medium transition-colors"
                >
                  Delete
                </button>
              </div>
            </div>
          )}

          {/* Minimal Footer: ghost Cancel + single primary CTA */}
          <div className="px-4 py-2.5 border-t border-stone-200/80 dark:border-white/[0.08] flex items-center justify-end gap-1.5 shrink-0">
            <button
              type="button"
              onClick={handleAnimatedClose}
              className="h-7 px-2.5 rounded-lg text-xs font-medium text-stone-500 dark:text-stone-400 hover:bg-stone-100 dark:hover:bg-white/[0.06] transition-colors"
            >
              {isReadOnly ? 'Close' : 'Cancel'}
            </button>
            {!isReadOnly && (
              <button type="submit" disabled={isSubmitting} className="btn-primary h-7 px-3">
                {isSubmitting ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin text-white" />
                ) : (
                  <span>{mode === 'edit' ? 'Save' : 'Create'}</span>
                )}
              </button>
            )}
          </div>
        </form>
      </div>
    </div>
  );
};
