import React from 'react';
import { Icon } from '../core/Icon.jsx';
const DEFAULT_ITEMS = [
  { id: 'analytics', label: 'Analytics', icon: 'bar_chart' },
  { id: 'insights', label: 'Insights', icon: 'auto_awesome' },
  { id: 'home', label: 'Home', icon: 'home' },
  { id: 'profile', label: 'Profile', icon: 'person' },
  { id: 'settings', label: 'Settings', icon: 'settings' },
];
export function BottomNav({ items = DEFAULT_ITEMS, value = 'home', onChange, profileBadgeColor, className = '', ...rest }) {
  return (
    <nav className={'ph-bottomnav ' + className} role="tablist" {...rest}>
      {items.map(it => (
        <button key={it.id} type="button" role="tab" className="ph-navitem" aria-selected={value === it.id} onClick={() => onChange && onChange(it.id)}>
          <span className="ph-navitem-icon"><Icon name={it.icon} />{(it.badgeColor || (it.id === 'profile' && profileBadgeColor)) && <span className="ph-navitem-badge" style={{ background: it.badgeColor || profileBadgeColor }}></span>}</span>
          <span className="ph-navitem-label">{it.label}</span>
        </button>
      ))}
    </nav>
  );
}
