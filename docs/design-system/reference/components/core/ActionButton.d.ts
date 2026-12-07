import * as React from 'react';
export interface ActionButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  /** primary = solid Phoenix orange, 72px, 24px radius · secondary = slate surface with hairline, 56–60px, 18px radius · fire = Just Lift: dark ember base with live flame particles */
  variant?: 'primary' | 'secondary' | 'fire';
  label?: React.ReactNode;
  /** Second line under the label (e.g. today's routine name). */
  supportingText?: React.ReactNode;
  /** Material Icons name. */
  icon?: string;
  iconOutlined?: boolean;
  /** Press-only icon feedback. */
  iconAnimation?: 'none' | 'pulse' | 'rotate' | 'tilt';
  /** Min-height override in px (Home uses 72 primary / 60 shortcut; 56 / 48 on short screens). */
  height?: number;
}
export function ActionButton(props: ActionButtonProps): JSX.Element;
