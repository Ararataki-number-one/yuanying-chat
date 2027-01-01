  // If document-start ran in the child first, only that realm holds its installed method
  // references. Check its outputs directly without recursively calling its full observation.
  function frameAudioMatches(win) {
    try {
      const buffer = new win.AudioBuffer({length: 64, numberOfChannels: 1, sampleRate: 48000});
      const copy = new win.Float32Array(64);
      buffer.copyFromChannel(copy, 0);
      const {sample, delta} = audioDelta(64, 48000, 0);
      return copy[sample] === Math.fround(delta) && !different(copy, buffer.getChannelData(0));
    } catch (_) { return false; }
  }

  function frameRectsMatch(win) {
    let box;
    try {
      const doc = win.document;
      box = doc.createElement('div');
      box.style.cssText = 'position:fixed;left:0;top:0;width:20px;height:10px;';
      doc.body.appendChild(box);
      const range = doc.createRange();
      range.selectNode(box);
      return [box, range].every(target => {
        const rect = target.getBoundingClientRect(), first = target.getClientRects()[0];
        return first && first.x === rect.x && first.y === rect.y
            && rect.width === 20 + rectNoiseX && rect.height === 10 + rectNoiseY;
      });
    } catch (_) { return false; }
    finally { if (box && box.parentNode) box.parentNode.removeChild(box); }
  }

  function observation() {
    const fields = {};
    for (const field of ['canvas', 'webgl', 'audio', 'webrtc', 'stealth', 'offscreenCanvas', 'clientRects']) {
      fields[field] = {state: statuses[field] === 'installed' ? 'failed' : (statuses[field] === 'proxy-safe' ? 'page-observed' : statuses[field])};
    }
    let toStringSample = '', toStringStealthOk = false;
    try {
      const s = Function.prototype.toString.call(Function.prototype.toString);
      const cStr = Canvas && Canvas.prototype.toDataURL ? Function.prototype.toString.call(Canvas.prototype.toDataURL) : 'function toDataURL() { [native code] }';
      toStringSample = String(cStr || '').slice(0, 120);
      toStringStealthOk = s.indexOf('[native code]') >= 0 && toStringSample.indexOf('[native code]') >= 0;
      if (statuses.stealth === 'installed' && toStringStealthOk) fields.stealth.state = 'page-observed';
    } catch (_) {}
    if (statuses.canvas === 'installed') {
      try {
        const methods = installed.canvas, canvas = createCanvas('canvas'); canvas.width = 48; canvas.height = 24;
        const context = canvas.getContext('2d');
        context.fillStyle = '#517399'; context.fillRect(0, 0, 24, 12);
        context.fillStyle = '#2f5d8c'; context.fillRect(24, 0, 24, 12);
        context.fillStyle = '#7fa3c4'; context.fillRect(0, 12, 24, 12);
        context.fillStyle = '#1e3a5f'; context.fillRect(24, 12, 24, 12);
        context.fillStyle = '#ffffff'; context.font = '14px sans-serif'; context.fillText('PC', 6, 17);
        const baseline = apply(getImageData, context, [0, 0, 48, 24]), observed = context.getImageData(0, 0, 48, 24);
        const preserved = apply(getImageData, context, [0, 0, 48, 24]);
        let toBlobOk = Canvas.prototype.toBlob === methods.guardedBlob;
        if (!toBlobOk && typeof canvas.toBlob === 'function') {
          // Frameworks like Angular Zone.js wrap async prototype methods around our already-installed guard;
          // verify delegation behaviorally so genuine bypasses still fail while Zone.js pages never false-fail.
          const beforeHits = guardedBlobHits;
          try { canvas.toBlob(() => {}); } catch (_) {}
          toBlobOk = guardedBlobHits > beforeHits;
        }
        if (Context.prototype.getImageData === methods.guardedImageData
            && Canvas.prototype.toDataURL === methods.guardedURL
            && toBlobOk
            && different(baseline.data, observed.data)
            && !different(baseline.data, preserved.data)) {
          fields.canvas.state = 'page-observed';
        }
      } catch (_) {}
    }
    if (statuses.offscreenCanvas === 'installed' && installed.offscreenCanvas) {
      try {
        const off = new g.OffscreenCanvas(8, 8), ctx = off.getContext('2d');
        if (ctx) {
          ctx.fillStyle = '#517399'; ctx.fillRect(0, 0, 8, 8);
          const obs = ctx.getImageData(0, 0, 8, 8);
          if (obs && obs.data && obs.data.length === 256) fields.offscreenCanvas.state = 'page-observed';
        }
      } catch (_) {}
    }
    if (statuses.webgl === 'installed' && installed.webgl.every(x => x.p.getExtension === x.guardedExtension && x.p.getParameter === x.guardedParameter && x.p.getSupportedExtensions === x.guardedExtensions)) {
      let context;
      try {
        const canvas = createCanvas('canvas'); canvas.width = 1; canvas.height = 1;
        context = canvas.getContext('webgl') || canvas.getContext('webgl2');
        if (!context) fields.webgl.state = 'unsupported';
        else if (installed.webgl[0].realistic) {
          const v = context.getParameter(37445), r = context.getParameter(37446);
          if (v === policy.webglVendor && r === policy.webglRenderer) fields.webgl.state = 'page-observed';
        } else {
          const extensions = context.getSupportedExtensions();
          if (extensions && !extensions.some(x => x.toLowerCase() === 'webgl_debug_renderer_info') && context.getExtension('WEBGL_debug_renderer_info') === null && context.getParameter(37445) === null && context.getParameter(37446) === null) fields.webgl.state = 'page-observed';
        }
      } catch (_) {}
      finally { if (context) try { const release = context.getExtension('WEBGL_lose_context'); if (release) release.loseContext(); } catch (_) {} }
    }
    if (statuses.audio === 'installed' && installed.audio) {
      try {
        const {Audio, nativeCopy, nativeChannelData} = installed.audio;
        const buffer = new Audio({length: 64, numberOfChannels: 1, sampleRate: 48000});
        const raw = apply(nativeChannelData, buffer, [0]); raw.fill(0.125);
        const baseline = new Float32Array(64), observedCopy = new Float32Array(64);
        apply(nativeCopy, buffer, [baseline, 0]);
        buffer.copyFromChannel(observedCopy, 0);
        const observedLive = buffer.getChannelData(0);
        if (installed.audio.intact()
            && different(baseline, observedCopy)
            && different(baseline, observedLive)) {
          fields.audio.state = 'page-observed';
        }
      } catch (_) {}
    }
    if (statuses.clientRects === 'installed' && installed.clientRects) {
      try {
        if (installed.clientRects.intact()) {
          fields.clientRects.state = 'page-observed';
        }
      } catch (_) {}
    }
    let webrtcBlocked = false;
    if (webrtcMode === 'block' && statuses.webrtc === 'installed') {
      let blocked = true;
      for (const [name] of installed.webrtc) { try { new g[name](); blocked = false; } catch (error) { if (!error || error.name !== 'NotAllowedError') blocked = false; } }
      if (blocked) { fields.webrtc.state = 'page-observed'; webrtcBlocked = true; }
    }
    let liveWebglVendor = '', liveWebglRenderer = '', webglContextAvailable = false, webglMaxTextureSize = 0;
    {
      let glCtx = null;
      try {
        const probeCanvas = createCanvas && createCanvas('canvas');
        if (probeCanvas) {
          probeCanvas.width = 1; probeCanvas.height = 1;
          glCtx = probeCanvas.getContext('webgl') || probeCanvas.getContext('webgl2');
          if (glCtx) {
            webglContextAvailable = true;
            const v = glCtx.getParameter(37445), r = glCtx.getParameter(37446);
            liveWebglVendor = v == null ? '' : String(v).slice(0, 160);
            liveWebglRenderer = r == null ? '' : String(r).slice(0, 220);
            const mts = glCtx.getParameter(3379);
            if (typeof mts === 'number' && mts > 0) webglMaxTextureSize = mts;
          }
        }
      } catch (_) {}
      finally {
        if (glCtx) try { const lose = glCtx.getExtension('WEBGL_lose_context'); if (lose) lose.loseContext(); } catch (_) {}
      }
    }
    let observedTz = '', observedIntlLocale = '', observedIntlCalendar = '', tzOffsetMinutes = -99999;
    try {
      const opts = Intl.DateTimeFormat().resolvedOptions();
      observedTz = String(opts.timeZone || '');
      observedIntlLocale = String(opts.locale || '');
      observedIntlCalendar = String(opts.calendar || '');
    } catch (_) {}
    try { tzOffsetMinutes = new Date().getTimezoneOffset(); } catch (_) {}
    let observedLocale = '', observedLanguages = '', observedUa = '', observedPlatform = '';
    try { observedLocale = String(g.navigator && g.navigator.language || ''); } catch (_) {}
    try { observedLanguages = Array.isArray(g.navigator && g.navigator.languages) ? g.navigator.languages.slice(0, 6).join(', ') : ''; } catch (_) {}
    try { observedUa = String(g.navigator && g.navigator.userAgent || '').slice(0, 320); } catch (_) {}
    try { observedPlatform = String(g.navigator && g.navigator.platform || '').slice(0, 80); } catch (_) {}
    let uaChAvailable = false, uaChPlatform = '', uaChPlatformVersion = '', uaChModel = '', uaChArch = '', uaChBitness = '', uaChBrands = '', uaChMobile = false;
    try {
      const uad = g.navigator && g.navigator.userAgentData;
      if (uad) {
        uaChAvailable = true;
        uaChPlatform = String(uad.platform || '');
        uaChMobile = !!uad.mobile;
        if (Array.isArray(uad.brands)) {
          uaChBrands = uad.brands.slice(0, 5).map(b => (b && b.brand ? b.brand : '') + (b && b.version ? ' ' + b.version : '')).filter(Boolean).join(', ').slice(0, 160);
        }
        if (cachedUaChHigh) {
          uaChPlatformVersion = String(cachedUaChHigh.platformVersion || '');
          uaChModel = String(cachedUaChHigh.model || '');
          uaChArch = String(cachedUaChHigh.architecture || '');
          uaChBitness = String(cachedUaChHigh.bitness || '');
        }
      }
    } catch (_) {}
    let observedDeviceMemory = 0, observedWebdriver = false;
    try { observedDeviceMemory = typeof (g.navigator && g.navigator.deviceMemory) === 'number' ? g.navigator.deviceMemory : 0; } catch (_) {}
    try { observedWebdriver = !!(g.navigator && g.navigator.webdriver); } catch (_) {}
    let pointerFine = false, hoverHover = false, pointerCoarse = false;
    try {
      if (typeof g.matchMedia === 'function') {
        pointerFine = !!g.matchMedia('(pointer: fine)').matches;
        hoverHover = !!g.matchMedia('(hover: hover)').matches;
        pointerCoarse = !!g.matchMedia('(pointer: coarse)').matches;
      }
    } catch (_) {}
    let screenWidth = 0, screenHeight = 0, availHeight = 0, colorDepth = 0, screenOrientation = '';
    try {
      if (g.screen) {
        screenWidth = g.screen.width || 0;
        screenHeight = g.screen.height || 0;
        availHeight = g.screen.availHeight || 0;
        colorDepth = g.screen.colorDepth || 0;
        screenOrientation = String((g.screen.orientation && g.screen.orientation.type) || '');
      }
    } catch (_) {}
    const webgpuAvailable = !!(g.navigator && g.navigator.gpu && cachedWebGpuInfo);
    const webgpuVendor = cachedWebGpuInfo ? cachedWebGpuInfo.vendor : '';
    const webgpuDescription = cachedWebGpuInfo ? cachedWebGpuInfo.description : '';
    const rangeClientRectsOk = !!(installed.clientRects && installed.clientRects.rangeOk);
    const measureTextOk = !!(installed.measureText && g.TextMetrics && g.TextMetrics.prototype
        && descriptor(g.TextMetrics.prototype, 'width')?.get === installed.measureText);
    // Live blank-iframe Realm escape self-test (verifies contentWindow cannot leak real Android touch/screen/GPU).
    let iframeUaChOk = null, iframeAudioOk = null, iframeClientRectsOk = null;
    let iframeGuardChecked = false, iframeGuardOk = false, iframeSample = '';
    if (iframeHookInstalled && g.document && typeof g.document.createElement === 'function') {
      let probeFrame = null;
      try {
        const host = g.document.body || g.document.documentElement;
        if (host) {
          probeFrame = g.document.createElement('iframe');
          probeFrame.style.cssText = 'position:fixed;width:0;height:0;border:0;visibility:hidden;pointer-events:none;';
          host.appendChild(probeFrame);
          const cw = probeFrame.contentWindow;
          if (cw) {
            iframeGuardChecked = true;
            const cTouch = cw.navigator ? (cw.navigator.maxTouchPoints || 0) : 0;
            const cSw = cw.screen ? (cw.screen.width || 0) : 0;
            const cSh = cw.screen ? (cw.screen.height || 0) : 0;
            const cPlat = cw.navigator ? String(cw.navigator.platform || '') : '';
            const cFine = typeof cw.matchMedia === 'function' ? !!cw.matchMedia('(pointer: fine)').matches : false;
            let cGlOk = true;
            if (webglMode === 'realistic' && policy.webglRenderer) {
              let cGl = null;
              try {
                const cc = cw.document && cw.document.createElement('canvas');
                if (cc) {
                  cc.width = 1; cc.height = 1;
                  cGl = cc.getContext('webgl') || cc.getContext('webgl2');
                  if (cGl) cGlOk = cGl.getParameter(37446) === policy.webglRenderer;
                }
              } catch (_) {}
              finally { if (cGl) try { const l = cGl.getExtension('WEBGL_lose_context'); if (l) l.loseContext(); } catch (_) {} }
            }
            const touchMatch = !policy.desktop || cTouch === 0;
            const screenMatch = !policy.desktop || (cSw >= 1024 && cSw > cSh);
            const fineMatch = !policy.desktop || cFine;
            const platMatch = !policy.jsPlatform || cPlat === policy.jsPlatform;
            const uad = cw.navigator && cw.navigator.userAgentData;
            if (uaChAvailable || uad) {
              iframeUaChOk = !!uad && uaChAvailable && sameBrands(uad.brands, policy.uaBrands)
                  && sameBrands(uad.toJSON().brands, g.navigator.userAgentData.brands)
                  && uad.platform === uaChPlatform && uad.mobile === uaChMobile;
            }
            const guards = subRealmGuards.get(cw.document);
            if (policy.audio && (g.AudioBuffer || cw.AudioBuffer)) {
              iframeAudioOk = guards ? !!guards.audio && guards.audio.intact() : frameAudioMatches(cw);
            }
            if (policy.clientRects && (g.Element || cw.Element)) {
              iframeClientRectsOk = guards ? !!guards.rects && guards.rects.intact() && guards.rects.rangeOk : frameRectsMatch(cw);
            }
            iframeGuardOk = touchMatch && screenMatch && fineMatch && platMatch && cGlOk
                && iframeUaChOk !== false && iframeAudioOk !== false && iframeClientRectsOk !== false;
            iframeSample = (cPlat ? (cPlat + ' · ') : '') + 'touch=' + cTouch + ' · ' + cSw + '×' + cSh
                + (policy.desktop ? (cFine ? ' · fine' : ' · coarse(!)') : '') + (cGlOk ? ' · WebGL ✓' : ' · WebGL(!)');
          }
        }
      } catch (_) {}
      finally {
        if (probeFrame && probeFrame.parentNode) try { probeFrame.parentNode.removeChild(probeFrame); } catch (_) {}
      }
    }
    const env = {
      userAgent: observedUa,
      platform: observedPlatform,
      uaChAvailable: uaChAvailable,
      uaChPlatform: uaChPlatform,
      uaChPlatformVersion: uaChPlatformVersion,
      uaChModel: uaChModel,
      uaChArchitecture: uaChArch,
      uaChBitness: uaChBitness,
      uaChBrands: uaChBrands,
      uaChMobile: uaChMobile,
      timezone: observedTz,
      tzOffsetMinutes: tzOffsetMinutes,
      dateOffsetOk: offsetMatchesString(new Date()),
      uaChFullVersionListOk: cachedUaChHigh ? sameBrands(cachedUaChHigh.fullVersionList, policy.uaFullVersionList) : null,
      intlLocale: observedIntlLocale,
      intlCalendar: observedIntlCalendar,
      locale: observedLocale,
      languages: observedLanguages,
      webglContextAvailable: webglContextAvailable,
      webglVendor: liveWebglVendor,
      webglRenderer: liveWebglRenderer,
      webglMaxTextureSize: webglMaxTextureSize,
      hardwareConcurrency: g.navigator ? (g.navigator.hardwareConcurrency || 0) : 0,
      deviceMemory: observedDeviceMemory,
      maxTouchPoints: g.navigator ? (g.navigator.maxTouchPoints || 0) : 0,
      devicePixelRatio: g.devicePixelRatio || 0,
      pointerFine: pointerFine,
      hoverHover: hoverHover,
      pointerCoarse: pointerCoarse,
      screenWidth: screenWidth,
      screenHeight: screenHeight,
      availHeight: availHeight,
      colorDepth: colorDepth,
      screenOrientation: screenOrientation,
      webgpuAvailable: webgpuAvailable,
      webgpuChecked: cachedWebGpuChecked,
      webgpuVendor: webgpuVendor,
      webgpuDescription: webgpuDescription,
      batteryDesktopClean: cachedBatteryClean,
      batteryChecked: cachedBatteryChecked,
      rangeClientRectsOk: rangeClientRectsOk,
      measureTextOk: measureTextOk,
      iframeUaChOk, iframeAudioOk, iframeClientRectsOk,
      iframeGuardChecked: iframeGuardChecked,
      iframeGuardOk: iframeGuardOk,
      iframeSample: iframeSample,
      workerTimezoneOk, workerGreaseOk,
      workerGuardChecked: cachedWorkerChecked,
      workerGuardOk: cachedWorkerOk,
      workerGuardStatus: cachedWorkerStatus,
      workerSample: cachedWorkerSample,
      webglMode: webglMode,
      webrtcMode: webrtcMode,
      webrtcBlocked: webrtcBlocked,
      webrtcIceProbed: liveIceProbed,
      webrtcIceStatus: liveIceStatus,
      webrtcIceIps: liveIceIps,
      webrtcIceMdnsCount: liveIceMdnsCount,
      geolocationChecked: liveGeoChecked || geoMode === 'block' || geoHasCoords || geoMode === 'system',
      geolocationMode: geoMode,
      geolocationState: liveGeoChecked ? liveGeoState : (geoMode === 'block' ? 'denied' : (geoHasCoords ? 'coords' : (geoMode === 'system' ? 'system' : 'pending'))),
      geolocationLat: liveGeoLat !== null ? liveGeoLat : (geoHasCoords ? geoLat : null),
      geolocationLon: liveGeoLon !== null ? liveGeoLon : (geoHasCoords ? geoLon : null),
      toStringStealthOk: toStringStealthOk,
      toStringSample: toStringSample,
      webdriver: observedWebdriver,
      viewportDiag: (() => {
        try {
          const docEl = g.document && g.document.documentElement;
          const iw = Math.round(g.innerWidth || 0), ih = Math.round(g.innerHeight || 0);
          const cw = docEl ? Math.round(docEl.clientWidth || 0) : 0;
          const sw = docEl ? Math.round(docEl.scrollWidth || 0) : 0;
          const vv = g.visualViewport;
          const vvStr = vv ? (Math.round(vv.width || 0) + '×' + Math.round(vv.height || 0) + '@' + Number(vv.scale || 1).toFixed(2)) : 'none';
          return 'iw=' + iw + '×' + ih + ' · cw=' + cw + ' · sw=' + sw + ' · vv=' + vvStr;
        } catch (_) { return ''; }
      })(),
      hitTestDiag: (() => {
        try {
          let hitStr = 'none';
          const iw = g.innerWidth || 0, ih = g.innerHeight || 0;
          if (g.document && typeof g.document.elementFromPoint === 'function' && iw > 0 && ih > 0) {
            const el = g.document.elementFromPoint(iw * 0.5, ih * 0.5);
            if (el) {
              let pe = '';
              try { pe = g.getComputedStyle ? String(g.getComputedStyle(el).pointerEvents || '') : ''; } catch (_) {}
              let inertHit = false;
              try {
                let cur = el;
                for (let depth = 0; cur && depth < 24; depth++, cur = cur.parentElement) {
                  if (cur.inert === true || (typeof cur.hasAttribute === 'function' && cur.hasAttribute('inert'))) { inertHit = true; break; }
                }
              } catch (_) {}
              const role = typeof el.getAttribute === 'function' ? el.getAttribute('role') : '';
              hitStr = '<' + String(el.tagName || '').toUpperCase() + (role ? ('[' + String(role).slice(0, 14) + ']') : '') + '>(pe=' + (pe || '?') + ',inert=' + inertHit + ')';
            }
          }
          return '中心=' + hitStr + ' · pd=' + diagPdCount + '/ts=' + diagTouchCount + '/ck=' + diagClickCount
              + (diagLastInput ? (' · 最近=' + diagLastInput.slice(0, 64)) : '');
        } catch (_) { return ''; }
      })()
    };
    return {schema: 1, scope: 'document-start-frames', fingerprintProtectionVerified: false, fields, environment: env, workerCreation: workerObservation(),
      unsupported: workerProxyInstalled ? ['serviceWorker', 'fonts', 'tls', 'http2', 'audioWorklet'] : ['worker', 'serviceWorker', 'fonts', 'tls', 'http2', 'audioWorklet']};
  }
