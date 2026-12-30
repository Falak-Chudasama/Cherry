/**
 * Cherry Typed API Client.
 * Communicates with Cherry backend endpoints (/api/...).
 */
import {
  SystemHealth,
  Day,
  Quarter,
  Task,
  PomodoroSession,
  FocusState,
  KanbanStatus,
  PeriodType,
  JunkPointSummary,
  Rule,
  Violation,
  AppSettings,
  PeriodAccountability,
  PeriodSummary,
  ProfileState,
  MorningSettlement,
} from "../types";

const BASE_URL =
  typeof window !== "undefined" && window.location.hostname === "cherry.jam"
    ? "https://api.cherry.jam"
    : "";

async function request<T>(endpoint: string, options?: RequestInit): Promise<T> {
  const res = await fetch(`${BASE_URL}${endpoint}`, {
    ...options,
    headers: {
      "Content-Type": "application/json",
      ...(options?.headers || {}),
    },
  });
  if (!res.ok) {
    const errorText = await res.text();
    throw new Error(`API Error [${res.status}]: ${errorText}`);
  }
  return res.json();
}

export const api = {
  // System
  getHealth: () => request<SystemHealth>("/api/system/health"),
  getOverview: () => request<any>("/api/system/overview"),

  // Calendar
  getToday: () => request<{ day: Day; quarter: Quarter | null; season: any; verse: any }>("/api/calendar/today"),
  getDay: (dateStr: string) => request<{ day: Day; period_type: PeriodType; period_id: string }>(`/api/calendar/date/${dateStr}`),
  getAvailablePeriods: () => request<{ periods: string[] }>("/api/calendar/periods"),
  getQuarter: (quarterId: string) => request<Quarter>(`/api/calendar/quarter/${quarterId}`),
  getPeriodSummary: (periodId: string) => request<PeriodSummary>(`/api/calendar/period/${periodId}/summary`),
  updatePeriodNotes: (
    periodId: string,
    payload: {
      notes?: string;
      summary_notes?: string;
      notice_items?: Array<{ id: string; text: string; created_at?: string }>;
      insight_items?: Array<{ id: string; text: string; created_at?: string }>;
    }
  ) =>
    request<PeriodSummary>(`/api/calendar/period/${periodId}/notes`, {
      method: "PUT",
      body: JSON.stringify(payload),
    }),
  getSeasonSummary: (seasonId: string) => request<any>(`/api/calendar/season/${seasonId}/summary`),
  getVerseSummary: (year: number) => request<any>(`/api/calendar/verse/${year}/summary`),

  // Kanban Tasks & Routines
  getPeriodTasks: (periodId: string) => request<Task[]>(`/api/tasks/period/${periodId}`),
  getDayTasks: (dateStr: string) =>
    request<{
      date_str: string;
      tasks: Task[];
      routines: any[];
      routine_adherence: boolean;
      missed_routines: string[];
      all_routines_skipped: boolean;
      total_routines: number;
      completed_routines: number;
    }>(`/api/tasks/day/${dateStr}`),
  createTask: (payload: {
    period_id: string;
    quarter_id?: string;
    title: string;
    period_type?: PeriodType;
    tier?: string;
    category?: string;
    description?: string;
    priority?: string;
    status?: KanbanStatus;
    target_date?: string;
    deadline?: string;
    estimated_minutes?: number;
    start_day?: number;
    end_day?: number;
    scheduled_days?: number[];
    subtasks?: any[];
  }) => request<Task>("/api/tasks", { method: "POST", body: JSON.stringify(payload) }),
  createTasksBatch: (tasks: any[]) =>
    request<{ created_count: number; tasks: Task[] }>("/api/tasks/batch", {
      method: "POST",
      body: JSON.stringify({ tasks }),
    }),
  updateTask: (taskId: string, payload: any) =>
    request<Task>(`/api/tasks/${taskId}`, { method: "PUT", body: JSON.stringify(payload) }),
  deleteTask: (taskId: string) =>
    request<{ deleted: boolean; task_id: string }>(`/api/tasks/${taskId}`, { method: "DELETE" }),
  updateTaskStatus: (taskId: string, status: KanbanStatus, dateStr?: string) =>
    request<Task>(`/api/tasks/${taskId}/status`, {
      method: "PUT",
      body: JSON.stringify(dateStr ? { status, date_str: dateStr } : { status }),
    }),
  reorderTasks: (taskIds: string[]) =>
    request<{ updated_count: number }>("/api/tasks/reorder", {
      method: "POST",
      body: JSON.stringify({ task_ids: taskIds }),
    }),
  toggleSubtask: (taskId: string, subtaskId: string, is_completed: boolean) =>
    request<Task>(`/api/tasks/${taskId}/subtask/${subtaskId}`, {
      method: "PUT",
      body: JSON.stringify({ is_completed }),
    }),
  carryOverTasks: (payload: {
    from_period_id: string;
    to_period_id: string;
    to_period_type?: PeriodType;
    task_ids?: string[];
  }) => request<any>("/api/tasks/carry-over", { method: "POST", body: JSON.stringify(payload) }),

  // Routines
  getActiveRoutines: (quarterId?: string) =>
    request<any[]>(quarterId ? `/api/tasks/routines/active?quarter_id=${quarterId}` : "/api/tasks/routines/active"),
  createRoutine: (payload: {
    title: string;
    description?: string;
    quarter_id?: string;
    days_of_week?: number[];
  }) => request<any>("/api/tasks/routines", { method: "POST", body: JSON.stringify(payload) }),
  toggleRoutineOccurrence: (occurrenceId: string, is_completed: boolean) =>
    request<any>(`/api/tasks/routines/occurrences/${occurrenceId}/toggle`, {
      method: "PUT",
      body: JSON.stringify({ is_completed }),
    }),
  deleteRoutineOccurrence: (occurrenceId: string) =>
    request<{ deleted: boolean; occurrence_id: string }>(`/api/tasks/routines/occurrences/${occurrenceId}`, {
      method: "DELETE",
    }),
  decideDay1Routine: (
    taskId: string,
    payload: { action: "keep" | "remove"; title?: string; description?: string; scheduled_days?: number[] }
  ) =>
    request<{ action: string; task: Task }>(`/api/tasks/${taskId}/routine-decision`, {
      method: "POST",
      body: JSON.stringify(payload),
    }),

  // Focus & Pomodoro
  getFocusStatus: () => request<FocusState>("/api/focus/status"),
  startFocus: (dateStr: string, plannedMinutes: number = 60, taskTitle?: string) =>
    request<PomodoroSession>("/api/focus/start", {
      method: "POST",
      body: JSON.stringify({ date_str: dateStr, planned_minutes: plannedMinutes, task_title: taskTitle }),
    }),
  stopFocus: (sessionId: string, outcomeNotes?: string) =>
    request<PomodoroSession>("/api/focus/stop", {
      method: "POST",
      body: JSON.stringify({ session_id: sessionId, status: "completed", outcome_notes: outcomeNotes }),
    }),
  getDayFocusSessions: (dateStr: string) => request<PomodoroSession[]>(`/api/focus/sessions/${dateStr}`),

  // Accountability: Rules, Violations, Diet/JP, Quarter Keys
  getRules: () => request<Rule[]>("/api/accountability/rules"),
  getPeriodViolations: (periodId: string) => request<Violation[]>(`/api/accountability/violations/period/${periodId}`),
  getDayViolations: (dateStr: string) => request<Violation[]>(`/api/accountability/violations/day/${dateStr}`),
  recordViolation: (payload: {
    rule_id: string;
    evidence: string;
    date_str?: string;
    period_id?: string;
    rule_name?: string;
    notes?: string;
  }) => request<Violation>("/api/accountability/violations", { method: "POST", body: JSON.stringify(payload) }),
  deleteViolation: (violationId: string) =>
    request<{ deleted: boolean; violation_id: string }>(`/api/accountability/violations/${violationId}`, {
      method: "DELETE",
    }),

  // Diet / Junk Points
  getDayJunkPoints: (dateStr: string) => request<JunkPointSummary>(`/api/accountability/junk-points/day/${dateStr}`),
  getPeriodJunkPoints: (periodId: string) => request<JunkPointSummary>(`/api/accountability/junk-points/period/${periodId}`),
  addJunkPoint: (payload: {
    food_item: string;
    jp_value?: number;
    base_score?: number;
    modifiers?: number;
    servings?: number;
    date_str?: string;
    period_id?: string;
    notes?: string;
  }) => request<any>("/api/accountability/junk-points", { method: "POST", body: JSON.stringify(payload) }),
  updateJunkPoint: (entryId: string, updates: any) =>
    request<any>(`/api/accountability/junk-points/${entryId}`, { method: "PUT", body: JSON.stringify(updates) }),
  deleteJunkPoint: (entryId: string) =>
    request<any>(`/api/accountability/junk-points/${entryId}`, { method: "DELETE" }),

  // Food Mappings
  getFoodMappings: () => request<any[]>("/api/accountability/food-mappings"),
  setFoodMapping: (payload: { food_name: string; default_jp: number; notes?: string }) =>
    request<any>("/api/accountability/food-mappings", { method: "POST", body: JSON.stringify(payload) }),
  deleteFoodMapping: (mappingId: string) =>
    request<any>(`/api/accountability/food-mappings/${mappingId}`, { method: "DELETE" }),

  // Quarter Keys & Period Accountability
  getPeriodAccountability: (periodId: string) =>
    request<PeriodAccountability>(`/api/accountability/period/${periodId}`),
  getQuarterAccountability: (quarterId: string) =>
    request<PeriodAccountability>(`/api/accountability/quarter/${quarterId}`),
  spendQuarterKey: (payload: { quarter_id: string; date_str: string; reason: string; violation_id?: string }) =>
    request<any>("/api/accountability/keys/spend", { method: "POST", body: JSON.stringify(payload) }),

  // Settings & Manual Rules
  getSettings: () => request<AppSettings>("/api/settings"),
  updateSettings: (payload: {
    quarter_jp_limit?: number;
    quarter_initial_keys?: number;
    surplus_jp_limit?: number;
    surplus_initial_keys?: number;
  }) => request<AppSettings>("/api/settings", { method: "PUT", body: JSON.stringify(payload) }),
  getSettingsRules: (includeInactive: boolean = false) =>
    request<Rule[]>(`/api/settings/rules?include_inactive=${includeInactive}`),
  createRule: (payload: { name: string; description?: string; is_active?: boolean }) =>
    request<Rule>("/api/settings/rules", { method: "POST", body: JSON.stringify(payload) }),
  updateRule: (ruleId: string, payload: { name?: string; description?: string; is_active?: boolean }) =>
    request<Rule>(`/api/settings/rules/${ruleId}`, { method: "PUT", body: JSON.stringify(payload) }),
  deleteRule: (ruleId: string) =>
    request<{ deleted: boolean; rule_id: string }>(`/api/settings/rules/${ruleId}`, { method: "DELETE" }),

  // Profile, Rating & Heatmap
  getProfile: () => request<ProfileState>("/api/rating/profile"),
  getClientPresence: () => request<{ today: string; today_app_open: any; clients: any[] }>("/api/rating/clients"),
  recordAppOpen: (payload?: { date_str?: string; source?: string; client_id?: string; opened_at?: string }) =>
    request<any>("/api/rating/app-open", {
      method: "POST",
      body: JSON.stringify(payload || { source: "web", client_id: "web" }),
    }),
  getMorningSettlement: () => request<MorningSettlement>("/api/rating/morning-settlement"),
  ackMorningSettlement: (eventIds?: string[], dates?: string[], clientId: string = "web") =>
    request<{ acknowledged: number }>("/api/rating/morning-settlement/ack", {
      method: "POST",
      body: JSON.stringify({ event_ids: eventIds, dates, client_id: clientId, source: "web" }),
    }),
  getRatingHistory: () => request<{ quarters: any[]; seasons: any[]; years?: number[] }>("/api/rating/history"),
  getHeatmap: (year?: number) =>
    request<any[]>(year !== undefined ? `/api/rating/heatmap?year=${year}` : "/api/rating/heatmap"),
  getRatingEvents: (limit: number = 50, periodId?: string) =>
    request<any[]>(
      periodId
        ? `/api/rating/events?limit=${limit}&period_id=${encodeURIComponent(periodId)}`
        : `/api/rating/events?limit=${limit}`
    ),

  // Feedback & Reflection
  getDailyFeedback: (dateStr: string, regenerate: boolean = false) =>
    request<any>(`/api/feedback/day/${dateStr}?regenerate=${regenerate}`),

  // Focus & Lemon direct controls
  completeFocus: (sessionId: string) =>
    request<any>("/api/focus/complete", {
      method: "POST",
      body: JSON.stringify({ session_id: sessionId }),
    }),
  toggleLemonDns: (enable?: boolean) =>
    request<any>("/api/focus/lemon/toggle", {
      method: "POST",
      body: JSON.stringify({ enable }),
    }),
  getLemonDns: () => request<any>("/api/lemon/dns"),
  getQuarantines: () => request<any[]>("/api/lemon/quarantines"),
  createQuarantine: (targetValue: string, durationMinutes: number = 60) =>
    request<any>("/api/lemon/quarantines", {
      method: "POST",
      body: JSON.stringify({ target_value: targetValue, duration_minutes: durationMinutes }),
    }),

  // Lifecycle
  triggerReconcile: () => request<any>("/api/lifecycle/reconcile", { method: "POST" }),
  getLifecycleJobs: () => request<any[]>("/api/lifecycle/jobs"),
};
