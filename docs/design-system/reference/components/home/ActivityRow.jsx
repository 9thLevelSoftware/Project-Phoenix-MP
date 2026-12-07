import React from 'react';
import { Icon } from '../core/Icon.jsx';
export function ActivityRow({ title, detail, timestamp, onClick, className = '', ...rest }) {
  const Tag = onClick ? 'button' : 'div';
  return (
    <Tag className={'ph-activity-row ' + className} onClick={onClick} {...(onClick ? { type: 'button' } : {})} {...rest}>
      <span className="ph-activity-dot"></span>
      <span className="ph-row-text"><span className="ph-row-title">{title}</span><span className="ph-row-detail">{detail}</span><span className="ph-row-detail">{timestamp}</span></span>
      {onClick && <Icon name="chevron_right" className="ph-chevron" />}
    </Tag>
  );
}
