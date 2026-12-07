import React from 'react';
import { Icon } from '../core/Icon.jsx';
const LETTERS = ['M', 'T', 'W', 'T', 'F', 'S', 'S'];
export function WeekStrip({ active = [], today, streak, className = '', ...rest }) {
  return (
    <div className={'ph-week ' + className} {...rest}>
      <div className="ph-week-days">{LETTERS.map((l, i) => <span key={i} className="ph-day" data-today={today === i} data-active={active.includes(i)}>{l}<i></i></span>)}</div>
      {streak > 0 && <span className="ph-streak"><Icon name="local_fire_department" />{streak}</span>}
    </div>
  );
}
