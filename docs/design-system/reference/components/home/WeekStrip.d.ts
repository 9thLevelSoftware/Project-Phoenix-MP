import * as React from 'react';
export interface WeekStripProps extends React.HTMLAttributes<HTMLDivElement> {
  /** Indices (0 = Monday … 6 = Sunday) with a logged workout. */
  active?: number[];
  /** Index of today. */
  today?: number;
  /** Shows the flame streak pill when > 0. */
  streak?: number;
}
export function WeekStrip(props: WeekStripProps): JSX.Element;
