(function () {
  'use strict';
  const policy = __POCKETCHAT_CHROMIUM_FINGERPRINT_CONFIG__;
  const g = globalThis, marker = Symbol.for('local.pocketchat.chromiumFingerprint.v1');
  if (g[marker]) return;
  const apply = Reflect.apply, define = Object.defineProperty, descriptor = Object.getOwnPropertyDescriptor;
  const statuses = {}, installed = {};
  // about:blank and srcdoc inherit their creator's origin even though their URL has no origin.
  const origin = String(g.location && g.location.protocol === 'about:' && g.origin
      || g.location && g.location.origin || 'null');
  // Preserve 100% untampered native Chromium prototypes across Google Sign-In / BotGuard attestation
  // origins AND their nested about:blank / srcdoc iframes so Google OAuth never triggers "insecure browser".
  function isGoogleAuthHostname(h) {
    const host = String(h || '').toLowerCase();
    if (!host) return false;
    return host === 'accounts.google.com'
        || host === 'accounts.youtube.com'
        || host === 'gds.google.com'
        || host === 'myaccount.google.com'
        || host === 'ogs.google.com'
        || host.endsWith('.accounts.google.com')
        || /^accounts\.google\.(?:cat|[a-z]{2}|(?:co|com)\.[a-z]{2})$/.test(host);
  }
  function isGoogleAuthContext() {
    let selfHost = '';
    try { selfHost = String((g.location && g.location.hostname) || '').toLowerCase(); } catch (_) {}
    if (selfHost) {
      if (isGoogleAuthHostname(selfHost)) return true;
      // Never disable protection on a top-level non-auth site (e.g. gemini.google.com or OAuth redirect target)
      // just because document.referrer came from accounts.google.com.
      if (g.parent === g) return false;
    }
    try {
      const ao = g.location && g.location.ancestorOrigins;
      if (ao && ao.length) {
        for (let i = 0; i < ao.length; i++) {
          const m = String(ao[i] || '').match(/^https?:\/\/([^/:]+)/i);
          if (m && isGoogleAuthHostname(m[1])) return true;
        }
      }
    } catch (_) {}
    try {
      if (g.parent && g.parent !== g && isGoogleAuthHostname(g.parent.location && g.parent.location.hostname)) return true;
    } catch (_) {}
    try {
      if (g.top && g.top !== g && isGoogleAuthHostname(g.top.location && g.top.location.hostname)) return true;
    } catch (_) {}
    if (!selfHost) {
      try {
        const ref = g.document && g.document.referrer;
        if (ref) {
          const m = String(ref).match(/^https?:\/\/([^/:]+)/i);
          if (m && isGoogleAuthHostname(m[1])) return true;
        }
      } catch (_) {}
    }
    return false;
  }
  if (isGoogleAuthContext()) return;

  function hash(text) { let h = 2166136261; for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619); return h >>> 0; }
  const salt = hash(policy.seed + '|' + origin);

  // Non-blocking high-entropy UA-CH & hardware caches populated ONLY on-demand via startLiveProbes()
  // (never at document-start, avoiding unnecessary Worker threads, WebGL contexts, and Dawn WebGPU spin-ups on every page/iframe).
  let cachedUaChHigh = null;
  let cachedWebGpuInfo = null, cachedWebGpuChecked = false;
  let cachedBatteryClean = false, cachedBatteryChecked = false;
  let workerTimezoneOk = null, workerGreaseOk = null, workerProbePending = false;
  let cachedWorkerChecked = false, cachedWorkerOk = false, cachedWorkerStatus = '', cachedWorkerSample = '';

  // Native Function.prototype.toString stealth masking using non-constructible ES6 concise methods (no .prototype, passes V8 & CreepJS/BrowserScan checks).
  const origFnToString = Function.prototype.toString;
  // The worker preamble serializes the same factory. Related windows share the weak name map.
  function createHooks() {
    const apply = Reflect.apply, define = Object.defineProperty, descriptor = Object.getOwnPropertyDescriptor;
    const nativeNames = new WeakMap();
    function maskNative(fn, name, length) {
      try { define(fn, 'name', {value: name, configurable: true}); } catch (_) {}
      if (typeof length === 'number') { try { define(fn, 'length', {value: length, configurable: true}); } catch (_) {} }
      nativeNames.set(fn, name);
      return fn;
    }
    function makeNativeMethod(name, length, impl) {
      const fn = ({ [name]() { return apply(impl, this, arguments); } })[name];
      return maskNative(fn, name, length);
    }
    function makeNativeGetter(prop, impl) { return makeNativeMethod('get ' + prop, 0, impl); }
    function installToString(win) {
      try {
        const proto = win.Function.prototype, original = proto.toString;
        return replace(proto, 'toString', function () {
          const name = nativeNames.get(this);
          return name === undefined ? apply(original, this, arguments) : 'function ' + name + '() { [native code] }';
        });
      } catch (_) { return false; }
    }
    function replace(target, name, fn) {
      const d = descriptor(target, name);
      if (!d || typeof d.value !== 'function') return false;
      const wrapped = makeNativeMethod(d.value.name || name, d.value.length, fn);
      define(target, name, Object.assign({}, d, {value: wrapped}));
      return target[name] === wrapped;
    }
    function overrideGetter(proto, prop, getterImpl) {
      if (!proto) return false;
      try {
        const d = descriptor(proto, prop);
        if (d && d.configurable === false) return false;
        const fn = makeNativeGetter(prop, getterImpl);
        define(proto, prop, {get: fn, enumerable: d ? d.enumerable : true, configurable: true});
        return true;
      } catch (_) { return false; }
    }
    return {installToString, maskNative, makeNativeMethod, makeNativeGetter, replace, overrideGetter};
  }
  const {installToString, maskNative, makeNativeMethod, makeNativeGetter, replace, overrideGetter} = createHooks();
  statuses.stealth = installToString(g) ? 'installed' : 'failed';
  const noArgs = [];
  function failure(message) { return new DOMException(message, 'SecurityError'); }

  const workerMode = policy.workers === 'restrict' ? 'restrict' : 'allow';
  const workerGuards = {}, workerAvailable = {}, workerOriginal = {};
  let workerFailed = false, registrationGuard = null, registrationProto = null;
  let registrationAvailable = false, registrationDenied = false;
  const rejectPromise = Promise.reject.bind(Promise), promiseThen = Promise.prototype.then;
  function lock(target, name, value) {
    const previous = descriptor(target, name);
    define(target, name, {value, enumerable: previous ? previous.enumerable : false,
      configurable: false, writable: false});
    return target[name] === value;
  }
  for (const name of ['Worker', 'SharedWorker']) {
    workerOriginal[name] = g[name]; workerAvailable[name] = typeof workerOriginal[name] === 'function';
  }
  let container = null;
  try { container = g.navigator && g.navigator.serviceWorker; } catch (_) {}
  registrationProto = container && Object.getPrototypeOf(container);
  registrationAvailable = !!registrationProto && typeof registrationProto.register === 'function';
  if (workerMode === 'restrict') {
    for (const name of ['Worker', 'SharedWorker']) {
      const Native = workerOriginal[name];
      if (!workerAvailable[name]) continue;
      try {
        function blockedWorker() {
          if (!new.target) throw new TypeError(name + ' requires the new operator');
          throw failure('New ' + name + ' creation is restricted by this browser environment');
        }
        maskNative(blockedWorker, Native.name, Native.length);
        define(blockedWorker, 'prototype', {value: Native.prototype, writable: false});
        if (!lock(Native.prototype, 'constructor', blockedWorker) || !lock(g, name, blockedWorker)) throw failure('Worker creation guard unavailable');
        workerGuards[name] = blockedWorker;
      } catch (_) { workerFailed = true; }
    }
    try {
      if (registrationAvailable) {
        const blockedRegistration = makeNativeMethod('register', 1, function () {
          return rejectPromise(failure('New Service Worker registration is restricted by this browser environment'));
        });
        if (!lock(registrationProto, 'register', blockedRegistration)) throw failure('Service Worker registration guard unavailable');
        registrationGuard = blockedRegistration;
        apply(promiseThen, apply(blockedRegistration, container, ['__restricted_worker_probe__']),
          [() => { workerFailed = true; }, error => { registrationDenied = !!error && error.name === 'SecurityError'; }]);
      }
    } catch (_) { workerFailed = true; }
  } else if (registrationAvailable && (policy.desktop || (policy.deviceModel && policy.deviceModel !== 'K'))) {
    // Prevent unhooked ServiceWorkerGlobalScope from leaking real Android UA (Cefrium/1.0) & hardware on spoofed profiles.
    try {
      replace(registrationProto, 'register', function () {
        return rejectPromise(failure('Failed to register a ServiceWorker: storage is restricted in this isolated profile'));
      });
    } catch (_) {}
  }
  function workerObservation() {
    const result = {mode: workerMode, scope: 'page-frame-new-workers-only', state: 'not-requested',
      dedicatedAvailable: !!workerAvailable.Worker, sharedAvailable: !!workerAvailable.SharedWorker,
      dedicatedCreationDenied: false, sharedCreationDenied: false,
      serviceRegistrationAvailable: registrationAvailable, serviceRegistrationGuardInstalled: false,
      serviceRegistrationDenied: false, existingExecutionControlled: false};
    if (workerMode !== 'restrict') return result;
    let failed = workerFailed;
    for (const [name, field] of [['Worker', 'dedicatedCreationDenied'], ['SharedWorker', 'sharedCreationDenied']]) {
      if (!workerAvailable[name]) { if (g[name] !== workerOriginal[name]) failed = true; continue; }
      const guard = workerGuards[name];
      if (!guard || g[name] !== guard || guard.prototype.constructor !== guard) { failed = true; continue; }
      try { new guard('__restricted_worker_probe__'); failed = true; }
      catch (error) { result[field] = !!error && error.name === 'SecurityError'; if (!result[field]) failed = true; }
    }
    result.serviceRegistrationGuardInstalled = registrationAvailable && registrationProto.register === registrationGuard;
    result.serviceRegistrationDenied = result.serviceRegistrationGuardInstalled && registrationDenied;
    if (registrationAvailable && !result.serviceRegistrationGuardInstalled) failed = true;
    result.state = failed ? 'failed' : registrationAvailable && !registrationDenied ? 'requested' :
      (workerAvailable.Worker || workerAvailable.SharedWorker || registrationAvailable) ? 'page-observed' : 'unsupported';
    return result;
  }

  function domString(value) { if (typeof value === 'symbol') throw new TypeError('A Symbol cannot be converted to DOMString'); return String(value); }
  function different(a, b) { if (a.length !== b.length) return true; for (let i = 0; i < a.length; i++) if (a[i] !== b[i]) return true; return false; }

  // Canvas 2D + OffscreenCanvas protection (preserving real user file-selection photo pipelines).
  const Canvas = g.HTMLCanvasElement, Context = g.CanvasRenderingContext2D;
  const getImageData = Context && Context.prototype.getImageData;
  const createCanvas = g.document && g.document.createElement.bind(g.document);
  const canvasGetter = Context && descriptor(Context.prototype, 'canvas');
  const widthGetter = Canvas && descriptor(Canvas.prototype, 'width'), heightGetter = Canvas && descriptor(Canvas.prototype, 'height');
  const canvases = policy.canvas && new WeakMap();
  const richDrawCanvases = policy.canvas && new WeakSet();
  let photoCanvases = null;
  let guardedBlobHits = 0;
  function width(canvas) { return apply(widthGetter.get, canvas, noArgs); }
  function height(canvas) { return apply(heightGetter.get, canvas, noArgs); }
  function canvasOf(context) { return canvasGetter && canvasGetter.get ? apply(canvasGetter.get, context, noArgs) : context.canvas; }

  function selectedPhotoCanvases() {
    const Input = g.HTMLInputElement, Image = g.HTMLImageElement, Reader = g.FileReader, Blob = g.Blob;
    const draw = Context.prototype.drawImage, createBitmap = g.createImageBitmap;
    const filesGetter = Input && descriptor(Input.prototype, 'files')?.get;
    const fileItem = g.FileList?.prototype.item, fileLength = g.FileList && descriptor(g.FileList.prototype, 'length')?.get;
    const typeGetter = Blob && descriptor(Blob.prototype, 'type')?.get;
    const sourceGetter = Image && descriptor(Image.prototype, 'currentSrc')?.get;
    const inputType = Input && descriptor(Input.prototype, 'type')?.get;
    const readerResult = Reader && descriptor(Reader.prototype, 'result')?.get;
    const readData = Reader && Reader.prototype.readAsDataURL;
    const add = g.EventTarget?.prototype.addEventListener, remove = g.EventTarget?.prototype.removeEventListener;
    const objectURL = g.URL?.createObjectURL, then = g.Promise?.prototype.then;
    const filter = descriptor(Context.prototype, 'filter')?.get, shadow = descriptor(Context.prototype, 'shadowColor')?.get;
    if (!draw || !filesGetter || !fileItem || !fileLength || !typeGetter || !sourceGetter || !inputType || !readerResult || !readData || !add || !remove || !objectURL || !then || !filter || !shadow) return null;
    let files = new WeakSet(), bitmaps = new WeakSet(), states = new WeakMap(), urls = new Map(), dataURLs = new Set(), dataBytes = 0, generation = 0, live = true, hasSelectedFiles = false;
    const raster = new Set(['image/png', 'image/jpeg', 'image/webp', 'image/gif', 'image/bmp', 'image/avif', 'image/heic', 'image/heif', 'image/tiff']);
    const state = canvas => {
      const w = width(canvas), h = height(canvas); let value = states.get(canvas);
      if (!value || value.width !== w || value.height !== h) { value = {width: w, height: h, kind: 'blank', clip: false}; states.set(canvas, value); }
      return value;
    };
    const imageOnly = canvas => live && hasSelectedFiles && canvases.has(canvas) && state(canvas).kind === 'photo';
    const selectedSource = source => {
      if (!live || !hasSelectedFiles || !source) return false;
      if (bitmaps.has(source) || files.has(source)) return true;
      if (canvases.has(source)) return imageOnly(source);
      try { const url = apply(sourceGetter, source, noArgs); return urls.has(url) || dataURLs.has(url); } catch (_) { return false; }
    };
    apply(add, g.document, ['change', event => {
      if (!live || event.isTrusted !== true) return;
      try {
        const input = event.target; if (apply(inputType, input, noArgs) !== 'file') return;
        const chosen = apply(filesGetter, input, noArgs);
        for (let i = 0; i < Math.min(apply(fileLength, chosen, noArgs), 32); i++) {
          const file = apply(fileItem, chosen, [i]); if (file && raster.has(apply(typeGetter, file, noArgs))) { files.add(file); hasSelectedFiles = true; }
        }
      } catch (_) {}
    }, true]);
    apply(add, g, ['pagehide', () => { live = false; hasSelectedFiles = false; generation++; files = new WeakSet(); bitmaps = new WeakSet(); states = new WeakMap(); urls.clear(); dataURLs.clear(); dataBytes = 0; }]);
    apply(add, g, ['pageshow', () => { live = true; }]);
    replace(g.URL, 'createObjectURL', function (blob) {
      const url = apply(objectURL, this, arguments);
      if (live && files.has(blob)) { if (urls.size >= 128) urls.delete(urls.keys().next().value); urls.set(url, true); }
      return url;
    });
    replace(Reader.prototype, 'readAsDataURL', function (blob) {
      if (!live || !files.has(blob)) return apply(readData, this, arguments);
      const reader = this, selectedGeneration = generation, onload = () => { try {
        const url = apply(readerResult, reader, noArgs);
        if (!live || selectedGeneration !== generation || typeof url !== 'string' || url.length > 33554432) return;
        while (dataURLs.size && (dataURLs.size >= 8 || dataBytes + url.length > 33554432)) {
          const old = dataURLs.values().next().value; dataURLs.delete(old); dataBytes -= old.length;
        }
        if (!dataURLs.has(url)) { dataURLs.add(url); dataBytes += url.length; }
      } catch (_) {} };
      apply(add, reader, ['load', onload, {once: true}]);
      try { return apply(readData, reader, arguments); } catch (error) { apply(remove, reader, ['load', onload]); throw error; }
    });
    if (typeof createBitmap === 'function') replace(g, 'createImageBitmap', function (source) {
      const selected = selectedSource(source), selectedGeneration = generation, promise = apply(createBitmap, this, arguments);
      if (!selected) return promise;
      return apply(then, promise, [bitmap => { if (live && selectedGeneration === generation) bitmaps.add(bitmap); return bitmap; }]);
    });
    const harmless = new Set(['constructor', 'drawImage', 'getImageData', 'getTransform', 'createImageData', 'createLinearGradient',
      'createRadialGradient', 'createConicGradient', 'createPattern', 'measureText', 'isPointInPath', 'isPointInStroke', 'getLineDash',
      'getContextAttributes', 'isContextLost', 'save', 'restore', 'scale', 'rotate', 'translate', 'transform', 'setTransform', 'resetTransform',
      'setLineDash', 'beginPath', 'closePath', 'moveTo', 'lineTo', 'bezierCurveTo', 'quadraticCurveTo', 'arc', 'arcTo', 'ellipse', 'rect', 'roundRect']);
    const richOps = new Set(['fillText', 'strokeText', 'fill', 'stroke']);
    for (const name of Object.getOwnPropertyNames(Context.prototype)) {
      const method = descriptor(Context.prototype, name)?.value;
      if (typeof method !== 'function' || harmless.has(name)) continue;
      const isRichOp = richOps.has(name);
      const isReset = name === 'reset';
      replace(Context.prototype, name, function () {
        if (!hasSelectedFiles) {
          if (isRichOp) {
            const canvas = canvasOf(this);
            if (canvas && !richDrawCanvases.has(canvas)) richDrawCanvases.add(canvas);
          } else if (isReset) {
            const canvas = canvasOf(this);
            if (canvas) richDrawCanvases.delete(canvas);
          }
          return apply(method, this, arguments);
        }
        const canvas = canvasOf(this), value = state(canvas);
        if (name === 'clip') value.clip = true;
        else if (name !== 'clearRect') value.kind = 'other';
        if (isRichOp && !richDrawCanvases.has(canvas)) richDrawCanvases.add(canvas);
        const result = apply(method, this, arguments);
        if (isReset) { value.kind = 'blank'; value.clip = false; richDrawCanvases.delete(canvas); }
        return result;
      });
    }
    replace(Context.prototype, 'drawImage', function (source) {
      if (!hasSelectedFiles) return apply(draw, this, arguments);
      const value = state(canvasOf(this)), args = Array.prototype.slice.call(arguments);
      const eligible = (value.kind === 'blank' || value.kind === 'photo') && !value.clip && selectedSource(source) &&
        [3, 5, 9].includes(args.length) && args.slice(1).every(number => typeof number === 'number' && Number.isFinite(number)) &&
        apply(filter, this, noArgs) === 'none' && /^rgba\(0,\s*0,\s*0,\s*0\)$/.test(apply(shadow, this, noArgs));
      value.kind = 'other'; const result = apply(draw, this, args); if (eligible) value.kind = 'photo'; return result;
    });
    return {track: context => { if (hasSelectedFiles) state(canvasOf(context)); }, imageOnly};
  }

  function shouldPerturbCanvas(canvas, w, h) {
    return (w >= 24 || h >= 24) && (w * h >= 4096 || richDrawCanvases.has(canvas));
  }

  // Repeated reads at the same dimensions reuse a scalar seed, never a pixel buffer.
  function createPixelHash() {
    let lastWidth, lastHeight, lastDomain, value;
    return (w, h, domain) => {
      if (typeof w !== 'number' || typeof h !== 'number') return hash(salt + ':' + domain + ':' + w + ':' + h);
      if (lastWidth !== w || lastHeight !== h || lastDomain !== domain) {
        value = hash(salt + ':' + domain + ':' + w + ':' + h);
        lastWidth = w; lastHeight = h; lastDomain = domain;
      }
      return value;
    };
  }
  const pixelHash = createPixelHash();
  function perturbBuffer(data, w, hgt, imgW, imgH, x, y, domain) {
    if (!(w > 0 && hgt > 0 && imgW > 0 && imgH > 0)) return;
    if (domain === 'canvas' && w < 24 && hgt < 24) return;
    if (w <= 4 && hgt <= 4) return;
    const total = w * hgt;
    const h = pixelHash(w, hgt, domain);
    const start = h % total;
    const step = (total > 1 && total % 997 !== 0) ? 997 : 1;
    const maxProbe = Math.min(total, 1024);
    // For 2D canvas, avoid perturbing uniform single-color solid rects used by anti-tampering probes.
    if (domain === 'canvas') {
      let first = -1, second = -1, varied = false;
      const sampleLimit = Math.min(total, 256);
      for (let s = 0; s < sampleLimit; s++) {
        const idx = (start + s * step) % total;
        const px = idx % w, py = Math.floor(idx / w);
        if (px < x || py < y || px >= x + imgW || py >= y + imgH) continue;
        const o = ((py - y) * imgW + (px - x)) * 4;
        if (o + 3 < data.length && data[o + 3] >= 16) {
          const color = (data[o] << 16) | (data[o + 1] << 8) | data[o + 2];
          if (first < 0) first = color;
          else if (color !== first) {
            if (second < 0) second = color;
            else if (color !== second) { varied = true; break; }
          }
        }
      }
      if (!varied) return;
    }
    // Only perturb an already-painted pixel (alpha >= 16); never introduce fake alpha on blank transparent canvases.
    for (let k = 0; k < maxProbe; k++) {
      const index = (start + k * step) % total;
      const px = index % w, py = Math.floor(index / w);
      if (px < x || py < y || px >= x + imgW || py >= y + imgH) continue;
      const i = ((py - y) * imgW + (px - x)) * 4;
      if (i + 3 >= data.length) continue;
      if (data[i + 3] >= 16) {
        data[i + (h % 3)] ^= 1;
        return true;
      }
    }
    return false;
  }

  function installTextMetrics(win) {
    const proto = win.TextMetrics?.prototype;
    if (!proto) return;
    let width;
    // Preserve native measureText and TextMetrics identity. No per-read wrapper, hash or array.
    const noise = (((hash(salt + ':measureText:' + policy.osPlatform) % 7) - 3) || 1) * 0.00001;
    for (const key of ['width', 'actualBoundingBoxRight']) {
      const d = descriptor(proto, key);
      if (!d?.get || !d.configurable) continue;
      const original = d.get;
      const get = maskNative(({read() {
        const value = apply(original, this, noArgs);
        return value && typeof value === 'number' ? value + noise : value;
      }}).read, 'get ' + key, 0);
      define(proto, key, {...d, get});
      if (key === 'width') width = get;
    }
    return width;
  }

  // Keep photo tracking on the document that owns the file picker. Borrowed child
  // methods must consult the same canvas map when called with a parent receiver.
  function installCanvas(win) {
    const main = win === g, canvasProto = win.HTMLCanvasElement?.prototype;
    const proto = win.CanvasRenderingContext2D?.prototype;
    const read = proto?.getImageData, put = proto?.putImageData, context = canvasProto?.getContext;
    if (!read || (main && (!canvasProto || !put || !createCanvas || !widthGetter || !heightGetter))) return 'unsupported';
    const Clamped = win.Uint8ClampedArray;
    function guardedContext() {
      if (!arguments.length) return apply(context, this, arguments);
      width(this);
      const kind = arguments[0] = domString(arguments[0]);
      const result = apply(context, this, arguments);
      if (result && kind === '2d') {
        canvases.set(this, result);
        photoCanvases?.track(result);
      }
      return result;
    }
    function perturb(image, canvas, w, h, x, y) {
      if (!(image.data instanceof Clamped || image.data instanceof Uint8ClampedArray)) {
        if (main) throw failure('This canvas pixel format is not covered by the privacy guard');
        return false;
      }
      if ((main || canvases.has(canvas)) && !shouldPerturbCanvas(canvas, w, h)) return false;
      return perturbBuffer(image.data, w, h, image.width, image.height, x, y, 'canvas');
    }
    function guardedImageData() {
      const canvas = main ? canvasOf(this) : this.canvas;
      if (arguments.length < 4) return apply(read, this, arguments);
      // Coerce once before native dispatch, including the optional fifth settings argument unchanged.
      for (let i = 0; i < 4; i++) arguments[i] = (+arguments[i]) | 0;
      const image = apply(read, this, arguments);
      if (!canvas || photoCanvases?.imageOnly(canvas)) return image;
      const w = main ? width(canvas) : canvas.width, h = main ? height(canvas) : canvas.height;
      perturb(image, canvas, w, h, arguments[0] + Math.min(0, arguments[2]), arguments[1] + Math.min(0, arguments[3]));
      return image;
    }
    function exportCanvas(canvas, encode, args, typeIndex) {
      const ctx = canvases.get(canvas);
      if (!ctx) return apply(encode, canvas, args);
      if (args[typeIndex] !== undefined) args[typeIndex] = domString(args[typeIndex]);
      const w = width(canvas), h = height(canvas);
      if (w && h && w * h <= 4194304 && !photoCanvases?.imageOnly(canvas) && shouldPerturbCanvas(canvas, w, h)) {
        const image = apply(read, ctx, [0, 0, w, h]);
        if (perturb(image, canvas, w, h, 0, 0)) {
          const clone = createCanvas('canvas');
          clone.width = w; clone.height = h;
          const target = apply(context, clone, ['2d']);
          if (!target) throw failure('Canvas privacy export unavailable');
          apply(put, target, [image, 0, 0]);
          return apply(encode, clone, args);
        }
      }
      return apply(encode, canvas, args);
    }
    const url = canvasProto?.toDataURL, blob = canvasProto?.toBlob;
    if (main && !replace(canvasProto, 'getContext', guardedContext)) return 'failed';
    if (!replace(proto, 'getImageData', guardedImageData)) return 'failed';
    if (url) replace(canvasProto, 'toDataURL', function () {
      return exportCanvas(this, url, arguments, 0);
    });
    if (blob) replace(canvasProto, 'toBlob', function (callback) {
      if (main) guardedBlobHits++;
      return typeof callback === 'function' ? exportCanvas(this, blob, arguments, 1) : apply(blob, this, arguments);
    });
    if (main) {
      if (!url || !blob || url === canvasProto.toDataURL || blob === canvasProto.toBlob) return 'failed';
      photoCanvases = selectedPhotoCanvases();
      installed.canvas = {guardedImageData: proto.getImageData, guardedURL: canvasProto.toDataURL, guardedBlob: canvasProto.toBlob};
    }
    return 'installed';
  }

  function installOffscreenCanvas(win) {
    const Off = win.OffscreenCanvas, OffCtx = win.OffscreenCanvasRenderingContext2D;
    if (!Off || !OffCtx || !Off.prototype.getContext || !OffCtx.prototype.getImageData) return 'unsupported';
    const offGetCtx = Off.prototype.getContext, offGetImg = OffCtx.prototype.getImageData, offPutImg = OffCtx.prototype.putImageData;
    const offConvert = Off.prototype.convertToBlob;
    const offMap = new WeakMap();
    function guardedOffCtx() {
      const res = apply(offGetCtx, this, arguments);
      if (res && arguments[0] === '2d') offMap.set(this, res);
      return res;
    }
    function guardedOffImg() {
      if (arguments.length < 4) return apply(offGetImg, this, arguments);
      for (let i = 0; i < 4; i++) arguments[i] = (+arguments[i]) | 0;
      const res = apply(offGetImg, this, arguments), c = this.canvas;
      if (res && res.data && c && res.data instanceof Uint8ClampedArray) {
        perturbBuffer(res.data, c.width, c.height, res.width, res.height, arguments[0], arguments[1], 'offscreen');
      }
      return res;
    }
    function guardedOffBlob() {
      const ctx = offMap.get(this);
      if (!ctx || !this.width || !this.height || this.width * this.height > 4194304) return apply(offConvert, this, arguments);
      try {
        const img = apply(offGetImg, ctx, [0, 0, this.width, this.height]);
        if (!(img.data instanceof Uint8ClampedArray) ||
            !perturbBuffer(img.data, this.width, this.height, img.width, img.height, 0, 0, 'offscreen')) {
          return apply(offConvert, this, arguments);
        }
        const clone = new Off(this.width, this.height);
        const c2 = apply(offGetCtx, clone, ['2d']);
        if (c2) { apply(offPutImg, c2, [img, 0, 0]); return apply(offConvert, clone, arguments); }
      } catch (_) {}
      return apply(offConvert, this, arguments);
    }
    const offOk = replace(Off.prototype, 'getContext', guardedOffCtx)
        && replace(OffCtx.prototype, 'getImageData', guardedOffImg)
        && replace(Off.prototype, 'convertToBlob', guardedOffBlob);
    return offOk ? 'installed' : 'failed';
  }

  if (policy.canvas) {
    try { installed.measureText = installTextMetrics(g); } catch (_) {}
    try { statuses.canvas = installCanvas(g); } catch (_) { statuses.canvas = 'failed'; }
    try {
      statuses.offscreenCanvas = installOffscreenCanvas(g);
      installed.offscreenCanvas = statuses.offscreenCanvas === 'installed';
    } catch (_) { statuses.offscreenCanvas = 'failed'; }
  } else {
    statuses.canvas = statuses.offscreenCanvas = 'not-requested';
  }

  const webglMode = policy.webglMode || (policy.webgl ? 'realistic' : 'off');
  function installWebGl(win, guards) {
    if (webglMode === 'off') return 'not-requested';
    const realistic = webglMode === 'realistic' && !!policy.webglVendor && !!policy.webglRenderer;
    const desktop = webglMode === 'realistic' && policy.desktop;
    const mobileTexture = /^(?:webkit_|moz_)?webgl_compressed_texture_(?:etc1?|astc|pvrtc)$/i;
    const visible = name => (!desktop || !mobileTexture.test(name))
        && (realistic || name.toLowerCase() !== 'webgl_debug_renderer_info');
    const call = Function.prototype.call.bind(Function.prototype.call);
    const IntPair = win.Int32Array, Bytes = win.Uint8Array;
    for (const WebGL of [win.WebGLRenderingContext, win.WebGL2RenderingContext]) {
      if (!WebGL?.prototype) continue;
      const p = WebGL.prototype, extension = p.getExtension, parameter = p.getParameter;
      const supported = p.getSupportedExtensions, readPixels = p.readPixels;
      function guardedExtension(name) {
        if (!arguments.length) return apply(extension, this, arguments);
        const key = domString(name);
        if (!visible(key)) {
          call(extension, this, '__privacy_receiver_check__');
          return null;
        }
        return call(extension, this, key);
      }
      function guardedParameter(name) {
        if (!arguments.length) return apply(parameter, this, arguments);
        const key = (+name) >>> 0;
        const result = call(parameter, this, key);
        if (key === 37445) return realistic ? policy.webglVendor : null;
        if (key === 37446) return realistic ? policy.webglRenderer : null;
        if (!desktop || result == null) return result;
        // Report conservative ANGLE ceilings. A smaller real allocation limit always wins.
        switch (key) {
          case 3379: case 34076: case 34024: return Math.min(result, 16384); // texture, cube, renderbuffer
          case 36347: case 36349: return Math.min(result, 1024); // vertex / fragment uniform vectors
          case 35658: case 35657: return Math.min(result, 4096); // WebGL2 uniform components
          case 3386:
            if (result[0] > 16384 || result[1] > 16384) {
              const pair = new IntPair(2);
              pair[0] = Math.min(result[0], 16384);
              pair[1] = Math.min(result[1], 16384);
              return pair;
            }
        }
        return result;
      }
      const precision = p.getShaderPrecisionFormat;
      if (desktop && typeof precision === 'function') {
        replace(p, 'getShaderPrecisionFormat', function (shader, type) {
          if (arguments.length < 2) return apply(precision, this, arguments);
          const stage = (+shader) >>> 0, kind = (+type) >>> 0;
          const format = call(precision, this, stage, kind);
          // Clamp float formats to binary32, preserving reduced precision and unsupported stages.
          if (format && kind >= 0x8df0 && kind <= 0x8df2) {
            for (const field of ['rangeMin', 'rangeMax', 'precision']) {
              const limit = field === 'precision' ? 23 : 127;
              if (format[field] > limit) try { define(format, field, {value: limit}); } catch (_) {}
            }
          }
          return format;
        });
      }
      function guardedExtensions() {
        const result = apply(supported, this, arguments);
        return !result || (realistic && !desktop) ? result : result.filter(visible);
      }
      function guardedReadPixels(x, y, w, h, format, type, pixels) {
        const result = apply(readPixels, this, arguments);
        if ((pixels instanceof Bytes || pixels instanceof Uint8Array) && w > 0 && h > 0 && pixels.length >= 4) {
          perturbBuffer(pixels, w, h, w, h, 0, 0, 'webgl');
        }
        return result;
      }
      const extOk = replace(p, 'getExtension', guardedExtension);
      const paramOk = replace(p, 'getParameter', guardedParameter);
      const listOk = (!guards && realistic && !desktop) || replace(p, 'getSupportedExtensions', guardedExtensions);
      const readOk = typeof readPixels !== 'function' || replace(p, 'readPixels', guardedReadPixels);
      if (guards) {
        if (!extOk || !paramOk || !listOk || !readOk) return 'failed';
        guards.push({p, realistic, guardedExtension: p.getExtension, guardedParameter: p.getParameter,
          guardedExtensions: p.getSupportedExtensions});
      }
    }
    return guards?.length ? 'installed' : 'unsupported';
  }
  try {
    if (webglMode !== 'off') installed.webgl = [];
    statuses.webgl = installWebGl(g, installed.webgl);
  } catch (_) { statuses.webgl = 'failed'; }

  // All accessible frames share the same salt and backing-store bookkeeping.
  const perturbedBuffers = new WeakMap();
  const typedName = descriptor(Object.getPrototypeOf(Float32Array.prototype), Symbol.toStringTag);
  function audioDelta(total, sampleRate, selected) {
    const h = hash(salt + ':audio:' + total + ':' + sampleRate + ':' + selected);
    return {sample: total > 0 ? h % total : -1, delta: (h & 1) ? 0.0000001 : -0.0000001};
  }
  function installAudio(win) {
    if (!policy.audio) return null;
    const Audio = win.AudioBuffer, proto = Audio && Audio.prototype;
    const nativeCopy = proto && proto.copyFromChannel, nativeChannelData = proto && proto.getChannelData;
    const audioLength = proto && descriptor(proto, 'length');
    const lengthOf = buffer => audioLength && audioLength.get ? apply(audioLength.get, buffer, noArgs) : buffer.length;
    const guards = [];
    function guard(target, name, fn) {
      if (!replace(target, name, fn)) throw new TypeError(name);
      guards.push([target, name, target[name]]);
    }
    if (nativeCopy && nativeChannelData) {
      guard(proto, 'copyFromChannel', function (destination, channel, start) {
        if (arguments.length < 2 || !typedName || apply(typedName.get, destination, noArgs) !== 'Float32Array') {
          return apply(nativeCopy, this, arguments);
        }
        const total = lengthOf(this), selected = (+channel) | 0, offset = start === undefined ? 0 : (+start) >>> 0;
        const result = apply(nativeCopy, this, [destination, selected, offset]);
        const {sample, delta} = audioDelta(total, this.sampleRate, selected);
        const index = sample - offset;
        if (index >= 0 && index < destination.length && Number.isFinite(destination[index])) {
          // A caller may have overwritten the writable channel since getChannelData.
          const data = apply(nativeChannelData, this, [selected]);
          if (perturbedBuffers.get(data) !== destination[index]) destination[index] += delta;
        }
        return result;
      });
      guard(proto, 'getChannelData', function (channel) {
        if (!arguments.length) return apply(nativeChannelData, this, arguments);
        const selected = (+channel) | 0;
        const data = apply(nativeChannelData, this, [selected]);
        if (!perturbedBuffers.has(data)) {
          const {sample, delta} = audioDelta(lengthOf(this), this.sampleRate, selected);
          if (sample >= 0 && Number.isFinite(data[sample])) {
            data[sample] += delta;
            perturbedBuffers.set(data, data[sample]);
          }
        }
        return data;
      });
    }
    const analyser = win.AnalyserNode && win.AnalyserNode.prototype;
    if (analyser) {
      for (const [name, tag, delta] of [
        ['getFloatFrequencyData', 'ff', 0.00001], ['getFloatTimeDomainData', 'ft', 0.000001],
        ['getByteFrequencyData', 'bf', 0], ['getByteTimeDomainData', 'bt', 0]
      ]) {
        const original = analyser[name];
        if (typeof original !== 'function') continue;
        guard(analyser, name, function (array) {
          const result = apply(original, this, arguments);
          if (array && array.length && apply(typedName.get, array, noArgs) === (delta ? 'Float32Array' : 'Uint8Array')) {
            const h = hash(salt + ':analyser:' + tag + ':' + array.length), i = h % array.length;
            if (delta && Number.isFinite(array[i])) array[i] += (h & 1) ? delta : -delta;
            else if (!delta && array[i] > 0) array[i] ^= 1;
          }
          return result;
        });
      }
    }
    if (!nativeCopy || !nativeChannelData) return null;
    return {Audio, nativeCopy, nativeChannelData, intact: () => guards.every(([target, key, fn]) => target[key] === fn)};
  }
  try {
    installed.audio = installAudio(g);
    statuses.audio = !policy.audio ? 'not-requested' : installed.audio ? 'installed' : 'unsupported';
  } catch (_) { statuses.audio = 'failed'; }

  const rectNoiseX = policy.clientRects && (((hash(salt + ':rect:x') % 7) - 3) || 1) * 0.00001;
  const rectNoiseY = policy.clientRects && (((hash(salt + ':rect:y') % 7) - 3) || -1) * 0.00001;
  function installClientRects(win) {
    if (!policy.clientRects || !win.Element || !win.DOMRect) return null;
    const DOMRectCtor = win.DOMRect;
    // Chromium returns fresh, mutable snapshots. Reuse these objects and the native
    // list so indexed access, item() and iteration all retain the same identities.
    const writable = ['x', 'y', 'width', 'height'].every(key => descriptor(DOMRectCtor.prototype, key)?.set);
    const RectList = win.DOMRectList;
    function shiftRect(r) {
      if (!r || typeof r.x !== 'number') return r;
      // Preserve collapsed/hidden 0x0 rects so React/Radix/FloatingUI visibility checks stay exact.
      if (r.width === 0 && r.height === 0) return r;
      if (writable && r instanceof DOMRectCtor) {
        r.x += rectNoiseX; r.y += rectNoiseY;
        r.width += rectNoiseX; r.height += rectNoiseY;
        return r;
      }
      if (typeof DOMRectCtor === 'function') {
        try { return new DOMRectCtor(r.x + rectNoiseX, r.y + rectNoiseY, r.width + rectNoiseX, r.height + rectNoiseY); } catch (_) {}
      }
      return r;
    }
    let shiftedLists;
    const indexKey = /^\d+$/;
    const sharedRectItem = maskNative(function item(idx) {
      const arr = shiftedLists.get(this);
      return arr ? (arr[idx >>> 0] || null) : null;
    }, 'item', 1);
    const sharedRectIter = function () {
      const arr = shiftedLists.get(this);
      return (arr || noArgs)[Symbol.iterator]();
    };
    const rectListHandler = {
      get(target, prop, receiver) {
        const shifted = shiftedLists.get(receiver);
        if (shifted) {
          if (prop === 'length') return shifted.length;
          if (prop === 'item') return sharedRectItem;
          if (prop === Symbol.iterator) return sharedRectIter;
          if (typeof prop === 'string' && prop.length > 0 && prop.charCodeAt(0) >= 48 && prop.charCodeAt(0) <= 57 && indexKey.test(prop)) {
            return shifted[Number(prop)];
          }
        }
        const v = Reflect.get(target, prop, target);
        return typeof v === 'function' ? v.bind(target) : v;
      }
    };
    function shiftRectList(list) {
      if (!list || typeof list.length !== 'number' || list.length === 0) return list;
      const length = list.length;
      if (writable && RectList && list instanceof RectList) {
        for (let i = 0; i < length; i++) shiftRect(list[i]);
        return list;
      }
      const shifted = new Array(length);
      for (let i = 0; i < length; i++) shifted[i] = shiftRect(list[i]);
      try {
        const proxy = new Proxy(list, rectListHandler);
        if (!shiftedLists) shiftedLists = new WeakMap();
        shiftedLists.set(proxy, shifted);
        return proxy;
      } catch (_) { return list; }
    }
    const guards = [];
    for (const ctor of [win.Element, win.Range]) {
      if (!ctor) continue;
      const proto = ctor.prototype;
      for (const [name, shift] of [['getBoundingClientRect', shiftRect], ['getClientRects', shiftRectList]]) {
        const original = proto[name];
        if (typeof original !== 'function') continue;
        if (replace(proto, name, function () { return shift(apply(original, this, arguments)); })) {
          guards.push([proto, name, proto[name]]);
        }
      }
    }
    return {rangeOk: guards.length === 4, intact: () => guards.length >= 2 && guards.every(([proto, key, fn]) => proto[key] === fn)};
  }
  try {
    installed.clientRects = installClientRects(g);
    statuses.clientRects = !policy.clientRects ? 'not-requested' : installed.clientRects ? 'installed' : 'unsupported';
  } catch (_) { statuses.clientRects = 'failed'; }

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

  // Use a real engine voice so assigning it to SpeechSynthesisUtterance.voice still works.
  function installSpeech(win) {
    const proto = win.SpeechSynthesis?.prototype, voices = proto?.getVoices;
    if (!voices) return;
    const locale = String(policy.locale || policy.languages?.[0] || win.navigator.language || 'en-US').replace('_', '-');
    const tag = locale.toLowerCase(), base = tag.split('-')[0];
    const os = policy.desktop ? policy.osPlatform : 'Android';
    const engine = os === 'Windows' ? 'Microsoft' : os === 'macOS' ? 'Apple' : 'Google';
    const label = engine + ' ' + locale;
    let last;
    replace(proto, 'getVoices', function () {
      const list = apply(voices, this, arguments);
      if (!Array.isArray(list) || !list.length) return list;
      let match;
      for (const voice of list) {
        const lang = voice?.lang?.replace('_', '-').toLowerCase();
        if (lang === tag) { match = voice; break; }
        if (!match && lang?.split('-')[0] === base) match = voice;
      }
      // Never invent unavailable language support. Preserve the native empty list until voiceschanged.
      if (!match) return new win.Array();
      if (match !== last) {
        try {
          Object.defineProperties(match, {
            name: {value: label, configurable: true}, voiceURI: {value: label, configurable: true},
            lang: {value: locale, configurable: true}, default: {value: true, configurable: true}
          });
          last = match;
        } catch (_) { return new win.Array(); }
      }
      return win.Array.of(match);
    });
  }

  function installMedia(win) {
    const proto = win.MediaDevices?.prototype, enumerate = proto?.enumerateDevices;
    if (!enumerate) return;
    const kinds = ['audioinput', 'videoinput', 'audiooutput'];
    replace(proto, 'enumerateDevices', function () {
      return apply(enumerate, this, arguments).then(list => {
        // Keep granted device IDs usable, and never fabricate a kind denied by Permissions Policy.
        if (!Array.isArray(list) || list.some(d => d?.label)) return list;
        const result = new win.Array();
        for (const kind of kinds) {
          const device = list.find(d => d?.kind === kind);
          if (!device) continue;
          if (device.deviceId === '' && device.groupId === '' && device.label === '') {
            result.push(device);
          } else {
            const fields = () => win.Object.assign(new win.Object(), {deviceId:'', kind, label:'', groupId:''});
            const item = fields();
            item.toJSON = makeNativeMethod('toJSON', 0, fields);
            result.push(Object.freeze(item));
          }
        }
        return result;
      });
    });
  }

  // Restrict only single platform names. Use Chromium's answer for fallback lists and
  // declared webfonts, including dynamically added faces and unicode ranges.
  const platformFont = {
    'roboto':'Android', 'droid sans':'Android', 'droid serif':'Android',
    'segoe ui':'Windows', 'calibri':'Windows', 'cambria':'Windows', 'consolas':'Windows', 'microsoft yahei':'Windows',
    'helvetica neue':'macOS', 'menlo':'macOS', 'pingfang sc':'macOS', 'sf pro display':'macOS',
    'ubuntu':'Linux', 'liberation sans':'Linux', 'dejavu sans':'Linux'
  };
  function installFontCheck(win) {
    const proto = win.FontFaceSet?.prototype || win.document?.fonts;
    const check = proto?.check;
    if (typeof check !== 'function') return;
    const platform = policy.desktop ? policy.osPlatform : 'Android';
    replace(proto, 'check', function (spec) {
      const ok = apply(check, this, arguments);
      if (!ok || typeof spec !== 'string' || spec.includes(',')) return ok;
      const m = /(?:^|\s)\d+(?:\.\d+)?(?:px|pt|em|rem|%)(?:\s*\/\s*[\d.]+\w*)?\s+(['"]?)([\w ]+)\1\s*$/i.exec(spec);
      const name = m && m[2].trim().toLowerCase();
      if (!Object.hasOwn(platformFont, name) || platformFont[name] === platform) return ok;
      try {
        for (const face of this) {
          const family = face.family;
          if (family.includes('\\') || family.replace(/^['"]|['"]$/g, '').trim().toLowerCase() === name) return ok;
        }
      } catch (_) { return ok; }
      return false;
    });
  }

  function installMediaProfile(win) {
    try { installSpeech(win); } catch (_) {}
    try { installMedia(win); } catch (_) {}
    try { installFontCheck(win); } catch (_) {}
  }
  installMediaProfile(g);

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

  function sameBrands(actual, expected) {
    return Array.isArray(actual) && Array.isArray(expected) && actual.length === expected.length
        && actual.every((b, i) => b.brand === expected[i].brand && b.version === expected[i].version);
  }

  function offsetMatchesString(date) {
    try {
      const match = /\bGMT([+-])(\d\d)(\d\d)\b/.exec(date.toString());
      return !!match && date.getTimezoneOffset() === (match[1] === '-' ? 1 : -1) * (+match[2] * 60 + +match[3]);
    } catch (_) { return false; }
  }

  async function workerProbe(offsetMatchesString) {
    try {
      let glRenderer = '', glChecked = false;
      try {
        if (typeof OffscreenCanvas === 'function') {
          const canvas = new OffscreenCanvas(1, 1);
          const gl = canvas.getContext('webgl') || canvas.getContext('webgl2');
          if (gl) {
            glChecked = true;
            glRenderer = String(gl.getParameter(37446) || '');
            gl.getExtension('WEBGL_lose_context')?.loseContext();
          }
        }
      } catch (_) {}
      const getter = Object.getOwnPropertyDescriptor(WorkerNavigator.prototype, 'platform')?.get;
      const uad = navigator.userAgentData;
      const high = uad && await uad.getHighEntropyValues(['fullVersionList']);
      const date = new Date(), options = Intl.DateTimeFormat().resolvedOptions();
      self.postMessage({
        platform: String(navigator.platform || ''), cores: navigator.hardwareConcurrency || 0,
        mem: navigator.deviceMemory || 0, lang: String(navigator.language || ''),
        webdriver: !!navigator.webdriver, glChecked, glRenderer,
        toStringOk: !!getter && Function.prototype.toString.call(getter).includes('[native code]'),
        timezone: options.timeZone, intlLocale: options.locale, instant: date.getTime(),
        offset: date.getTimezoneOffset(), offsetOk: offsetMatchesString(date),
        brands: uad?.brands, fullVersionList: high?.fullVersionList
      });
    } catch (e) { self.postMessage({err: String(e && e.message || e)}); }
  }

  // On-demand Worker parity probe (invoked ONLY from startLiveProbes during manual self-test, never at document-start).
  function runDeferredWorkerProbe() {
    if (cachedWorkerChecked || workerProbePending) return false;
    if (workerMode === 'restrict') {
      cachedWorkerChecked = true;
      cachedWorkerOk = true;
      cachedWorkerStatus = 'restricted';
      cachedWorkerSample = '已禁止新建 Worker · 无线程穿帮风险';
      return false;
    }
    if (!(workerProxyInstalled && typeof g.Worker === 'function' && NativeBlob && typeof NativeCreateObjectURL === 'function')) {
      return false;
    }
    let probeUrl, probeW;
    function releaseProbe() {
      workerProbePending = false;
      try { if (probeW) probeW.terminate(); } catch (_) {}
      if (probeUrl && typeof NativeRevokeObjectURL === 'function') {
        try { apply(NativeRevokeObjectURL, NativeURL, [probeUrl]); } catch (_) {}
      }
    }
    try {
      const probeSrc = '(' + origFnToString.call(workerProbe) + ')(' + origFnToString.call(offsetMatchesString) + ');';
      probeUrl = apply(NativeCreateObjectURL, NativeURL, [new NativeBlob([probeSrc], {type: 'application/javascript'})]);
      probeW = new g.Worker(probeUrl);
      workerProbePending = true;
      let settled = false;
      const finishProbe = (ok, status, sample) => {
        if (settled) return;
        settled = true;
        cachedWorkerChecked = true;
        cachedWorkerOk = ok;
        cachedWorkerStatus = status;
        cachedWorkerSample = sample;
        g.clearTimeout(probeTimer);
        releaseProbe();
      };
      const probeTimer = g.setTimeout(() => finishProbe(false, 'timeout', 'Worker 探测超时，未完成主线程一致性核验'), 1100);
      probeW.onmessage = ev => {
        if (settled) return;
        const d = ev && ev.data;
        if (!d || typeof d !== 'object' || d.err) {
          finishProbe(false, 'probe-error', 'Worker 探针执行异常，未完成一致性核验');
          return;
        }
        const platMatch = !policy.jsPlatform || d.platform === policy.jsPlatform;
        const coresMatch = !(typeof policy.hardwareConcurrency === 'number' && policy.hardwareConcurrency > 0) || d.cores === policy.hardwareConcurrency;
        const langMatch = !policy.locale || String(d.lang || '').toLowerCase().split('-')[0] === String(policy.locale).toLowerCase().split('-')[0];
        const wdMatch = !d.webdriver;
        const glMatch = !d.glChecked || webglMode !== 'realistic' || !policy.webglRenderer || d.glRenderer === policy.webglRenderer;
        const tsMatch = !!d.toStringOk;
        const local = Intl.DateTimeFormat().resolvedOptions(), date = new Date(d.instant);
        workerTimezoneOk = d.timezone === local.timeZone && d.offset === date.getTimezoneOffset()
            && d.offsetOk && offsetMatchesString(date);
        const uad = g.navigator && g.navigator.userAgentData;
        workerGreaseOk = !uad && !d.brands ? null : !!uad && sameBrands(d.brands, uad.brands)
            && sameBrands(d.brands, policy.uaBrands) && sameBrands(d.fullVersionList, policy.uaFullVersionList);
        const allOk = platMatch && coresMatch && langMatch && wdMatch && glMatch && tsMatch
            && workerTimezoneOk && workerGreaseOk !== false && d.intlLocale === local.locale;
        const sample = (d.platform || '?') + ' · ' + (d.cores || 0) + '核 · ' + (d.lang || '?')
          + (d.glChecked ? (glMatch ? ' · WebGL ✓' : ' · WebGL(!)') : '')
          + (workerTimezoneOk ? ' · TZ ✓' : ' · TZ(!)')
          + (workerGreaseOk === null ? '' : workerGreaseOk ? ' · UA-CH ✓' : ' · UA-CH(!)')
          + (tsMatch ? ' · native ✓' : ' · toString(!)');
        finishProbe(allOk, allOk ? 'aligned' : 'mismatch', sample);
      };
      probeW.onerror = () => finishProbe(false, 'csp-blocked', '页面 CSP 或沙箱阻止 Blob Worker，未完成核验');
      return true;
    } catch (err) {
      releaseProbe();
      const msg = String(err && (err.name || err.message || err) || '');
      const isCsp = /SecurityError|Content Security Policy|CSP/i.test(msg);
      cachedWorkerChecked = true;
      cachedWorkerOk = false;
      cachedWorkerStatus = isCsp ? 'csp-blocked' : 'probe-error';
      cachedWorkerSample = isCsp
        ? '页面 CSP 限制新建 Blob Worker，未完成核验'
        : 'Worker 探针初始化异常，未完成核验';
      return false;
    }
  }

  // WebRTC: 'block' disables RTCPeerConnection constructor; 'proxy' keeps media working under native DISABLE_NON_PROXIED_UDP.
  function installWebRtc(win, scope, guards) {
    for (const name of ['RTCPeerConnection', 'webkitRTCPeerConnection']) {
      if (typeof win[name] !== 'function') continue;
      function blockedPeerConnection() {
        throw new win.DOMException(scope + ' WebRTC is disabled by this environment', 'NotAllowedError');
      }
      maskNative(blockedPeerConnection, name, 0);
      try {
        define(win, name, Object.assign({}, descriptor(win, name), {value: blockedPeerConnection}));
        if (win[name] !== blockedPeerConnection) return 'failed';
        if (guards) guards.push([name, blockedPeerConnection]);
      } catch (_) { if (guards) return 'failed'; }
    }
    return guards?.length ? 'installed' : 'unsupported';
  }
  if (webrtcMode === 'block') {
    installed.webrtc = [];
    statuses.webrtc = installWebRtc(g, 'Window', installed.webrtc);
  } else statuses.webrtc = 'proxy-safe';

  // Geolocation guard: syncs with exit-city / custom fixed coordinates, or cleanly denies in 'block' mode.
  const geoMode = typeof policy.geolocationMode === 'string' && policy.geolocationMode ? policy.geolocationMode : 'auto';
  const geoHasCoords = !!policy.geoHasCoords && typeof policy.geoLat === 'number' && typeof policy.geoLon === 'number'
      && isFinite(policy.geoLat) && isFinite(policy.geoLon);
  const geoLat = geoHasCoords ? policy.geoLat : NaN;
  const geoLon = geoHasCoords ? policy.geoLon : NaN;
  const geoAcc = typeof policy.geoAccuracy === 'number' && policy.geoAccuracy > 0 ? policy.geoAccuracy : 40;
  let geoWatchSeq = 1;
  const geoWatchTimers = new Map();
  if (geoMode === 'block' || geoHasCoords) {
    try {
      const geoProto = g.Geolocation && g.Geolocation.prototype;
      const makePos = () => {
        const coords = Object.freeze({
          latitude: geoLat,
          longitude: geoLon,
          altitude: null,
          accuracy: geoAcc,
          altitudeAccuracy: null,
          heading: null,
          speed: null
        });
        return Object.freeze({coords, timestamp: Date.now()});
      };
      const makeErr = () => Object.freeze({
        code: 1,
        message: 'User denied Geolocation',
        PERMISSION_DENIED: 1,
        POSITION_UNAVAILABLE: 2,
        TIMEOUT: 3
      });
      if (geoProto) {
        const gGet = {
          getCurrentPosition(success, error) {
            if (geoMode === 'block') {
              if (typeof error === 'function') g.setTimeout(() => { try { error(makeErr()); } catch (_) {} }, 12);
              return;
            }
            if (typeof success === 'function') g.setTimeout(() => { try { success(makePos()); } catch (_) {} }, 15);
          }
        }.getCurrentPosition;
        const gWatch = {
          watchPosition(success, error) {
            const id = geoWatchSeq++;
            if (geoMode === 'block') {
              if (typeof error === 'function') {
                const tid = g.setTimeout(() => { geoWatchTimers.delete(id); try { error(makeErr()); } catch (_) {} }, 12);
                geoWatchTimers.set(id, tid);
              }
            } else if (typeof success === 'function') {
              const tid = g.setTimeout(() => { geoWatchTimers.delete(id); try { success(makePos()); } catch (_) {} }, 15);
              geoWatchTimers.set(id, tid);
            }
            return id;
          }
        }.watchPosition;
        const gClear = {
          clearWatch(id) {
            const tid = geoWatchTimers.get(id);
            if (tid !== undefined) {
              geoWatchTimers.delete(id);
              try { g.clearTimeout(tid); } catch (_) {}
            }
          }
        }.clearWatch;
        maskNative(gGet, 'getCurrentPosition', 1);
        maskNative(gWatch, 'watchPosition', 1);
        maskNative(gClear, 'clearWatch', 1);
        const dGet = descriptor(geoProto, 'getCurrentPosition');
        const dWatch = descriptor(geoProto, 'watchPosition');
        const dClear = descriptor(geoProto, 'clearWatch');
        if (!dGet || dGet.configurable !== false) define(geoProto, 'getCurrentPosition', Object.assign({}, dGet || {enumerable: true, configurable: true, writable: true}, {value: gGet}));
        if (!dWatch || dWatch.configurable !== false) define(geoProto, 'watchPosition', Object.assign({}, dWatch || {enumerable: true, configurable: true, writable: true}, {value: gWatch}));
        if (!dClear || dClear.configurable !== false) define(geoProto, 'clearWatch', Object.assign({}, dClear || {enumerable: true, configurable: true, writable: true}, {value: gClear}));
      }
    } catch (_) {}
  }

  // On-demand live probes (ONLY invoked when the user explicitly taps self-test, never during normal page loads).
  let liveIceProbed = false, liveIceStatus = '', liveIceIps = '', liveIceMdnsCount = 0;
  let liveGeoChecked = false, liveGeoState = '', liveGeoLat = null, liveGeoLon = null;

  function startLiveProbes() {
    liveIceProbed = false; liveIceStatus = ''; liveIceIps = ''; liveIceMdnsCount = 0;
    liveGeoChecked = false; liveGeoState = ''; liveGeoLat = null; liveGeoLon = null;
    let startedAsync = false;
    if (runDeferredHardwareProbes()) startedAsync = true;
    if (runDeferredWorkerProbe()) startedAsync = true;

    // 1. Live WebRTC STUN/ICE candidate leak probe
    if (webrtcMode === 'block') {
      liveIceProbed = true;
      liveIceStatus = 'blocked';
    } else if (typeof g.RTCPeerConnection === 'function') {
      startedAsync = true;
      try {
        const pc = new g.RTCPeerConnection({
          iceServers: [{urls: ['stun:stun.l.google.com:19302', 'stun:stun.cloudflare.com:3478']}]
        });
        const ips = new Set();
        const mdns = new Set();
        let closed = false;
        let completedNormally = false;
        const done = (reason) => {
          if (closed) return;
          closed = true;
          liveIceProbed = true;
          liveIceMdnsCount = mdns.size;
          liveIceIps = Array.from(ips).slice(0, 8).join(', ');
          if (ips.size > 0) liveIceStatus = 'leaked';
          else if (reason === 'error') liveIceStatus = 'probe-error';
          else if (reason === 'timeout' && !completedNormally) liveIceStatus = 'timeout';
          else liveIceStatus = mdns.size > 0 ? 'mdns-only' : 'clean';
          try { pc.onicecandidate = null; pc.onicegatheringstatechange = null; pc.close(); } catch (_) {}
        };
        const parseAddr = (candStr) => {
          if (!candStr || typeof candStr !== 'string') return;
          const parts = candStr.trim().split(/\s+/);
          // SDP candidate format: candidate:<foundation> <component> <protocol> <priority> <ip> <port> typ <type> ...
          if (parts.length >= 8 && parts[0].indexOf('candidate:') === 0) {
            const addr = String(parts[4] || '').trim().toLowerCase();
            if (!addr || addr === '0.0.0.0' || addr === '::') return;
            if (addr.endsWith('.local')) mdns.add(addr);
            else if (/^[0-9.]+$/.test(addr) || addr.indexOf(':') >= 0) ips.add(addr);
          }
        };
        pc.onicecandidate = (ev) => {
          if (!ev || !ev.candidate) { completedNormally = true; done('complete'); return; }
          parseAddr(ev.candidate.candidate || '');
        };
        pc.onicegatheringstatechange = () => {
          if (pc.iceGatheringState === 'complete') { completedNormally = true; done('complete'); }
        };
        pc.createDataChannel('pc-probe');
        pc.createOffer().then(offer => pc.setLocalDescription(offer)).catch(() => done('error'));
        g.setTimeout(() => done('timeout'), 1050);
      } catch (_) {
        liveIceProbed = true;
        liveIceStatus = 'probe-error';
      }
    } else {
      liveIceProbed = true;
      liveIceStatus = 'unsupported';
    }

    // 2. Live Geolocation readback (never invokes Android system permission dialog in 'system' mode)
    if (geoMode === 'system') {
      liveGeoChecked = true;
      liveGeoState = 'system';
    } else if (geoMode === 'auto' && !geoHasCoords) {
      liveGeoChecked = true;
      liveGeoState = 'pending';
    } else if (g.navigator && g.navigator.geolocation && typeof g.navigator.geolocation.getCurrentPosition === 'function') {
      startedAsync = true;
      try {
        g.navigator.geolocation.getCurrentPosition(
          (pos) => {
            liveGeoChecked = true;
            if (pos && pos.coords && isFinite(pos.coords.latitude) && isFinite(pos.coords.longitude)) {
              liveGeoState = 'coords';
              liveGeoLat = pos.coords.latitude;
              liveGeoLon = pos.coords.longitude;
            } else {
              liveGeoState = 'pending';
            }
          },
          () => {
            liveGeoChecked = true;
            liveGeoState = 'denied';
          },
          {timeout: 800, maximumAge: 60000}
        );
      } catch (_) {
        liveGeoChecked = true;
        liveGeoState = geoMode === 'block' ? 'denied' : 'pending';
      }
    }
    return startedAsync ? 'async' : 'sync';
  }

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
