import * as React from 'react';
export interface ConnectionPillProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  /** disconnected = blue · connecting = sweeping blue/green gradient · connected = success green · error = red */
  state?: 'disconnected' | 'connecting' | 'connected' | 'error';
  /** Short labels and 124px cap for narrow top bars. */
  compact?: boolean;
}
export function ConnectionPill(props: ConnectionPillProps): JSX.Element;
