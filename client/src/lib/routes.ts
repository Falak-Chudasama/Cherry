import {
  CalendarCheck2,
  LayoutGrid,
  type LucideIcon,
} from 'lucide-react';

export interface NavRoute {
  to: string;
  label: string;
  icon: LucideIcon;
}

/**
 * Primary centered navigation pills: Today <-> Quarter
 * (Profile is accessed via the circular tier avatar on the far right.)
 */
export const NAV_ROUTES: NavRoute[] = [
  { to: '/', label: 'Today', icon: CalendarCheck2 },
  { to: '/quarter', label: 'Quarter', icon: LayoutGrid },
];

export const ROUTE_ORDER: Record<string, number> = {
  '/': 0,
  '/day': 0,
  '/quarter': 1,
  '/profile': 2,
};

export const PRIMARY_NAV_PAGES = ['/', '/quarter', '/profile'];

export function normalizeNavPath(pathname: string): string {
  if (pathname === '/day') return '/';
  return pathname;
}
