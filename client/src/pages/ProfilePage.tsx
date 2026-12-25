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

const TIER_BANDS: Array<{ name: TierName; range: string; desc: string }> = [
  { name: 'Professional', range: '80–100%', desc: 'Consistent & in control' },
  { name: 'Soldier', range: '60–79%', desc: 'Reliable routine adherence' },
  { name: 'Reckless', range: '30–59%', desc: 'Slipping structure' },
  { name: 'Rogue', range: '0–29%', desc: 'No structure' },
];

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
  app_opened: boolean;
  is_bad_day: boolean;
}

const MONTH_LABELS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/**
 * Interpolate Red (#EF4444) -> Amber (#F59E0B) -> Green (#22C55E) for 0..100%.
 */
function interpolateRedToGreen(percent: number): string {
  const p = Math.max(0, Math.min(100, percent));
  let r1: number, g1: number, b1: number, r2: number, g2: number, b2: number, t: number;
  if (p <= 50) {
    // Red (239, 68, 68) -> Amber (245, 158, 11)
    t = p / 50;
    [r1, g1, b1] = [239, 68, 68];
    [r2, g2, b2] = [245, 158, 11];
  } else {
    // Amber (245, 158, 11) -> Green (34, 197, 94)
    t = (p - 50) / 50;
    [r1, g1, b1] = [245, 158, 11];
    [r2, g2, b2] = [34, 197, 94];
  }
  const r = Math.round(r1 + (r2 - r1) * t);
  const g = Math.round(g1 + (g2 - g1) * t);
  const b = Math.round(b1 + (b2 - b1) * t);
  return `rgb(${r}, ${g}, ${b})`;
}

export const ProfilePage: React.FC = () => {
  const { profileState, workspaceRevision, todayStr } = useEcosystem();
  const { isDark } = useTheme();

  const currentYear = useMemo(() => {
    const y = parseInt((todayStr || '').slice(0, 4), 10);
    return Number.isNaN(y) ? new Date().getFullYear() : y;
  }, [todayStr]);

  const [graphMode, setGraphMode] = useState<'quarters' | 'seasons'>('quarters');
  const [heatmapYear, setHeatmapYear] = useState<number>(currentYear);
  const [quarterSeries, setQuarterSeries] = useState<HistoryPoint[]>([]);
  const [seasonSeries, setSeasonSeries] = useState<HistoryPoint[]>([]);
  const [heatmapData, setHeatmapData] = useState<HeatmapEntry[]>([]);
  const [events, setEvents] = useState<RatingEvent[]>([]);
  const [loading, setLoading] = useState(true);
  const [hoveredIdx, setHoveredIdx] = useState<number | null>(null);
  const [hoveredDay, setHoveredDay] = useState<HeatmapEntry | null>(null);

  const {
    containerRef: graphTabContainerRef,
    setItemRef: setGraphTabItemRef,
    pillStyle: graphTabPillStyle,
    activeDisplayKey: graphDisplayKey,
    getItemTextStyle: getGraphTabTextStyle,
  } = useSlidingIndicator(graphMode, {
    onSelect: (k) => {
      playScroll();
      setHoveredIdx(null);
      setGraphMode(k as 'quarters' | 'seasons');
    },
  });

  useEffect(() => {
    let cancelled = false;
    const load = async () => {
      setLoading(true);
      try {
        const [histRes, heatRes, evRes] = await Promise.allSettled([
          api.getRatingHistory(),
          api.getHeatmap(heatmapYear),
          api.getRatingEvents(25),
        ]);
        if (cancelled) return;
        if (histRes.status === 'fulfilled') {
          setQuarterSeries(histRes.value.quarters || []);
          setSeasonSeries(histRes.value.seasons || []);
        }
        if (heatRes.status === 'fulfilled') {
          setHeatmapData(heatRes.value || []);
        }
        if (evRes.status === 'fulfilled') {
          setEvents(evRes.value || []);
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    };
    load();
    return () => {
      cancelled = true;
    };
  }, [heatmapYear, workspaceRevision]);

  const profile = profileState;
  const activeTier: TierName = profile?.current_tier || 'Soldier';
  const tierColor = TIER_COLORS[activeTier];
  const currentPercent = profile?.current_percent ?? 60;
  const currentRating = profile?.current_rating ?? 60;
  const scaleMax = profile?.scale_max ?? 100;
  const peakTier: TierName = profile?.peak_tier || activeTier;
  const peakPercent = profile?.peak_percent ?? currentPercent;

  // Build graph points (including live current rating as final point if series is empty or active)
  const activeSeries: HistoryPoint[] = useMemo(() => {
    const base = graphMode === 'quarters' ? quarterSeries : seasonSeries;
    if (base.length === 0) {
      return [
        {
          id: 'Current',
          label: 'Live',
          end_rating: currentRating,
          end_percent: currentPercent,
          end_tier: activeTier,
          scale_max: scaleMax,
        },
      ];
    }
    return [
      ...base,
      {
        id: 'Current',
        label: 'Live',
        end_rating: currentRating,
        end_percent: currentPercent,
        end_tier: activeTier,
        scale_max: scaleMax,
      },
    ];
  }, [graphMode, quarterSeries, seasonSeries, currentRating, currentPercent, activeTier, scaleMax]);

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

  const polylinePoints = activeSeries
    .map((pt, idx) => `${idxToX(idx, activeSeries.length)},${pctToY(pt.end_percent)}`)
    .join(' ');

  // Build year heatmap grid grouped by month (like LeetCode screenshot)
  const heatmapByDate = useMemo(() => {
    const map = new Map<string, HeatmapEntry>();
    for (const item of heatmapData) {
      map.set(item.date_str, item);
    }
    return map;
  }, [heatmapData]);

  const monthGrids = useMemo(() => {
    const pad2 = (n: number) => String(n).padStart(2, '0');
    return MONTH_LABELS.map((monthName, monthIdx) => {
      const monthNum = monthIdx + 1;
      const daysInMonth = new Date(heatmapYear, monthNum, 0).getDate();
      const firstWeekday = new Date(heatmapYear, monthIdx, 1).getDay(); // 0=Sun..6=Sat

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
    const activeDays = heatmapData.filter((d) => d.app_opened).length;
    let maxStreak = 0;
    let streak = 0;
    const sorted = [...heatmapData].sort((a, b) => a.date_str.localeCompare(b.date_str));
    for (const d of sorted) {
      if (d.app_opened && !d.is_bad_day) {
        streak += 1;
        if (streak > maxStreak) maxStreak = streak;
      } else {
        streak = 0;
      }
    }
    return {
      settledDays: heatmapData.length,
      activeDays,
      maxStreak,
    };
  }, [heatmapData]);

  return (
    <main className="mx-auto w-full max-w-6xl px-4 sm:px-6 py-6 sm:py-8 space-y-6">
      {/* Header Row */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
        <div>
          <p className="text-xs font-mono font-medium text-stone-500 dark:text-stone-400">
            Discipline Standing · Scale 0–{scaleMax}
          </p>
          <h1 className="font-display text-3xl sm:text-4xl font-bold tracking-tight text-stone-900 dark:text-stone-50 mt-1">
            Profile
          </h1>
        </div>
      </div>

      {/* Hero Profile Card */}
      <section className="box-panel rounded-xl p-5 flex flex-col md:flex-row md:items-center justify-between gap-6">
        <div className="flex items-center gap-4 sm:gap-5">
          <div
            className="h-20 w-20 sm:h-24 sm:w-24 rounded-full bg-[#181816] flex items-center justify-center shrink-0 shadow-lg"
            style={{
              border: `4px solid ${tierColor}`,
              boxShadow: `0 0 0 4px ${tierColor}22`,
            }}
          >
            <img
              src={`/profile-icons/${activeTier.toLowerCase()}.png`}
              alt={activeTier}
              className="h-14 w-14 sm:h-16 sm:w-16 object-contain"
            />
          </div>

          <div className="space-y-1.5">
            <div className="flex items-center gap-2 flex-wrap">
              <span
                className="px-2.5 py-0.5 rounded-full text-xs font-bold uppercase tracking-wider text-[#141413]"
                style={{ backgroundColor: tierColor }}
              >
                {activeTier}
              </span>
              <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-semibold bg-stone-100 dark:bg-[#242421] text-stone-700 dark:text-stone-300 border border-stone-200 dark:border-[#32322E]">
                <Award className="h-3 w-3 text-amber-500" />
                <span>
                  Peak: {peakTier} ({peakPercent}%)
                </span>
              </span>
            </div>

            <div className="flex items-baseline gap-2.5">
              <span className="text-3xl sm:text-4xl font-extrabold font-mono tracking-tight text-stone-900 dark:text-stone-50">
                {currentPercent}%
              </span>
              <span className="text-sm font-mono text-stone-500 dark:text-stone-400">
                ({currentRating} / {scaleMax} pts)
              </span>
            </div>

            <div className="w-48 sm:w-64 h-2 rounded-full bg-stone-100 dark:bg-[#262623] overflow-hidden">
              <div
                className="h-full rounded-full transition-all duration-300"
                style={{
                  width: `${Math.max(2, Math.min(100, currentPercent))}%`,
                  backgroundColor: tierColor,
                }}
              />
            </div>
          </div>
        </div>

        {/* Tier Cutoffs Legend */}
        <div className="grid grid-cols-2 sm:grid-cols-4 md:grid-cols-2 gap-2 text-xs">
          {TIER_BANDS.map((band) => {
            const isCurrent = band.name === activeTier;
            const c = TIER_COLORS[band.name];
            return (
              <div
                key={band.name}
                className={`box-card rounded-lg px-3 py-2 flex items-center gap-2 ${
                  isCurrent ? 'ring-1' : 'opacity-80'
                }`}
                style={isCurrent ? { borderColor: c, boxShadow: `0 0 0 1px ${c}` } : undefined}
              >
                <span
                  className="h-2.5 w-2.5 rounded-full shrink-0"
                  style={{ backgroundColor: c }}
                />
                <div className="min-w-0">
                  <div className="font-semibold text-stone-800 dark:text-stone-200 truncate">
                    {band.name}
                  </div>
                  <div className="text-[11px] font-mono text-stone-400">{band.range}</div>
                </div>
              </div>
            );
          })}
        </div>
      </section>

      {/* LeetCode-Style Progress Graph (By Quarters & By Seasons) */}
      <section className="box-panel rounded-xl p-5 space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <TrendingUp className="h-4 w-4 text-cherry-flesh" />
            <div>
              <h2 className="text-sm font-bold text-stone-900 dark:text-stone-50">
                Rating Progress (%)
              </h2>
              <p className="text-xs text-stone-500 dark:text-stone-400">
                Percentage standing recorded at each {graphMode === 'quarters' ? 'Quarter' : 'Season'} close
              </p>
            </div>
          </div>

          <div
            ref={graphTabContainerRef}
            className="relative inline-flex items-center gap-1 p-1 rounded-full bg-stone-100 dark:bg-[#141413] border border-stone-200 dark:border-[#2C2C29] self-start sm:self-auto"
          >
            <div
              className="absolute top-0 left-0 rounded-full bg-stone-900 dark:bg-stone-100 pointer-events-none"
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
                  isDark ? '#1C1917' : '#FFFFFF',
                  isDark ? '#E7E5E4' : '#000000'
                )}
                onClick={() => {
                  playScroll();
                  setHoveredIdx(null);
                  setGraphMode(mode);
                }}
                className={`relative z-10 h-7 px-3.5 rounded-full text-xs font-semibold capitalize transition-colors duration-300 ${
                  graphDisplayKey === mode ? '' : 'opacity-75 hover:opacity-100'
                }`}
              >
                {mode === 'quarters' ? 'Quarters' : 'Seasons'}
              </button>
            ))}
          </div>
        </div>

        <div className="relative rounded-lg bg-[#161615] border border-[#2C2C29] p-3 overflow-x-auto">
          {hoveredIdx !== null && activeSeries[hoveredIdx] && (
            <div className="mb-2 flex items-center justify-between text-xs font-mono text-stone-300 px-2">
              <span>{activeSeries[hoveredIdx].label}</span>
              <span>
                <strong style={{ color: TIER_COLORS[activeSeries[hoveredIdx].end_tier] }}>
                  {activeSeries[hoveredIdx].end_percent}%
                </strong>{' '}
                ({activeSeries[hoveredIdx].end_rating} / {activeSeries[hoveredIdx].scale_max}) ·{' '}
                {activeSeries[hoveredIdx].end_tier}
              </span>
            </div>
          )}

          <svg
            viewBox={`0 0 ${chartW} ${chartH}`}
            className="w-full h-48 sm:h-56 overflow-visible"
            role="img"
            aria-label="Rating percentage progression graph"
          >
            {/* Dashed Tier Threshold Lines */}
            {[
              { pct: 80, label: 'Professional 80%', color: TIER_COLORS.Professional },
              { pct: 60, label: 'Soldier 60%', color: TIER_COLORS.Soldier },
              { pct: 30, label: 'Reckless 30%', color: TIER_COLORS.Reckless },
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
                    strokeOpacity={0.35}
                    strokeDasharray="4 4"
                    strokeWidth={1}
                  />
                  <text
                    x={padX}
                    y={y - 5}
                    fill={line.color}
                    fillOpacity={0.85}
                    fontSize="10"
                    fontFamily="monospace"
                  >
                    {line.label}
                  </text>
                </g>
              );
            })}

            {/* Rating Line */}
            {activeSeries.length > 1 && (
              <polyline
                fill="none"
                stroke="#FFAF5D"
                strokeWidth={2.5}
                strokeLinecap="round"
                strokeLinejoin="round"
                points={polylinePoints}
              />
            )}

            {/* Data Points */}
            {activeSeries.map((pt, idx) => {
              const cx = idxToX(idx, activeSeries.length);
              const cy = pctToY(pt.end_percent);
              const isHovered = hoveredIdx === idx;
              const dotColor = TIER_COLORS[pt.end_tier];
              return (
                <g
                  key={`${pt.id}-${idx}`}
                  className="cursor-pointer"
                  onMouseEnter={() => setHoveredIdx(idx)}
                  onMouseLeave={() => setHoveredIdx(null)}
                >
                  <circle cx={cx} cy={cy} r={12} fill="transparent" />
                  <circle
                    cx={cx}
                    cy={cy}
                    r={isHovered ? 5.5 : 4}
                    fill={dotColor}
                    stroke="#161615"
                    strokeWidth={2}
                  />
                </g>
              );
            })}
          </svg>

          <div className="flex items-center justify-between text-[11px] font-mono text-stone-400 px-2 mt-1">
            <span>{activeSeries[0]?.label}</span>
            <span>{activeSeries[activeSeries.length - 1]?.label}</span>
          </div>
        </div>
      </section>

      {/* Red -> Green Consistency Heatmap */}
      <section className="box-panel rounded-xl p-5 space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div>
            <div className="flex items-center gap-2">
              <Calendar className="h-4 w-4 text-emerald-500" />
              <h2 className="text-sm font-bold text-stone-900 dark:text-stone-50">
                Daily Discipline Heatmap
              </h2>
            </div>
            <p className="text-xs text-stone-500 dark:text-stone-400 mt-0.5 font-mono">
              Settled days: {heatStats.settledDays} · Active logins: {heatStats.activeDays} · Best streak: {heatStats.maxStreak}
            </p>
          </div>

          <div className="flex items-center gap-2">
            <div className="flex items-center gap-1.5 text-[11px] text-stone-400 mr-2">
              <span>0%</span>
              <span
                className="h-2.5 w-16 rounded-full"
                style={{
                  background: 'linear-gradient(90deg, #EF4444 0%, #F59E0B 50%, #22C55E 100%)',
                }}
              />
              <span>100%</span>
            </div>

            <button
              type="button"
              onClick={() => setHeatmapYear((y) => y - 1)}
              className="btn-secondary h-8 w-8 px-0"
              aria-label="Previous year"
            >
              <ChevronLeft className="h-3.5 w-3.5" />
            </button>
            <span className="font-mono text-xs font-bold px-2 text-stone-800 dark:text-stone-200">
              {heatmapYear}
            </span>
            <button
              type="button"
              onClick={() => setHeatmapYear((y) => y + 1)}
              className="btn-secondary h-8 w-8 px-0"
              aria-label="Next year"
            >
              <ChevronRight className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>

        <div className="rounded-lg bg-[#161615] border border-[#2C2C29] p-4 space-y-3 overflow-x-auto">
          <div className="h-4 text-xs font-mono text-stone-300 flex items-center justify-between">
            {hoveredDay ? (
              <>
                <span>{hoveredDay.date_str}</span>
                <span>
                  {hoveredDay.end_percent}% ({hoveredDay.end_rating}) · {hoveredDay.end_tier}
                  {hoveredDay.is_bad_day ? ' · Bad Day' : ''}
                  {!hoveredDay.app_opened ? ' · No Login' : ''}
                </span>
              </>
            ) : (
              <span className="text-stone-500">Hover any settled day square to inspect score</span>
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
                          ? interpolateRedToGreen(cell.entry.end_percent)
                          : '#262624';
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
                                  app_opened: false,
                                  is_bad_day: false,
                                }
                              )
                            }
                            onMouseLeave={() => setHoveredDay(null)}
                            className="h-3 w-3 rounded-[2px] transition-transform hover:scale-125"
                            style={{ backgroundColor: bg }}
                            title={
                              cell.entry
                                ? `${cell.dateStr}: ${cell.entry.end_percent}% (${cell.entry.end_tier})`
                                : `${cell.dateStr}: Not settled`
                            }
                          />
                        );
                      })}
                    </div>
                  ))}
                </div>
                <span className="text-[11px] font-mono text-stone-400">{monthName}</span>
              </div>
            ))}
          </div>
        </div>
      </section>

      {/* Recent Rating Events Ledger */}
      <section className="box-panel rounded-xl overflow-hidden">
        <div className="px-4 py-3 border-b border-stone-200 dark:border-[#2C2C29] bg-stone-50/70 dark:bg-[#171715] flex items-center gap-2">
          <Flame className="h-3.5 w-3.5 text-cherry-flesh" />
          <h2 className="text-xs font-semibold uppercase tracking-wider text-stone-800 dark:text-stone-200">
            Recent Rating Ledger
          </h2>
        </div>

        {loading && events.length === 0 ? (
          <div className="p-6 flex justify-center">
            <Loader2 className="h-5 w-5 animate-spin text-stone-400" />
          </div>
        ) : events.length === 0 ? (
          <div className="p-6 text-xs text-stone-400 text-center">
            No rating changes recorded yet — complete tasks or settle a day to build history.
          </div>
        ) : (
          <div className="divide-y divide-stone-200/70 dark:divide-[#2C2C29] max-h-80 overflow-y-auto">
            {events.map((ev) => (
              <div
                key={ev.event_id}
                className="px-4 py-2.5 flex items-center justify-between gap-3 text-xs"
              >
                <div className="min-w-0">
                  <div className="font-semibold text-stone-800 dark:text-stone-200 truncate">
                    {ev.description}
                  </div>
                  <div className="text-[11px] font-mono text-stone-400">
                    {ev.date_str} · {ev.period_id} · {ev.rating_before} → {ev.rating_after} (
                    {ev.tier_after})
                  </div>
                </div>
                <span
                  className={`font-mono font-bold shrink-0 px-2 py-0.5 rounded-full ${
                    ev.delta >= 0
                      ? 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-400'
                      : 'bg-rose-500/10 text-rose-600 dark:text-rose-400'
                  }`}
                >
                  {ev.delta >= 0 ? `+${ev.delta}` : ev.delta}
                </span>
              </div>
            ))}
          </div>
        )}
      </section>
    </main>
  );
};
