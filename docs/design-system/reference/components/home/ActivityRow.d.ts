import * as React from 'react';
export interface ActivityRowProps extends Omit<React.HTMLAttributes<HTMLElement>, 'title'> {
  title: React.ReactNode;
  /** e.g. "4 sets • 38 total reps". */
  detail: React.ReactNode;
  /** Pre-formatted "MMM d • h:mm a". */
  timestamp: React.ReactNode;
  /** Makes the row tappable and shows a chevron. */
  onClick?: () => void;
}
export function ActivityRow(props: ActivityRowProps): JSX.Element;
