import React, { useEffect, useMemo, useState } from 'react';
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
import { playScroll } from '../lib/sound';
import { RatingEvent, TierName } from '../types';

const TIER_COLORS: Record<TierName, string> = {
  Professional: '#FFE7AE',
  Soldier: '#FFAF5D',
  Reckless: '#A662D4',
  Rogue: '#79788D',
};

const MIN_HEATMAP_YEAR = 2026;

interface HistoryPoint {
  id: string;
  label: string;
  end_rating: number;
  end_percent: number;
  end_tier: TierName;
  scale_max: number;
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

/**
 * Diverging color scale centered at 0 net gain:
 * negative -> red shades, 0 -> neutral gray, positive -> green shades.
 */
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
  const maxHeatmapYear = Math.max(MIN_HEATMAP_YEAR, currentYear);

  const cachedHist = readCache<{ quarters: HistoryPoint[]; seasons: HistoryPoint[] }>(cacheKeys.ratingHistory);
  const initialHeatYear = Math.min(maxHeatmapYear, Math.max(MIN_HEATMAP_YEAR, currentYear));
  const cachedHeat = readCache<HeatmapEntry[]>(cacheKeys.heatmap(initialHeatYear));
  const cachedEvents = readCache<RatingEvent[]>(cacheKeys.ratingEvents);

  const [graphMode, setGraphMode] = useState<'quarters' | 'seasons'>('quarters');
  const [heatmapYear, setHeatmapYear] = useState<number>(initialHeatYear);
  const [quarterSeries, setQuarterSeries] = useState<HistoryPoint[]>(cachedHist?.quarters || []);
  const [seasonSeries, setSeasonSeries] = useState<HistoryPoint[]>(cachedHist?.seasons || []);
  const [heatmapData, setHeatmapData] = useState<HeatmapEntry[]>(cachedHeat || []);
  const [events, setEvents] = useState<RatingEvent[]>(cachedEvents || []);
  const [loading, setLoading] = useState(!cachedHist && !cachedHeat && !cachedEvents);
  const [hoveredIdx, setHoveredIdx] = useState<number | null>(null);
  const [hoveredDay, setHoveredDay] = useState<HeatmapEntry | null>(null);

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
      setHoveredIdx(null);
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
          setQuarterSeries(q);
          setSeasonSeries(s);
          writeCache(cacheKeys.ratingHistory, { quarters: q, seasons: s });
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
  }, [heatmapYear, workspaceRevision, activeQuarterId]);

  const profile = profileState;
  const activeTier: TierName = profile?.current_tier || 'Soldier';
  const tierColor = TIER_COLORS[activeTier];
  const currentPercent = profile?.current_percent ?? 60;
  const currentRating = profile?.current_rating ?? 60;
  const scaleMax = profile?.scale_max ?? 100;
  const peakTier: TierName = profile?.peak_tier || activeTier;
  const peakPercent = profile?.peak_percent ?? currentPercent;

  // Build graph points — always start from baseline 60% when no closed periods exist yet so a line renders immediately
  const activeSeries: HistoryPoint[] = useMemo(() => {
    const base = graphMode === 'quarters' ? quarterSeries : seasonSeries;
    const currentPt: HistoryPoint = {
      id: 'current',
      label: 'Current',
      end_rating: currentRating,
      end_percent: currentPercent,
      end_tier: activeTier,
      scale_max: scaleMax,
    };
    if (base.length === 0) {
      return [
        {
          id: 'start',
          label: 'Start',
          end_rating: 60,
          end_percent: 60,
          end_tier: 'Soldier',
          scale_max: scaleMax,
        },
        currentPt,
      ];
    }
    return [...base, currentPt];
  }, [graphMode, quarterSeries, seasonSeries, currentRating, currentPercent, activeTier, scaleMax]);

  const tierLineColor = (t: TierName) => {
    if (isDark) return TIER_COLORS[t];
    if (t === 'Professional') return '#D9A726';
    if (t === 'Soldier') return '#FF9B35';
    return TIER_COLORS[t];
  };

  // SVG chart dimensions
  const chartW = 720;
  const chartH = 210;
  const padX = 28;
  const padY = 22;
  const plotW = chartW - padX * 2;
  const plotH = chartH - padY * 2;

  const pctToY = (pct: number) => padY + plotH - (Math.max(0, Math.min(100, pct)) / 100) * plotH;
  const idxToX = (i: number, total: number) =>
    total <= 1 ? padX + plotW / 2 : padX + (i / (total - 1)) * plotW;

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
    const startIdx = heatmapYear === MIN_HEATMAP_YEAR ? 11 : 0; // Start from Dec 2026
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

  const canGoPrevYear = heatmapYear > MIN_HEATMAP_YEAR;
  const canGoNextYear = heatmapYear < maxHeatmapYear;

  const emptySquareColor = isDark ? '#32322E' : '#E2E2DE';
  const dotStrokeColor = isDark ? '#232320' : '#F4F4F2';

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

      {/* Hero Profile Card — Soft-shadow 20px, Tier GIF, Newsreader heading (no neon ring) */}
      <section className="box-panel rounded-[20px] p-5 sm:p-6 flex items-center gap-5 sm:gap-6">
        <div
          className="h-20 w-20 sm:h-24 sm:w-24 rounded-full bg-surface-subtle flex items-center justify-center shrink-0 overflow-hidden"
          style={{
            boxShadow: `inset 0 0 0 1.5px ${tierColor}`,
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
            <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-medium bg-surface-subtle text-ink-secondary">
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

          <div className="w-48 sm:w-64 h-2 rounded-full bg-divider overflow-hidden">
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

      {/* Progress Graph */}
      <section className="box-panel rounded-[20px] p-5 space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <TrendingUp className="h-4 w-4 text-ink-secondary" />
            <h2 className="text-[14.5px] font-semibold text-ink-primary">
              Rating progress
            </h2>
          </div>

          <div
            ref={graphTabContainerRef}
            className="box-well relative inline-flex items-center gap-0.5 p-1 rounded-full self-start sm:self-auto"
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
                  setHoveredIdx(null);
                  setGraphMode(mode);
                }}
                className="relative z-10 h-8 px-3.5 rounded-full text-[13px] font-medium transition-colors duration-300"
              >
                {mode === 'quarters' ? 'Quarters' : 'Seasons'}
              </button>
            ))}
          </div>
        </div>

        <div className="box-well relative rounded-[14px] p-3.5 overflow-x-auto">
          {/* Fixed-height hover readout so hovering never shifts chart layout */}
          <div className="h-5 mb-1 flex items-center justify-between text-xs tabular-nums px-1">
            {hoveredIdx !== null && activeSeries[hoveredIdx] ? (
              <>
                <span className="font-medium text-ink-primary">
                  {activeSeries[hoveredIdx].label}
                </span>
                <span className="text-ink-secondary">
                  <strong className="font-semibold text-ink-primary">
                    {activeSeries[hoveredIdx].end_percent}%
                  </strong>{' '}
                  · {activeSeries[hoveredIdx].end_tier}
                </span>
              </>
            ) : (
              <span />
            )}
          </div>

          <svg
            viewBox={`0 0 ${chartW} ${chartH}`}
            className="w-full h-48 sm:h-56 overflow-visible"
            role="img"
            aria-label="Rating percentage progression graph"
          >
            {/* Dashed Tier Threshold Lines */}
            {[
              { pct: 80, label: 'Professional 80%', color: isDark ? TIER_COLORS.Professional : '#D9A726' },
              { pct: 60, label: 'Soldier 60%', color: isDark ? TIER_COLORS.Soldier : '#F07F14' },
              { pct: 30, label: 'Reckless 30%', color: isDark ? TIER_COLORS.Reckless : '#9333EA' },
            ].map((line) => {
              const y = pctToY(line.pct);
              return (
                <g key={line.label}>
                  <line
                    x1={padX}
                    y1={y}
                    x2={chartW - padX}
                    y2={y}
                    stroke={line.color}
                    strokeOpacity={isDark ? 0.35 : 0.4}
                    strokeDasharray="4 4"
                    strokeWidth={1}
                  />
                  <text
                    x={padX}
                    y={y - 5}
                    fill={line.color}
                    fillOpacity={0.9}
                    fontSize="10"
                    fontFamily='"Host Grotesk", sans-serif'
                  >
                    {line.label}
                  </text>
                </g>
              );
            })}

            {/* Colored Tier-Segmented Rating Line */}
            {activeSeries.length > 1 &&
              activeSeries.slice(1).map((pt, idx) => {
                const prev = activeSeries[idx];
                const x1 = idxToX(idx, activeSeries.length);
                const y1 = pctToY(prev.end_percent);
                const x2 = idxToX(idx + 1, activeSeries.length);
                const y2 = pctToY(pt.end_percent);
                const strokeColor = tierLineColor(pt.end_tier);
                return (
                  <line
                    key={`seg-${prev.id}-${pt.id}-${idx}`}
                    x1={x1}
                    y1={y1}
                    x2={x2}
                    y2={y2}
                    stroke={strokeColor}
                    strokeWidth={3}
                    strokeLinecap="round"
                  />
                );
              })}

            {/* Data Points */}
            {activeSeries.map((pt, idx) => {
              const cx = idxToX(idx, activeSeries.length);
              const cy = pctToY(pt.end_percent);
              const isHovered = hoveredIdx === idx;
              const dotColor = tierLineColor(pt.end_tier);
              return (
                <g
                  key={`${pt.id}-${idx}`}
                  className="cursor-pointer"
                  onMouseEnter={() => setHoveredIdx(idx)}
                  onMouseLeave={() => setHoveredIdx(null)}
                >
                  <circle cx={cx} cy={cy} r={14} fill="transparent" />
                  <circle
                    cx={cx}
                    cy={cy}
                    r={isHovered ? 6.5 : 5}
                    fill={dotColor}
                    stroke={dotStrokeColor}
                    strokeWidth={2}
                  />
                </g>
              );
            })}
          </svg>

          {activeSeries.length > 1 && (
            <div className="flex items-center justify-between text-[11px] tabular-nums text-ink-muted px-1 mt-1 gap-2">
              {activeSeries.length <= 8 ? (
                activeSeries.map((pt, idx) => (
                  <span key={`lbl-${pt.id}-${idx}`} className="truncate">
                    {pt.label}
                  </span>
                ))
              ) : (
                <>
                  <span>{activeSeries[0]?.label}</span>
                  <span>{activeSeries[activeSeries.length - 1]?.label}</span>
                </>
              )}
            </div>
          )}
        </div>
      </section>

      {/* Red -> Green Consistency Heatmap */}
      <section className="box-panel rounded-[20px] p-5 space-y-4">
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
              disabled={!canGoPrevYear}
              onClick={() => canGoPrevYear && setHeatmapYear((y) => Math.max(MIN_HEATMAP_YEAR, y - 1))}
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
              disabled={!canGoNextYear}
              onClick={() => canGoNextYear && setHeatmapYear((y) => Math.min(maxHeatmapYear, y + 1))}
              className="btn-secondary h-8 w-8 px-0"
              aria-label="Next year"
            >
              <ChevronRight className="h-4 w-4" />
            </button>
          </div>
        </div>

        <div className="box-well rounded-[14px] p-4 space-y-3 overflow-x-auto">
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
                                  end_tier: 'Rogue',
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
      <section className="box-panel rounded-[20px] overflow-hidden">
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
