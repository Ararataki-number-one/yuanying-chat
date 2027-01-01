  // Passive top-frame mobile pre-IME scale tracker (zero per-touch capture listeners or DOM walks).
  let preImeScale = 1;
  const diagPdCount = 0, diagTouchCount = 0, diagClickCount = 0, diagLastInput = '';
  try {
    if (!policy.desktop && g === g.top && g.EventTarget && typeof g.EventTarget.prototype.addEventListener === 'function') {
      const addEv = g.EventTarget.prototype.addEventListener;
      const isEditableEl = el => {
        if (!el || el.nodeType !== 1) return false;
        const tag = String(el.tagName || '').toUpperCase();
        if (tag === 'TEXTAREA') return !el.disabled && !el.readOnly;
        if (tag === 'INPUT') {
          const t = String(el.type || 'text').toLowerCase();
          return !el.disabled && !el.readOnly && !['button', 'checkbox', 'color', 'file', 'hidden', 'image', 'radio', 'range', 'reset', 'submit'].includes(t);
        }
        return !!el.isContentEditable || (typeof el.closest === 'function' && !!el.closest('[contenteditable]:not([contenteditable="false"])'));
      };
      const readVvScale = () => {
        const vv = g.visualViewport;
        return vv && typeof vv.scale === 'number' && Number.isFinite(vv.scale) && vv.scale >= 0.25 && vv.scale <= 4 ? vv.scale : 1;
      };
      preImeScale = readVvScale();
      if (g.visualViewport) {
        apply(addEv, g.visualViewport, ['resize', () => {
          try {
            const ae = g.document && g.document.activeElement;
            if (!isEditableEl(ae)) preImeScale = readVvScale();
          } catch (_) {}
        }, {passive: true}]);
      }
      apply(addEv, g, ['pageshow', () => { try { preImeScale = readVvScale(); } catch (_) {} }, {passive: true}]);
    }
  } catch (_) {}

  define(g, '__pocketchatPreImeScale', {get: () => preImeScale, configurable: false, enumerable: false});
  define(g, '__pocketchatStartLiveProbes', {value: startLiveProbes, configurable: false, enumerable: false});
  define(g, '__pocketchatChromiumFingerprintObserve', {value: observation, configurable: false, enumerable: false});
  define(g, marker, {value: true, configurable: false, enumerable: false});
})();
