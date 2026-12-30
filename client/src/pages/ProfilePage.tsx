import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Award,
  TrendingUp,
  ChevronLeft,
  ChevronRight,
  Loader2,
  Flame,
  Calendar,
} from 'lucide-react';
import { api } from '../lib/api';
import { parsePeriodMeta } from '../lib/calendar';
import { readCache, writeCache, cacheKeys } from '../lib/cache';
import { useEcosystem } from '../context/EcosystemContext';
import { useTheme } from '../components/ui/ThemeProvider';
import { useSlidingIndicator } from '../hooks/useSlidingIndicator';
import { normalizeTier } from '../lib/tier';
import { playScroll } from '../lib/sound';
import { RatingEvent, TierName } from '../types';

const TIER_COLORS: Record<TierName, string> = {
  Professional: '#FFE7AE',
  Hardened: '#FFAF5D',
  Violent: '#A662D4',
  Psycho: '#79788D',
};

const TIER_PAGE_TINT: Record<
  'light' | 'dark',
  Record<TierName, { surface: string; well: string; rim: string }>
> = {
  light: {
    Psycho: { surface: '#FFFFFF', well: '#EFEFF2', rim: 'rgba(121, 120, 141, 0.14)' },
    Violent: { surface: '#FFFFFF', well: '#F3EDF8', rim: 'rgba(166, 98, 212, 0.14)' },
    Hardened: { surface: '#FFFFFF', well: '#F7F1EB', rim: 'rgba(255, 175, 93, 0.16)' },
    Professional: { surface: '#FFFFFF', well: '#F9F5EA', rim: 'rgba(217, 167, 38, 0.15)' },
  },
  dark: {
    Psycho: { surface: '#252527', well: '#1D1D1E', rim: 'rgba(121, 120, 141, 0.18)' },
    Violent: { surface: '#28212B', well: '#1E1A20', rim: 'rgba(166, 98, 212, 0.18)' },
    Hardened: { surface: '#2C261F', well: '#201C18', rim: 'rgba(255, 175, 93, 0.16)' },
    Professional: { surface: '#2B2924', well: '#1F1E1A', rim: 'rgba(255, 231, 174, 0.16)' },
  },
};

const MIN_YEAR = 2026;

interface HistoryPoint {
  id: string;
  label: string;
  year?: number;
  month?: number;
  period_type?: string;
  start_date?: string;
  end_date?: string;
  avg_rating?: number;
  avg_percent?: number;
  avg_tier?: TierName;
  end_rating: number;
  end_percent: number;
  end_tier: TierName;
  scale_max: number;
  days_count?: number;
  is_live?: boolean;
}

interface HeatmapEntry {
  date_str: string;
  period_id: string;
  end_rating: number;
  end_percent: number;
  end_tier: TierName;
  net_delta: number;
  period_delta?: number;
  app_opened: boolean;
  is_bad_day: boolean;
  is_settled?: boolean;
}

const MONTH_LABELS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

function formatSigned(val: number): string {
  const rounded = Math.round(val * 100) / 100;
  if (rounded > 0) return `+${rounded}`;
  if (rounded < 0) return `${rounded}`;
  return '0';
}

function getNetGainColor(netDelta: number, isDark: boolean): string {
  const d = Number(netDelta) || 0;
  const maxAbs = 5.0;
  if (Math.abs(d) < 0.005) {
    return isDark ? '#44443F' : '#CFCFC9';
  }
  const intensity = Math.min(1, Math.max(0.18, Math.abs(d) / maxAbs));
  if (d > 0) {
    const [r0, g0, b0] = isDark ? [45, 74, 54] : [187, 247, 208];
    const [r1, g1, b1] = [34, 197, 94];
    const r = Math.round(r0 + (r1 - r0) * intensity);
    const g = Math.round(g0 + (g1 - g0) * intensity);
    const b = Math.round(b0 + (b1 - b0) * intensity);
    return `rgb(${r}, ${g}, ${b})`;
  }
  const [r0, g0, b0] = isDark ? [84, 43, 45] : [254, 202, 202];
  const [r1, g1, b1] = [239, 68, 68];
  const r = Math.round(r0 + (r1 - r0) * intensity);
  const g = Math.round(g0 + (g1 - g0) * intensity);
  const b = Math.round(b0 + (b1 - b0) * intensity);
  return `rgb(${r}, ${g}, ${b})`;
}

function getDayInPeriodLabel(dateStr: string): string {
  const parts = (dateStr || '').split('-').map(Number);
  if (parts.length !== 3 || parts.some(Number.isNaN)) return dateStr;
  const day = parts[2];
  const dayNum =
    day <= 7 ? day : day <= 14 ? day - 7 : day <= 21 ? day - 14 : day <= 28 ? day - 21 : day - 28;
  return `Day ${dayNum}`;
}

export const ProfilePage: React.FC = () => {
  const { profileState, workspaceRevision, todayStr, activeQuarterId } = useEcosystem();
  const { isDark } = useTheme();
  const currentPeriodMeta = useMemo(() => parsePeriodMeta(activeQuarterId), [activeQuarterId]);

  const currentYear = useMemo(() => {
    const y = parseInt((todayStr || '').slice(0, 4), 10);
    return Number.isNaN(y) ? new Date().getFullYear() : y;
  }, [todayStr]);
  const maxYear = Math.max(MIN_YEAR, currentYear);

  const cachedHist = readCache<{ quarters: HistoryPoint[]; seasons: HistoryPoint[]; years?: number[] }>(
    cacheKeys.ratingHistory
  );
  const initialYear = Math.min(maxYear, Math.max(MIN_YEAR, currentYear));
  const cachedHeat = readCache<HeatmapEntry[]>(cacheKeys.heatmap(initialYear));
  const cachedEvents = readCache<RatingEvent[]>(cacheKeys.ratingEvents);

  const [graphMode, setGraphMode] = useState<'quarters' | 'seasons'>('quarters');
  const [graphYear, setGraphYear] = useState<number>(initialYear);
  const [graphAllTime, setGraphAllTime] = useState<boolean>(false);
  const [historyYears, setHistoryYears] = useState<number[]>(cachedHist?.years || [MIN_YEAR, maxYear]);
  const [heatmapYear, setHeatmapYear] = useState<number>(initialYear);
  const [quarterSeries, setQuarterSeries] = useState<HistoryPoint[]>(cachedHist?.quarters || []);
  const [seasonSeries, setSeasonSeries] = useState<HistoryPoint[]>(cachedHist?.seasons || []);
  const [heatmapData, setHeatmapData] = useState<HeatmapEntry[]>(cachedHeat || []);
  const [events, setEvents] = useState<RatingEvent[]>(cachedEvents || []);
  const [loading, setLoading] = useState(!cachedHist && !cachedHeat && !cachedEvents);
  const [selectedIdx, setSelectedIdx] = useState<number | null>(null);
  const [hoveredDay, setHoveredDay] = useState<HeatmapEntry | null>(null);
  const svgRef = useRef<SVGSVGElement | null>(null);

  const {
    containerRef: graphTabContainerRef,
    setItemRef: setGraphTabItemRef,
    pillStyle: graphTabPillStyle,
    getItemTextStyle: getGraphTabTextStyle,
  } = useSlidingIndicator(graphMode, {
    itemColors: {
      quarters: isDark ? '#F5F5F4' : '#1C1917',
      seasons: isDark ? '#F5F5F4' : '#1C1917',
    },
    onSelect: (k) => {
      playScroll();
      setSelectedIdx(null);
      setGraphMode(k as 'quarters' | 'seasons');
    },
  });

  useEffect(() => {
    let cancelled = false;
    const diskHeat = readCache<HeatmapEntry[]>(cacheKeys.heatmap(heatmapYear));
    if (diskHeat) {
      setHeatmapData(diskHeat);
      setLoading(false);
    }
    const load = async () => {
      if (!diskHeat) setLoading(true);
      try {
        const [histRes, heatRes, evRes] = await Promise.allSettled([
          api.getRatingHistory(),
          api.getHeatmap(heatmapYear),
          api.getRatingEvents(80, activeQuarterId),
        ]);
        if (cancelled) return;
        if (histRes.status === 'fulfilled') {
          const q = histRes.value.quarters || [];
          const s = histRes.value.seasons || [];
          const ys = Array.from(new Set([MIN_YEAR, maxYear, ...(histRes.value.years || [])])).sort(
            (a, b) => a - b
          );
          setQuarterSeries(q);
          setSeasonSeries(s);
          setHistoryYears(ys);
          writeCache(cacheKeys.ratingHistory, { quarters: q, seasons: s, years: ys });
        }
        if (heatRes.status === 'fulfilled') {
          const h = heatRes.value || [];
          setHeatmapData(h);
          writeCache(cacheKeys.heatmap(heatmapYear), h);
        }
        if (evRes.status === 'fulfilled') {
          const ev = evRes.value || [];
          setEvents(ev);
          writeCache(cacheKeys.ratingEvents, ev);
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    };
    load();
    return () => {
      cancelled = true;
    };
  }, [heatmapYear, workspaceRevision, activeQuarterId, maxYear]);

  const profile = profileState;
  const activeTier: TierName = normalizeTier(profile?.current_tier);
  const tierColor = TIER_COLORS[activeTier];
  const tint = TIER_PAGE_TINT[isDark ? 'dark' : 'light'][activeTier];
  const currentPercent = profile?.current_percent ?? 60;
  const currentRating = profile?.current_rating ?? 60;
  const scaleMax = profile?.scale_max ?? 100;
  const peakTier: TierName = normalizeTier(profile?.peak_tier, activeTier);
  const peakPercent = profile?.peak_percent ?? currentPercent;

  const panelStyle: React.CSSProperties = {
    backgroundColor: tint.surface,
    borderColor: tint.rim,
  };
  const wellStyle: React.CSSProperties = {
    backgroundColor: tint.well,
  };

  // Resolve available years for Progression chart
  const availableYears = useMemo(() => {
    const s = new Set<number>([MIN_YEAR, maxYear, ...historyYears]);
    [...quarterSeries, ...seasonSeries].forEach((pt) => {
      const y = pt.year ?? parseInt((pt.id || '').slice(0, 4), 10);
      if (!Number.isNaN(y) && y >= MIN_YEAR) s.add(y);
    });
    return Array.from(s).sort((a, b) => a - b);
  }, [historyYears, quarterSeries, seasonSeries, maxYear]);
  const minGraphYear = availableYears[0] ?? MIN_YEAR;
  const maxGraphYear = availableYears[availableYears.length - 1] ?? maxYear;

  const activeSeries = useMemo(() => {
    const raw = graphMode === 'quarters' ? quarterSeries : seasonSeries;
    const normalized = raw.map((pt) => {
      const y = pt.year ?? parseInt((pt.id || '').slice(0, 4), 10);
      const avgPct = pt.avg_percent ?? pt.end_percent;
      const endTier: TierName = normalizeTier(pt.end_tier, activeTier);
      const avgTier: TierName = normalizeTier(pt.avg_tier, endTier);
      return {
        ...pt,
        year: Number.isNaN(y) ? currentYear : y,
        avg_percent: avgPct,
        avg_tier: avgTier,
        end_tier: endTier,
      };
    });
    const filtered = graphAllTime ? normalized : normalized.filter((pt) => pt.year === graphYear);
    if (filtered.length > 0) return filtered;
    if (!graphAllTime && graphYear !== currentYear) return [];
    return [
      {
        id: activeQuarterId,
        label: currentPeriodMeta.label,
        year: currentYear,
        avg_percent: currentPercent,
        avg_tier: activeTier,
        end_rating: currentRating,
        end_percent: currentPercent,
        end_tier: activeTier,
        scale_max: scaleMax,
        is_live: true,
      },
    ];
  }, [
    graphMode,
    graphAllTime,
    graphYear,
    quarterSeries,
    seasonSeries,
    currentYear,
    activeQuarterId,
    currentPeriodMeta.label,
    currentPercent,
    activeTier,
    currentRating,
    scaleMax,
  ]);

  const tierLineColor = (t: TierName) => {
    if (isDark) return TIER_COLORS[t];
    if (t === 'Professional') return '#D9A726';
    if (t === 'Hardened') return '#FF9B35';
    return TIER_COLORS[t];
  };

  // Minimal SVG chart layout + adaptive Y range (min span 20pts)
  const chartW = 720;
  const chartH = 210;
  const padX = 28;
  const padY = 28;
  const plotW = chartW - padX * 2;
  const plotH = chartH - padY * 2;

  const { yMin, yMax } = useMemo(() => {
    if (activeSeries.length === 0) return { yMin: 50, yMax: 80 };
    const vals = activeSeries.map((pt) => pt.avg_percent ?? pt.end_percent);
    const rawMin = Math.min(...vals);
    const rawMax = Math.max(...vals);
    let lo = Math.max(0, rawMin - 6);
    let hi = Math.min(100, rawMax + 6);
    if (hi - lo < 20) {
      const mid = (rawMin + rawMax) * 0.5;
      lo = Math.max(0, mid - 10);
      hi = Math.min(100, lo + 20);
      if (hi - lo < 20) lo = Math.max(0, hi - 20);
    }
    return { yMin: lo, yMax: hi };
  }, [activeSeries]);

  const ySpan = Math.max(1, yMax - yMin);
  const pctToY = (pct: number) => padY + plotH - (Math.max(0, Math.min(1, (pct - yMin) / ySpan))) * plotH;
  const idxToX = (i: number, total: number) =>
    total <= 1 ? padX + plotW / 2 : padX + (i / (total - 1)) * plotW;

  const activeSelectedIdx =
    selectedIdx !== null && selectedIdx >= 0 && selectedIdx < activeSeries.length ? selectedIdx : null;
  const activeSelectedPt = activeSelectedIdx !== null ? activeSeries[activeSelectedIdx] : null;

  const selectNearestFromPointer = (clientX: number) => {
    if (!svgRef.current || activeSeries.length === 0) return;
    if (activeSeries.length === 1) {
      setSelectedIdx(0);
      return;
    }
    const rect = svgRef.current.getBoundingClientRect();
    const xSvg = ((clientX - rect.left) / Math.max(1, rect.width)) * chartW;
    const frac = Math.max(0, Math.min(1, (xSvg - padX) / Math.max(1, plotW)));
    const idx = Math.round(frac * (activeSeries.length - 1));
    setSelectedIdx(Math.max(0, Math.min(activeSeries.length - 1, idx)));
  };

  // Tooltip anchoring percentages for clean responsive floating box with arrow pointer
  const tooltipStyle = useMemo(() => {
    if (activeSelectedIdx === null || !activeSelectedPt) return null;
    const cx = idxToX(activeSelectedIdx, activeSeries.length);
    const cy = pctToY(activeSelectedPt.avg_percent ?? activeSelectedPt.end_percent);
    const leftPct = (cx / chartW) * 100;
    const topPct = (cy / chartH) * 100;
    const clampedLeftPct = Math.max(16, Math.min(84, leftPct));
    const showBelow = cy < chartH * 0.48;
    const arrowOffsetPct = Math.max(12, Math.min(88, 50 + (leftPct - clampedLeftPct) * 2.1));
    return {
      leftPct: clampedLeftPct,
      topPct,
      showBelow,
      arrowOffsetPct,
    };
  }, [activeSelectedIdx, activeSelectedPt, activeSeries.length, yMin, ySpan]);

  // Build year heatmap grid grouped by month
  const heatmapByDate = useMemo(() => {
    const map = new Map<string, HeatmapEntry>();
    for (const item of heatmapData) {
      map.set(item.date_str, item);
    }
    return map;
  }, [heatmapData]);

  const monthGrids = useMemo(() => {
    const pad2 = (n: number) => String(n).padStart(2, '0');
    const startIdx = heatmapYear === MIN_YEAR ? 11 : 0;
    return MONTH_LABELS.map((monthName, monthIdx) => ({ monthName, monthIdx }))
      .slice(startIdx)
      .map(({ monthName, monthIdx }) => {
        const monthNum = monthIdx + 1;
        const daysInMonth = new Date(heatmapYear, monthNum, 0).getDate();
        const firstWeekday = new Date(heatmapYear, monthIdx, 1).getDay();

        const cells: Array<{ dateStr: string | null; entry: HeatmapEntry | null }> = [];
        for (let i = 0; i < firstWeekday; i++) {
          cells.push({ dateStr: null, entry: null });
        }
        for (let d = 1; d <= daysInMonth; d++) {
          const ds = `${heatmapYear}-${pad2(monthNum)}-${pad2(d)}`;
          cells.push({ dateStr: ds, entry: heatmapByDate.get(ds) || null });
        }
        while (cells.length % 7 !== 0) {
          cells.push({ dateStr: null, entry: null });
        }

        const weeks: Array<typeof cells> = [];
        for (let i = 0; i < cells.length; i += 7) {
          weeks.push(cells.slice(i, i + 7));
        }
        return { monthName, weeks };
      });
  }, [heatmapYear, heatmapByDate]);

  const heatStats = useMemo(() => {
    const visibleData = heatmapData.filter((d) => d.date_str >= '2026-12-01');
    const activeDays = visibleData.filter((d) => d.app_opened).length;
    let maxStreak = 0;
    let streak = 0;
    const sorted = [...visibleData].sort((a, b) => a.date_str.localeCompare(b.date_str));
    for (const d of sorted) {
      if (d.app_opened && !d.is_bad_day) {
        streak += 1;
        if (streak > maxStreak) maxStreak = streak;
      } else {
        streak = 0;
      }
    }
    return {
      settledDays: visibleData.filter((d) => d.is_settled !== false).length,
      activeDays,
      maxStreak,
    };
  }, [heatmapData]);

  const canGoPrevHeatYear = heatmapYear > MIN_YEAR;
  const canGoNextHeatYear = heatmapYear < maxYear;
  const canGoPrevGraphYear = !graphAllTime && graphYear > minGraphYear;
  const canGoNextGraphYear = !graphAllTime && graphYear < maxGraphYear;

  const emptySquareColor = isDark ? '#32322E' : '#E2E2DE';

  return (
    <main className="mx-auto w-full max-w-4xl px-4 sm:px-6 py-6 sm:py-8 space-y-5">
      {/* Header Row */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-3">
        <div>
          <h1 className="font-display text-[28px] sm:text-[32px] font-semibold tracking-[-0.025em] text-ink-primary">
            Profile
          </h1>
        </div>
      </div>

      {/* Hero Profile Card — real tier GIF inside thin 1px circle (no animations) */}
      <section className="box-panel rounded-[20px] p-5 sm:p-6 flex items-center gap-5 sm:gap-6" style={panelStyle}>
        <div
          className="h-20 w-20 sm:h-24 sm:w-24 rounded-full flex items-center justify-center shrink-0 overflow-hidden"
          style={{
            backgroundColor: tint.well,
            boxShadow: `inset 0 0 0 1px ${tierColor}`,
          }}
        >
          <img
            src={`/gifs/${activeTier.toLowerCase()}-gif.gif`}
            alt={activeTier}
            className="h-14 w-14 sm:h-16 sm:w-16 object-contain translate-y-[3px]"
          />
        </div>

        <div className="space-y-2 min-w-0">
          <div className="flex items-center gap-2.5 flex-wrap">
            <h2 className="font-display text-[22px] sm:text-[26px] font-semibold leading-none tracking-[-0.02em] text-ink-primary">
              {activeTier}
            </h2>
            <span
              className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-medium text-ink-secondary"
              style={wellStyle}
            >
              <Award className="h-3 w-3 text-ink-muted" />
              <span className="tabular-nums">
                Peak: {peakTier} ({peakPercent}%)
              </span>
            </span>
          </div>

          <div className="flex items-baseline gap-2">
            <span className="text-3xl sm:text-4xl font-semibold tabular-nums tracking-tight text-ink-primary">
              {currentPercent}%
            </span>
          </div>

          <div className="w-48 sm:w-64 h-2 rounded-full overflow-hidden" style={wellStyle}>
            <div
              className="h-full rounded-full transition-all duration-300"
              style={{
                width: `${Math.max(2, Math.min(100, currentPercent))}%`,
                backgroundColor: tierColor,
              }}
            />
          </div>
        </div>
      </section>

      {/* Progression Chart (Quarters | Seasons, < Year > + All time, minimal line + crosshair tooltip with tier PNG) */}
      <section className="box-panel rounded-[20px] p-5 space-y-4" style={panelStyle}>
        <div className="flex flex-col gap-3">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <TrendingUp className="h-4 w-4 text-ink-secondary" />
              <h2 className="text-[14.5px] font-semibold text-ink-primary">
                {graphAllTime ? 'Progression · All time' : `Progression · ${graphYear}`}
              </h2>
            </div>

            <div
              ref={graphTabContainerRef}
              className="box-well relative inline-flex items-center gap-0.5 p-1 rounded-full self-start sm:self-auto"
              style={wellStyle}
            >
              <div
                className="absolute top-0 left-0 rounded-full bg-[#222222] dark:bg-[#F4F3EF] pointer-events-none"
                style={graphTabPillStyle}
                aria-hidden="true"
              />
              {(['quarters', 'seasons'] as const).map((mode) => (
                <button
                  key={mode}
                  type="button"
                  ref={setGraphTabItemRef(mode)}
                  style={getGraphTabTextStyle(
                    mode,
                    isDark ? '#121211' : '#FFFFFF',
                    isDark ? '#B3B0A8' : '#55534D'
                  )}
                  onClick={() => {
                    playScroll();
                    setSelectedIdx(null);
                    setGraphMode(mode);
                  }}
                  className="relative z-10 h-8 px-3.5 rounded-full text-[13px] font-medium transition-colors duration-300"
                >
                  {mode === 'quarters' ? 'Quarters' : 'Seasons'}
                </button>
              ))}
            </div>
          </div>

          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-1.5">
              <button
                type="button"
                disabled={!canGoPrevGraphYear && !graphAllTime}
                onClick={() => {
                  setGraphAllTime(false);
                  setGraphYear((y) => (canGoPrevGraphYear ? Math.max(minGraphYear, y - 1) : minGraphYear));
                  setSelectedIdx(null);
                }}
                className="btn-secondary h-8 w-8 px-0"
                aria-label="Previous progression year"
              >
                <ChevronLeft className="h-4 w-4" />
              </button>
              <span className="tabular-nums text-[13px] font-semibold px-2 text-ink-primary">
                {graphAllTime ? 'All' : graphYear}
              </span>
              <button
                type="button"
                disabled={!canGoNextGraphYear}
                onClick={() => {
                  if (canGoNextGraphYear) {
                    setGraphYear((y) => Math.min(maxGraphYear, y + 1));
                    setSelectedIdx(null);
                  }
                }}
                className="btn-secondary h-8 w-8 px-0"
                aria-label="Next progression year"
              >
                <ChevronRight className="h-4 w-4" />
              </button>
            </div>

            <button
              type="button"
              onClick={() => {
                playScroll();
                setGraphAllTime((prev) => !prev);
                setSelectedIdx(null);
              }}
              className="h-8 px-3 rounded-full text-[12px] font-medium transition-colors border"
              style={
                graphAllTime
                  ? {
                      backgroundColor: isDark ? `${tierColor}33` : `${tierColor}2E`,
                      borderColor: tierColor,
                      color: isDark ? '#F4F3EF' : '#171715',
                    }
                  : {
                      backgroundColor: tint.well,
                      borderColor: 'transparent',
                      color: isDark ? '#8C8980' : '#6D6A63',
                    }
              }
            >
              All time
            </button>
          </div>
        </div>

        <div className="box-well relative rounded-[14px] p-3.5" style={wellStyle}>
          {activeSeries.length === 0 ? (
            <div className="h-44 flex items-center justify-center text-[13px] text-ink-muted">
              No {graphMode} recorded for {graphYear}.
            </div>
          ) : (
            <>
              <div className="relative w-full">
                <svg
                  ref={svgRef}
                  viewBox={`0 0 ${chartW} ${chartH}`}
                  className="w-full h-48 sm:h-56 overflow-visible touch-none cursor-pointer"
                  role="img"
                  aria-label="Rating progression line graph"
                  onClick={(e) => selectNearestFromPointer(e.clientX)}
                  onMouseMove={(e) => {
                    if (e.buttons === 1 || selectedIdx === null) {
                      selectNearestFromPointer(e.clientX);
                    }
                  }}
                  onMouseLeave={() => setSelectedIdx(null)}
                >
                  {/* Minimal continuous polyline */}
                  {activeSeries.length > 1 &&
                    activeSeries.slice(1).map((pt, idx) => {
                      const prev = activeSeries[idx];
                      const x1 = idxToX(idx, activeSeries.length);
                      const y1 = pctToY(prev.avg_percent ?? prev.end_percent);
                      const x2 = idxToX(idx + 1, activeSeries.length);
                      const y2 = pctToY(pt.avg_percent ?? pt.end_percent);
                      const strokeColor = tierLineColor(pt.avg_tier ?? pt.end_tier);
                      return (
                        <line
                          key={`seg-${prev.id}-${pt.id}-${idx}`}
                          x1={x1}
                          y1={y1}
                          x2={x2}
                          y2={y2}
                          stroke={strokeColor}
                          strokeWidth={2.75}
                          strokeLinecap="round"
                        />
                      );
                    })}

                  {/* Subtle resting point dots so every point is visible */}
                  {activeSeries.map((pt, idx) => {
                    if (activeSelectedIdx === idx) return null;
                    const cx = idxToX(idx, activeSeries.length);
                    const cy = pctToY(pt.avg_percent ?? pt.end_percent);
                    const col = tierLineColor(pt.avg_tier ?? pt.end_tier);
                    return (
                      <g key={`dot-${pt.id}-${idx}`}>
                        <circle cx={cx} cy={cy} r={4.5} fill={tint.well} />
                        <circle cx={cx} cy={cy} r={activeSeries.length === 1 ? 5 : 3} fill={col} />
                      </g>
                    );
                  })}

                  {/* Vertical hairline crosshair + glowing halo + crisp white dot */}
                  {activeSelectedIdx !== null && activeSelectedPt && (() => {
                    const cx = idxToX(activeSelectedIdx, activeSeries.length);
                    const cy = pctToY(activeSelectedPt.avg_percent ?? activeSelectedPt.end_percent);
                    const col = tierLineColor(activeSelectedPt.avg_tier ?? activeSelectedPt.end_tier);
                    return (
                      <g>
                        <line
                          x1={cx}
                          y1={8}
                          x2={cx}
                          y2={chartH - 8}
                          stroke={col}
                          strokeOpacity={0.5}
                          strokeWidth={1.2}
                        />
                        <circle cx={cx} cy={cy} r={14} fill={col} fillOpacity={0.26} />
                        <circle cx={cx} cy={cy} r={6} fill="#FFFFFF" stroke={col} strokeWidth={2.2} />
                      </g>
                    );
                  })()}
                </svg>

                {/* Floating tooltip with tier PNG + pointer triangle */}
                {activeSelectedPt && tooltipStyle && (() => {
                  const tipTier = activeSelectedPt.avg_tier ?? activeSelectedPt.end_tier;
                  const tipColor = TIER_COLORS[tipTier];
                  const avgVal = activeSelectedPt.avg_percent ?? activeSelectedPt.end_percent;
                  return (
                    <div
                      className="pointer-events-none absolute z-20"
                      style={{
                        left: `${tooltipStyle.leftPct}%`,
                        top: `${tooltipStyle.topPct}%`,
                        transform: tooltipStyle.showBelow
                          ? 'translate(-50%, 16px)'
                          : 'translate(-50%, calc(-100% - 16px))',
                      }}
                    >
                      <div
                        className="relative flex items-center gap-2.5 rounded-[10px] px-3 py-2 shadow-lg min-w-[152px]"
                        style={{
                          backgroundColor: isDark ? '#282725' : '#1F1E1C',
                          border: `1px solid ${tipColor}88`,
                        }}
                      >
                        <span
                          className="absolute h-2.5 w-2.5 rotate-45"
                          style={{
                            left: `${tooltipStyle.arrowOffsetPct}%`,
                            marginLeft: '-5px',
                            backgroundColor: isDark ? '#282725' : '#1F1E1C',
                            ...(tooltipStyle.showBelow
                              ? {
                                  top: '-5.5px',
                                  borderTop: `1px solid ${tipColor}88`,
                                  borderLeft: `1px solid ${tipColor}88`,
                                }
                              : {
                                  bottom: '-5.5px',
                                  borderBottom: `1px solid ${tipColor}88`,
                                  borderRight: `1px solid ${tipColor}88`,
                                }),
                          }}
                        />
                        <img
                          src={`/profile-icons/${tipTier.toLowerCase()}.png`}
                          alt={tipTier}
                          className="h-7 w-7 rounded-full object-contain shrink-0"
                        />
                        <div className="min-w-0 leading-tight">
                          <div className="text-[11px] font-medium text-[#D6D3CD] whitespace-nowrap">
                            {activeSelectedPt.label}
                            {activeSelectedPt.is_live ? ' · Live' : ''}
                          </div>
                          <div className="text-[13px] font-semibold tabular-nums text-white whitespace-nowrap">
                            Avg {avgVal}%
                          </div>
                          <div
                            className="text-[10.5px] tabular-nums whitespace-nowrap"
                            style={{ color: tipColor }}
                          >
                            {tipTier} · End {activeSelectedPt.end_percent}%
                          </div>
                        </div>
                      </div>
                    </div>
                  );
                })()}
              </div>

              {/* Clean minimal X-axis labels */}
              <div className="flex items-center justify-between text-[11px] tabular-nums text-ink-muted px-1 mt-1 gap-2">
                {activeSeries.length === 1 ? (
                  <>
                    <span />
                    <span>{activeSeries[0].label}</span>
                    <span />
                  </>
                ) : graphAllTime ? (
                  <>
                    <span>{activeSeries[0].year}</span>
                    <span>{activeSeries[activeSeries.length - 1].year}</span>
                  </>
                ) : (
                  <>
                    <span>{activeSeries[0].label}</span>
                    <span>{activeSeries[activeSeries.length - 1].label}</span>
                  </>
                )}
              </div>
            </>
          )}
        </div>
      </section>

      {/* Red -> Green Consistency Heatmap */}
      <section className="box-panel rounded-[20px] p-5 space-y-4" style={panelStyle}>
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div>
            <div className="flex items-center gap-2">
              <Calendar className="h-4 w-4 text-ink-secondary" />
              <h2 className="text-[14.5px] font-semibold text-ink-primary">
                Discipline heatmap
              </h2>
            </div>
            <p className="text-[12px] text-ink-muted mt-0.5 tabular-nums">
              {heatStats.settledDays} settled · {heatStats.activeDays} active · {heatStats.maxStreak} best streak
            </p>
          </div>

          <div className="flex items-center gap-1.5">
            <button
              type="button"
              disabled={!canGoPrevHeatYear}
              onClick={() => canGoPrevHeatYear && setHeatmapYear((y) => Math.max(MIN_YEAR, y - 1))}
              className="btn-secondary h-8 w-8 px-0"
              aria-label="Previous year"
            >
              <ChevronLeft className="h-4 w-4" />
            </button>
            <span className="tabular-nums text-[13px] font-semibold px-2 text-ink-primary">
              {heatmapYear}
            </span>
            <button
              type="button"
              disabled={!canGoNextHeatYear}
              onClick={() => canGoNextHeatYear && setHeatmapYear((y) => Math.min(maxYear, y + 1))}
              className="btn-secondary h-8 w-8 px-0"
              aria-label="Next year"
            >
              <ChevronRight className="h-4 w-4" />
            </button>
          </div>
        </div>

        <div className="box-well rounded-[14px] p-4 space-y-3 overflow-x-auto" style={wellStyle}>
          <div className="h-4 text-xs tabular-nums text-stone-600 dark:text-stone-300 flex items-center justify-between">
            {hoveredDay ? (
              <>
                <span className="font-medium text-stone-800 dark:text-stone-100">
                  {hoveredDay.date_str}
                </span>
                <span>
                  {hoveredDay.period_id
                    ? `${formatSigned(hoveredDay.net_delta)} net${
                        hoveredDay.is_settled === false ? ' · Live' : ''
                      }${
                        hoveredDay.period_delta
                          ? ` · Period close ${formatSigned(hoveredDay.period_delta)}`
                          : ''
                      }${hoveredDay.is_bad_day ? ' · Bad day' : ''}${
                        !hoveredDay.app_opened && hoveredDay.is_settled !== false ? ' · No login' : ''
                      }`
                    : 'No activity'}
                </span>
              </>
            ) : (
              <span />
            )}
          </div>

          <div className="flex items-start gap-2.5 min-w-max">
            {monthGrids.map(({ monthName, weeks }) => (
              <div key={monthName} className="flex flex-col items-center gap-1.5">
                <div className="flex gap-1">
                  {weeks.map((week, wIdx) => (
                    <div key={wIdx} className="flex flex-col gap-1">
                      {week.map((cell, dIdx) => {
                        if (!cell.dateStr) {
                          return <div key={dIdx} className="h-3 w-3 rounded-[2px] bg-transparent" />;
                        }
                        const bg = cell.entry
                          ? getNetGainColor(cell.entry.net_delta, isDark)
                          : emptySquareColor;
                        return (
                          <div
                            key={cell.dateStr}
                            onMouseEnter={() =>
                              setHoveredDay(
                                cell.entry || {
                                  date_str: cell.dateStr!,
                                  period_id: '',
                                  end_rating: 0,
                                  end_percent: 0,
                                  end_tier: 'Psycho',
                                  net_delta: 0,
                                  period_delta: 0,
                                  app_opened: false,
                                  is_bad_day: false,
                                  is_settled: false,
                                }
                              )
                            }
                            onMouseLeave={() => setHoveredDay(null)}
                            className="h-3 w-3 rounded-[2px] transition-transform hover:scale-125"
                            style={{ backgroundColor: bg }}
                            title={
                              cell.entry
                                ? `${cell.dateStr}: ${formatSigned(cell.entry.net_delta)} net${
                                    cell.entry.is_settled === false ? ' (Live)' : ''
                                  }`
                                : `${cell.dateStr}: No activity`
                            }
                          />
                        );
                      })}
                    </div>
                  ))}
                </div>
                <span className="text-[11px] text-stone-500 dark:text-stone-400">{monthName}</span>
              </div>
            ))}
          </div>
        </div>
      </section>

      {/* Current Period Activity Ledger (tagged by Quarter day) */}
      <section className="box-panel rounded-[20px] overflow-hidden" style={panelStyle}>
        <div className="px-4 py-3 border-b border-divider flex items-center gap-2">
          <Flame className="h-4 w-4 text-ink-secondary" />
          <h2 className="text-[14.5px] font-semibold text-ink-primary">
            Activity · {currentPeriodMeta.label}
          </h2>
        </div>

        {(() => {
          const periodEvents = events.filter((ev) => ev.period_id === activeQuarterId);
          if (loading && periodEvents.length === 0) {
            return (
              <div className="p-6 flex justify-center">
                <Loader2 className="h-5 w-5 animate-spin text-ink-muted" />
              </div>
            );
          }
          if (periodEvents.length === 0) {
            return (
              <div className="p-6 text-[13px] text-ink-muted text-center">
                No activity yet this period.
              </div>
            );
          }
          return (
            <div className="divide-y divide-divider max-h-80 overflow-y-auto">
              {periodEvents.map((ev) => (
                <div
                  key={ev.event_id}
                  className="px-4 py-3 flex items-center justify-between gap-3 text-[13px]"
                >
                  <div className="min-w-0">
                    <div className="font-medium text-ink-primary truncate">
                      {ev.description}
                    </div>
                    <div className="text-[11.5px] tabular-nums text-ink-muted">
                      {getDayInPeriodLabel(ev.date_str)}
                    </div>
                  </div>
                  <span
                    className="tabular-nums font-semibold shrink-0 px-2 py-0.5 rounded-[6px] text-[12px]"
                    style={{
                      backgroundColor: ev.delta >= 0 ? 'var(--positive-soft)' : 'var(--accent-soft)',
                      color: ev.delta >= 0 ? 'var(--positive)' : 'var(--tier-must-active)',
                    }}
                  >
                    {ev.delta >= 0 ? `+${ev.delta}%` : `${ev.delta}%`}
                  </span>
                </div>
              ))}
            </div>
          );
        })()}
      </section>
    </main>
  );
};
