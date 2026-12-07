import React from 'react';
import { Icon } from '../core/Icon.jsx';
export function TopBar({ title, subtitle = 'Project Phoenix', onBack, className = '', children, ...rest }) {
  return (
    <header className={'ph-topbar ' + className} {...rest}>
      {onBack && <button type="button" className="ph-topbar-back" aria-label="Back" onClick={onBack}><Icon name="arrow_back" /></button>}
      <div className="ph-topbar-titles">
        <span className={'ph-topbar-title' + (subtitle ? '' : ' compact')}>{title}</span>
        {subtitle && <span className="ph-topbar-sub">{subtitle}</span>}
      </div>
      <div className="ph-topbar-actions">{children}</div>
    </header>
  );
}
