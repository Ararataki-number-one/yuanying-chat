  // Keep these installers self-contained. The Blob worker preamble serializes the same functions.
  function installUaData(win, cfg, getter, method) {
    // Older saved configurations have no brand lists. Use the same destination order as Java.
    if (!Array.isArray(cfg.uaBrands) || !Array.isArray(cfg.uaFullVersionList)) {
      const full = String(cfg.chromiumVersion || '').trim(), first = full.split('.')[0];
      const valid = /^\d+$/.test(first) && Number(first) <= 2147483647;
      const major = valid ? Number(first) : 158;
      const version = valid && full.includes('.') ? full : major + '.0.0.0';
      const chars = ' (:-./);=?_', v = ['8', '99', '24'][major % 3];
      const grease = 'Not' + chars[major % chars.length] + 'A' + chars[(major + 1) % chars.length] + 'Brand';
      const order = [[0,1,2],[0,2,1],[1,0,2],[1,2,0],[2,0,1],[2,1,0]][major % 6];
      const list = (greased, real) => {
        const out = [];
        out[order[0]] = {brand: grease, version: greased};
        out[order[1]] = {brand: 'Chromium', version: real};
        out[order[2]] = {brand: 'Google Chrome', version: real};
        return out;
      };
      cfg.uaBrands = list(v, String(major));
      cfg.uaFullVersionList = list(v + '.0.0.0', version);
    }
    try {
      const proto = win.NavigatorUAData && win.NavigatorUAData.prototype;
      if (!proto || !cfg.osPlatform) return;
      const copy = list => win.Array.from(list, b => Object.assign(new win.Object(), {brand: b.brand, version: b.version}));
      const brands = copy(cfg.uaBrands);
      brands.forEach(b => Object.freeze(b));
      Object.freeze(brands);
      const mobile = !cfg.desktop, platform = cfg.osPlatform;
      const chromium = cfg.uaFullVersionList.find(b => b.brand === 'Chromium');
      const low = () => Object.assign(new win.Object(), {brands, mobile, platform});
      getter(proto, 'platform', () => platform);
      getter(proto, 'mobile', () => mobile);
      getter(proto, 'brands', () => brands);
      if (typeof proto.toJSON === 'function') method(proto, 'toJSON', low);
      const high = proto.getHighEntropyValues;
      if (typeof high === 'function') method(proto, 'getHighEntropyValues', function () {
        // Preserve native argument validation, promise rejection and Permissions Policy filtering.
        return Reflect.apply(high, this, arguments).then(out => {
          Object.assign(out, low());
          if ('architecture' in out) out.architecture = cfg.architecture || (mobile ? 'arm' : 'x86');
          if ('bitness' in out) out.bitness = cfg.bitness || '64';
          if ('model' in out) out.model = cfg.deviceModel || '';
          if ('platformVersion' in out) out.platformVersion = cfg.osPlatformVersion || '';
          if ('uaFullVersion' in out) out.uaFullVersion = chromium?.version || cfg.chromiumVersion || '';
          if ('fullVersionList' in out) out.fullVersionList = copy(cfg.uaFullVersionList);
          if ('wow64' in out) out.wow64 = false;
          if ('formFactors' in out) out.formFactors = win.Array.of(mobile ? 'Mobile' : 'Desktop');
          return out;
        });
      });
    } catch (_) {}
  }

  function installIntl(win, cfg, method, mask) {
    const locale = cfg.locale, zone = cfg.timezone;
    if (!locale && !zone) return;
    const intl = win.Intl, DateCtor = win.Date, Format = intl && intl.DateTimeFormat;
    if (!Format || !DateCtor) return;
    function defaults(args, date) {
      if (locale && (args[0] === undefined || (Array.isArray(args[0]) && !args[0].length))) args[0] = locale;
      if (zone && date && args[1] !== null) {
        const opts = args[1];
        if (opts === undefined) args[1] = {timeZone: zone};
        else {
          // Let Intl read each option once in its usual order, with the original getter receiver.
          const source = Object(opts);
          args[1] = new Proxy({}, {get(_, key) {
            const value = source[key];
            return key === 'timeZone' && value === undefined ? zone : value;
          }});
        }
      }
      return args;
    }
    for (const name of ['DateTimeFormat', 'NumberFormat', 'Collator', 'RelativeTimeFormat',
        'PluralRules', 'ListFormat', 'Segmenter', 'DisplayNames']) {
      const ctor = intl[name], date = name === 'DateTimeFormat';
      if (typeof ctor !== 'function' || (!date && !locale)) continue;
      try {
        const wrapped = new Proxy(ctor, {
          apply(target, receiver, args) {
            return Reflect.apply(target, receiver, defaults(args, date));
          },
          construct(target, args, newTarget) {
            return Reflect.construct(target, defaults(args, date), newTarget);
          }
        });
        mask(wrapped, name, ctor.length);
        intl[name] = wrapped;
        ctor.prototype.constructor = wrapped;
      } catch (_) {}
    }

    const proto = DateCtor.prototype;
    for (const key of ['toLocaleString', 'toLocaleDateString', 'toLocaleTimeString']) {
      const original = proto[key];
      try {
        method(proto, key, function (...args) {
          return Reflect.apply(original, this, defaults(args, true));
        });
      } catch (_) {}
    }
    if (!zone) return;

    // CDP normally handles local time. Build a formatter lazily only for realms with a different zone.
    let formatter, nativeZone, lastTime, lastParts;
    const getTime = proto.getTime;
    function parts(date) {
      const time = Reflect.apply(getTime, date, []);
      if (!Number.isFinite(time)) return null;
      if (nativeZone === undefined) nativeZone = new Format().resolvedOptions().timeZone;
      if (nativeZone === zone) return null;
      if (time === lastTime) return lastParts;
      if (!formatter) formatter = new Format('en-US-u-ca-gregory-nu-latn', {
        timeZone: zone, hourCycle: 'h23', weekday: 'short', year: 'numeric', era: 'short',
        month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit',
        timeZoneName: 'long'
      });
      const p = {};
      for (const {type, value} of formatter.formatToParts(time)) p[type] = value;
      const year = p.era === 'BC' ? 1 - Number(p.year) : Number(p.year);
      const wall = new DateCtor(0);
      wall.setUTCFullYear(year, Number(p.month) - 1, Number(p.day));
      wall.setUTCHours(Number(p.hour), Number(p.minute), Number(p.second));
      const offset = Math.trunc((Math.floor(time / 1000) * 1000 - wall.getTime()) / 60000);
      const pad = n => String(n).padStart(2, '0');
      const gmt = (offset > 0 ? '-' : '+') + pad(Math.floor(Math.abs(offset) / 60)) + pad(Math.abs(offset) % 60);
      const month = ['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'][Number(p.month) - 1];
      const day = p.weekday + ' ' + month + ' ' + p.day + ' ' + (year < 0 ? '-' : '') + String(Math.abs(year)).padStart(4, '0');
      const clock = p.hour + ':' + p.minute + ':' + p.second + ' GMT' + gmt + ' (' + p.timeZoneName + ')';
      lastTime = time;
      return lastParts = {getTimezoneOffset: offset, toDateString: day, toTimeString: clock, toString: day + ' ' + clock};
    }
    for (const key of ['getTimezoneOffset', 'toString', 'toDateString', 'toTimeString']) {
      const original = proto[key];
      try {
        method(proto, key, function () {
          const local = parts(this);
          return local ? local[key] : Reflect.apply(original, this, arguments);
        });
      } catch (_) {}
    }
  }

  function installWebGpu(win, cfg, mode, method, mask) {
    if (mode === 'off' || !win.GPU || typeof win.GPU.prototype.requestAdapter !== 'function') return;
    try {
      const origRequestAdapter = win.GPU.prototype.requestAdapter;
      const gpuVendor = mode === 'realistic' ? String(cfg.webgpuVendor || 'intel') : '';
      const gpuArch = mode === 'realistic' ? String(cfg.webgpuArchitecture || '') : '';
      const gpuDesc = mode === 'realistic' ? String(cfg.webgpuDescription || cfg.webglRenderer || '') : '';
      const fakeInfo = Object.freeze({
        vendor: gpuVendor,
        architecture: gpuArch,
        device: '',
        description: gpuDesc,
        isFallbackAdapter: false
      });
      function wrapAdapter(adapter) {
        if (!adapter || typeof adapter !== 'object') return adapter;
        try {
          return new Proxy(adapter, {
            get(target, prop) {
              if (prop === 'info') return fakeInfo;
              if (prop === 'isFallbackAdapter') return false;
              if (prop === 'requestAdapterInfo') {
                return mask(function requestAdapterInfo() { return win.Promise.resolve(fakeInfo); }, 'requestAdapterInfo', 0);
              }
              const val = Reflect.get(target, prop, target);
              return typeof val === 'function' ? val.bind(target) : val;
            }
          });
        } catch (_) { return adapter; }
      }
      function guardedRequestAdapter() {
        return Reflect.apply(origRequestAdapter, this, arguments).then(adapter => wrapAdapter(adapter));
      }
      method(win.GPU.prototype, 'requestAdapter', guardedRequestAdapter);
    } catch (_) {}
  }

  installUaData(g, policy, overrideGetter, replace);
  installIntl(g, policy, replace, maskNative);
  installWebGpu(g, policy, webglMode, replace, maskNative);

  // Defer WebGPU / Battery probing until manual self-test (startLiveProbes) to keep page loads zero-overhead.
  function runDeferredHardwareProbes() {
    let asyncStarted = false;
    try {
      const uad = g.navigator && g.navigator.userAgentData;
      if (!cachedUaChHigh && uad && typeof uad.getHighEntropyValues === 'function') {
        asyncStarted = true;
        uad.getHighEntropyValues(['model', 'platformVersion', 'architecture', 'bitness', 'uaFullVersion', 'fullVersionList'])
          .then(vals => { if (vals && typeof vals === 'object') cachedUaChHigh = vals; })
          .catch(() => {});
      }
    } catch (_) {}
    try {
      if (!cachedWebGpuChecked && g.navigator && g.navigator.gpu && typeof g.navigator.gpu.requestAdapter === 'function') {
        asyncStarted = true;
        g.navigator.gpu.requestAdapter().then(adapter => {
          cachedWebGpuChecked = true;
          if (adapter && adapter.info) {
            cachedWebGpuInfo = {
              vendor: String(adapter.info.vendor || ''),
              architecture: String(adapter.info.architecture || ''),
              description: String(adapter.info.description || '')
            };
          }
        }).catch(() => { cachedWebGpuChecked = true; });
      } else if (!cachedWebGpuChecked) {
        cachedWebGpuChecked = true;
      }
    } catch (_) { cachedWebGpuChecked = true; }
    try {
      if (!cachedBatteryChecked && g.navigator && typeof g.navigator.getBattery === 'function') {
        asyncStarted = true;
        g.navigator.getBattery().then(b => {
          cachedBatteryChecked = true;
          cachedBatteryClean = !!(b && b.charging === true && b.level === 1 && b.chargingTime === 0);
        }).catch(() => { cachedBatteryChecked = true; });
      } else if (!cachedBatteryChecked) {
        cachedBatteryChecked = true;
      }
    } catch (_) { cachedBatteryChecked = true; }
    return asyncStarted;
  }
