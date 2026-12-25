import {
  CalendarCheck2,
  LayoutGrid,
  User,
  type LucideIcon,
} from 'lucide-react';

export interface NavRoute {
  to: string;
  label: string;
  icon: LucideIcon;
}

/**
 * Canonical Navigation & Page Order: Today <-> Quarter <-> Profile
 */
export const NAV_ROUTES: NavRoute[] = [
  { to: '/', label: 'Today', icon: CalendarCheck2 },
  { to: '/quarter', label: 'Quarter', icon: LayoutGrid },
  { to: '/profile', label: 'Profile', icon: User },
];

export const ROUTE_ORDER: Record<string, number> = {
  '/': 0,
  '/day': 0,
  '/quarter': 1,
  '/profile': 2,
};

export const PRIMARY_NAV_PAGES = NAV_ROUTES.map((r) => r.to);

export function normalizeNavPath(pathname: string): string {
  if (pathname === '/day') return '/';
  return pathname;
}
