import type { TierName } from '../types';

const TIER_MAP: Record<string, TierName> = {
  professional: 'Professional',
  hardened: 'Hardened',
  violent: 'Violent',
  psycho: 'Psycho',
  // Legacy tier aliases (pre-rebrand backend/cache compatibility)
  soldier: 'Hardened',
  reckless: 'Violent',
  rogue: 'Psycho',
};

export function normalizeTier(raw?: string | null, fallback: TierName = 'Hardened'): TierName {
  if (!raw) return fallback;
  return TIER_MAP[raw.trim().toLowerCase()] ?? fallback;
}
