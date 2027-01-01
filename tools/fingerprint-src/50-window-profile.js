  // Build genuine desktop Chrome built-in PDF Viewer PluginArray & MimeTypeArray (eliminates 0-plugin headless signature).
  function installDesktopPlugins(targetWin) {
    try {
      const navProto = targetWin && targetWin.Navigator && targetWin.Navigator.prototype;
      if (!navProto) return;
      overrideGetter(navProto, 'pdfViewerEnabled', function () { return true; });
      const curPlugins = targetWin.navigator && targetWin.navigator.plugins;
      if (curPlugins && curPlugins.length > 0) return;
      const PluginArrayProto = targetWin.PluginArray && targetWin.PluginArray.prototype;
      const MimeTypeArrayProto = targetWin.MimeTypeArray && targetWin.MimeTypeArray.prototype;
      const PluginProto = targetWin.Plugin && targetWin.Plugin.prototype;
      const MimeTypeProto = targetWin.MimeType && targetWin.MimeType.prototype;
      if (!PluginArrayProto || !MimeTypeArrayProto || !PluginProto || !MimeTypeProto) return;

      const pdfSpecs = [
        {name: 'PDF Viewer', description: 'Portable Document Format', filename: 'internal-pdf-viewer'},
        {name: 'Chrome PDF Viewer', description: 'Portable Document Format', filename: 'internal-pdf-viewer'},
        {name: 'Chromium PDF Viewer', description: 'Portable Document Format', filename: 'internal-pdf-viewer'},
        {name: 'Microsoft Edge PDF Viewer', description: 'Portable Document Format', filename: 'internal-pdf-viewer'},
        {name: 'WebKit built-in PDF', description: 'Portable Document Format', filename: 'internal-pdf-viewer'}
      ];
      const mimeSpecs = [
        {type: 'application/pdf', suffixes: 'pdf', description: 'Portable Document Format'},
        {type: 'text/pdf', suffixes: 'pdf', description: 'Portable Document Format'}
      ];

      const pluginArr = Object.create(PluginArrayProto);
      const mimeArr = Object.create(MimeTypeArrayProto);
      const pluginsList = [];
      const mimesList = [];

      function makeMime(spec, ownerPlugin) {
        const m = Object.create(MimeTypeProto);
        define(m, 'type', {value: spec.type, enumerable: true});
        define(m, 'suffixes', {value: spec.suffixes, enumerable: true});
        define(m, 'description', {value: spec.description, enumerable: true});
        define(m, 'enabledPlugin', {value: ownerPlugin, enumerable: true});
        return m;
      }

      for (let i = 0; i < pdfSpecs.length; i++) {
        const spec = pdfSpecs[i];
        const p = Object.create(PluginProto);
        const pm0 = makeMime(mimeSpecs[0], p);
        const pm1 = makeMime(mimeSpecs[1], p);
        define(p, 'name', {value: spec.name, enumerable: true});
        define(p, 'description', {value: spec.description, enumerable: true});
        define(p, 'filename', {value: spec.filename, enumerable: true});
        define(p, 'length', {value: 2, enumerable: true});
        define(p, 0, {value: pm0, enumerable: true});
        define(p, 1, {value: pm1, enumerable: true});
        define(p, 'application/pdf', {value: pm0, enumerable: false});
        define(p, 'text/pdf', {value: pm1, enumerable: false});
        define(p, 'item', {value: makeNativeMethod('item', 1, function (idx) { return idx === 0 ? pm0 : idx === 1 ? pm1 : null; })});
        define(p, 'namedItem', {value: makeNativeMethod('namedItem', 1, function (n) { return n === 'application/pdf' ? pm0 : n === 'text/pdf' ? pm1 : null; })});
        define(p, Symbol.iterator, {value: function () { return [pm0, pm1][Symbol.iterator](); }});
        pluginsList.push(p);
        define(pluginArr, i, {value: p, enumerable: true});
        define(pluginArr, spec.name, {value: p, enumerable: false});
        if (i === 0) {
          mimesList.push(pm0, pm1);
          define(mimeArr, 0, {value: pm0, enumerable: true});
          define(mimeArr, 1, {value: pm1, enumerable: true});
          define(mimeArr, 'application/pdf', {value: pm0, enumerable: false});
          define(mimeArr, 'text/pdf', {value: pm1, enumerable: false});
        }
      }
      define(pluginArr, 'length', {value: pluginsList.length, enumerable: true});
      define(pluginArr, 'item', {value: makeNativeMethod('item', 1, function (idx) { return pluginsList[idx >>> 0] || null; })});
      define(pluginArr, 'namedItem', {value: makeNativeMethod('namedItem', 1, function (n) { return pluginsList.find(x => x.name === String(n)) || null; })});
      define(pluginArr, 'refresh', {value: makeNativeMethod('refresh', 0, function () {})});
      define(pluginArr, Symbol.iterator, {value: function () { return pluginsList[Symbol.iterator](); }});

      define(mimeArr, 'length', {value: mimesList.length, enumerable: true});
      define(mimeArr, 'item', {value: makeNativeMethod('item', 1, function (idx) { return mimesList[idx >>> 0] || null; })});
      define(mimeArr, 'namedItem', {value: makeNativeMethod('namedItem', 1, function (n) { return mimesList.find(x => x.type === String(n)) || null; })});
      define(mimeArr, Symbol.iterator, {value: function () { return mimesList[Symbol.iterator](); }});

      overrideGetter(navProto, 'plugins', function () { return pluginArr; });
      overrideGetter(navProto, 'mimeTypes', function () { return mimeArr; });
    } catch (_) {}
  }

  // Suppress Android touch event handler presence ('ontouchstart' in window) in Desktop mode.
  function suppressDesktopTouchHandlers(targetWin) {
    try {
      const touchProps = ['ontouchstart', 'ontouchmove', 'ontouchend', 'ontouchcancel'];
      const targets = [
        targetWin,
        targetWin && targetWin.Window && targetWin.Window.prototype,
        targetWin && targetWin.Document && targetWin.Document.prototype,
        targetWin && targetWin.HTMLElement && targetWin.HTMLElement.prototype,
        targetWin && targetWin.GlobalEventHandlers
      ];
      for (const t of targets) {
        if (!t) continue;
        for (const p of touchProps) {
          try {
            const d = descriptor(t, p);
            if (d && d.configurable !== false) delete t[p];
          } catch (_) {}
        }
      }
    } catch (_) {}
  }

  function installNetworkInfo(win, includeType) {
    const proto = win.NetworkInformation?.prototype;
    if (!proto) return;
    overrideGetter(proto, 'effectiveType', () => '4g');
    overrideGetter(proto, 'rtt', () => 50);
    overrideGetter(proto, 'downlink', () => 10);
    overrideGetter(proto, 'saveData', () => false);
    if (includeType && descriptor(proto, 'type')) overrideGetter(proto, 'type', () => 'ethernet');
  }

  function installBattery(win, proto) {
    if (typeof proto.getBattery !== 'function') return;
    const battery = Object.freeze({
      charging: true, chargingTime: 0, dischargingTime: Infinity, level: 1,
      onchargingchange: null, onchargingtimechange: null, ondischargingtimechange: null, onlevelchange: null,
      addEventListener: makeNativeMethod('addEventListener', 2, function () {}),
      removeEventListener: makeNativeMethod('removeEventListener', 2, function () {}),
      dispatchEvent: makeNativeMethod('dispatchEvent', 1, function () { return false; })
    });
    const PromiseCtor = win.Promise || Promise;
    replace(proto, 'getBattery', () => PromiseCtor.resolve(battery));
  }

  function installScreen(win) {
    const sw = typeof policy.screenWidth === 'number' && policy.screenWidth >= 1024 ? policy.screenWidth : 1920;
    const sh = typeof policy.screenHeight === 'number' && policy.screenHeight >= 600 ? policy.screenHeight : 1080;
    const availH = Math.max(480, sh - 40);
    const screen = win.Screen?.prototype, orientation = win.ScreenOrientation?.prototype;
    overrideGetter(screen, 'width', () => sw);
    overrideGetter(screen, 'height', () => sh);
    overrideGetter(screen, 'availWidth', () => sw);
    overrideGetter(screen, 'availHeight', () => availH);
    overrideGetter(screen, 'availLeft', () => 0);
    overrideGetter(screen, 'availTop', () => 0);
    overrideGetter(screen, 'colorDepth', () => 24);
    overrideGetter(screen, 'pixelDepth', () => 24);
    overrideGetter(orientation, 'type', () => 'landscape-primary');
    overrideGetter(orientation, 'angle', () => 0);
    const dpr = typeof policy.dpr === 'number' && policy.dpr > 0 ? policy.dpr : 1;
    overrideGetter(win, 'devicePixelRatio', () => dpr);
    if (win !== g) return;
    const innerW = descriptor(win, 'innerWidth')?.get, innerH = descriptor(win, 'innerHeight')?.get;
    overrideGetter(win, 'outerWidth', () => Math.min(sw, ((innerW && apply(innerW, win, noArgs)) || 1280) + 16));
    overrideGetter(win, 'outerHeight', () => Math.min(availH, ((innerH && apply(innerH, win, noArgs)) || 800) + 88));
  }

  const mediaOverrides = policy.desktop && {
    __proto__: null,
    '(pointer:fine)': true, '(any-pointer:fine)': true,
    '(pointer:coarse)': false, '(any-pointer:coarse)': false,
    '(pointer:none)': false, '(any-pointer:none)': false,
    '(hover:hover)': true, '(any-hover:hover)': true,
    '(hover:none)': false, '(any-hover:none)': false
  };
  function installMatchMedia(win) {
    const original = win.matchMedia;
    if (typeof original !== 'function') return;
    const positive = {get: makeNativeGetter('matches', () => true), enumerable: true, configurable: true};
    const negative = {get: makeNativeGetter('matches', () => false), enumerable: true, configurable: true};
    const whitespace = /\s+/g, relevant = /pointer|hover/i;
    replace(win, 'matchMedia', function (query) {
      const mql = apply(original, this, arguments);
      if (!mql || typeof query !== 'string' || !relevant.test(query)) return mql;
      const forced = mediaOverrides[query.toLowerCase().replace(whitespace, '')];
      if (forced !== undefined) {
        try { define(mql, 'matches', forced ? positive : negative); } catch (_) {}
      }
      return mql;
    });
  }

  function installWindowProfile(win) {
    const proto = win.Navigator?.prototype;
    if (proto) {
      overrideGetter(proto, 'webdriver', () => false);
      if (policy.jsPlatform) {
        const platform = String(policy.jsPlatform);
        overrideGetter(proto, 'platform', () => platform);
      }
      if (typeof policy.deviceMemory === 'number' && policy.deviceMemory > 0) {
        overrideGetter(proto, 'deviceMemory', () => policy.deviceMemory);
      }
      if (policy.doNotTrackMode === 'on') overrideGetter(proto, 'doNotTrack', () => '1');
      else if (policy.doNotTrackMode === 'off') overrideGetter(proto, 'doNotTrack', () => null);
      if (policy.desktop) {
        overrideGetter(proto, 'maxTouchPoints', () => 0);
        installDesktopPlugins(win);
        suppressDesktopTouchHandlers(win);
        try { installBattery(win, proto); } catch (_) {}
      }
    }
    if (policy.desktop) {
      installScreen(win);
      try { installMatchMedia(win); } catch (_) {}
      installNetworkInfo(win, win === g);
    }
  }
  installWindowProfile(g);
