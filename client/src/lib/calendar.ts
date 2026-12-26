import type { PeriodType, KanbanStatus } from '../types';

export interface PeriodMeta {
  periodId: string;
  year: number;
  month: number;
  monthStr: string;
  type: PeriodType;
  label: string;
  startDay: number;
  endDay: number;
  totalDays: number;
  dateRange: string;
  days: Array<{ dayNum: number; dateLabel: string }>;
}

const MONTH_NAMES_SHORT = [
  'Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun',
  'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec',
];

const PERIOD_REGEX = /^(\d{4})-(\d{2})-(Q[1-4]|SURPLUS)$/;

export function getPeriodTypesForMonth(year: number, month: number): PeriodType[] {
  const daysInMonth = new Date(year, month, 0).getDate();
  return daysInMonth > 28
    ? ['Q1', 'Q2', 'Q3', 'Q4', 'SURPLUS']
    : ['Q1', 'Q2', 'Q3', 'Q4'];
}

export function getCurrentLocalPeriodInfo(now: Date = new Date()): {
  todayStr: string;
  activeQuarterId: string;
  activePeriodType: PeriodType;
  year: number;
  month: number;
} {
  const year = now.getFullYear();
  const month = now.getMonth() + 1;
  const day = now.getDate();
  const mm = String(month).padStart(2, '0');
  const dd = String(day).padStart(2, '0');
  const todayStr = `${year}-${mm}-${dd}`;

  let periodType: PeriodType = 'Q4';
  if (day <= 7) periodType = 'Q1';
  else if (day <= 14) periodType = 'Q2';
  else if (day <= 21) periodType = 'Q3';
  else if (day <= 28) periodType = 'Q4';
  else periodType = 'SURPLUS';

  // Active period tracks Q1-Q4 or SURPLUS directly
  const activeQuarterId = `${year}-${mm}-${periodType}`;

  return {
    todayStr,
    activeQuarterId,
    activePeriodType: periodType,
    year,
    month,
  };
}

export function parsePeriodMeta(periodId: string): PeriodMeta {
  const match = periodId.match(PERIOD_REGEX);
  if (!match) {
    const nowInfo = getCurrentLocalPeriodInfo();
    const isSurplus = periodId.includes('SURPLUS');
    const totalDays = isSurplus ? 3 : 7;
    return {
      periodId,
      year: nowInfo.year,
      month: nowInfo.month,
      monthStr: MONTH_NAMES_SHORT[nowInfo.month - 1] || 'Dec',
      type: isSurplus ? 'SURPLUS' : 'Q1',
      label: isSurplus ? 'Surplus Period' : 'Quarter 1',
      startDay: 1,
      endDay: totalDays,
      totalDays,
      dateRange: 'Active Period',
      days: Array.from({ length: totalDays }, (_, i) => ({
        dayNum: i + 1,
        dateLabel: `D${i + 1}`,
      })),
    };
  }

  const year = parseInt(match[1], 10);
  const month = parseInt(match[2], 10);
  const type = match[3] as PeriodType;
  const daysInMonth = new Date(year, month, 0).getDate();

  let startDay = 1;
  let endDay = 7;
  let label = 'Quarter 1';

  if (type === 'Q1') {
    startDay = 1;
    endDay = 7;
    label = 'Quarter 1';
  } else if (type === 'Q2') {
    startDay = 8;
    endDay = 14;
    label = 'Quarter 2';
  } else if (type === 'Q3') {
    startDay = 15;
    endDay = 21;
    label = 'Quarter 3';
  } else if (type === 'Q4') {
    startDay = 22;
    endDay = 28;
    label = 'Quarter 4';
  } else {
    startDay = 29;
    endDay = Math.max(29, daysInMonth);
    label = 'Surplus Period';
  }

  const monthStr = MONTH_NAMES_SHORT[month - 1] || 'Nov';
  const dateRange =
    startDay === endDay
      ? `${monthStr} ${startDay}`
      : `${monthStr} ${startDay} – ${monthStr} ${endDay}`;

  const totalDays = Math.max(1, endDay - startDay + 1);
  const days = Array.from({ length: totalDays }, (_, i) => ({
    dayNum: i + 1,
    dateLabel: `D${i + 1}`,
  }));

  return {
    periodId,
    year,
    month,
    monthStr,
    type,
    label,
    startDay,
    endDay,
    totalDays,
    dateRange,
    days,
  };
}

export function getAdjacentPeriodId(periodId: string, delta: -1 | 1): string {
  const match = periodId.match(PERIOD_REGEX);
  if (!match) return periodId;

  const year = parseInt(match[1], 10);
  const month = parseInt(match[2], 10);
  const type = match[3] as PeriodType;

  const currentTypes = getPeriodTypesForMonth(year, month);
  const idx = currentTypes.indexOf(type);
  const safeIdx = idx === -1 ? 0 : idx;

  if (delta === 1) {
    if (safeIdx < currentTypes.length - 1) {
      return `${year}-${String(month).padStart(2, '0')}-${currentTypes[safeIdx + 1]}`;
    }
    const nextYear = month === 12 ? year + 1 : year;
    const nextMonth = month === 12 ? 1 : month + 1;
    return `${nextYear}-${String(nextMonth).padStart(2, '0')}-Q1`;
  }

  if (safeIdx > 0) {
    return `${year}-${String(month).padStart(2, '0')}-${currentTypes[safeIdx - 1]}`;
  }

  const prevYear = month === 1 ? year - 1 : year;
  const prevMonth = month === 1 ? 12 : month - 1;
  const prevTypes = getPeriodTypesForMonth(prevYear, prevMonth);
  const lastType = prevTypes[prevTypes.length - 1];
  return `${prevYear}-${String(prevMonth).padStart(2, '0')}-${lastType}`;
}

const PERIOD_TYPE_ORDER: Record<PeriodType, number> = {
  Q1: 1,
  Q2: 2,
  Q3: 3,
  Q4: 4,
  SURPLUS: 5,
};

export function comparePeriodIds(a: string, b: string): number {
  const ma = a.match(PERIOD_REGEX);
  const mb = b.match(PERIOD_REGEX);
  if (!ma || !mb) return a.localeCompare(b);

  const yearDiff = parseInt(ma[1], 10) - parseInt(mb[1], 10);
  if (yearDiff !== 0) return yearDiff;

  const monthDiff = parseInt(ma[2], 10) - parseInt(mb[2], 10);
  if (monthDiff !== 0) return monthDiff;

  return PERIOD_TYPE_ORDER[ma[3] as PeriodType] - PERIOD_TYPE_ORDER[mb[3] as PeriodType];
}

export function getBoundedAdjacentPeriods(
  currentPeriodId: string,
  availablePeriods: string[]
): { prevPeriodId: string | null; nextPeriodId: string | null } {
  const sorted = Array.from(
    new Set(availablePeriods.filter((p) => PERIOD_REGEX.test(p)))
  ).sort(comparePeriodIds);

  if (sorted.length === 0) {
    return { prevPeriodId: null, nextPeriodId: null };
  }

  const idx = sorted.indexOf(currentPeriodId);
  if (idx !== -1) {
    return {
      prevPeriodId: idx > 0 ? sorted[idx - 1] : null,
      nextPeriodId: idx < sorted.length - 1 ? sorted[idx + 1] : null,
    };
  }

  let prevPeriodId: string | null = null;
  let nextPeriodId: string | null = null;
  for (const pid of sorted) {
    const cmp = comparePeriodIds(pid, currentPeriodId);
    if (cmp < 0) {
      prevPeriodId = pid;
    } else if (cmp > 0) {
      nextPeriodId = pid;
      break;
    }
  }
  return { prevPeriodId, nextPeriodId };
}

export function getTaskLastDateStr(task: {
  period_id?: string;
  quarter_id?: string;
  target_date?: string;
  scheduled_days?: number[];
  start_day?: number;
  end_day?: number;
  subtasks?: Array<{
    start_day?: number;
    end_day?: number;
    scheduled_days?: number[];
    selected_days?: number[];
  }>;
}): string | null {
  const pid = task.period_id || task.quarter_id;
  if (!pid) return task.target_date || null;
  const match = pid.match(PERIOD_REGEX);
  if (!match) return task.target_date || null;

  const meta = parsePeriodMeta(pid);
  const pad = (n: number) => String(n).padStart(2, '0');
  const dayNumToDateStr = (dayNum: number) => {
    const calDay = meta.startDay + Math.max(1, Math.min(meta.totalDays, dayNum)) - 1;
    return `${meta.year}-${pad(meta.month)}-${pad(calDay)}`;
  };

  let maxDayNum: number | null = null;
  if (task.scheduled_days && task.scheduled_days.length > 0) {
    maxDayNum = Math.max(...task.scheduled_days);
  } else if (task.end_day !== undefined) {
    maxDayNum = task.end_day;
  } else if (task.subtasks && task.subtasks.length > 0) {
    const subDays = task.subtasks.flatMap((st) => {
      if (st.selected_days && st.selected_days.length > 0) return st.selected_days;
      if (st.scheduled_days && st.scheduled_days.length > 0) return st.scheduled_days;
      if (st.end_day !== undefined) return [st.end_day];
      return [];
    });
    if (subDays.length > 0) {
      maxDayNum = Math.max(...subDays);
    }
  }

  return maxDayNum !== null
    ? dayNumToDateStr(maxDayNum)
    : task.target_date || dayNumToDateStr(meta.totalDays);
}

export function diffCalendarDays(fromDateStr: string, toDateStr: string): number {
  const parseUtc = (s: string) => {
    const [y, m, d] = s.split('-').map((n) => parseInt(n, 10));
    return Date.UTC(y, m - 1, d);
  };
  return Math.round((parseUtc(toDateStr) - parseUtc(fromDateStr)) / 86_400_000);
}

export function getTaskDaysLeftBadge(
  task: {
    status?: string;
    tier?: string;
    period_id?: string;
    quarter_id?: string;
    target_date?: string;
    scheduled_days?: number[];
    start_day?: number;
    end_day?: number;
    subtasks?: Array<{
      start_day?: number;
      end_day?: number;
      scheduled_days?: number[];
      selected_days?: number[];
    }>;
  },
  todayStr: string
): { label: string; tone: 'overdue' | 'urgent' | 'soon' | 'normal' } | null {
  if (task.status === 'Done') return null;
  if ((task.tier || '').toLowerCase().includes('routine')) return null;
  const lastDateStr = getTaskLastDateStr(task);
  if (!lastDateStr || !todayStr) return null;

  const diff = diffCalendarDays(todayStr, lastDateStr);
  if (diff < 0) {
    const abs = Math.abs(diff);
    return { label: abs === 1 ? '1 day late' : `${abs} days late`, tone: 'overdue' };
  }
  if (diff === 0) return { label: 'Due today', tone: 'urgent' };
  if (diff === 1) return { label: '1 day left', tone: 'urgent' };
  return { label: `${diff} days left`, tone: 'normal' };
}

export function isTaskExpiredForToday(
  task: {
    period_id?: string;
    quarter_id?: string;
    target_date?: string;
    scheduled_days?: number[];
    start_day?: number;
    end_day?: number;
    subtasks?: Array<{
      start_day?: number;
      end_day?: number;
      scheduled_days?: number[];
      selected_days?: number[];
    }>;
  },
  todayStr: string
): boolean {
  const lastDateStr = getTaskLastDateStr(task);
  if (!lastDateStr) return false;
  return lastDateStr < todayStr;
}

/**
 * Resolve a task's effective Kanban status for a specific YYYY-MM-DD date.
 * Routine tasks reset to 'Not started' every scheduled day using `daily_statuses`.
 */
export function getTaskStatusForDate(
  task: {
    status: KanbanStatus;
    tier?: string;
    daily_statuses?: Record<string, KanbanStatus>;
    completed_at?: string;
  },
  dateStr: string
): KanbanStatus {
  if (!(task.tier || '').toLowerCase().includes('routine')) {
    return task.status;
  }
  const map = task.daily_statuses || {};
  if (dateStr in map) {
    return map[dateStr];
  }
  // Legacy fallback before daily_statuses existed
  if (task.status === 'Done' && task.completed_at && Object.keys(map).length === 0) {
    const dt = new Date(task.completed_at.endsWith('Z') ? task.completed_at : `${task.completed_at}Z`);
    if (!Number.isNaN(dt.getTime())) {
      const y = dt.getFullYear();
      const m = String(dt.getMonth() + 1).padStart(2, '0');
      const d = String(dt.getDate()).padStart(2, '0');
      if (`${y}-${m}-${d}` === dateStr) {
        return 'Done';
      }
    }
  }
  return 'Not started';
}
