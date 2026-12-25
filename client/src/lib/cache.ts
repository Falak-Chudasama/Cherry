/**
 * Lightweight stale-while-revalidate localStorage cache for Cherry.
 * Guarantees instant paint of the active day, running quarter/period,
 * accountability state, and profile on every page reload.
 */

const PREFIX = 'cherry_cache_v1:';

export function readCache<T>(key: string): T | null {
  try {
    const raw = window.localStorage.getItem(PREFIX + key);
    if (!raw) return null;
    return JSON.parse(raw) as T;
  } catch {
    return null;
  }
}

export function writeCache<T>(key: string, value: T): void {
  try {
    window.localStorage.setItem(PREFIX + key, JSON.stringify(value));
  } catch {
    // Ignore storage quota or private browsing errors
  }
}

export function hasCacheKey(key: string): boolean {
  try {
    return window.localStorage.getItem(PREFIX + key) !== null;
  } catch {
    return false;
  }
}

export const cacheKeys = {
  meta: 'meta',
  availablePeriods: 'available_periods',
  dayTasks: (dateStr: string) => `day_tasks:${dateStr}`,
  periodTasks: (periodId: string) => `period_tasks:${periodId}`,
  periodAccountability: (periodId: string) => `period_acc:${periodId}`,
  periodSummary: (periodId: string) => `period_summary:${periodId}`,
  settings: 'settings',
  profile: 'profile',
  ratingHistory: 'rating_history',
  heatmap: (year: number) => `heatmap:${year}`,
  ratingEvents: 'rating_events',
};
