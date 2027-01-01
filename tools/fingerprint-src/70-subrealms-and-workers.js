  const webrtcMode = policy.webrtcMode || (policy.webrtc ? 'block' : 'proxy');

  // Blank / srcdoc / same-origin iframe Realm escape guard: patches child window on first contentWindow/contentDocument access.
  const subRealmGuards = new WeakMap();
  function authOrigin(value) {
    const m = String(value || '').match(/^https?:\/\/([^/:]+)/i);
    return m && isGoogleAuthHostname(m[1]);
  }
  function patchSubRealm(win) {
    if (!win || win === g || typeof win !== 'object') return;
    try {
      if (win[marker] || isGoogleAuthHostname(win.location?.hostname)) return;
      const ancestors = win.location?.ancestorOrigins;
      for (let i = 0; i < ancestors?.length; i++) if (authOrigin(ancestors[i])) return;
      if (!win.location?.hostname && authOrigin(win.document?.referrer)) return;
      define(win, marker, {value: true, configurable: false, enumerable: false});
    } catch (_) { return; }

    try {
      installToString(win);
      // WindowProxy survives navigation. Track the actual global's prototypes, not the proxy.
      const guards = {};
      if (win.document) subRealmGuards.set(win.document, guards);
      try { guards.audio = installAudio(win); } catch (_) {}
      try { guards.rects = installClientRects(win); } catch (_) {}
      installUaData(win, policy, overrideGetter, replace);
      installIntl(win, policy, replace, maskNative);
      installWebGpu(win, policy, webglMode, replace, maskNative);

      installWindowProfile(win);
      installMediaProfile(win);
      try { installWebGl(win); } catch (_) {}
      if (policy.canvas) {
        try { installTextMetrics(win); } catch (_) {}
        try { installCanvas(win); } catch (_) {}
      }
      if (webrtcMode === 'block') installWebRtc(win, 'Window');

      // Recursive iframe hook and Worker fingerprint proxy for nested blank iframes
      installIframeHook(win);
      if (workerMode === 'allow') installWorkerProxy(win);
    } catch (_) {}
  }

  function installIframeHook(targetWin) {
    try {
      const IFrame = targetWin && targetWin.HTMLIFrameElement;
      if (!IFrame || !IFrame.prototype) return false;
      const cwDesc = descriptor(IFrame.prototype, 'contentWindow');
      const cdDesc = descriptor(IFrame.prototype, 'contentDocument');
      if (cwDesc && typeof cwDesc.get === 'function' && cwDesc.configurable !== false) {
        const origCw = cwDesc.get;
        const wrappedCw = makeNativeGetter('contentWindow', function () {
          const cw = apply(origCw, this, noArgs);
          if (cw) patchSubRealm(cw);
          return cw;
        });
        define(IFrame.prototype, 'contentWindow', {get: wrappedCw, enumerable: cwDesc.enumerable, configurable: true});
      }
      if (cdDesc && typeof cdDesc.get === 'function' && cdDesc.configurable !== false) {
        const origCd = cdDesc.get;
        const wrappedCd = makeNativeGetter('contentDocument', function () {
          const cd = apply(origCd, this, noArgs);
          try { if (cd && cd.defaultView) patchSubRealm(cd.defaultView); } catch (_) {}
          return cd;
        });
        define(IFrame.prototype, 'contentDocument', {get: wrappedCd, enumerable: cdDesc.enumerable, configurable: true});
      }
      return true;
    } catch (_) { return false; }
  }
  const iframeHookInstalled = installIframeHook(g);

  // Worker / SharedWorker transparent fingerprint preamble injection (when workers are allowed).
  const NativeBlob = g.Blob;
  const NativeURL = g.URL;
  const NativeCreateObjectURL = NativeURL && NativeURL.createObjectURL;
  const NativeRevokeObjectURL = NativeURL && NativeURL.revokeObjectURL;
  let cachedWorkerPreamble = null;
  function buildWorkerPreamble() {
    if (cachedWorkerPreamble !== null) return cachedWorkerPreamble;
    const workerCfg = {
      desktop: !!policy.desktop,
      jsPlatform: String(policy.jsPlatform || ''),
      osPlatform: String(policy.osPlatform || ''),
      osPlatformVersion: String(policy.osPlatformVersion || ''),
      architecture: String(policy.architecture || ''),
      bitness: String(policy.bitness || '64'),
      deviceModel: String(policy.deviceModel || ''),
      chromiumVersion: String(policy.chromiumVersion || ''),
      userAgent: String(policy.userAgent || ''),
      hardwareConcurrency: typeof policy.hardwareConcurrency === 'number' ? policy.hardwareConcurrency : 0,
      deviceMemory: typeof policy.deviceMemory === 'number' ? policy.deviceMemory : 0,
      timezone: String(policy.timezone || ''),
      uaBrands: policy.uaBrands,
      uaFullVersionList: policy.uaFullVersionList,
      locale: String(policy.locale || ''),
      languages: Array.isArray(policy.languages) ? policy.languages : [],
      canvas: !!policy.canvas,
      webglMode: webglMode,
      webglVendor: String(policy.webglVendor || ''),
      webglRenderer: String(policy.webglRenderer || ''),
      webgpuVendor: String(policy.webgpuVendor || ''),
      webgpuArchitecture: String(policy.webgpuArchitecture || ''),
      webgpuDescription: String(policy.webgpuDescription || ''),
      webrtcMode: webrtcMode
    };
    // Only serialize on first use. The worker gets its own native hooks and the
    // derived salt, without the original seed or the document-only settings.
    function workerBootstrap(policy, salt) {
      'use strict';
      const w = globalThis, m = Symbol.for('local.pocketchat.workerFingerprint.v1');
      if (w[m]) return;
      const apply = Reflect.apply, define = Object.defineProperty, descriptor = Object.getOwnPropertyDescriptor;
      const webglMode = policy.webglMode, noArgs = [];
      const pixelHash = (policy.canvas || webglMode !== 'off') && createPixelHash();
      const {installToString, maskNative, replace, overrideGetter} = createHooks();
      installToString(w);
      const navProto = (w.WorkerNavigator && w.WorkerNavigator.prototype) || (w.navigator && Object.getPrototypeOf(w.navigator));
      if (navProto) {
        overrideGetter(navProto, 'webdriver', function getWebdriver() { return false; });
        if (policy.jsPlatform) overrideGetter(navProto, 'platform', function getPlatform() { return policy.jsPlatform; });
        if (policy.userAgent) overrideGetter(navProto, 'userAgent', function getUserAgent() { return policy.userAgent; });
        if (policy.hardwareConcurrency > 0) overrideGetter(navProto, 'hardwareConcurrency', function getHardwareConcurrency() { return policy.hardwareConcurrency; });
        if (policy.deviceMemory > 0) overrideGetter(navProto, 'deviceMemory', function getDeviceMemory() { return policy.deviceMemory; });
        if (policy.locale) overrideGetter(navProto, 'language', function getLanguage() { return policy.locale; });
        if (policy.languages && policy.languages.length > 0) {
          const frozenLangs = Object.freeze(policy.languages.slice());
          overrideGetter(navProto, 'languages', function getLanguages() { return frozenLangs; });
        }
      }
      installUaData(w, policy, overrideGetter, replace);
      installIntl(w, policy, replace, maskNative);
      installWebGpu(w, policy, policy.webglMode, replace, maskNative);
      if (policy.desktop) installNetworkInfo(w, false);
      if (policy.canvas && w.OffscreenCanvas && w.OffscreenCanvasRenderingContext2D) {
        try { installOffscreenCanvas(w); installTextMetrics(w); } catch (_) {}
      }
      if (webglMode !== 'off') installWebGl(w);
      if (policy.webrtcMode === 'block') installWebRtc(w, 'Worker');
      try { define(w, m, {value: true, configurable: false, enumerable: false}); } catch (_) {}
    }
    const installers = [createHooks, installUaData, installIntl, installWebGpu];
    if (policy.desktop) installers.push(installNetworkInfo);
    if (policy.canvas || webglMode !== 'off') installers.push(hash, createPixelHash, perturbBuffer);
    if (policy.canvas) installers.push(installOffscreenCanvas, installTextMetrics);
    if (webglMode !== 'off') installers.push(domString, installWebGl);
    if (webrtcMode === 'block') installers.push(installWebRtc);
    const bootstrap = origFnToString.call(workerBootstrap);
    // Function declarations are hoisted in the bootstrap scope, including for module workers.
    const body = bootstrap.slice(0, -1) + installers.map(fn => origFnToString.call(fn)).join('\n') + '\n}';
    cachedWorkerPreamble = '(' + body + ')(' + JSON.stringify(workerCfg) + ',' + salt + ');';
    return cachedWorkerPreamble;
  }

  function installWorkerProxy(targetWin) {
    if (!targetWin || workerMode !== 'allow' || !NativeBlob || typeof NativeCreateObjectURL !== 'function') return false;
    let installedAny = false;
    for (const ctorName of ['Worker', 'SharedWorker']) {
      try {
        const NativeCtor = targetWin[ctorName];
        if (typeof NativeCtor !== 'function') continue;
        const d = descriptor(targetWin, ctorName);
        if (d && d.configurable === false && d.writable === false) continue;
        const Wrapped = function WorkerCtor(scriptURL, options) {
          if (!new.target) throw new targetWin.TypeError("Failed to construct '" + ctorName + "': Please use the 'new' operator");
          let wrappedUrl = null;
          try {
            const rawUrl = String(scriptURL);
            const baseHref = (targetWin.location && targetWin.location.href) || (g.location && g.location.href) || undefined;
            const resolved = new URL(rawUrl, baseHref);
            // Only wrap blob: Workers (guaranteed CSP-allowed because the page already uses blob: workers);
            // leave https:/http: app workers intact so strict worker-src 'self' CSP, relative imports, and Transferables never break.
            if (resolved.protocol === 'blob:') {
              const preamble = buildWorkerPreamble();
              const isModule = !!(options && typeof options === 'object' && options.type === 'module');
              let wrapperSource;
              if (isModule) {
                wrapperSource = preamble + '\nconst __pcPending=[];const __pcBuf=(e)=>__pcPending.push(e);self.addEventListener("message",__pcBuf);'
                  + 'try{await import(' + JSON.stringify(resolved.href) + ');}finally{self.removeEventListener("message",__pcBuf);}'
                  + 'for(const __e of __pcPending){try{self.dispatchEvent(new MessageEvent("message",{data:__e.data,origin:__e.origin,lastEventId:__e.lastEventId,ports:__e.ports}));}catch(_){}}\n';
              } else {
                wrapperSource = preamble + '\nimportScripts(' + JSON.stringify(resolved.href) + ');\n';
              }
              const blob = new NativeBlob([wrapperSource], {type: 'application/javascript'});
              wrappedUrl = apply(NativeCreateObjectURL, NativeURL, [blob]);
              const args = arguments.length > 1 ? [wrappedUrl, options] : [wrappedUrl];
              const instance = Reflect.construct(NativeCtor, args, new.target);
              if (typeof NativeRevokeObjectURL === 'function') {
                const u = wrappedUrl;
                g.setTimeout(() => { try { apply(NativeRevokeObjectURL, NativeURL, [u]); } catch (_) {} }, 15000);
              }
              return instance;
            }
          } catch (_) {
            if (wrappedUrl && typeof NativeRevokeObjectURL === 'function') {
              try { apply(NativeRevokeObjectURL, NativeURL, [wrappedUrl]); } catch (_) {}
            }
          }
          return Reflect.construct(NativeCtor, arguments, new.target);
        };
        maskNative(Wrapped, ctorName, NativeCtor.length);
        try { Object.setPrototypeOf(Wrapped, NativeCtor); } catch (_) {}
        try { define(Wrapped, 'prototype', {value: NativeCtor.prototype, writable: false, enumerable: false, configurable: false}); } catch (_) {}
        try { define(NativeCtor.prototype, 'constructor', {value: Wrapped, writable: true, enumerable: false, configurable: true}); } catch (_) {}
        define(targetWin, ctorName, Object.assign({}, d || {enumerable: false, configurable: true, writable: true}, {value: Wrapped}));
        if (ctorName === 'Worker' && targetWin[ctorName] === Wrapped) installedAny = true;
      } catch (_) {}
    }
    return installedAny;
  }

  const workerProxyInstalled = workerMode === 'allow' ? installWorkerProxy(g) : false;
