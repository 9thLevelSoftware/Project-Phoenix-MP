import React from 'react';
import { Icon } from '../core/Icon.jsx';
export function CycleContextRow({ cycleName, dayNumber, dayName, routineName, className = '', ...rest }) {
  const detail = ['Day ' + dayNumber, dayName, routineName || 'No routine assigned'].filter(Boolean).join(' • ');
  return <button type="button" className={'ph-cycle-row ' + className} {...rest}><span className="ph-row-text"><span className="ph-row-title">{cycleName}</span><span className="ph-row-detail">{detail}</span></span><Icon name="chevron_right" className="ph-chevron" /></button>;
}
