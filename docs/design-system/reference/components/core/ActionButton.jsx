import React from 'react';
import { Icon } from './Icon.jsx';
function FireCanvas() {
  const ref = React.useRef(null);
  React.useEffect(() => {
    const c = ref.current;
    if (!c || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const ctx = c.getContext('2d');
    let parts = [], raf, t0 = performance.now();
    const make = () => ({ x: Math.random(), y: 1 + Math.random() * 0.1, r: Math.random() * 8 + 4, v: Math.random() * 0.015 + 0.006, life: 1, drift: Math.random() * 100 });
    const tick = (now) => {
      const w = c.clientWidth, h = c.clientHeight;
      if (c.width !== w || c.height !== h) { c.width = w; c.height = h; }
      const t = (now - t0) / 800;
      parts = parts.filter(p => { p.y -= p.v; p.life -= 0.02; p.r *= 0.97; return p.life > 0 && p.r >= 1; });
      if (parts.length < 80) parts.push(make(), make());
      ctx.clearRect(0, 0, w, h);
      ctx.globalCompositeOperation = 'lighter';
      for (const p of parts) {
        const x = p.x * w + Math.sin(t + p.drift) * 4, y = p.y * h;
        ctx.globalAlpha = p.life > 0.4 ? 1 : Math.max(0, Math.min(1, p.life * 2));
        ctx.fillStyle = p.life > 0.7 ? '#FFD700' : p.life > 0.4 ? '#FF6B00' : '#FF4500';
        ctx.beginPath(); ctx.arc(x, y, p.r, 0, 6.2832); ctx.fill();
        if (p.life > 0.5) { ctx.globalAlpha = (p.life - 0.5) * 0.45; ctx.fillStyle = '#FFFFFF'; ctx.beginPath(); ctx.arc(x, y, p.r * 0.4, 0, 6.2832); ctx.fill(); }
      }
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, []);
  return <canvas ref={ref}></canvas>;
}
export function ActionButton({ variant = 'secondary', label, supportingText, icon, iconOutlined = false, iconAnimation = 'none', height, className = '', style, children, ...rest }) {
  const fire = variant === 'fire';
  const cls = 'ph-action' + (variant === 'primary' ? ' ph-action-primary' : fire ? ' ph-action-fire' : '') + ' ' + className;
  return (
    <button type="button" className={cls} style={height ? Object.assign({ minHeight: height }, style) : style} {...rest}>
      {fire && !rest.disabled && <FireCanvas />}
      <span className="ph-action-content">
        {icon && <Icon name={icon} outlined={iconOutlined} data-anim={fire ? 'fire' : iconAnimation} />}
        <span className="ph-action-text">
          <span className="ph-action-label">{label || children}</span>
          {supportingText && <span className="ph-action-support">{supportingText}</span>}
        </span>
      </span>
    </button>
  );
}
