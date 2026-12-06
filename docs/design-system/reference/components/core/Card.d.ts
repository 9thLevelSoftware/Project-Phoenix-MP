import * as React from 'react';
export interface CardProps extends React.HTMLAttributes<HTMLDivElement> {
  /** ExpressiveCard: 2px outline-variant border, 8dp elevation, press-scale 0.95. Leave false for static informational cards. */
  interactive?: boolean;
  children?: React.ReactNode;
}
export function Card(props: CardProps): JSX.Element;
