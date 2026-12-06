import * as React from 'react';
export interface SyncStatusIconProps extends React.HTMLAttributes<HTMLSpanElement> {
  /** idle = muted cloud · syncing = rotating orange · success = green · partial = tertiary cyan · error = red cloud_off */
  state?: 'idle' | 'syncing' | 'success' | 'partial' | 'error';
}
export function SyncStatusIcon(props: SyncStatusIconProps): JSX.Element;
