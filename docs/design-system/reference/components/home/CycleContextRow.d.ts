import * as React from 'react';
export interface CycleContextRowProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  cycleName: string;
  dayNumber: number;
  dayName?: string;
  /** Falls back to "No routine assigned". */
  routineName?: string;
}
export function CycleContextRow(props: CycleContextRowProps): JSX.Element;
