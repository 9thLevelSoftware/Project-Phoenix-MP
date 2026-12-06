import React from 'react';
const LABELS = { disconnected: ['Click to Connect', 'Connect'], connecting: ['Connecting…', 'Connecting'], connected: ['Connected', 'Connected'], error: ['Reconnect', 'Retry'] };
export function ConnectionPill({ state = 'disconnected', compact = false, className = '', ...rest }) {
  return <button type="button" className={'ph-conn' + (compact ? ' compact' : '') + ' ' + className} data-state={state} {...rest}><span className="ph-conn-pill">{(LABELS[state] || LABELS.disconnected)[compact ? 1 : 0]}</span></button>;
}
