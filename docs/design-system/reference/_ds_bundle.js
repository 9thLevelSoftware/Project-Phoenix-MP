/* @ds-bundle: {"format":4,"namespace":"ProjectPhoenixDesignSystem_0fa12a","components":[{"name":"ActionButton","sourcePath":"components/core/ActionButton.jsx"},{"name":"Card","sourcePath":"components/core/Card.jsx"},{"name":"Icon","sourcePath":"components/core/Icon.jsx"},{"name":"ActivityRow","sourcePath":"components/home/ActivityRow.jsx"},{"name":"CycleContextRow","sourcePath":"components/home/CycleContextRow.jsx"},{"name":"WeekStrip","sourcePath":"components/home/WeekStrip.jsx"},{"name":"BottomNav","sourcePath":"components/shell/BottomNav.jsx"},{"name":"ConnectionPill","sourcePath":"components/shell/ConnectionPill.jsx"},{"name":"SyncStatusIcon","sourcePath":"components/shell/SyncStatusIcon.jsx"},{"name":"TopBar","sourcePath":"components/shell/TopBar.jsx"}],"sourceHashes":{"components/core/ActionButton.jsx":"632339cdb1e3","components/core/Card.jsx":"ddce9ea571cd","components/core/Icon.jsx":"6fe2613b401f","components/home/ActivityRow.jsx":"6faf98076d1b","components/home/CycleContextRow.jsx":"24b4c1b462b1","components/home/WeekStrip.jsx":"334f35748376","components/shell/BottomNav.jsx":"037528698657","components/shell/ConnectionPill.jsx":"b5983a2af815","components/shell/SyncStatusIcon.jsx":"7a6e82f20ce6","components/shell/TopBar.jsx":"1328b74c8415","ui_kits/app/HomeScreen.jsx":"2fdeb37bc783"},"inlinedExternals":[],"unexposedExports":[]} */

(() => {

const __ds_ns = (window.ProjectPhoenixDesignSystem_0fa12a = window.ProjectPhoenixDesignSystem_0fa12a || {});

const __ds_scope = {};

(__ds_ns.__errors = __ds_ns.__errors || []);

// components/core/Card.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
function Card({
  interactive = false,
  className = '',
  children,
  ...rest
}) {
  return /*#__PURE__*/React.createElement("div", _extends({
    className: 'ph-card' + (interactive ? ' ph-card-interactive' : '') + ' ' + className
  }, rest), children);
}
Object.assign(__ds_scope, { Card });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/core/Card.jsx", error: String((e && e.message) || e) }); }

// components/core/Icon.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
function Icon({
  name,
  outlined = false,
  size,
  className = '',
  style,
  ...rest
}) {
  return /*#__PURE__*/React.createElement("span", _extends({
    className: 'ph-icon' + (outlined ? ' ph-icon-outlined' : '') + ' ' + className,
    "aria-hidden": "true",
    style: size ? Object.assign({
      fontSize: size
    }, style) : style
  }, rest), name);
}
Object.assign(__ds_scope, { Icon });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/core/Icon.jsx", error: String((e && e.message) || e) }); }

// components/core/ActionButton.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
function FireCanvas() {
  const ref = React.useRef(null);
  React.useEffect(() => {
    const c = ref.current;
    if (!c || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const ctx = c.getContext('2d');
    let parts = [],
      raf,
      t0 = performance.now();
    const make = () => ({
      x: Math.random(),
      y: 1 + Math.random() * 0.1,
      r: Math.random() * 8 + 4,
      v: Math.random() * 0.015 + 0.006,
      life: 1,
      drift: Math.random() * 100
    });
    const tick = now => {
      const w = c.clientWidth,
        h = c.clientHeight;
      if (c.width !== w || c.height !== h) {
        c.width = w;
        c.height = h;
      }
      const t = (now - t0) / 800;
      parts = parts.filter(p => {
        p.y -= p.v;
        p.life -= 0.02;
        p.r *= 0.97;
        return p.life > 0 && p.r >= 1;
      });
      if (parts.length < 80) parts.push(make(), make());
      ctx.clearRect(0, 0, w, h);
      ctx.globalCompositeOperation = 'lighter';
      for (const p of parts) {
        const x = p.x * w + Math.sin(t + p.drift) * 4,
          y = p.y * h;
        ctx.globalAlpha = p.life > 0.4 ? 1 : Math.max(0, Math.min(1, p.life * 2));
        ctx.fillStyle = p.life > 0.7 ? '#FFD700' : p.life > 0.4 ? '#FF6B00' : '#FF4500';
        ctx.beginPath();
        ctx.arc(x, y, p.r, 0, 6.2832);
        ctx.fill();
        if (p.life > 0.5) {
          ctx.globalAlpha = (p.life - 0.5) * 0.45;
          ctx.fillStyle = '#FFFFFF';
          ctx.beginPath();
          ctx.arc(x, y, p.r * 0.4, 0, 6.2832);
          ctx.fill();
        }
      }
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, []);
  return /*#__PURE__*/React.createElement("canvas", {
    ref: ref
  });
}
function ActionButton({
  variant = 'secondary',
  label,
  supportingText,
  icon,
  iconOutlined = false,
  iconAnimation = 'none',
  height,
  className = '',
  style,
  children,
  ...rest
}) {
  const fire = variant === 'fire';
  const cls = 'ph-action' + (variant === 'primary' ? ' ph-action-primary' : fire ? ' ph-action-fire' : '') + ' ' + className;
  return /*#__PURE__*/React.createElement("button", _extends({
    type: "button",
    className: cls,
    style: height ? Object.assign({
      minHeight: height
    }, style) : style
  }, rest), fire && !rest.disabled && /*#__PURE__*/React.createElement(FireCanvas, null), /*#__PURE__*/React.createElement("span", {
    className: "ph-action-content"
  }, icon && /*#__PURE__*/React.createElement(__ds_scope.Icon, {
    name: icon,
    outlined: iconOutlined,
    "data-anim": fire ? 'fire' : iconAnimation
  }), /*#__PURE__*/React.createElement("span", {
    className: "ph-action-text"
  }, /*#__PURE__*/React.createElement("span", {
    className: "ph-action-label"
  }, label || children), supportingText && /*#__PURE__*/React.createElement("span", {
    className: "ph-action-support"
  }, supportingText))));
}
Object.assign(__ds_scope, { ActionButton });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/core/ActionButton.jsx", error: String((e && e.message) || e) }); }

// components/home/ActivityRow.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
function ActivityRow({
  title,
  detail,
  timestamp,
  onClick,
  className = '',
  ...rest
}) {
  const Tag = onClick ? 'button' : 'div';
  return /*#__PURE__*/React.createElement(Tag, _extends({
    className: 'ph-activity-row ' + className,
    onClick: onClick
  }, onClick ? {
    type: 'button'
  } : {}, rest), /*#__PURE__*/React.createElement("span", {
    className: "ph-activity-dot"
  }), /*#__PURE__*/React.createElement("span", {
    className: "ph-row-text"
  }, /*#__PURE__*/React.createElement("span", {
    className: "ph-row-title"
  }, title), /*#__PURE__*/React.createElement("span", {
    className: "ph-row-detail"
  }, detail), /*#__PURE__*/React.createElement("span", {
    className: "ph-row-detail"
  }, timestamp)), onClick && /*#__PURE__*/React.createElement(__ds_scope.Icon, {
    name: "chevron_right",
    className: "ph-chevron"
  }));
}
Object.assign(__ds_scope, { ActivityRow });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/home/ActivityRow.jsx", error: String((e && e.message) || e) }); }

// components/home/CycleContextRow.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
function CycleContextRow({
  cycleName,
  dayNumber,
  dayName,
  routineName,
  className = '',
  ...rest
}) {
  const detail = ['Day ' + dayNumber, dayName, routineName || 'No routine assigned'].filter(Boolean).join(' • ');
  return /*#__PURE__*/React.createElement("button", _extends({
    type: "button",
    className: 'ph-cycle-row ' + className
  }, rest), /*#__PURE__*/React.createElement("span", {
    className: "ph-row-text"
  }, /*#__PURE__*/React.createElement("span", {
    className: "ph-row-title"
  }, cycleName), /*#__PURE__*/React.createElement("span", {
    className: "ph-row-detail"
  }, detail)), /*#__PURE__*/React.createElement(__ds_scope.Icon, {
    name: "chevron_right",
    className: "ph-chevron"
  }));
}
Object.assign(__ds_scope, { CycleContextRow });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/home/CycleContextRow.jsx", error: String((e && e.message) || e) }); }

// components/home/WeekStrip.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
const LETTERS = ['M', 'T', 'W', 'T', 'F', 'S', 'S'];
function WeekStrip({
  active = [],
  today,
  streak,
  className = '',
  ...rest
}) {
  return /*#__PURE__*/React.createElement("div", _extends({
    className: 'ph-week ' + className
  }, rest), /*#__PURE__*/React.createElement("div", {
    className: "ph-week-days"
  }, LETTERS.map((l, i) => /*#__PURE__*/React.createElement("span", {
    key: i,
    className: "ph-day",
    "data-today": today === i,
    "data-active": active.includes(i)
  }, l, /*#__PURE__*/React.createElement("i", null)))), streak > 0 && /*#__PURE__*/React.createElement("span", {
    className: "ph-streak"
  }, /*#__PURE__*/React.createElement(__ds_scope.Icon, {
    name: "local_fire_department"
  }), streak));
}
Object.assign(__ds_scope, { WeekStrip });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/home/WeekStrip.jsx", error: String((e && e.message) || e) }); }

// components/shell/BottomNav.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
const DEFAULT_ITEMS = [{
  id: 'analytics',
  label: 'Analytics',
  icon: 'bar_chart'
}, {
  id: 'insights',
  label: 'Insights',
  icon: 'auto_awesome'
}, {
  id: 'home',
  label: 'Home',
  icon: 'home'
}, {
  id: 'profile',
  label: 'Profile',
  icon: 'person'
}, {
  id: 'settings',
  label: 'Settings',
  icon: 'settings'
}];
function BottomNav({
  items = DEFAULT_ITEMS,
  value = 'home',
  onChange,
  profileBadgeColor,
  className = '',
  ...rest
}) {
  return /*#__PURE__*/React.createElement("nav", _extends({
    className: 'ph-bottomnav ' + className,
    role: "tablist"
  }, rest), items.map(it => /*#__PURE__*/React.createElement("button", {
    key: it.id,
    type: "button",
    role: "tab",
    className: "ph-navitem",
    "aria-selected": value === it.id,
    onClick: () => onChange && onChange(it.id)
  }, /*#__PURE__*/React.createElement("span", {
    className: "ph-navitem-icon"
  }, /*#__PURE__*/React.createElement(__ds_scope.Icon, {
    name: it.icon
  }), (it.badgeColor || it.id === 'profile' && profileBadgeColor) && /*#__PURE__*/React.createElement("span", {
    className: "ph-navitem-badge",
    style: {
      background: it.badgeColor || profileBadgeColor
    }
  })), /*#__PURE__*/React.createElement("span", {
    className: "ph-navitem-label"
  }, it.label))));
}
Object.assign(__ds_scope, { BottomNav });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/shell/BottomNav.jsx", error: String((e && e.message) || e) }); }

// components/shell/ConnectionPill.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
const LABELS = {
  disconnected: ['Click to Connect', 'Connect'],
  connecting: ['Connecting…', 'Connecting'],
  connected: ['Connected', 'Connected'],
  error: ['Reconnect', 'Retry']
};
function ConnectionPill({
  state = 'disconnected',
  compact = false,
  className = '',
  ...rest
}) {
  return /*#__PURE__*/React.createElement("button", _extends({
    type: "button",
    className: 'ph-conn' + (compact ? ' compact' : '') + ' ' + className,
    "data-state": state
  }, rest), /*#__PURE__*/React.createElement("span", {
    className: "ph-conn-pill"
  }, (LABELS[state] || LABELS.disconnected)[compact ? 1 : 0]));
}
Object.assign(__ds_scope, { ConnectionPill });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/shell/ConnectionPill.jsx", error: String((e && e.message) || e) }); }

// components/shell/SyncStatusIcon.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
const ICON = {
  syncing: 'sync',
  error: 'cloud_off'
};
function SyncStatusIcon({
  state = 'idle',
  className = '',
  ...rest
}) {
  return /*#__PURE__*/React.createElement("span", _extends({
    className: 'ph-sync ' + className,
    "data-state": state
  }, rest), /*#__PURE__*/React.createElement(__ds_scope.Icon, {
    name: ICON[state] || 'cloud_done'
  }));
}
Object.assign(__ds_scope, { SyncStatusIcon });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/shell/SyncStatusIcon.jsx", error: String((e && e.message) || e) }); }

// components/shell/TopBar.jsx
try { (() => {
function _extends() { return _extends = Object.assign ? Object.assign.bind() : function (n) { for (var e = 1; e < arguments.length; e++) { var t = arguments[e]; for (var r in t) ({}).hasOwnProperty.call(t, r) && (n[r] = t[r]); } return n; }, _extends.apply(null, arguments); }
function TopBar({
  title,
  subtitle = 'Project Phoenix',
  onBack,
  className = '',
  children,
  ...rest
}) {
  return /*#__PURE__*/React.createElement("header", _extends({
    className: 'ph-topbar ' + className
  }, rest), onBack && /*#__PURE__*/React.createElement("button", {
    type: "button",
    className: "ph-topbar-back",
    "aria-label": "Back",
    onClick: onBack
  }, /*#__PURE__*/React.createElement(__ds_scope.Icon, {
    name: "arrow_back"
  })), /*#__PURE__*/React.createElement("div", {
    className: "ph-topbar-titles"
  }, /*#__PURE__*/React.createElement("span", {
    className: 'ph-topbar-title' + (subtitle ? '' : ' compact')
  }, title), subtitle && /*#__PURE__*/React.createElement("span", {
    className: "ph-topbar-sub"
  }, subtitle)), /*#__PURE__*/React.createElement("div", {
    className: "ph-topbar-actions"
  }, children));
}
Object.assign(__ds_scope, { TopBar });
})(); } catch (e) { __ds_ns.__errors.push({ path: "components/shell/TopBar.jsx", error: String((e && e.message) || e) }); }

// ui_kits/app/HomeScreen.jsx
try { (() => {
(() => {
  const {
    ActionButton,
    CycleContextRow,
    WeekStrip,
    ActivityRow
  } = window.ProjectPhoenixDesignSystem_0fa12a;
  const ACTIVITY = [{
    title: 'Pull Day A',
    detail: '12 sets • 96 total reps',
    timestamp: 'Dec 1 • 6:42 PM'
  }, {
    title: 'Bench Press',
    detail: '3 sets • 24 total reps',
    timestamp: 'Nov 30 • 7:10 AM',
    exercise: true
  }, {
    title: 'Push Day A',
    detail: '14 sets • 118 total reps',
    timestamp: 'Nov 29 • 6:15 PM'
  }, {
    title: 'Workout Session',
    detail: '1 set • 1 total rep',
    timestamp: 'Nov 27 • 8:02 PM'
  }];
  function HomeScreen({
    hasCycle,
    hasHistory,
    onNavigate
  }) {
    return /*#__PURE__*/React.createElement("div", {
      className: "kit-home"
    }, /*#__PURE__*/React.createElement("div", {
      className: "kit-launch"
    }, hasCycle && /*#__PURE__*/React.createElement(ActionButton, {
      variant: "primary",
      icon: "play_arrow",
      iconAnimation: "pulse",
      label: "Start Workout",
      supportingText: "Leg Day A",
      onClick: () => onNavigate('Workout')
    }), /*#__PURE__*/React.createElement("div", {
      className: "kit-shortcuts"
    }, /*#__PURE__*/React.createElement("div", {
      className: "kit-pair"
    }, /*#__PURE__*/React.createElement(ActionButton, {
      icon: "fitness_center",
      iconOutlined: true,
      label: "Single Exercise",
      height: 60,
      onClick: () => onNavigate('Single Exercise')
    }), /*#__PURE__*/React.createElement(ActionButton, {
      icon: "format_list_bulleted",
      label: "Routines",
      height: 60,
      onClick: () => onNavigate('Daily Routines')
    })), /*#__PURE__*/React.createElement(ActionButton, {
      icon: "loop",
      iconAnimation: "rotate",
      label: "Cycles",
      height: 60,
      onClick: () => onNavigate('Training Cycles')
    })), /*#__PURE__*/React.createElement(ActionButton, {
      variant: "fire",
      icon: "local_fire_department",
      label: "Just Lift",
      onClick: () => onNavigate('Just Lift')
    }), hasCycle && /*#__PURE__*/React.createElement(CycleContextRow, {
      cycleName: "Push / Pull / Legs",
      dayNumber: 3,
      dayName: "Legs",
      routineName: "Leg Day A",
      onClick: () => onNavigate('Training Cycles')
    })), /*#__PURE__*/React.createElement(WeekStrip, {
      active: hasHistory ? [0, 1] : [],
      today: 2,
      streak: hasHistory ? 12 : 0
    }), /*#__PURE__*/React.createElement("div", null, /*#__PURE__*/React.createElement("h3", {
      className: "ph-section-title"
    }, "Recent Activity"), hasHistory ? /*#__PURE__*/React.createElement("div", {
      className: "kit-rows"
    }, ACTIVITY.map(a => /*#__PURE__*/React.createElement(ActivityRow, {
      key: a.title,
      title: a.title,
      detail: a.detail,
      timestamp: a.timestamp,
      onClick: a.exercise ? () => onNavigate('Single Exercise') : undefined
    }))) : /*#__PURE__*/React.createElement("p", {
      className: "ph-empty"
    }, "No recent workouts yet.")));
  }
  window.HomeScreen = HomeScreen;
})();
})(); } catch (e) { __ds_ns.__errors.push({ path: "ui_kits/app/HomeScreen.jsx", error: String((e && e.message) || e) }); }

__ds_ns.ActionButton = __ds_scope.ActionButton;

__ds_ns.Card = __ds_scope.Card;

__ds_ns.Icon = __ds_scope.Icon;

__ds_ns.ActivityRow = __ds_scope.ActivityRow;

__ds_ns.CycleContextRow = __ds_scope.CycleContextRow;

__ds_ns.WeekStrip = __ds_scope.WeekStrip;

__ds_ns.BottomNav = __ds_scope.BottomNav;

__ds_ns.ConnectionPill = __ds_scope.ConnectionPill;

__ds_ns.SyncStatusIcon = __ds_scope.SyncStatusIcon;

__ds_ns.TopBar = __ds_scope.TopBar;

})();
