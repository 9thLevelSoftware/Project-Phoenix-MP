import * as React from 'react';
export interface IconProps extends React.HTMLAttributes<HTMLSpanElement> {
  /** Material Icons ligature name in snake_case, e.g. "local_fire_department", "play_arrow", "chevron_right". */
  name: string;
  /** Use the Outlined family (the app uses it for fitness_center). */
  outlined?: boolean;
  /** Pixel size. 28 in primary actions, 22 in shortcuts and nav, 20 in the top bar, 18 for chevrons. */
  size?: number;
}
export function Icon(props: IconProps): JSX.Element;
