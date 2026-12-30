import React, { createContext, useContext, useState, useEffect, useRef, useCallback, type ReactNode } from 'react';
import { api } from '../lib/api';
import { getCurrentLocalPeriodInfo } from '../lib/calendar';
import { readCache, writeCache, hasCacheKey, cacheKeys } from '../lib/cache';
import { playNotification, playFailed, playTemperamentSound, type TemperamentSoundKind } from '../lib/sound';
import { normalizeTier } from '../lib/tier';
import {
  PeriodType,
  FocusState,
  Task,
  PeriodAccountability,
  AppSettings,
  ProfileState,
  MorningSettlement,
  TierName,
} from '../types';

export interface TaskDrawerData {
  task?: any;
  title?: string;
  description?: string;
  tier?: string;
  priority?: string;
  scheduled_days?: number[];
  subtasks?: any[];
  period_id?: string;
  period_type?: PeriodType;
  mode?: 'create' | 'edit';
  readOnly?: boolean;
}

export type QuickCaptureTab = 'diet' | 'violation';

export interface HudActiveItem {
  id: string;
  kind: 'gain' | 'loss';
  delta: number;
  gifTier: TierName;
  sfxKind: TemperamentSoundKind;
  tierChanged: boolean;
  tierBefore: TierName;
  tierAfter: TierName;
  isPromotion: boolean;
  isVisible: boolean;
}

const TIER_RANK: Record<TierName, number> = {
  Psycho: 0,
  Violent: 1,
  Hardened: 2,
  Professional: 3,
};

interface QueuedHudEvent {
  id: string;
  kind: 'gain' | 'loss';
  delta: number;
  tierBefore: TierName;
  tierAfter: TierName;
  delayBeforeMs?: number;
}

function resolveLossGifTier(tierBefore: TierName, tierAfter: TierName): TierName {
  if (tierBefore === 'Professional') return 'Hardened';
  if (tierBefore === 'Hardened') return 'Violent';
  if (tierBefore === 'Violent') return 'Psycho';
  if (tierAfter === 'Psycho') return 'Psycho';
  return 'Psycho';
}

interface EcosystemContextType {
  todayStr: string;
  activeQuarterId: string;
  activePeriodType: PeriodType;
  junkPoints: number;
  junkPointLimit: number;
  periodAccountability: PeriodAccountability | null;
  appSettings: AppSettings | null;
  profileState: ProfileState | null;
  hudActiveItem: HudActiveItem | null;
  morningPopup: MorningSettlement | null;
  dismissMorningPopup: () => void;
  lemonAvailable: boolean;
  isFocusActive: boolean;
  currentSessionId?: string;
  focusState: FocusState;
  refreshEcosystem: () => Promise<void>;
  toggleFocus: () => Promise<void>;
  toggleLemonDns: (enable?: boolean) => Promise<boolean>;
  completeFocusSession: () => Promise<void>;

  availablePeriods: string[];
  cachedDayTasks: Task[];
  setCachedDayTasks: React.Dispatch<React.SetStateAction<Task[]>>;
  cachedPeriodTasks: Task[];
  setCachedPeriodTasks: React.Dispatch<React.SetStateAction<Task[]>>;
  cachedRoutines: any[];
  isDataPreloaded: boolean;
  preloadData: (tStr?: string, qId?: string) => Promise<void>;

  workspaceRevision: number;
  bumpWorkspaceRevision: () => void;

  isTaskDrawerOpen: boolean;
  taskDrawerData?: TaskDrawerData | null;
  openTaskDrawer: (data?: TaskDrawerData | any) => void;
  closeTaskDrawer: () => void;

  isQuickCaptureOpen: boolean;
  quickCaptureTab: QuickCaptureTab;
  openQuickCapture: (tab?: QuickCaptureTab) => void;
  closeQuickCapture: () => void;

  isSettingsOpen: boolean;
  openSettings: () => void;
  closeSettings: () => void;
}

const EcosystemContext = createContext<EcosystemContextType | null>(null);

export const useEcosystem = () => {
  const ctx = useContext(EcosystemContext);
  if (!ctx) throw new Error('useEcosystem must be used within EcosystemProvider');
  return ctx;
};

export const EcosystemProvider: React.FC<{ children: ReactNode }> = ({ children }) => {
  const initialPeriod = getCurrentLocalPeriodInfo();
  const cachedMeta = readCache<{
    todayStr?: string;
    activeQuarterId?: string;
    activePeriodType?: PeriodType;
    lemonAvailable?: boolean;
  }>(cacheKeys.meta);

  const bootToday = cachedMeta?.todayStr || initialPeriod.todayStr;
  const bootPeriodId = cachedMeta?.activeQuarterId || initialPeriod.activeQuarterId;
  const bootPeriodType = cachedMeta?.activePeriodType || initialPeriod.activePeriodType;
  const bootAcc = readCache<PeriodAccountability>(cacheKeys.periodAccountability(bootPeriodId));
  const bootDayTasks = readCache<Task[]>(cacheKeys.dayTasks(bootToday));
  const bootPeriodTasks = readCache<Task[]>(cacheKeys.periodTasks(bootPeriodId));
  const bootPeriods = readCache<string[]>(cacheKeys.availablePeriods);
  const bootSettings = readCache<AppSettings>(cacheKeys.settings);
  const rawBootProfile = readCache<ProfileState>(cacheKeys.profile);
  const bootProfile: ProfileState | null = rawBootProfile
    ? {
        ...rawBootProfile,
        current_tier: normalizeTier(rawBootProfile.current_tier),
        peak_tier: normalizeTier(rawBootProfile.peak_tier, normalizeTier(rawBootProfile.current_tier)),
      }
    : null;

  const [todayStr, setTodayStr] = useState<string>(bootToday);
  const [activeQuarterId, setActiveQuarterId] = useState<string>(bootPeriodId);
  const [activePeriodType, setActivePeriodType] = useState<PeriodType>(bootPeriodType);
  const [junkPoints, setJunkPoints] = useState<number>(bootAcc?.jp_summary?.accumulated_jp ?? 0);
  const [junkPointLimit, setJunkPointLimit] = useState<number>(bootAcc?.junk_point_limit ?? 50);
  const [periodAccountability, setPeriodAccountability] = useState<PeriodAccountability | null>(bootAcc);
  const [appSettings, setAppSettings] = useState<AppSettings | null>(bootSettings);
  const [profileState, setProfileState] = useState<ProfileState | null>(bootProfile);
  const [hudActiveItem, setHudActiveItem] = useState<HudActiveItem | null>(null);
  const [morningPopup, setMorningPopup] = useState<MorningSettlement | null>(null);
  const [lemonAvailable, setLemonAvailable] = useState<boolean>(cachedMeta?.lemonAvailable ?? true);
  const [isFocusActive, setIsFocusActive] = useState<boolean>(false);
  const [currentSessionId, setCurrentSessionId] = useState<string | undefined>(undefined);
  const [focusState, setFocusState] = useState<FocusState>({ is_focus_active: false });

  const [availablePeriods, setAvailablePeriods] = useState<string[]>(bootPeriods || []);
  const [cachedDayTasks, setCachedDayTasksState] = useState<Task[]>(bootDayTasks || []);
  const [cachedPeriodTasks, setCachedPeriodTasksState] = useState<Task[]>(bootPeriodTasks || []);
  const [cachedRoutines, setCachedRoutines] = useState<any[]>([]);
  const [isDataPreloaded, setIsDataPreloaded] = useState<boolean>(
    () => hasCacheKey(cacheKeys.dayTasks(bootToday)) || hasCacheKey(cacheKeys.periodTasks(bootPeriodId))
  );

  const setCachedDayTasks: React.Dispatch<React.SetStateAction<Task[]>> = useCallback(
    (action) => {
      setCachedDayTasksState((prev) => {
        const next = typeof action === 'function' ? (action as (p: Task[]) => Task[])(prev) : action;
        writeCache(cacheKeys.dayTasks(todayStr), next);
        return next;
      });
    },
    [todayStr]
  );

  const setCachedPeriodTasks: React.Dispatch<React.SetStateAction<Task[]>> = useCallback(
    (action) => {
      setCachedPeriodTasksState((prev) => {
        const next = typeof action === 'function' ? (action as (p: Task[]) => Task[])(prev) : action;
        writeCache(cacheKeys.periodTasks(activeQuarterId), next);
        return next;
      });
    },
    [activeQuarterId]
  );

  const [workspaceRevision, setWorkspaceRevision] = useState<number>(0);
  const bumpWorkspaceRevision = () => {
    setWorkspaceRevision((prev) => prev + 1);
  };

  const preloadData = async (tStr?: string, qId?: string) => {
    const targetDate = tStr || todayStr;
    const targetQuarter = qId || activeQuarterId;
    try {
      const [dayData, periodData, periodsData] = await Promise.allSettled([
        api.getDayTasks(targetDate),
        api.getPeriodTasks(targetQuarter),
        api.getAvailablePeriods(),
      ]);
      if (dayData.status === 'fulfilled') {
        const dTasks = dayData.value.tasks || [];
        setCachedDayTasksState(dTasks);
        writeCache(cacheKeys.dayTasks(targetDate), dTasks);
        setCachedRoutines(dayData.value.routines || []);
      }
      if (periodData.status === 'fulfilled') {
        const pTasks = periodData.value || [];
        setCachedPeriodTasksState(pTasks);
        writeCache(cacheKeys.periodTasks(targetQuarter), pTasks);
      }
      if (periodsData.status === 'fulfilled' && Array.isArray(periodsData.value?.periods)) {
        setAvailablePeriods(periodsData.value.periods);
        writeCache(cacheKeys.availablePeriods, periodsData.value.periods);
      }
      setIsDataPreloaded(true);
    } catch (err) {
      console.debug('Failed to preload client data', err);
    }
  };

  useEffect(() => {
    preloadData(todayStr, activeQuarterId);
  }, [todayStr, activeQuarterId, workspaceRevision]);

  const [isTaskDrawerOpen, setIsTaskDrawerOpen] = useState<boolean>(false);
  const [taskDrawerData, setTaskDrawerData] = useState<TaskDrawerData | null>(null);

  const openTaskDrawer = (data?: TaskDrawerData | any) => {
    if (data && 'task_id' in data) {
      setTaskDrawerData({ task: data, mode: 'edit', period_id: data.period_id || activeQuarterId });
    } else {
      setTaskDrawerData(data || { mode: 'create', period_id: activeQuarterId });
    }
    setIsTaskDrawerOpen(true);
  };

  const closeTaskDrawer = () => {
    setIsTaskDrawerOpen(false);
    setTaskDrawerData(null);
  };

  const [isQuickCaptureOpen, setIsQuickCaptureOpen] = useState<boolean>(false);
  const [quickCaptureTab, setQuickCaptureTab] = useState<QuickCaptureTab>('diet');

  const openQuickCapture = (tab?: QuickCaptureTab) => {
    setQuickCaptureTab(tab || 'diet');
    setIsQuickCaptureOpen(true);
  };

  const closeQuickCapture = () => {
    setIsQuickCaptureOpen(false);
  };

  const [isSettingsOpen, setIsSettingsOpen] = useState<boolean>(false);
  const openSettings = () => setIsSettingsOpen(true);
  const closeSettings = () => setIsSettingsOpen(false);

  const lastAppOpenDateRef = useRef<string | null>(null);
  const ackedMorningKeyRef = useRef<string | null>(null);
  const prevProfileRef = useRef<{ rating: number; tier: TierName } | null>(null);
  const initializedProfileRef = useRef<boolean>(false);

  // Temperament HUD queue + 2s debounce refs
  const hudQueueRef = useRef<QueuedHudEvent[]>([]);
  const hudPlayingRef = useRef<boolean>(false);
  const pendingDeltaRef = useRef<number>(0);
  const burstTierBeforeRef = useRef<TierName>('Hardened');
  const burstTierAfterRef = useRef<TierName>('Hardened');
  const debounceTimerRef = useRef<number | null>(null);
  const hudTimersRef = useRef<number[]>([]);

  const clearHudTimers = () => {
    hudTimersRef.current.forEach((t) => window.clearTimeout(t));
    hudTimersRef.current = [];
  };

  const pumpHudQueue = useCallback(() => {
    if (hudPlayingRef.current || hudQueueRef.current.length === 0) return;
    const next = hudQueueRef.current.shift()!;
    hudPlayingRef.current = true;

    const startPlayback = () => {
      const tierChanged = next.tierBefore !== next.tierAfter;
      const isPromotion =
        tierChanged && TIER_RANK[next.tierAfter] > TIER_RANK[next.tierBefore];
      const isPsychoDrop =
        tierChanged && next.tierBefore === 'Violent' && next.tierAfter === 'Psycho';

      const gifTier: TierName = tierChanged
        ? next.tierAfter
        : next.kind === 'gain'
        ? 'Professional'
        : resolveLossGifTier(next.tierBefore, next.tierAfter);

      const sfxKind: TemperamentSoundKind = isPsychoDrop
        ? 'psycho'
        : isPromotion || (!tierChanged && next.kind === 'gain')
        ? 'high'
        : 'low';

      setHudActiveItem({
        id: next.id,
        kind: next.kind,
        delta: next.delta,
        gifTier,
        sfxKind,
        tierChanged,
        tierBefore: next.tierBefore,
        tierAfter: next.tierAfter,
        isPromotion,
        isVisible: false,
      });
      playTemperamentSound(sfxKind);

      // Trigger smooth fade-in + translateY up on next frame
      requestAnimationFrame(() => {
        requestAnimationFrame(() => {
          setHudActiveItem((cur) =>
            cur && cur.id === next.id ? { ...cur, isVisible: true } : cur
          );
        });
      });

      // Begin fade-out + translateY down 480ms before unmount
      const fadeOutTimer = window.setTimeout(() => {
        setHudActiveItem((cur) =>
          cur && cur.id === next.id ? { ...cur, isVisible: false } : cur
        );
      }, 4520);

      const hideTimer = window.setTimeout(() => {
        setHudActiveItem((cur) => (cur && cur.id === next.id ? null : cur));
        hudPlayingRef.current = false;
        pumpHudQueue();
      }, 5000);

      hudTimersRef.current.push(fadeOutTimer, hideTimer);
    };

    if (next.delayBeforeMs && next.delayBeforeMs > 0) {
      const delayTimer = window.setTimeout(startPlayback, next.delayBeforeMs);
      hudTimersRef.current.push(delayTimer);
    } else {
      startPlayback();
    }
  }, []);

  const enqueueHudItem = useCallback(
    (item: Omit<QueuedHudEvent, 'id'>) => {
      hudQueueRef.current.push({
        ...item,
        id: `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      });
      pumpHudQueue();
    },
    [pumpHudQueue]
  );

  const scheduleDebouncedDelta = useCallback(
    (delta: number, tierBefore: TierName, tierAfter: TierName) => {
      if (pendingDeltaRef.current === 0) {
        burstTierBeforeRef.current = tierBefore;
      }
      pendingDeltaRef.current = Math.round((pendingDeltaRef.current + delta) * 100) / 100;
      burstTierAfterRef.current = tierAfter;

      if (debounceTimerRef.current !== null) {
        window.clearTimeout(debounceTimerRef.current);
      }

      debounceTimerRef.current = window.setTimeout(() => {
        debounceTimerRef.current = null;
        const net = pendingDeltaRef.current;
        const tBefore = burstTierBeforeRef.current;
        const tAfter = burstTierAfterRef.current;
        pendingDeltaRef.current = 0;

        if (net > 0) {
          enqueueHudItem({
            kind: 'gain',
            delta: net,
            tierBefore: tBefore,
            tierAfter: tAfter,
          });
        } else if (net < 0) {
          enqueueHudItem({
            kind: 'loss',
            delta: net,
            tierBefore: tBefore,
            tierAfter: tAfter,
          });
        }
      }, 150);
    },
    [enqueueHudItem]
  );

  const dismissMorningPopup = useCallback(() => {
    setMorningPopup(null);
  }, []);

  useEffect(() => {
    // Preload GIFs and profile PNGs for instant single-play display
    ['professional', 'hardened', 'violent', 'psycho'].forEach((t) => {
      const gif = new Image();
      gif.src = `/gifs/${t}-gif.gif`;
      const png = new Image();
      png.src = `/profile-icons/${t}.png`;
    });
    return () => {
      clearHudTimers();
      if (debounceTimerRef.current !== null) {
        window.clearTimeout(debounceTimerRef.current);
      }
    };
  }, []);

  const refreshEcosystem = async () => {
    try {
      // Handle rating & morning settlement independently so Lemon timeouts in /api/system/overview
      // NEVER delay live temperament notifications or SFX.
      const ratingTask = Promise.allSettled([
        api.getProfile(),
        api.getMorningSettlement(),
      ]).then(([profRes, morningRes]) => {
        const morning = morningRes.status === 'fulfilled' ? morningRes.value : null;
        if (morning && morning.has_pending && morning.events.length > 0) {
          const morningKey = morning.events.map((e) => e.event_id).sort().join('|');
          if (ackedMorningKeyRef.current !== morningKey) {
            ackedMorningKeyRef.current = morningKey;
            setMorningPopup(morning);
            const mBefore = normalizeTier(morning.tier_before);
            const mAfter = normalizeTier(morning.tier_after, mBefore);
            if (morning.gain_total > 0) {
              enqueueHudItem({
                kind: 'gain',
                delta: morning.gain_total,
                tierBefore: mBefore,
                tierAfter: morning.loss_total < 0 ? mBefore : mAfter,
              });
            }
            if (morning.loss_total < 0) {
              enqueueHudItem({
                kind: 'loss',
                delta: morning.loss_total,
                tierBefore: mBefore,
                tierAfter: mAfter,
                delayBeforeMs: morning.gain_total > 0 ? 2000 : 0,
              });
            }
            if (morning.gain_total === 0 && morning.loss_total === 0 && mBefore !== mAfter) {
              enqueueHudItem({
                kind: TIER_RANK[mAfter] > TIER_RANK[mBefore] ? 'gain' : 'loss',
                delta: 0,
                tierBefore: mBefore,
                tierAfter: mAfter,
              });
            }
            const eventDates = Array.from(new Set(morning.events.map((e) => e.date_str)));
            api
              .ackMorningSettlement(
                morning.events.map((e) => e.event_id),
                eventDates,
                'web'
              )
              .catch(() => {
                ackedMorningKeyRef.current = null;
              });
          }
        }

        if (profRes.status === 'fulfilled') {
          const rawProf = profRes.value;
          const normCurrent = normalizeTier(rawProf.current_tier);
          const prof: ProfileState = {
            ...rawProf,
            current_tier: normCurrent,
            peak_tier: normalizeTier(rawProf.peak_tier, normCurrent),
          };
          setProfileState(prof);
          writeCache(cacheKeys.profile, prof);

          const prev = prevProfileRef.current;
          if (initializedProfileRef.current && prev && !(morning && morning.has_pending)) {
            const diff = Math.round((prof.current_rating - prev.rating) * 100) / 100;
            if (Math.abs(diff) >= 0.01) {
              scheduleDebouncedDelta(diff, prev.tier, prof.current_tier);
            } else if (prev.tier !== prof.current_tier) {
              enqueueHudItem({
                kind: TIER_RANK[prof.current_tier] > TIER_RANK[prev.tier] ? 'gain' : 'loss',
                delta: 0,
                tierBefore: prev.tier,
                tierAfter: prof.current_tier,
              });
            }
          }
          prevProfileRef.current = { rating: prof.current_rating, tier: prof.current_tier };
          initializedProfileRef.current = true;
        }
      });

      // Fetch accountability immediately in parallel so slow Lemon checks never delay JP/key/violation updates
      const accTask = api
        .getPeriodAccountability(activeQuarterId)
        .then((acc) => {
          setPeriodAccountability(acc);
          setJunkPoints(acc.jp_summary?.accumulated_jp ?? 0);
          setJunkPointLimit(acc.junk_point_limit ?? 50);
          writeCache(cacheKeys.periodAccountability(activeQuarterId), acc);
          return acc;
        })
        .catch(() => null);

      const [overviewRes, fStateRes, cfgRes] = await Promise.allSettled([
        api.getOverview(),
        api.getFocusStatus(),
        api.getSettings(),
      ]);

      await Promise.all([ratingTask, accTask]);

      if (fStateRes.status === 'fulfilled') {
        const fState = fStateRes.value;
        setFocusState(fState);
        setIsFocusActive(fState.is_focus_active);
        setCurrentSessionId(fState.current_session_id);
      }
      if (cfgRes.status === 'fulfilled') {
        setAppSettings(cfgRes.value);
        writeCache(cacheKeys.settings, cfgRes.value);
      }

      if (overviewRes.status === 'fulfilled') {
        const overview = overviewRes.value;
        const resolvedToday = overview.today || initialPeriod.todayStr;
        if (overview.today) setTodayStr(overview.today);

        const resolvedPeriodId =
          overview.day?.period_id ||
          overview.active_quarter?.quarter_id ||
          initialPeriod.activeQuarterId;

        setActiveQuarterId(resolvedPeriodId);
        let resolvedType: PeriodType = 'Q1';
        if (resolvedPeriodId.includes('SURPLUS')) {
          resolvedType = 'SURPLUS';
        } else if (resolvedPeriodId.includes('Q4')) {
          resolvedType = 'Q4';
        } else if (resolvedPeriodId.includes('Q3')) {
          resolvedType = 'Q3';
        } else if (resolvedPeriodId.includes('Q2')) {
          resolvedType = 'Q2';
        }
        setActivePeriodType(resolvedType);

        const resolvedLemon = overview.lemon_available ?? false;
        setLemonAvailable(resolvedLemon);
        writeCache(cacheKeys.meta, {
          todayStr: resolvedToday,
          activeQuarterId: resolvedPeriodId,
          activePeriodType: resolvedType,
          lemonAvailable: resolvedLemon,
        });

        if (lastAppOpenDateRef.current !== resolvedToday) {
          lastAppOpenDateRef.current = resolvedToday;
          api.recordAppOpen({
            date_str: resolvedToday,
            source: 'web',
            client_id: 'web',
            opened_at: new Date().toISOString(),
          }).catch(() => {});
        }

        if (resolvedPeriodId !== activeQuarterId) {
          try {
            const acc = await api.getPeriodAccountability(resolvedPeriodId);
            setPeriodAccountability(acc);
            setJunkPoints(acc.jp_summary?.accumulated_jp ?? 0);
            setJunkPointLimit(acc.junk_point_limit ?? 50);
            writeCache(cacheKeys.periodAccountability(resolvedPeriodId), acc);
          } catch {
            // ignore accountability fetch error
          }
        }
      }
    } catch (err) {
      console.debug('Ecosystem refresh failed', err);
    }
  };

  const toggleFocus = async () => {
    try {
      if (isFocusActive && currentSessionId) {
        await api.stopFocus(currentSessionId);
        playNotification();
      } else {
        await api.startFocus(todayStr, 60);
        playNotification();
      }
      await refreshEcosystem();
      bumpWorkspaceRevision();
    } catch (err) {
      playFailed();
      console.error('Focus toggle failed', err);
    }
  };

  const completeFocusSession = async () => {
    if (!currentSessionId) return;
    try {
      await api.completeFocus(currentSessionId);
      playNotification();
      await refreshEcosystem();
      bumpWorkspaceRevision();
    } catch (err) {
      playFailed();
      console.error('Complete focus failed', err);
    }
  };

  const toggleLemonDns = async (enable?: boolean): Promise<boolean> => {
    try {
      const res = await api.toggleLemonDns(enable);
      await refreshEcosystem();
      return res.success;
    } catch (err) {
      console.error('Lemon DNS toggle failed', err);
      return false;
    }
  };

  const lastRefreshTime = useRef<number>(Date.now());
  useEffect(() => {
    refreshEcosystem();

    const handleFocus = () => {
      if (Date.now() - lastRefreshTime.current > 30000) {
        lastRefreshTime.current = Date.now();
        refreshEcosystem();
      }
    };

    window.addEventListener('focus', handleFocus);
    return () => window.removeEventListener('focus', handleFocus);
  }, [workspaceRevision]);

  useEffect(() => {
    if (!isFocusActive) return;
    const interval = setInterval(() => {
      api.getFocusStatus().then((s) => {
        setIsFocusActive(s.is_focus_active);
        setCurrentSessionId(s.current_session_id);
      }).catch(() => {});
    }, 15000);
    return () => clearInterval(interval);
  }, [isFocusActive]);

  return (
    <EcosystemContext.Provider
      value={{
        todayStr,
        activeQuarterId,
        activePeriodType,
        junkPoints,
        junkPointLimit,
        periodAccountability,
        appSettings,
        profileState,
        hudActiveItem,
        morningPopup,
        dismissMorningPopup,
        lemonAvailable,
        isFocusActive,
        currentSessionId,
        focusState,
        refreshEcosystem,
        toggleFocus,
        toggleLemonDns,
        completeFocusSession,
        availablePeriods,
        cachedDayTasks,
        setCachedDayTasks,
        cachedPeriodTasks,
        setCachedPeriodTasks,
        cachedRoutines,
        isDataPreloaded,
        preloadData,
        workspaceRevision,
        bumpWorkspaceRevision,
        isTaskDrawerOpen,
        taskDrawerData,
        openTaskDrawer,
        closeTaskDrawer,
        isQuickCaptureOpen,
        quickCaptureTab,
        openQuickCapture,
        closeQuickCapture,
        isSettingsOpen,
        openSettings,
        closeSettings,
      }}
    >
      {children}
    </EcosystemContext.Provider>
  );
};
