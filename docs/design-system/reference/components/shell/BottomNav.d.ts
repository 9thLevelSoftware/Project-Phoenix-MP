import * as React from 'react';
export interface BottomNavItem { id: string; label: string; icon: string; badgeColor?: string; }
export interface BottomNavProps extends Omit<React.HTMLAttributes<HTMLElement>, 'onChange'> {
  /** Defaults to the app's five tabs: Analytics, Insights, Home, Profile, Settings. */
  items?: BottomNavItem[];
  /** Selected item id. */
  value?: string;
  onChange?: (id: string) => void;
  /** 8px dot on the Profile icon showing the active profile's colour. */
  profileBadgeColor?: string;
}
export function BottomNav(props: BottomNavProps): JSX.Element;
