import * as React from 'react';
export interface TopBarProps extends Omit<React.HTMLAttributes<HTMLElement>, 'title'> {
  title: React.ReactNode;
  /** Gradient brand line under the title. Pass null to hide (title drops to title-medium). */
  subtitle?: React.ReactNode | null;
  /** Shows the back arrow when provided. */
  onBack?: () => void;
  /** Trailing actions: SyncStatusIcon then ConnectionPill. */
  children?: React.ReactNode;
}
export function TopBar(props: TopBarProps): JSX.Element;
