(function () {
  'use strict';
  const policy = __POCKETCHAT_CHROMIUM_FINGERPRINT_CONFIG__;
  const g = globalThis, marker = Symbol.for('local.pocketchat.chromiumFingerprint.v1');
  if (g[marker]) return;
  const apply = Reflect.apply, define = Object.defineProperty, descriptor = Object.getOwnPropertyDescriptor;
  const statuses = {}, installed = {};
  const origin = String(g.location && g.location.origin || 'null');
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
  let cachedWorkerChecked = false, cachedWorkerOk = false, cachedWorkerStatus = '', cachedWorkerSample = '';

  // Native Function.prototype.toString stealth masking using non-constructible ES6 concise methods (no .prototype, passes V8 & CreepJS/BrowserScan checks).
  const nativeNames = new WeakMap();
  const origFnToString = Function.prototype.toString;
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
  function makeNativeGetter(prop, impl) {
    const gName = 'get ' + prop;
    const fn = ({ [gName]() { return apply(impl, this, arguments); } })[gName];
    return maskNative(fn, gName, 0);
  }
  let stealthToStringOk = false;
  try {
    const stealthToString = ({
      toString() {
        if (typeof this === 'function' && nativeNames.has(this)) {
          return 'function ' + nativeNames.get(this) + '() { [native code] }';
        }
        return apply(origFnToString, this, arguments);
      }
    }).toString;
    maskNative(stealthToString, 'toString', 0);
    const td = descriptor(Function.prototype, 'toString');
    if (td && td.configurable !== false) {
      define(Function.prototype, 'toString', Object.assign({}, td, {value: stealthToString}));
      stealthToStringOk = Function.prototype.toString === stealthToString;
    }
  } catch (_) {}
  statuses.stealth = stealthToStringOk ? 'installed' : 'failed';

  function replace(target, name, fn) {
    const d = descriptor(target, name);
    if (!d || typeof d.value !== 'function') return false;
    const wrapped = makeNativeMethod(d.value.name || name, d.value.length, fn);
    define(target, name, Object.assign({}, d, {value: wrapped}));
    return target[name] === wrapped;
  }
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
  const getContext = Canvas && Canvas.prototype.getContext;
  const getImageData = Context && Context.prototype.getImageData;
  const putImageData = Context && Context.prototype.putImageData;
  const createCanvas = g.document && g.document.createElement.bind(g.document);
  const canvasGetter = Context && descriptor(Context.prototype, 'canvas');
  const widthGetter = Canvas && descriptor(Canvas.prototype, 'width'), heightGetter = Canvas && descriptor(Canvas.prototype, 'height');
  const canvases = new WeakMap();
  const richDrawCanvases = new WeakSet();
  let photoCanvases = null;
  let guardedBlobHits = 0;
  function width(canvas) { return apply(widthGetter.get, canvas, []); }
  function height(canvas) { return apply(heightGetter.get, canvas, []); }
  function canvasOf(context) { return canvasGetter && canvasGetter.get ? apply(canvasGetter.get, context, []) : context.canvas; }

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
      try { const url = apply(sourceGetter, source, []); return urls.has(url) || dataURLs.has(url); } catch (_) { return false; }
    };
    apply(add, g.document, ['change', event => {
      if (!live || event.isTrusted !== true) return;
      try {
        const input = event.target; if (apply(inputType, input, []) !== 'file') return;
        const chosen = apply(filesGetter, input, []);
        for (let i = 0; i < Math.min(apply(fileLength, chosen, []), 32); i++) {
          const file = apply(fileItem, chosen, [i]); if (file && raster.has(apply(typeGetter, file, []))) { files.add(file); hasSelectedFiles = true; }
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
        const url = apply(readerResult, reader, []);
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
        apply(filter, this, []) === 'none' && /^rgba\(0,\s*0,\s*0,\s*0\)$/.test(apply(shadow, this, []));
      value.kind = 'other'; const result = apply(draw, this, args); if (eligible) value.kind = 'photo'; return result;
    });
    return {track: context => { if (hasSelectedFiles) state(canvasOf(context)); }, imageOnly};
  }

  function shouldPerturbCanvas(canvas) {
    if (!canvas) return false;
    try {
      const w = width(canvas), h = height(canvas);
      // Skip small anti-tampering solid-color / pixel-grid trap canvases (< 24px or fillRect-only).
      if (w < 24 && h < 24) return false;
      if (richDrawCanvases.has(canvas)) return true;
      return (w * h) >= 4096;
    } catch (_) { return false; }
  }
  function perturbBuffer(data, w, hgt, imgW, imgH, x, y, domain) {
    if (!(data instanceof Uint8ClampedArray) && !(data instanceof Uint8Array)) return;
    if (!(w > 0 && hgt > 0 && imgW > 0 && imgH > 0)) return;
    if (domain === 'canvas' && w < 24 && hgt < 24) return;
    if (w <= 4 && hgt <= 4) return;
    const total = w * hgt;
    const h = hash(salt + ':' + domain + ':' + w + ':' + hgt);
    const start = h % total;
    const step = (total > 1 && total % 997 !== 0) ? 997 : 1;
    const maxProbe = Math.min(total, 1024);
    // For 2D canvas, avoid perturbing uniform single-color solid rects used by anti-tampering probes.
    if (domain === 'canvas') {
      const seenColors = new Set();
      const sampleLimit = Math.min(total, 256);
      for (let s = 0; s < sampleLimit && seenColors.size < 4; s++) {
        const idx = (start + s * step) % total;
        const px = idx % w, py = Math.floor(idx / w);
        if (px < x || py < y || px >= x + imgW || py >= y + imgH) continue;
        const o = ((py - y) * imgW + (px - x)) * 4;
        if (o + 3 < data.length && data[o + 3] >= 16) {
          seenColors.add((data[o] << 16) | (data[o + 1] << 8) | data[o + 2]);
        }
      }
      if (seenColors.size < 3) return;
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
  function perturb(image, canvas, x, y) {
    if (!(image.data instanceof Uint8ClampedArray)) throw failure('This canvas pixel format is not covered by the privacy guard');
    if (!shouldPerturbCanvas(canvas)) return false;
    return !!perturbBuffer(image.data, width(canvas), height(canvas), image.width, image.height, x, y, 'canvas');
  }
  function cloneWithNoise(canvas) {
    const w = width(canvas), h = height(canvas);
    if (w * h > 4194304) throw failure('Canvas privacy export exceeds its memory budget');
    const image = apply(getImageData, canvases.get(canvas), [0, 0, w, h]);
    if (!perturb(image, canvas, 0, 0)) return canvas;
    const clone = createCanvas('canvas'); clone.width = w; clone.height = h;
    const context = apply(getContext, clone, ['2d']);
    if (!context) throw failure('Canvas privacy export unavailable');
    apply(putImageData, context, [image, 0, 0]);
    return clone;
  }

  if (policy.canvas) {
    try {
      if (!Canvas || !Context || !getImageData || !putImageData || !createCanvas || !widthGetter || !heightGetter) statuses.canvas = 'unsupported';
      else {
        const toDataURL = Canvas.prototype.toDataURL, toBlob = Canvas.prototype.toBlob;
        function guardedContext() { if (!arguments.length) return apply(getContext, this, arguments); width(this); const args = Array.prototype.slice.call(arguments); args[0] = domString(args[0]); const result = apply(getContext, this, args); if (result && args[0] === '2d') { canvases.set(this, result); photoCanvases?.track(result); } return result; }
        function guardedImageData() {
          const canvas = canvasOf(this);
          if (arguments.length < 4) return apply(getImageData, this, arguments);
          const args = Array.prototype.slice.call(arguments); for (let i = 0; i < 4; i++) args[i] = (+args[i]) | 0;
          const result = apply(getImageData, this, args), w = args[2], h = args[3];
          const x = args[0] + Math.min(0, w), y = args[1] + Math.min(0, h);
          if (!photoCanvases?.imageOnly(canvas)) perturb(result, canvas, x, y); return result;
        }
        function tracked(canvas) { return canvases.has(canvas); }
        function exportArguments(args, typeIndex) { const result = Array.prototype.slice.call(args); if (result.length > typeIndex && result[typeIndex] !== undefined) result[typeIndex] = domString(result[typeIndex]); return result; }
        function guardedURL() {
          if (!tracked(this)) return apply(toDataURL, this, arguments);
          const args = exportArguments(arguments, 0);
          const w = width(this), h = height(this);
          if (!w || !h || w * h > 4194304) return apply(toDataURL, this, args);
          if (photoCanvases?.imageOnly(this) || !shouldPerturbCanvas(this)) return apply(toDataURL, this, args);
          return apply(toDataURL, cloneWithNoise(this), args);
        }
        function guardedBlob(callback) {
          guardedBlobHits++;
          if (typeof callback !== 'function' || !tracked(this)) return apply(toBlob, this, arguments);
          const args = exportArguments(arguments, 1);
          const w = width(this), h = height(this);
          if (!w || !h || w * h > 4194304) return apply(toBlob, this, args);
          if (photoCanvases?.imageOnly(this) || !shouldPerturbCanvas(this)) return apply(toBlob, this, args);
          return apply(toBlob, cloneWithNoise(this), args);
        }
        const ok = replace(Canvas.prototype, 'getContext', guardedContext) && replace(Context.prototype, 'getImageData', guardedImageData) &&
          replace(Canvas.prototype, 'toDataURL', guardedURL) && replace(Canvas.prototype, 'toBlob', guardedBlob);
        if (ok) {
          photoCanvases = selectedPhotoCanvases();
          // Deterministic sub-pixel micro-perturbation on TextMetrics prototype getters (zero Proxy, passes native brand checks).
          try {
            const TMProto = g.TextMetrics && g.TextMetrics.prototype;
            if (TMProto) {
              const textNoise = (((hash(salt + ':measureText') % 7) - 3) || 1) * 0.00001;
              const wDesc = descriptor(TMProto, 'width');
              const rDesc = descriptor(TMProto, 'actualBoundingBoxRight');
              if (wDesc && typeof wDesc.get === 'function' && wDesc.configurable !== false) {
                const origW = wDesc.get;
                const wrappedW = makeNativeGetter('width', function () {
                  const val = apply(origW, this, []);
                  return typeof val === 'number' ? val + textNoise : val;
                });
                define(TMProto, 'width', {get: wrappedW, enumerable: wDesc.enumerable, configurable: true});
                installed.measureText = wrappedW;
              }
              if (rDesc && typeof rDesc.get === 'function' && rDesc.configurable !== false) {
                const origR = rDesc.get;
                const wrappedR = makeNativeGetter('actualBoundingBoxRight', function () {
                  const val = apply(origR, this, []);
                  return typeof val === 'number' ? val + textNoise : val;
                });
                define(TMProto, 'actualBoundingBoxRight', {get: wrappedR, enumerable: rDesc.enumerable, configurable: true});
              }
            }
          } catch (_) {}
        }
        installed.canvas = {
          guardedImageData: Context.prototype.getImageData,
          guardedURL: Canvas.prototype.toDataURL,
          guardedBlob: Canvas.prototype.toBlob,
          guardedContext: Canvas.prototype.getContext
        };
        statuses.canvas = ok ? 'installed' : 'failed';
      }
    } catch (_) { statuses.canvas = 'failed'; }

    // OffscreenCanvas 2D readback & convertToBlob protection
    try {
      const Off = g.OffscreenCanvas, OffCtx = g.OffscreenCanvasRenderingContext2D;
      if (Off && OffCtx && Off.prototype.getContext && OffCtx.prototype.getImageData && Off.prototype.convertToBlob) {
        const offGetCtx = Off.prototype.getContext, offGetImg = OffCtx.prototype.getImageData, offPutImg = OffCtx.prototype.putImageData;
        const offConvert = Off.prototype.convertToBlob;
        const offMap = new WeakMap();
        function guardedOffCtx() {
          const res = apply(offGetCtx, this, arguments);
          if (res && arguments[0] === '2d') offMap.set(this, res);
          return res;
        }
        function guardedOffImg() {
          const res = apply(offGetImg, this, arguments);
          if (res && res.data && arguments.length >= 4) {
            const c = this.canvas;
            perturbBuffer(res.data, c.width, c.height, res.width, res.height, (+arguments[0]) | 0, (+arguments[1]) | 0, 'offscreen');
          }
          return res;
        }
        function guardedOffBlob() {
          const ctx = offMap.get(this);
          if (!ctx || !this.width || !this.height || this.width * this.height > 4194304) return apply(offConvert, this, arguments);
          try {
            const img = apply(offGetImg, ctx, [0, 0, this.width, this.height]);
            perturbBuffer(img.data, this.width, this.height, img.width, img.height, 0, 0, 'offscreen');
            const clone = new Off(this.width, this.height);
            const c2 = apply(offGetCtx, clone, ['2d']);
            if (c2) { apply(offPutImg, c2, [img, 0, 0]); return apply(offConvert, clone, arguments); }
          } catch (_) {}
          return apply(offConvert, this, arguments);
        }
        const offOk = replace(Off.prototype, 'getContext', guardedOffCtx)
            && replace(OffCtx.prototype, 'getImageData', guardedOffImg)
            && replace(Off.prototype, 'convertToBlob', guardedOffBlob);
        installed.offscreenCanvas = {
          guardedOffCtx: Off.prototype.getContext,
          guardedOffImg: OffCtx.prototype.getImageData,
          guardedOffBlob: Off.prototype.convertToBlob
        };
        statuses.offscreenCanvas = offOk ? 'installed' : 'failed';
      } else statuses.offscreenCanvas = 'unsupported';
    } catch (_) { statuses.offscreenCanvas = 'failed'; }
  } else {
    statuses.canvas = 'not-requested';
    statuses.offscreenCanvas = 'not-requested';
  }

  // WebGL protection: realistic seed-bound ANGLE profile (or legacy hide) + deterministic readPixels micro-perturbation.
  const webglMode = policy.webglMode || (policy.webgl ? 'realistic' : 'off');
  if (webglMode !== 'off') {
    try {
      const realistic = webglMode === 'realistic' && !!policy.webglVendor && !!policy.webglRenderer;
      let count = 0; installed.webgl = [];
      for (const WebGL of [g.WebGLRenderingContext, g.WebGL2RenderingContext]) {
        if (!WebGL) continue;
        const p = WebGL.prototype, extension = p.getExtension, parameter = p.getParameter, supported = p.getSupportedExtensions, readPixels = p.readPixels;
        function guardedExtension(name) {
          const key = domString(name);
          if (!realistic && key.toLowerCase() === 'webgl_debug_renderer_info') {
            apply(extension, this, ['__privacy_receiver_check__']);
            return null;
          }
          return apply(extension, this, [key]);
        }
        function guardedParameter(name) {
          const key = (+name) >>> 0;
          const result = apply(parameter, this, [key]);
          if (key === 37445) return realistic ? policy.webglVendor : null;
          if (key === 37446) return realistic ? policy.webglRenderer : null;
          if (realistic && policy.desktop) {
            if ((key === 3379 || key === 34076 || key === 34024) && typeof result === 'number' && result < 16384) return 16384;
            if (key === 34930 && typeof result === 'number' && result < 16) return 16;
            if (key === 35661 && typeof result === 'number' && result < 32) return 32;
            if (key === 34921 && typeof result === 'number' && result < 16) return 16;
            if (key === 3386 && result && typeof result.length === 'number' && result.length >= 2 && (result[0] < 16384 || result[1] < 16384)) {
              return new Int32Array([16384, 16384]);
            }
          }
          return result;
        }
        function guardedExtensions() {
          const result = apply(supported, this, arguments);
          if (realistic) return result;
          return result && result.filter(name => name.toLowerCase() !== 'webgl_debug_renderer_info');
        }
        function guardedReadPixels(x, y, w, h, format, type, pixels) {
          const result = apply(readPixels, this, arguments);
          if (pixels instanceof Uint8Array && w > 0 && h > 0 && pixels.length >= 4) {
            perturbBuffer(pixels, w, h, w, h, 0, 0, 'webgl');
          }
          return result;
        }
        let ok = replace(p, 'getExtension', guardedExtension)
            && replace(p, 'getParameter', guardedParameter)
            && replace(p, 'getSupportedExtensions', guardedExtensions);
        if (ok && typeof readPixels === 'function') ok = replace(p, 'readPixels', guardedReadPixels);
        if (!ok) throw failure('WebGL guard unavailable');
        installed.webgl.push({
          p,
          guardedExtension: p.getExtension,
          guardedParameter: p.getParameter,
          guardedExtensions: p.getSupportedExtensions,
          guardedReadPixels: p.readPixels,
          realistic
        });
        count++;
      }
      statuses.webgl = count ? 'installed' : 'unsupported';
    } catch (_) { statuses.webgl = 'failed'; }
  } else statuses.webgl = 'not-requested';

  // Audio fingerprint protection: AudioBuffer.copyFromChannel + getChannelData + AnalyserNode.getFloatFrequencyData.
  const Audio = g.AudioBuffer, nativeCopy = Audio && Audio.prototype.copyFromChannel, nativeChannelData = Audio && Audio.prototype.getChannelData;
  const audioLength = Audio && descriptor(Audio.prototype, 'length');
  const typedName = descriptor(Object.getPrototypeOf(Float32Array.prototype), Symbol.toStringTag);
  if (policy.audio) {
    try {
      if (!nativeCopy || !nativeChannelData) statuses.audio = 'unsupported';
      else {
        const perturbedBuffers = new WeakSet();
        function audioDelta(total, sampleRate, selected) {
          const h = hash(salt + ':audio:' + total + ':' + sampleRate + ':' + selected);
          return {sample: total > 0 ? h % total : -1, delta: (h & 1) ? 0.0000001 : -0.0000001};
        }
        function guardedChannelData(channel) {
          const data = apply(nativeChannelData, this, arguments);
          if (data instanceof Float32Array && !perturbedBuffers.has(data)) {
            perturbedBuffers.add(data);
            const total = audioLength && audioLength.get ? apply(audioLength.get, this, []) : this.length;
            const info = audioDelta(total, this.sampleRate, (+channel) | 0);
            if (info.sample >= 0 && info.sample < data.length && Number.isFinite(data[info.sample])) {
              data[info.sample] += info.delta;
            }
          }
          return data;
        }
        function copiedAudio(destination, channel, start) {
          const total = audioLength && audioLength.get ? apply(audioLength.get, this, []) : this.length;
          if (arguments.length < 2 || !typedName || apply(typedName.get, destination, []) !== 'Float32Array') return apply(nativeCopy, this, arguments);
          const selected = (+channel) | 0, offset = start === undefined ? 0 : (+start) >>> 0;
          const result = apply(nativeCopy, this, [destination, selected, offset]);
          // If getChannelData already perturbed the underlying backing buffer, do not double-shift.
          let already = false;
          try { already = perturbedBuffers.has(apply(nativeChannelData, this, [selected])); } catch (_) {}
          if (!already) {
            const length = Math.min(destination.length, Math.max(0, total - offset));
            const info = audioDelta(total, this.sampleRate, selected);
            if (info.sample >= offset && info.sample < offset + length && Number.isFinite(destination[info.sample - offset])) {
              destination[info.sample - offset] += info.delta;
            }
          }
          return result;
        }
        let ok = replace(Audio.prototype, 'copyFromChannel', copiedAudio)
            && replace(Audio.prototype, 'getChannelData', guardedChannelData);
        const Analyser = g.AnalyserNode;
        if (ok && Analyser) {
          if (typeof Analyser.prototype.getFloatFrequencyData === 'function') {
            const origFreq = Analyser.prototype.getFloatFrequencyData;
            function guardedFreq(array) {
              const res = apply(origFreq, this, arguments);
              if (array instanceof Float32Array && array.length > 0) {
                const h = hash(salt + ':analyser:ff:' + array.length);
                const idx = h % array.length;
                if (Number.isFinite(array[idx])) array[idx] += (h & 1) ? 0.00001 : -0.00001;
              }
              return res;
            }
            replace(Analyser.prototype, 'getFloatFrequencyData', guardedFreq);
          }
          if (typeof Analyser.prototype.getFloatTimeDomainData === 'function') {
            const origTime = Analyser.prototype.getFloatTimeDomainData;
            function guardedTime(array) {
              const res = apply(origTime, this, arguments);
              if (array instanceof Float32Array && array.length > 0) {
                const h = hash(salt + ':analyser:ft:' + array.length);
                const idx = h % array.length;
                if (Number.isFinite(array[idx])) array[idx] += (h & 1) ? 0.000001 : -0.000001;
              }
              return res;
            }
            replace(Analyser.prototype, 'getFloatTimeDomainData', guardedTime);
          }
          if (typeof Analyser.prototype.getByteFrequencyData === 'function') {
            const origBFreq = Analyser.prototype.getByteFrequencyData;
            function guardedBFreq(array) {
              const res = apply(origBFreq, this, arguments);
              if (array instanceof Uint8Array && array.length > 0) {
                const h = hash(salt + ':analyser:bf:' + array.length);
                const idx = h % array.length;
                if (array[idx] > 0) array[idx] ^= 1;
              }
              return res;
            }
            replace(Analyser.prototype, 'getByteFrequencyData', guardedBFreq);
          }
          if (typeof Analyser.prototype.getByteTimeDomainData === 'function') {
            const origBTime = Analyser.prototype.getByteTimeDomainData;
            function guardedBTime(array) {
              const res = apply(origBTime, this, arguments);
              if (array instanceof Uint8Array && array.length > 0) {
                const h = hash(salt + ':analyser:bt:' + array.length);
                const idx = h % array.length;
                if (array[idx] > 0) array[idx] ^= 1;
              }
              return res;
            }
            replace(Analyser.prototype, 'getByteTimeDomainData', guardedBTime);
          }
        }
        installed.audio = {
          copiedAudio: Audio.prototype.copyFromChannel,
          guardedChannelData: Audio.prototype.getChannelData
        };
        statuses.audio = ok ? 'installed' : 'failed';
      }
    } catch (_) { statuses.audio = 'failed'; }
  } else statuses.audio = 'not-requested';

  // ClientRects deterministic subpixel noise across Element & Range (defeats DOMRect & font-layout fingerprinting).
  if (policy.clientRects) {
    try {
      const rectNoiseX = (((hash(salt + ':rect:x') % 7) - 3) || 1) * 0.00001;
      const rectNoiseY = (((hash(salt + ':rect:y') % 7) - 3) || -1) * 0.00001;
      const DOMRectCtor = g.DOMRect;
      function shiftRect(r) {
        if (!r || typeof r.x !== 'number') return r;
        // Preserve collapsed/hidden 0x0 rects so React/Radix/FloatingUI visibility checks stay exact.
        if (r.width === 0 && r.height === 0) return r;
        if (typeof DOMRectCtor === 'function') {
          try { return new DOMRectCtor(r.x + rectNoiseX, r.y + rectNoiseY, r.width + rectNoiseX, r.height + rectNoiseY); } catch (_) {}
        }
        return r;
      }
      const shiftedLists = new WeakMap();
      const sharedRectItem = maskNative(function item(idx) {
        const arr = shiftedLists.get(this);
        return arr ? (arr[idx >>> 0] || null) : null;
      }, 'item', 1);
      const sharedRectIter = function () {
        const arr = shiftedLists.get(this);
        return (arr || [])[Symbol.iterator]();
      };
      const rectListHandler = {
        get(target, prop, receiver) {
          const shifted = shiftedLists.get(receiver);
          if (shifted) {
            if (prop === 'length') return shifted.length;
            if (prop === 'item') return sharedRectItem;
            if (prop === Symbol.iterator) return sharedRectIter;
            if (typeof prop === 'string' && prop.length > 0 && prop.charCodeAt(0) >= 48 && prop.charCodeAt(0) <= 57 && /^\d+$/.test(prop)) {
              return shifted[Number(prop)];
            }
          }
          const v = Reflect.get(target, prop, target);
          return typeof v === 'function' ? v.bind(target) : v;
        }
      };
      function shiftRectList(list) {
        if (!list || typeof list.length !== 'number' || list.length === 0) return list;
        const shifted = new Array(list.length);
        for (let i = 0; i < list.length; i++) shifted[i] = shiftRect(list[i]);
        try {
          const proxy = new Proxy(list, rectListHandler);
          shiftedLists.set(proxy, shifted);
          return proxy;
        } catch (_) { return list; }
      }
      const Elem = g.Element, RangeCtor = g.Range;
      if (Elem && typeof Elem.prototype.getBoundingClientRect === 'function') {
        const origRect = Elem.prototype.getBoundingClientRect;
        function guardedBoundingRect() {
          return shiftRect(apply(origRect, this, arguments));
        }
        const ok = replace(Elem.prototype, 'getBoundingClientRect', guardedBoundingRect);
        if (ok && typeof Elem.prototype.getClientRects === 'function') {
          const origRects = Elem.prototype.getClientRects;
          function guardedClientRects() { return shiftRectList(apply(origRects, this, arguments)); }
          replace(Elem.prototype, 'getClientRects', guardedClientRects);
        }
        let rangeOk = false;
        if (ok && RangeCtor && RangeCtor.prototype) {
          let r1 = false, r2 = false;
          if (typeof RangeCtor.prototype.getBoundingClientRect === 'function') {
            const origRangeRect = RangeCtor.prototype.getBoundingClientRect;
            function guardedRangeBoundingRect() { return shiftRect(apply(origRangeRect, this, arguments)); }
            r1 = replace(RangeCtor.prototype, 'getBoundingClientRect', guardedRangeBoundingRect);
          }
          if (typeof RangeCtor.prototype.getClientRects === 'function') {
            const origRangeRects = RangeCtor.prototype.getClientRects;
            function guardedRangeClientRects() { return shiftRectList(apply(origRangeRects, this, arguments)); }
            r2 = replace(RangeCtor.prototype, 'getClientRects', guardedRangeClientRects);
          }
          rangeOk = r1 && r2;
        }
        installed.clientRects = {guardedBoundingRect: Elem.prototype.getBoundingClientRect, rangeOk};
        statuses.clientRects = ok ? 'installed' : 'failed';
      } else statuses.clientRects = 'unsupported';
    } catch (_) { statuses.clientRects = 'failed'; }
  } else statuses.clientRects = 'not-requested';

  // Helper to cleanly override prototype getters with non-constructible native-code toString stealth.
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

  // Coherent navigator.deviceMemory matching the environment's selected device profile.
  if (typeof policy.deviceMemory === 'number' && policy.deviceMemory > 0 && g.Navigator && g.Navigator.prototype) {
    const memVal = policy.deviceMemory;
    overrideGetter(g.Navigator.prototype, 'deviceMemory', function () { return memVal; });
  }
  if (g.Navigator && g.Navigator.prototype) {
    if (policy.doNotTrackMode === 'on') {
      overrideGetter(g.Navigator.prototype, 'doNotTrack', function getDoNotTrack() { return '1'; });
    } else if (policy.doNotTrackMode === 'off') {
      overrideGetter(g.Navigator.prototype, 'doNotTrack', function getDoNotTrack() { return null; });
    }
  }

  // Desktop mode suppresses Android hardware touch digitizer leakage (maxTouchPoints=0, ontouchstart) and restores Chrome PDF plugins.
  if (policy.desktop && g.Navigator && g.Navigator.prototype) {
    overrideGetter(g.Navigator.prototype, 'maxTouchPoints', function () { return 0; });
    installDesktopPlugins(g);
    suppressDesktopTouchHandlers(g);
  }

  // Ensure navigator.webdriver is strictly false and navigator.platform matches the active desktop/mobile profile.
  if (g.Navigator && g.Navigator.prototype) {
    overrideGetter(g.Navigator.prototype, 'webdriver', function getWebdriver() { return false; });
    if (policy.jsPlatform) {
      const jp = String(policy.jsPlatform);
      overrideGetter(g.Navigator.prototype, 'platform', function getPlatform() { return jp; });
    }
  }

  // Reusable constant native getters for MediaQueryList.matches overrides (zero per-call allocation).
  const forcedMatchTrueGetter = makeNativeGetter('matches', function () { return true; });
  const forcedMatchFalseGetter = makeNativeGetter('matches', function () { return false; });

  // Coherent desktop screen geometry, landscape orientation, outer window dimensions, and pointer/hover media queries.
  if (policy.desktop) {
    const sw = typeof policy.screenWidth === 'number' && policy.screenWidth >= 1024 ? policy.screenWidth : 1920;
    const sh = typeof policy.screenHeight === 'number' && policy.screenHeight >= 600 ? policy.screenHeight : 1080;
    const availH = Math.max(480, sh - 40);
    if (g.Screen && g.Screen.prototype) {
      overrideGetter(g.Screen.prototype, 'width', function getWidth() { return sw; });
      overrideGetter(g.Screen.prototype, 'height', function getHeight() { return sh; });
      overrideGetter(g.Screen.prototype, 'availWidth', function getAvailWidth() { return sw; });
      overrideGetter(g.Screen.prototype, 'availHeight', function getAvailHeight() { return availH; });
      overrideGetter(g.Screen.prototype, 'availLeft', function getAvailLeft() { return 0; });
      overrideGetter(g.Screen.prototype, 'availTop', function getAvailTop() { return 0; });
      overrideGetter(g.Screen.prototype, 'colorDepth', function getColorDepth() { return 24; });
      overrideGetter(g.Screen.prototype, 'pixelDepth', function getPixelDepth() { return 24; });
    }
    if (g.ScreenOrientation && g.ScreenOrientation.prototype) {
      overrideGetter(g.ScreenOrientation.prototype, 'type', function getType() { return 'landscape-primary'; });
      overrideGetter(g.ScreenOrientation.prototype, 'angle', function getAngle() { return 0; });
    }
    try {
      const dprVal = typeof policy.dpr === 'number' && policy.dpr > 0 ? policy.dpr : 1;
      overrideGetter(g, 'devicePixelRatio', function getDevicePixelRatio() { return dprVal; });
      const origInnerW = descriptor(g, 'innerWidth')?.get;
      const origInnerH = descriptor(g, 'innerHeight')?.get;
      overrideGetter(g, 'outerWidth', function getOuterWidth() {
        const iw = origInnerW ? apply(origInnerW, g, []) : 1280;
        return Math.min(sw, Math.max(iw || 1280, (iw || 1280) + 16));
      });
      overrideGetter(g, 'outerHeight', function getOuterHeight() {
        const ih = origInnerH ? apply(origInnerH, g, []) : 800;
        return Math.min(availH, Math.max(ih || 800, (ih || 800) + 88));
      });
    } catch (_) {}

    // Intercept exact pointer/hover CSS media queries so desktop profiles report fine mouse + hover instead of Android coarse touch.
    if (typeof g.matchMedia === 'function') {
      try {
        const origMatchMedia = g.matchMedia;
        const desktopQueryOverrides = {
          '(pointer:fine)': true,
          '(any-pointer:fine)': true,
          '(pointer:coarse)': false,
          '(any-pointer:coarse)': false,
          '(pointer:none)': false,
          '(any-pointer:none)': false,
          '(hover:hover)': true,
          '(any-hover:hover)': true,
          '(hover:none)': false,
          '(any-hover:none)': false
        };
        function guardedMatchMedia(query) {
          const mql = apply(origMatchMedia, this, arguments);
          if (!mql || typeof query !== 'string') return mql;
          const norm = query.toLowerCase().replace(/\s+/g, '');
          if (Object.prototype.hasOwnProperty.call(desktopQueryOverrides, norm)) {
            const forced = desktopQueryOverrides[norm];
            try {
              define(mql, 'matches', {get: forced ? forcedMatchTrueGetter : forcedMatchFalseGetter, enumerable: true, configurable: true});
            } catch (_) {}
          }
          return mql;
        }
        replace(g, 'matchMedia', guardedMatchMedia);
      } catch (_) {}
    }

    // Coherent desktop AC-power BatteryManager (prevents mobile battery level & discharging state leakage).
    if (g.Navigator && g.Navigator.prototype && typeof g.Navigator.prototype.getBattery === 'function') {
      try {
        const fakeBattery = Object.freeze({
          charging: true,
          chargingTime: 0,
          dischargingTime: Infinity,
          level: 1.0,
          onchargingchange: null,
          onchargingtimechange: null,
          ondischargingtimechange: null,
          onlevelchange: null,
          addEventListener: makeNativeMethod('addEventListener', 2, function () {}),
          removeEventListener: makeNativeMethod('removeEventListener', 2, function () {}),
          dispatchEvent: makeNativeMethod('dispatchEvent', 1, function () { return false; })
        });
        function guardedGetBattery() { return Promise.resolve(fakeBattery); }
        replace(g.Navigator.prototype, 'getBattery', guardedGetBattery);
      } catch (_) {}
    }

    // Coherent desktop broadband NetworkInformation (hides Android cellular/metered connection hints).
    if (g.NetworkInformation && g.NetworkInformation.prototype) {
      overrideGetter(g.NetworkInformation.prototype, 'effectiveType', function getEffectiveType() { return '4g'; });
      overrideGetter(g.NetworkInformation.prototype, 'rtt', function getRtt() { return 50; });
      overrideGetter(g.NetworkInformation.prototype, 'downlink', function getDownlink() { return 10; });
      overrideGetter(g.NetworkInformation.prototype, 'saveData', function getSaveData() { return false; });
      if (descriptor(g.NetworkInformation.prototype, 'type')) {
        overrideGetter(g.NetworkInformation.prototype, 'type', function getType() { return 'ethernet'; });
      }
    }

    // Prevent Android Chinese/system TTS voice list from contradicting desktop OS & configured locale.
    if (g.SpeechSynthesis && g.SpeechSynthesis.prototype && typeof g.SpeechSynthesis.prototype.getVoices === 'function') {
      try {
        const origVoices = g.SpeechSynthesis.prototype.getVoices;
        const targetLangBase = String(policy.locale || '').toLowerCase().split('-')[0];
        function guardedGetVoices() {
          const list = apply(origVoices, this, arguments);
          if (!Array.isArray(list) || !targetLangBase) return [];
          return list.filter(v => v && typeof v.lang === 'string' && v.lang.toLowerCase().startsWith(targetLangBase)).slice(0, 4);
        }
        replace(g.SpeechSynthesis.prototype, 'getVoices', guardedGetVoices);
      } catch (_) {}
    }
  }

  // Pre-permission MediaDevices.enumerateDevices normalization (prevents Android multi-camera count leakage while keeping granted calls working).
  if (g.MediaDevices && g.MediaDevices.prototype && typeof g.MediaDevices.prototype.enumerateDevices === 'function') {
    try {
      const origEnum = g.MediaDevices.prototype.enumerateDevices;
      function guardedEnumerateDevices() {
        return apply(origEnum, this, arguments).then(list => {
          if (!Array.isArray(list)) return list;
          // If the user explicitly granted media permissions on this origin (any label present), do not break real devices.
          if (list.some(d => d && d.label && d.label.length > 0)) return list;
          const stub = kind => Object.freeze({
            deviceId: '',
            kind: kind,
            label: '',
            groupId: '',
            toJSON: makeNativeMethod('toJSON', 0, function () { return {deviceId: '', kind: kind, label: '', groupId: ''}; })
          });
          return policy.desktop
            ? [stub('audioinput'), stub('videoinput'), stub('audiooutput')]
            : [stub('audioinput'), stub('videoinput'), stub('audiooutput')];
        });
      }
      replace(g.MediaDevices.prototype, 'enumerateDevices', guardedEnumerateDevices);
    } catch (_) {}
  }

  // WebGPU (navigator.gpu) coherent GPUAdapter.info spoofing so real Android Adreno/Mali/SwiftShader adapter is never leaked.
  if (webglMode !== 'off' && g.GPU && g.GPU.prototype && typeof g.GPU.prototype.requestAdapter === 'function') {
    try {
      const origRequestAdapter = g.GPU.prototype.requestAdapter;
      const gpuVendor = webglMode === 'realistic' ? String(policy.webgpuVendor || 'intel') : '';
      const gpuArch = webglMode === 'realistic' ? String(policy.webgpuArchitecture || 'gen-12lp') : '';
      const gpuDesc = webglMode === 'realistic' ? String(policy.webgpuDescription || policy.webglRenderer || '') : '';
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
                return maskNative(function requestAdapterInfo() { return Promise.resolve(fakeInfo); }, 'requestAdapterInfo', 0);
              }
              const val = Reflect.get(target, prop, target);
              return typeof val === 'function' ? val.bind(target) : val;
            }
          });
        } catch (_) { return adapter; }
      }
      function guardedRequestAdapter() {
        return apply(origRequestAdapter, this, arguments).then(adapter => wrapAdapter(adapter));
      }
      replace(g.GPU.prototype, 'requestAdapter', guardedRequestAdapter);
    } catch (_) {}
  }

  // Defer WebGPU / Battery probing until manual self-test (startLiveProbes) to keep page loads zero-overhead.
  function runDeferredHardwareProbes() {
    let asyncStarted = false;
    try {
      const uad = g.navigator && g.navigator.userAgentData;
      if (!cachedUaChHigh && uad && typeof uad.getHighEntropyValues === 'function') {
        asyncStarted = true;
        uad.getHighEntropyValues(['model', 'platformVersion', 'architecture', 'bitness', 'uaFullVersion'])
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
  const subRealmsPatched = new WeakSet();
  function patchSubRealm(win) {
    if (!win || win === g || typeof win !== 'object') return;
    try {
      if (subRealmsPatched.has(win) || win[marker]) return;
      subRealmsPatched.add(win);
      define(win, marker, {value: true, configurable: false, enumerable: false});
    } catch (_) { return; }

    try {
      // Mask child Function.prototype.toString using shared nativeNames WeakMap (non-constructible ES6 concise method).
      if (win.Function && win.Function.prototype) {
        const cOrigTs = win.Function.prototype.toString;
        const cDesc = descriptor(win.Function.prototype, 'toString');
        if (cDesc && cDesc.configurable !== false) {
          const cStealthToString = ({
            toString() {
              if (typeof this === 'function' && nativeNames.has(this)) {
                return 'function ' + nativeNames.get(this) + '() { [native code] }';
              }
              return apply(cOrigTs, this, arguments);
            }
          }).toString;
          maskNative(cStealthToString, 'toString', 0);
          define(win.Function.prototype, 'toString', Object.assign({}, cDesc, {value: cStealthToString}));
        }
      }

      // Navigator overrides in child realm
      const cNavProto = win.Navigator && win.Navigator.prototype;
      if (cNavProto) {
        overrideGetter(cNavProto, 'webdriver', function () { return false; });
        if (policy.jsPlatform) {
          const jp = String(policy.jsPlatform);
          overrideGetter(cNavProto, 'platform', function () { return jp; });
        }
        if (typeof policy.deviceMemory === 'number' && policy.deviceMemory > 0) {
          const dm = policy.deviceMemory;
          overrideGetter(cNavProto, 'deviceMemory', function () { return dm; });
        }
        if (policy.doNotTrackMode === 'on') {
          overrideGetter(cNavProto, 'doNotTrack', function () { return '1'; });
        } else if (policy.doNotTrackMode === 'off') {
          overrideGetter(cNavProto, 'doNotTrack', function () { return null; });
        }
        if (policy.desktop) {
          overrideGetter(cNavProto, 'maxTouchPoints', function () { return 0; });
          installDesktopPlugins(win);
          suppressDesktopTouchHandlers(win);
          if (typeof cNavProto.getBattery === 'function') {
            const cFakeBattery = Object.freeze({
              charging: true, chargingTime: 0, dischargingTime: Infinity, level: 1.0,
              onchargingchange: null, onchargingtimechange: null, ondischargingtimechange: null, onlevelchange: null,
              addEventListener: makeNativeMethod('addEventListener', 2, function () {}),
              removeEventListener: makeNativeMethod('removeEventListener', 2, function () {}),
              dispatchEvent: makeNativeMethod('dispatchEvent', 1, function () { return false; })
            });
            replace(cNavProto, 'getBattery', function getBattery() { return win.Promise ? win.Promise.resolve(cFakeBattery) : Promise.resolve(cFakeBattery); });
          }
        }
      }

      // Desktop Screen, Orientation, outerWidth/Height, NetworkInformation, and matchMedia in child realm
      if (policy.desktop) {
        const sw = typeof policy.screenWidth === 'number' && policy.screenWidth >= 1024 ? policy.screenWidth : 1920;
        const sh = typeof policy.screenHeight === 'number' && policy.screenHeight >= 600 ? policy.screenHeight : 1080;
        const availH = Math.max(480, sh - 40);
        if (win.Screen && win.Screen.prototype) {
          overrideGetter(win.Screen.prototype, 'width', function getWidth() { return sw; });
          overrideGetter(win.Screen.prototype, 'height', function getHeight() { return sh; });
          overrideGetter(win.Screen.prototype, 'availWidth', function getAvailWidth() { return sw; });
          overrideGetter(win.Screen.prototype, 'availHeight', function getAvailHeight() { return availH; });
          overrideGetter(win.Screen.prototype, 'availLeft', function getAvailLeft() { return 0; });
          overrideGetter(win.Screen.prototype, 'availTop', function getAvailTop() { return 0; });
          overrideGetter(win.Screen.prototype, 'colorDepth', function getColorDepth() { return 24; });
          overrideGetter(win.Screen.prototype, 'pixelDepth', function getPixelDepth() { return 24; });
        }
        if (win.ScreenOrientation && win.ScreenOrientation.prototype) {
          overrideGetter(win.ScreenOrientation.prototype, 'type', function getType() { return 'landscape-primary'; });
          overrideGetter(win.ScreenOrientation.prototype, 'angle', function getAngle() { return 0; });
        }
        try {
          const dprVal = typeof policy.dpr === 'number' && policy.dpr > 0 ? policy.dpr : 1;
          overrideGetter(win, 'devicePixelRatio', function getDevicePixelRatio() { return dprVal; });
        } catch (_) {}
        if (typeof win.matchMedia === 'function') {
          const cOrigMM = win.matchMedia;
          const overrides = {
            '(pointer:fine)': true, '(any-pointer:fine)': true,
            '(pointer:coarse)': false, '(any-pointer:coarse)': false,
            '(pointer:none)': false, '(any-pointer:none)': false,
            '(hover:hover)': true, '(any-hover:hover)': true,
            '(hover:none)': false, '(any-hover:none)': false
          };
          replace(win, 'matchMedia', function matchMedia(query) {
            const mql = apply(cOrigMM, this, arguments);
            if (!mql || typeof query !== 'string') return mql;
            const norm = query.toLowerCase().replace(/\s+/g, '');
            if (Object.prototype.hasOwnProperty.call(overrides, norm)) {
              const forced = overrides[norm];
              try {
                define(mql, 'matches', {get: forced ? forcedMatchTrueGetter : forcedMatchFalseGetter, enumerable: true, configurable: true});
              } catch (_) {}
            }
            return mql;
          });
        }
        if (win.NetworkInformation && win.NetworkInformation.prototype) {
          overrideGetter(win.NetworkInformation.prototype, 'effectiveType', function getEffectiveType() { return '4g'; });
          overrideGetter(win.NetworkInformation.prototype, 'rtt', function getRtt() { return 50; });
          overrideGetter(win.NetworkInformation.prototype, 'downlink', function getDownlink() { return 10; });
          overrideGetter(win.NetworkInformation.prototype, 'saveData', function getSaveData() { return false; });
        }
      }

      // WebGL + WebGL2 realistic profile & desktop capability caps in child realm
      if (webglMode !== 'off') {
        const realistic = webglMode === 'realistic' && !!policy.webglVendor && !!policy.webglRenderer;
        for (const CWebGL of [win.WebGLRenderingContext, win.WebGL2RenderingContext]) {
          if (!CWebGL || !CWebGL.prototype) continue;
          const cp = CWebGL.prototype, cExt = cp.getExtension, cParam = cp.getParameter, cSupp = cp.getSupportedExtensions, cRead = cp.readPixels;
          if (typeof cExt === 'function') {
            replace(cp, 'getExtension', function getExtension(name) {
              const key = domString(name);
              if (!realistic && key.toLowerCase() === 'webgl_debug_renderer_info') return null;
              return apply(cExt, this, [key]);
            });
          }
          if (typeof cParam === 'function') {
            replace(cp, 'getParameter', function getParameter(name) {
              const key = (+name) >>> 0;
              const res = apply(cParam, this, [key]);
              if (key === 37445) return realistic ? policy.webglVendor : null;
              if (key === 37446) return realistic ? policy.webglRenderer : null;
              if (realistic && policy.desktop) {
                if ((key === 3379 || key === 34076 || key === 34024) && typeof res === 'number' && res < 16384) return 16384;
                if (key === 34930 && typeof res === 'number' && res < 16) return 16;
                if (key === 35661 && typeof res === 'number' && res < 32) return 32;
                if (key === 34921 && typeof res === 'number' && res < 16) return 16;
                if (key === 3386 && res && typeof res.length === 'number' && res.length >= 2 && (res[0] < 16384 || res[1] < 16384)) {
                  return new win.Int32Array([16384, 16384]);
                }
              }
              return res;
            });
          }
          if (!realistic && typeof cSupp === 'function') {
            replace(cp, 'getSupportedExtensions', function getSupportedExtensions() {
              const res = apply(cSupp, this, arguments);
              return res && res.filter(n => n.toLowerCase() !== 'webgl_debug_renderer_info');
            });
          }
          if (typeof cRead === 'function') {
            replace(cp, 'readPixels', function readPixels(x, y, w, h, format, type, pixels) {
              const res = apply(cRead, this, arguments);
              if (pixels && (pixels instanceof Uint8Array || pixels instanceof win.Uint8Array) && w > 0 && h > 0 && pixels.length >= 4) {
                perturbBuffer(pixels, w, h, w, h, 0, 0, 'webgl');
              }
              return res;
            });
          }
        }
      }

      // Canvas 2D getImageData, toDataURL, toBlob & TextMetrics in child realm (keeps cross-realm iframe.toDataURL.call(mainCanvas) 100% consistent)
      if (policy.canvas && win.CanvasRenderingContext2D && win.CanvasRenderingContext2D.prototype) {
        const cCtx = win.CanvasRenderingContext2D.prototype;
        if (typeof cCtx.getImageData === 'function') {
          const cGetImg = cCtx.getImageData;
          replace(cCtx, 'getImageData', function getImageData() {
            const res = apply(cGetImg, this, arguments);
            if (res && res.data && arguments.length >= 4) {
              const c = this.canvas;
              if (c && (!canvases.has(c) || shouldPerturbCanvas(c))) {
                perturbBuffer(res.data, c.width, c.height, res.width, res.height, (+arguments[0]) | 0, (+arguments[1]) | 0, 'canvas');
              }
            }
            return res;
          });
        }
        const cCanvasProto = win.HTMLCanvasElement && win.HTMLCanvasElement.prototype;
        if (cCanvasProto) {
          if (typeof cCanvasProto.toDataURL === 'function') {
            const cToUrl = cCanvasProto.toDataURL;
            replace(cCanvasProto, 'toDataURL', function toDataURL() {
              if (canvases.has(this) && !photoCanvases?.imageOnly(this) && shouldPerturbCanvas(this)) {
                try { return apply(cToUrl, cloneWithNoise(this), arguments); } catch (_) {}
              }
              return apply(cToUrl, this, arguments);
            });
          }
          if (typeof cCanvasProto.toBlob === 'function') {
            const cToBlob = cCanvasProto.toBlob;
            replace(cCanvasProto, 'toBlob', function toBlob(cb) {
              if (typeof cb === 'function' && canvases.has(this) && !photoCanvases?.imageOnly(this) && shouldPerturbCanvas(this)) {
                try { return apply(cToBlob, cloneWithNoise(this), arguments); } catch (_) {}
              }
              return apply(cToBlob, this, arguments);
            });
          }
        }
        const cTMProto = win.TextMetrics && win.TextMetrics.prototype;
        if (cTMProto) {
          const textNoise = (((hash(salt + ':measureText') % 7) - 3) || 1) * 0.00001;
          const cwDesc = descriptor(cTMProto, 'width');
          const crDesc = descriptor(cTMProto, 'actualBoundingBoxRight');
          if (cwDesc && typeof cwDesc.get === 'function' && cwDesc.configurable !== false) {
            const cOrigW = cwDesc.get;
            define(cTMProto, 'width', {
              get: makeNativeGetter('width', function () { const v = apply(cOrigW, this, []); return typeof v === 'number' ? v + textNoise : v; }),
              enumerable: cwDesc.enumerable, configurable: true
            });
          }
          if (crDesc && typeof crDesc.get === 'function' && crDesc.configurable !== false) {
            const cOrigR = crDesc.get;
            define(cTMProto, 'actualBoundingBoxRight', {
              get: makeNativeGetter('actualBoundingBoxRight', function () { const v = apply(cOrigR, this, []); return typeof v === 'number' ? v + textNoise : v; }),
              enumerable: crDesc.enumerable, configurable: true
            });
          }
        }
      }

      // WebRTC block in child realm
      if (webrtcMode === 'block') {
        for (const name of ['RTCPeerConnection', 'webkitRTCPeerConnection']) {
          if (typeof win[name] !== 'function') continue;
          const d = descriptor(win, name);
          function cBlockedRtc() { throw new win.DOMException('Window WebRTC is disabled by this environment', 'NotAllowedError'); }
          maskNative(cBlockedRtc, name, 0);
          define(win, name, Object.assign({}, d, {value: cBlockedRtc}));
        }
      }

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
          const cw = apply(origCw, this, []);
          if (cw) patchSubRealm(cw);
          return cw;
        });
        define(IFrame.prototype, 'contentWindow', {get: wrappedCw, enumerable: cwDesc.enumerable, configurable: true});
      }
      if (cdDesc && typeof cdDesc.get === 'function' && cdDesc.configurable !== false) {
        const origCd = cdDesc.get;
        const wrappedCd = makeNativeGetter('contentDocument', function () {
          const cd = apply(origCd, this, []);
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
      seed: String(policy.seed || ''),
      origin: origin,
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
    function workerBootstrap(cfg) {
      'use strict';
      const w = globalThis;
      const m = Symbol.for('local.pocketchat.workerFingerprint.v1');
      if (w[m]) return;
      const app = Reflect.apply, def = Object.defineProperty, desc = Object.getOwnPropertyDescriptor;
      const nMap = new WeakMap();
      const origTs = Function.prototype.toString;
      function mn(fn, name, len) {
        try { def(fn, 'name', {value: name, configurable: true}); } catch (_) {}
        if (typeof len === 'number') { try { def(fn, 'length', {value: len, configurable: true}); } catch (_) {} }
        nMap.set(fn, name);
        return fn;
      }
      function wMethod(name, len, impl) {
        const fn = ({ [name]() { return app(impl, this, arguments); } })[name];
        return mn(fn, name, len);
      }
      function wGetter(prop, impl) {
        const gn = 'get ' + prop;
        const fn = ({ [gn]() { return app(impl, this, arguments); } })[gn];
        return mn(fn, gn, 0);
      }
      try {
        const wStealthTs = ({
          toString() {
            if (typeof this === 'function' && nMap.has(this)) return 'function ' + nMap.get(this) + '() { [native code] }';
            return app(origTs, this, arguments);
          }
        }).toString;
        mn(wStealthTs, 'toString', 0);
        const td = desc(Function.prototype, 'toString');
        if (td && td.configurable !== false) def(Function.prototype, 'toString', Object.assign({}, td, {value: wStealthTs}));
      } catch (_) {}
      function rep(target, name, fn) {
        const d = desc(target, name);
        if (!d || typeof d.value !== 'function') return false;
        const wrapped = wMethod(d.value.name || name, d.value.length, fn);
        def(target, name, Object.assign({}, d, {value: wrapped}));
        return target[name] === wrapped;
      }
      function og(proto, prop, impl) {
        if (!proto) return false;
        try {
          const d = desc(proto, prop);
          if (d && d.configurable === false) return false;
          def(proto, prop, {get: wGetter(prop, impl), enumerable: d ? d.enumerable : true, configurable: true});
          return true;
        } catch (_) { return false; }
      }
      function wHash(text) { let h = 2166136261; for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619); return h >>> 0; }
      const wSalt = wHash(cfg.seed + '|' + cfg.origin);
      function wPerturb(bytes, fullW, fullH, w0, h0, ox, oy, tag) {
        if (!(fullW > 0 && fullH > 0 && w0 > 0 && h0 > 0) || (fullW <= 4 && fullH <= 4)) return;
        const total = fullW * fullH;
        const h = wHash(wSalt + ':' + tag + ':' + fullW + ':' + fullH);
        const start = h % total;
        const step = (total > 1 && total % 997 !== 0) ? 997 : 1;
        const maxProbe = Math.min(total, 1024);
        for (let k = 0; k < maxProbe; k++) {
          const index = (start + k * step) % total;
          const px = index % fullW, py = Math.floor(index / fullW);
          if (px < ox || px >= ox + w0 || py < oy || py >= oy + h0) continue;
          const pos = ((py - oy) * w0 + (px - ox)) * 4;
          if (pos + 3 < bytes.length && bytes[pos + 3] >= 16) {
            bytes[pos + (h % 3)] ^= 1;
            return;
          }
        }
      }
      const navProto = (w.WorkerNavigator && w.WorkerNavigator.prototype) || (w.navigator && Object.getPrototypeOf(w.navigator));
      if (navProto) {
        og(navProto, 'webdriver', function getWebdriver() { return false; });
        if (cfg.jsPlatform) og(navProto, 'platform', function getPlatform() { return cfg.jsPlatform; });
        if (cfg.userAgent) og(navProto, 'userAgent', function getUserAgent() { return cfg.userAgent; });
        if (cfg.hardwareConcurrency > 0) og(navProto, 'hardwareConcurrency', function getHardwareConcurrency() { return cfg.hardwareConcurrency; });
        if (cfg.deviceMemory > 0) og(navProto, 'deviceMemory', function getDeviceMemory() { return cfg.deviceMemory; });
        if (cfg.locale) og(navProto, 'language', function getLanguage() { return cfg.locale; });
        if (cfg.languages && cfg.languages.length > 0) {
          const frozenLangs = Object.freeze(cfg.languages.slice());
          og(navProto, 'languages', function getLanguages() { return frozenLangs; });
        }
        try {
          const uadProto = w.NavigatorUAData && w.NavigatorUAData.prototype;
          if (uadProto && cfg.osPlatform) {
            const major = (cfg.chromiumVersion || '158').split('.')[0];
            const brands = Object.freeze([
              Object.freeze({brand: 'Chromium', version: major}),
              Object.freeze({brand: 'Not;A=Brand', version: '24'}),
              Object.freeze({brand: 'Google Chrome', version: major})
            ]);
            const fullBrands = Object.freeze([
              Object.freeze({brand: 'Chromium', version: cfg.chromiumVersion || (major + '.0.0.0')}),
              Object.freeze({brand: 'Not;A=Brand', version: '24.0.0.0'}),
              Object.freeze({brand: 'Google Chrome', version: cfg.chromiumVersion || (major + '.0.0.0')})
            ]);
            og(uadProto, 'platform', function getPlatform() { return cfg.osPlatform; });
            og(uadProto, 'mobile', function getMobile() { return !cfg.desktop; });
            og(uadProto, 'brands', function getBrands() { return brands; });
            if (typeof uadProto.getHighEntropyValues === 'function') {
              rep(uadProto, 'getHighEntropyValues', function getHighEntropyValues(hints) {
                const out = {brands: brands, mobile: !cfg.desktop, platform: cfg.osPlatform};
                const list = Array.isArray(hints) ? hints : [];
                for (let i = 0; i < list.length; i++) {
                  const k = String(list[i]);
                  if (k === 'architecture') out.architecture = cfg.architecture || (cfg.desktop ? 'x86' : 'arm');
                  else if (k === 'bitness') out.bitness = cfg.bitness || '64';
                  else if (k === 'model') out.model = cfg.deviceModel || '';
                  else if (k === 'platformVersion') out.platformVersion = cfg.osPlatformVersion || '';
                  else if (k === 'uaFullVersion') out.uaFullVersion = cfg.chromiumVersion || '';
                  else if (k === 'fullVersionList') out.fullVersionList = fullBrands;
                  else if (k === 'wow64') out.wow64 = false;
                  else if (k === 'formFactors') out.formFactors = [cfg.desktop ? 'Desktop' : 'Mobile'];
                }
                return Promise.resolve(out);
              });
            }
          }
        } catch (_) {}
      }
      if (cfg.desktop && w.NetworkInformation && w.NetworkInformation.prototype) {
        og(w.NetworkInformation.prototype, 'effectiveType', function getEffectiveType() { return '4g'; });
        og(w.NetworkInformation.prototype, 'rtt', function getRtt() { return 50; });
        og(w.NetworkInformation.prototype, 'downlink', function getDownlink() { return 10; });
        og(w.NetworkInformation.prototype, 'saveData', function getSaveData() { return false; });
      }
      if (cfg.canvas && w.OffscreenCanvas && w.OffscreenCanvasRenderingContext2D) {
        try {
          const Off = w.OffscreenCanvas, OffCtx = w.OffscreenCanvasRenderingContext2D;
          const offGetCtx = Off.prototype.getContext, offGetImg = OffCtx.prototype.getImageData, offPutImg = OffCtx.prototype.putImageData, offConv = Off.prototype.convertToBlob;
          const offMap = new WeakMap();
          rep(Off.prototype, 'getContext', function getContext() {
            const res = app(offGetCtx, this, arguments);
            if (res && arguments[0] === '2d') offMap.set(this, res);
            return res;
          });
          rep(OffCtx.prototype, 'getImageData', function getImageData() {
            const res = app(offGetImg, this, arguments);
            if (res && res.data && arguments.length >= 4 && this.canvas) {
              wPerturb(res.data, this.canvas.width, this.canvas.height, res.width, res.height, (+arguments[0]) | 0, (+arguments[1]) | 0, 'offscreen');
            }
            return res;
          });
          const wTMProto = w.TextMetrics && w.TextMetrics.prototype;
          if (wTMProto) {
            const tNoise = (((wHash(wSalt + ':measureText') % 7) - 3) || 1) * 0.00001;
            const wd = desc(wTMProto, 'width'), rd = desc(wTMProto, 'actualBoundingBoxRight');
            if (wd && typeof wd.get === 'function' && wd.configurable !== false) {
              const ow = wd.get;
              def(wTMProto, 'width', {get: wGetter('width', function () { const v = app(ow, this, []); return typeof v === 'number' ? v + tNoise : v; }), enumerable: wd.enumerable, configurable: true});
            }
            if (rd && typeof rd.get === 'function' && rd.configurable !== false) {
              const or = rd.get;
              def(wTMProto, 'actualBoundingBoxRight', {get: wGetter('actualBoundingBoxRight', function () { const v = app(or, this, []); return typeof v === 'number' ? v + tNoise : v; }), enumerable: rd.enumerable, configurable: true});
            }
          }
          if (typeof offConv === 'function') {
            rep(Off.prototype, 'convertToBlob', function convertToBlob() {
              const ctx = offMap.get(this);
              if (!ctx || !this.width || !this.height || this.width * this.height > 4194304) return app(offConv, this, arguments);
              try {
                const img = app(offGetImg, ctx, [0, 0, this.width, this.height]);
                wPerturb(img.data, this.width, this.height, img.width, img.height, 0, 0, 'offscreen');
                const clone = new Off(this.width, this.height);
                const c2 = app(offGetCtx, clone, ['2d']);
                if (c2) { app(offPutImg, c2, [img, 0, 0]); return app(offConv, clone, arguments); }
              } catch (_) {}
              return app(offConv, this, arguments);
            });
          }
        } catch (_) {}
      }
      if (cfg.webglMode !== 'off') {
        const realistic = cfg.webglMode === 'realistic' && !!cfg.webglVendor && !!cfg.webglRenderer;
        for (const GL of [w.WebGLRenderingContext, w.WebGL2RenderingContext]) {
          if (!GL || !GL.prototype) continue;
          const p = GL.prototype, oExt = p.getExtension, oParam = p.getParameter, oSupp = p.getSupportedExtensions, oRead = p.readPixels;
          if (typeof oExt === 'function') {
            rep(p, 'getExtension', function getExtension(name) {
              const key = String(name);
              if (!realistic && key.toLowerCase() === 'webgl_debug_renderer_info') return null;
              return app(oExt, this, [key]);
            });
          }
          if (typeof oParam === 'function') {
            rep(p, 'getParameter', function getParameter(name) {
              const key = (+name) >>> 0;
              const res = app(oParam, this, [key]);
              if (key === 37445) return realistic ? cfg.webglVendor : null;
              if (key === 37446) return realistic ? cfg.webglRenderer : null;
              if (realistic && cfg.desktop) {
                if ((key === 3379 || key === 34076 || key === 34024) && typeof res === 'number' && res < 16384) return 16384;
                if (key === 34930 && typeof res === 'number' && res < 16) return 16;
                if (key === 35661 && typeof res === 'number' && res < 32) return 32;
                if (key === 34921 && typeof res === 'number' && res < 16) return 16;
                if (key === 3386 && res && typeof res.length === 'number' && res.length >= 2 && (res[0] < 16384 || res[1] < 16384)) {
                  return new Int32Array([16384, 16384]);
                }
              }
              return res;
            });
          }
          if (!realistic && typeof oSupp === 'function') {
            rep(p, 'getSupportedExtensions', function getSupportedExtensions() {
              const res = app(oSupp, this, arguments);
              return res && res.filter(n => n.toLowerCase() !== 'webgl_debug_renderer_info');
            });
          }
          if (typeof oRead === 'function') {
            rep(p, 'readPixels', function readPixels(x, y, rw, rh, format, type, pixels) {
              const res = app(oRead, this, arguments);
              if (pixels instanceof Uint8Array && rw > 0 && rh > 0 && pixels.length >= 4) {
                wPerturb(pixels, rw, rh, rw, rh, 0, 0, 'webgl');
              }
              return res;
            });
          }
        }
        if (w.GPU && w.GPU.prototype && typeof w.GPU.prototype.requestAdapter === 'function') {
          try {
            const oReq = w.GPU.prototype.requestAdapter;
            const fInfo = Object.freeze({
              vendor: realistic ? (cfg.webgpuVendor || 'intel') : '',
              architecture: realistic ? (cfg.webgpuArchitecture || 'gen-12lp') : '',
              device: '',
              description: realistic ? (cfg.webgpuDescription || cfg.webglRenderer || '') : '',
              isFallbackAdapter: false
            });
            rep(w.GPU.prototype, 'requestAdapter', function requestAdapter() {
              return app(oReq, this, arguments).then(ad => {
                if (!ad || typeof ad !== 'object') return ad;
                try {
                  return new Proxy(ad, {
                    get(t, prop) {
                      if (prop === 'info') return fInfo;
                      if (prop === 'isFallbackAdapter') return false;
                      if (prop === 'requestAdapterInfo') return mn(function requestAdapterInfo() { return Promise.resolve(fInfo); }, 'requestAdapterInfo', 0);
                      const v = Reflect.get(t, prop, t);
                      return typeof v === 'function' ? v.bind(t) : v;
                    }
                  });
                } catch (_) { return ad; }
              });
            });
          } catch (_) {}
        }
      }
      if (cfg.webrtcMode === 'block') {
        for (const n of ['RTCPeerConnection', 'webkitRTCPeerConnection']) {
          if (typeof w[n] !== 'function') continue;
          const d = desc(w, n);
          function blk() { throw new DOMException('Worker WebRTC is disabled by this environment', 'NotAllowedError'); }
          mn(blk, n, 0);
          try { def(w, n, Object.assign({}, d, {value: blk})); } catch (_) {}
        }
      }
      try { def(w, m, {value: true, configurable: false, enumerable: false}); } catch (_) {}
    }
    cachedWorkerPreamble = '(' + origFnToString.call(workerBootstrap) + ')(' + JSON.stringify(workerCfg) + ');';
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

  // On-demand Worker parity probe (invoked ONLY from startLiveProbes during manual self-test, never at document-start).
  function runDeferredWorkerProbe() {
    if (cachedWorkerChecked) return false;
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
    try {
      const probeSrc = 'try{'
        + 'var glR="",glOk=false;'
        + 'try{if(typeof OffscreenCanvas==="function"){var oc=new OffscreenCanvas(1,1);var gl=oc.getContext("webgl")||oc.getContext("webgl2");'
        + 'if(gl){glOk=true;glR=String(gl.getParameter(37446)||"");var l=gl.getExtension("WEBGL_lose_context");if(l)l.loseContext();}}}catch(_){}'
        + 'var ts="";try{var d=Object.getOwnPropertyDescriptor(WorkerNavigator.prototype,"platform");ts=d&&d.get?Function.prototype.toString.call(d.get):"";}catch(_){}'
        + 'self.postMessage({platform:String(navigator.platform||""),cores:navigator.hardwareConcurrency||0,mem:navigator.deviceMemory||0,'
        + 'lang:String(navigator.language||""),webdriver:!!navigator.webdriver,glChecked:glOk,glRenderer:glR,toStringOk:ts.indexOf("[native code]")>=0});'
        + '}catch(e){self.postMessage({err:String(e&&e.message||e)});}';
      const probeUrl = apply(NativeCreateObjectURL, NativeURL, [new NativeBlob([probeSrc], {type: 'application/javascript'})]);
      const probeW = new g.Worker(probeUrl);
      let settled = false;
      const finishProbe = (ok, status, sample) => {
        if (settled) return;
        settled = true;
        cachedWorkerChecked = true;
        cachedWorkerOk = ok;
        cachedWorkerStatus = status;
        cachedWorkerSample = sample;
        try { probeW.terminate(); } catch (_) {}
        if (typeof NativeRevokeObjectURL === 'function') {
          try { apply(NativeRevokeObjectURL, NativeURL, [probeUrl]); } catch (_) {}
        }
      };
      const probeTimer = g.setTimeout(() => finishProbe(false, 'timeout', 'Worker 探测超时，未完成主线程一致性核验'), 1100);
      probeW.onmessage = ev => {
        g.clearTimeout(probeTimer);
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
        const allOk = platMatch && coresMatch && langMatch && wdMatch && glMatch && tsMatch;
        const sample = (d.platform || '?') + ' · ' + (d.cores || 0) + '核 · ' + (d.lang || '?')
          + (d.glChecked ? (glMatch ? ' · WebGL ✓' : ' · WebGL(!)') : '')
          + (tsMatch ? ' · native ✓' : ' · toString(!)');
        finishProbe(allOk, allOk ? 'aligned' : 'mismatch', sample);
      };
      probeW.onerror = () => {
        g.clearTimeout(probeTimer);
        finishProbe(false, 'csp-blocked', '页面 CSP 或沙箱阻止 Blob Worker，未完成核验');
      };
      return true;
    } catch (err) {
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
  if (webrtcMode === 'block') {
    try {
      installed.webrtc = []; let count = 0;
      for (const name of ['RTCPeerConnection', 'webkitRTCPeerConnection']) {
        if (typeof g[name] !== 'function') continue;
        const d = descriptor(g, name);
        function blockedPeerConnection() { throw new DOMException('Window WebRTC is disabled by this environment', 'NotAllowedError'); }
        maskNative(blockedPeerConnection, name, 0);
        define(g, name, Object.assign({}, d, {value: blockedPeerConnection}));
        if (g[name] !== blockedPeerConnection) throw failure('Window WebRTC guard unavailable');
        installed.webrtc.push([name, blockedPeerConnection]); count++;
      }
      statuses.webrtc = count ? 'installed' : 'unsupported';
    } catch (_) { statuses.webrtc = 'failed'; }
  } else {
    statuses.webrtc = 'proxy-safe';
  }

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
        const buffer = new Audio({length: 64, numberOfChannels: 1, sampleRate: 48000});
        const raw = apply(nativeChannelData, buffer, [0]); raw.fill(0.125);
        const baseline = new Float32Array(64), observedCopy = new Float32Array(64);
        apply(nativeCopy, buffer, [baseline, 0]);
        buffer.copyFromChannel(observedCopy, 0);
        const observedLive = buffer.getChannelData(0);
        if (Audio.prototype.copyFromChannel === installed.audio.copiedAudio
            && Audio.prototype.getChannelData === installed.audio.guardedChannelData
            && different(baseline, observedCopy)
            && different(baseline, observedLive)) {
          fields.audio.state = 'page-observed';
        }
      } catch (_) {}
    }
    if (statuses.clientRects === 'installed' && installed.clientRects) {
      try {
        if (g.Element.prototype.getBoundingClientRect === installed.clientRects.guardedBoundingRect) {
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
            iframeGuardOk = touchMatch && screenMatch && fineMatch && platMatch && cGlOk;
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
      iframeGuardChecked: iframeGuardChecked,
      iframeGuardOk: iframeGuardOk,
      iframeSample: iframeSample,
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
  // Passive top-frame mobile pre-IME scale tracker + click/viewport diagnostic counters (zero DOM mutation).
  let preImeScale = 1;
  let diagPdCount = 0, diagTouchCount = 0, diagClickCount = 0, diagLastInput = '';
  try {
    if (g === g.top && g.EventTarget && typeof g.EventTarget.prototype.addEventListener === 'function') {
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
      if (!policy.desktop) {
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
      const tagOf = el => {
        if (!el || el.nodeType !== 1) return String((el && el.nodeName) || 'none');
        const tag = String(el.tagName || '').toUpperCase();
        const role = typeof el.getAttribute === 'function' ? el.getAttribute('role') : '';
        return role ? (tag + '[' + String(role).slice(0, 16) + ']') : tag;
      };
      apply(addEv, g, ['pointerdown', e => {
        try {
          if (!policy.desktop && !isEditableEl(g.document && g.document.activeElement)) {
            preImeScale = readVvScale();
          }
          diagPdCount++;
          diagLastInput = 'pd(' + String(e.pointerType || '?') + ')@' + Math.round(e.clientX || 0) + ',' + Math.round(e.clientY || 0) + '->' + tagOf(e.target);
        } catch (_) {}
      }, {capture: true, passive: true}]);
      apply(addEv, g, ['touchstart', e => {
        try {
          if (!policy.desktop && !isEditableEl(g.document && g.document.activeElement)) {
            preImeScale = readVvScale();
          }
          diagTouchCount++;
        } catch (_) {}
      }, {capture: true, passive: true}]);
      apply(addEv, g, ['click', e => {
        try {
          diagClickCount++;
          diagLastInput = 'click@' + Math.round(e.clientX || 0) + ',' + Math.round(e.clientY || 0) + '->' + tagOf(e.target) + (e.defaultPrevented ? '[prev]' : '');
        } catch (_) {}
      }, {capture: true, passive: true}]);
    }
  } catch (_) {}

  define(g, '__pocketchatPreImeScale', {get: () => preImeScale, configurable: false, enumerable: false});
  define(g, '__pocketchatStartLiveProbes', {value: startLiveProbes, configurable: false, enumerable: false});
  define(g, '__pocketchatChromiumFingerprintObserve', {value: observation, configurable: false, enumerable: false});
  define(g, marker, {value: true, configurable: false, enumerable: false});
})();
