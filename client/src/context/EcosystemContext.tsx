import React, { createContext, useContext, useState, useEffect, useRef, useCallback, type ReactNode } from 'react';
import { api } from '../lib/api';
import { getCurrentLocalPeriodInfo } from '../lib/calendar';
import { playNotification, playFailed, playTemperamentSound, type TemperamentSoundKind } from '../lib/sound';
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
  subtasks?: any[];
  period_id?: string;
  period_type?: PeriodType;
  mode?: 'create' | 'edit';
  readOnly?: boolean;
}

export type QuickCaptureTab = 'task' | 'diet' | 'violation';

export interface HudActiveItem {
  id: string;
  kind: 'gain' | 'loss';
  delta: number;
  gifTier: TierName;
  sfxKind: TemperamentSoundKind;
  gifFinished: boolean;
}

interface QueuedHudEvent {
  id: string;
  kind: 'gain' | 'loss';
  delta: number;
  tierBefore: TierName;
  tierAfter: TierName;
  delayBeforeMs?: number;
}

const GIF_CYCLE_MS: Record<TierName, number> = {
  Professional: 3000,
  Soldier: 2500,
  Reckless: 3000,
  Rogue: 3500,
};

function resolveLossGifTier(tierBefore: TierName, tierAfter: TierName): TierName {
  if (tierBefore === 'Professional') return 'Soldier';
  if (tierBefore === 'Soldier') return 'Reckless';
  if (tierBefore === 'Reckless') return 'Rogue';
  if (tierAfter === 'Rogue') return 'Rogue';
  return 'Rogue';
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
  const [todayStr, setTodayStr] = useState<string>(initialPeriod.todayStr);
  const [activeQuarterId, setActiveQuarterId] = useState<string>(initialPeriod.activeQuarterId);
  const [activePeriodType, setActivePeriodType] = useState<PeriodType>(initialPeriod.activePeriodType);
  const [junkPoints, setJunkPoints] = useState<number>(0);
  const [junkPointLimit, setJunkPointLimit] = useState<number>(50);
  const [periodAccountability, setPeriodAccountability] = useState<PeriodAccountability | null>(null);
  const [appSettings, setAppSettings] = useState<AppSettings | null>(null);
  const [profileState, setProfileState] = useState<ProfileState | null>(null);
  const [hudActiveItem, setHudActiveItem] = useState<HudActiveItem | null>(null);
  const [morningPopup, setMorningPopup] = useState<MorningSettlement | null>(null);
  const [lemonAvailable, setLemonAvailable] = useState<boolean>(true);
  const [isFocusActive, setIsFocusActive] = useState<boolean>(false);
  const [currentSessionId, setCurrentSessionId] = useState<string | undefined>(undefined);
  const [focusState, setFocusState] = useState<FocusState>({ is_focus_active: false });

  const [availablePeriods, setAvailablePeriods] = useState<string[]>([]);
  const [cachedDayTasks, setCachedDayTasks] = useState<Task[]>([]);
  const [cachedPeriodTasks, setCachedPeriodTasks] = useState<Task[]>([]);
  const [cachedRoutines, setCachedRoutines] = useState<any[]>([]);
  const [isDataPreloaded, setIsDataPreloaded] = useState<boolean>(false);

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
        setCachedDayTasks(dayData.value.tasks || []);
        setCachedRoutines(dayData.value.routines || []);
      }
      if (periodData.status === 'fulfilled') {
        setCachedPeriodTasks(periodData.value || []);
      }
      if (periodsData.status === 'fulfilled' && Array.isArray(periodsData.value?.periods)) {
        setAvailablePeriods(periodsData.value.periods);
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
  const [quickCaptureTab, setQuickCaptureTab] = useState<QuickCaptureTab>('task');

  const openQuickCapture = (tab?: QuickCaptureTab) => {
    setQuickCaptureTab(tab || 'task');
    setIsQuickCaptureOpen(true);
  };

  const closeQuickCapture = () => {
    setIsQuickCaptureOpen(false);
  };

  const [isSettingsOpen, setIsSettingsOpen] = useState<boolean>(false);
  const openSettings = () => setIsSettingsOpen(true);
  const closeSettings = () => setIsSettingsOpen(false);

  const lastAppOpenDateRef = useRef<string | null>(null);
  const prevProfileRef = useRef<{ rating: number; tier: TierName } | null>(null);
  const initializedProfileRef = useRef<boolean>(false);

  // Temperament HUD queue + 2s debounce refs
  const hudQueueRef = useRef<QueuedHudEvent[]>([]);
  const hudPlayingRef = useRef<boolean>(false);
  const pendingDeltaRef = useRef<number>(0);
  const burstTierBeforeRef = useRef<TierName>('Soldier');
  const burstTierAfterRef = useRef<TierName>('Soldier');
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
      const gifTier: TierName =
        next.kind === 'gain'
          ? 'Professional'
          : resolveLossGifTier(next.tierBefore, next.tierAfter);

      const sfxKind: TemperamentSoundKind =
        next.kind === 'gain'
          ? 'high'
          : next.tierBefore === 'Reckless' && next.tierAfter === 'Rogue'
          ? 'rogue'
          : 'low';

      const cycleMs = GIF_CYCLE_MS[gifTier] ?? 3000;

      setHudActiveItem({
        id: next.id,
        kind: next.kind,
        delta: next.delta,
        gifTier,
        sfxKind,
        gifFinished: false,
      });
      playTemperamentSound(sfxKind);

      const freezeTimer = window.setTimeout(() => {
        setHudActiveItem((cur) =>
          cur && cur.id === next.id ? { ...cur, gifFinished: true } : cur
        );
      }, cycleMs);

      const hideTimer = window.setTimeout(() => {
        setHudActiveItem((cur) => (cur && cur.id === next.id ? null : cur));
        hudPlayingRef.current = false;
        pumpHudQueue();
      }, 5000);

      hudTimersRef.current.push(freezeTimer, hideTimer);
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
      }, 2000);
    },
    [enqueueHudItem]
  );

  const dismissMorningPopup = useCallback(() => {
    setMorningPopup(null);
  }, []);

  useEffect(() => {
    // Preload GIFs and profile PNGs for instant single-play display
    ['professional', 'soldier', 'reckless', 'rogue'].forEach((t) => {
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
      const overview = await api.getOverview();
      const resolvedToday = overview.today || initialPeriod.todayStr;
      if (overview.today) setTodayStr(overview.today);

      const resolvedPeriodId =
        overview.day?.period_id ||
        overview.active_quarter?.quarter_id ||
        initialPeriod.activeQuarterId;

      setActiveQuarterId(resolvedPeriodId);
      if (resolvedPeriodId.includes('SURPLUS')) {
        setActivePeriodType('SURPLUS');
      } else if (resolvedPeriodId.includes('Q4')) {
        setActivePeriodType('Q4');
      } else if (resolvedPeriodId.includes('Q3')) {
        setActivePeriodType('Q3');
      } else if (resolvedPeriodId.includes('Q2')) {
        setActivePeriodType('Q2');
      } else {
        setActivePeriodType('Q1');
      }

      setLemonAvailable(overview.lemon_available ?? false);

      if (lastAppOpenDateRef.current !== resolvedToday) {
        lastAppOpenDateRef.current = resolvedToday;
        api.recordAppOpen({ date_str: resolvedToday, source: 'web' }).catch(() => {});
      }

      const [fStateRes, accRes, cfgRes, profRes, morningRes] = await Promise.allSettled([
        api.getFocusStatus(),
        api.getPeriodAccountability(resolvedPeriodId),
        api.getSettings(),
        api.getProfile(),
        api.getMorningSettlement(),
      ]);

      if (fStateRes.status === 'fulfilled') {
        const fState = fStateRes.value;
        setFocusState(fState);
        setIsFocusActive(fState.is_focus_active);
        setCurrentSessionId(fState.current_session_id);
      }
      if (accRes.status === 'fulfilled') {
        const acc = accRes.value;
        setPeriodAccountability(acc);
        setJunkPoints(acc.jp_summary?.accumulated_jp ?? 0);
        setJunkPointLimit(acc.junk_point_limit ?? 50);
      }
      if (cfgRes.status === 'fulfilled') {
        setAppSettings(cfgRes.value);
      }

      const morning = morningRes.status === 'fulfilled' ? morningRes.value : null;
      if (morning && morning.has_pending) {
        setMorningPopup(morning);
        if (morning.gain_total > 0) {
          enqueueHudItem({
            kind: 'gain',
            delta: morning.gain_total,
            tierBefore: morning.tier_before || 'Soldier',
            tierAfter: morning.tier_after || 'Soldier',
          });
        }
        if (morning.loss_total < 0) {
          enqueueHudItem({
            kind: 'loss',
            delta: morning.loss_total,
            tierBefore: morning.tier_before || 'Soldier',
            tierAfter: morning.tier_after || 'Soldier',
            delayBeforeMs: morning.gain_total > 0 ? 2000 : 0,
          });
        }
        api
          .ackMorningSettlement(morning.events.map((e) => e.event_id))
          .catch(() => {});
      }

      if (profRes.status === 'fulfilled') {
        const prof = profRes.value;
        setProfileState(prof);

        const prev = prevProfileRef.current;
        if (initializedProfileRef.current && prev && !(morning && morning.has_pending)) {
          const diff = Math.round((prof.current_rating - prev.rating) * 100) / 100;
          if (Math.abs(diff) >= 0.01) {
            scheduleDebouncedDelta(diff, prev.tier, prof.current_tier);
          }
        }
        prevProfileRef.current = { rating: prof.current_rating, tier: prof.current_tier };
        initializedProfileRef.current = true;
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
