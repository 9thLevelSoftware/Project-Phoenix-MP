import React from 'react';
import { Icon } from '../core/Icon.jsx';
const ICON = { syncing: 'sync', error: 'cloud_off' };
export function SyncStatusIcon({ state = 'idle', className = '', ...rest }) {
  return <span className={'ph-sync ' + className} data-state={state} {...rest}><Icon name={ICON[state] || 'cloud_done'} /></span>;
}
