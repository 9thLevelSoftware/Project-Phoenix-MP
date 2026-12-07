import React from 'react';
export function Icon({ name, outlined = false, size, className = '', style, ...rest }) {
  return <span className={'ph-icon' + (outlined ? ' ph-icon-outlined' : '') + ' ' + className} aria-hidden="true" style={size ? Object.assign({ fontSize: size }, style) : style} {...rest}>{name}</span>;
}
