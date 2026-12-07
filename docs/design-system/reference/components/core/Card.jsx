import React from 'react';
export function Card({ interactive = false, className = '', children, ...rest }) {
  return <div className={'ph-card' + (interactive ? ' ph-card-interactive' : '') + ' ' + className} {...rest}>{children}</div>;
}
