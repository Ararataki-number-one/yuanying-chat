(function () {
  'use strict';
  const policy = __POCKETCHAT_CHROMIUM_FINGERPRINT_CONFIG__;
  const g = globalThis, marker = Symbol.for('local.pocketchat.chromiumFingerprint.v1');
  if (g[marker]) return;
  const apply = Reflect.apply, define = Object.defineProperty, descriptor = Object.getOwnPropertyDescriptor;
  const statuses = {}, installed = {};
  const origin = String(g.location && g.location.origin || 'null');
  function hash(text) { let h = 2166136261; for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619); return h >>> 0; }
  const salt = hash(policy.seed + '|' + origin);

  // Non-blocking high-entropy UA-CH warm cache inside closure so synchronous live self-test can inspect model/platformVersion/arch/bitness.
  let cachedUaChHigh = null;
  let cachedWebGpuInfo = null, cachedWebGpuChecked = false;
  let cachedBatteryClean = false, cachedBatteryChecked = false;
  let cachedWorkerChecked = false, cachedWorkerOk = false, cachedWorkerStatus = '', cachedWorkerSample = '';
  try {
    const uadInit = g.navigator && g.navigator.userAgentData;
    if (uadInit && typeof uadInit.getHighEntropyValues === 'function') {
      uadInit.getHighEntropyValues(['model', 'platformVersion', 'architecture', 'bitness', 'uaFullVersion'])
        .then(vals => { if (vals && typeof vals === 'object') cachedUaChHigh = vals; })
        .catch(() => {});
    }
  } catch (_) {}

  // Native Function.prototype.toString stealth masking so wrapped APIs appear indistinguishable from native code.
  const nativeNames = new WeakMap();
  const origFnToString = Function.prototype.toString;
  function maskNative(fn, name, length) {
    try { define(fn, 'name', {value: name, configurable: true}); } catch (_) {}
    if (typeof length === 'number') { try { define(fn, 'length', {value: length, configurable: true}); } catch (_) {} }
    nativeNames.set(fn, name);
    return fn;
  }
  let stealthToStringOk = false;
  try {
    function stealthToString() {
      if (typeof this === 'function' && nativeNames.has(this)) {
        return 'function ' + nativeNames.get(this) + '() { [native code] }';
      }
      return apply(origFnToString, this, arguments);
    }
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
    maskNative(fn, d.value.name || name, d.value.length);
    define(target, name, Object.assign({}, d, {value: fn}));
    return target[name] === fn;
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
        function blockedRegistration() { return rejectPromise(failure('New Service Worker registration is restricted by this browser environment')); }
        maskNative(blockedRegistration, 'register', 1);
        if (!lock(registrationProto, 'register', blockedRegistration)) throw failure('Service Worker registration guard unavailable');
        registrationGuard = blockedRegistration;
        apply(promiseThen, apply(blockedRegistration, container, ['__restricted_worker_probe__']),
          [() => { workerFailed = true; }, error => { registrationDenied = !!error && error.name === 'SecurityError'; }]);
      }
    } catch (_) { workerFailed = true; }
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
  let photoCanvases = null;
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
    let files = new WeakSet(), bitmaps = new WeakSet(), states = new WeakMap(), urls = new Map(), dataURLs = new Set(), dataBytes = 0, generation = 0, live = true;
    const raster = new Set(['image/png', 'image/jpeg', 'image/webp', 'image/gif', 'image/bmp', 'image/avif', 'image/heic', 'image/heif', 'image/tiff']);
    const state = canvas => {
      const w = width(canvas), h = height(canvas); let value = states.get(canvas);
      if (!value || value.width !== w || value.height !== h) { value = {width: w, height: h, kind: 'blank', clip: false}; states.set(canvas, value); }
      return value;
    };
    const imageOnly = canvas => live && canvases.has(canvas) && state(canvas).kind === 'photo';
    const selectedSource = source => {
      if (!live || !source) return false;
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
          const file = apply(fileItem, chosen, [i]); if (file && raster.has(apply(typeGetter, file, []))) files.add(file);
        }
      } catch (_) {}
    }, true]);
    apply(add, g, ['pagehide', () => { live = false; generation++; files = new WeakSet(); bitmaps = new WeakSet(); states = new WeakMap(); urls.clear(); dataURLs.clear(); dataBytes = 0; }]);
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
    for (const name of Object.getOwnPropertyNames(Context.prototype)) {
      const method = descriptor(Context.prototype, name)?.value;
      if (typeof method !== 'function' || harmless.has(name)) continue;
      replace(Context.prototype, name, function () {
        const canvas = canvasOf(this), value = state(canvas);
        if (name === 'clip') value.clip = true;
        else if (name !== 'clearRect') value.kind = 'other';
        const result = apply(method, this, arguments);
        if (name === 'reset') { value.kind = 'blank'; value.clip = false; }
        return result;
      });
    }
    replace(Context.prototype, 'drawImage', function (source) {
      const value = state(canvasOf(this)), args = Array.prototype.slice.call(arguments);
      const eligible = (value.kind === 'blank' || value.kind === 'photo') && !value.clip && selectedSource(source) &&
        [3, 5, 9].includes(args.length) && args.slice(1).every(number => typeof number === 'number' && Number.isFinite(number)) &&
        apply(filter, this, []) === 'none' && /^rgba\(0,\s*0,\s*0,\s*0\)$/.test(apply(shadow, this, []));
      value.kind = 'other'; const result = apply(draw, this, args); if (eligible) value.kind = 'photo'; return result;
    });
    return {track: context => state(canvasOf(context)), imageOnly};
  }

  function perturbBuffer(data, w, hgt, imgW, imgH, x, y, domain) {
    if (!(data instanceof Uint8ClampedArray) && !(data instanceof Uint8Array)) return;
    if (!(w > 0 && hgt > 0 && imgW > 0 && imgH > 0)) return;
    const h = hash(salt + ':' + domain + ':' + w + ':' + hgt), index = h % (w * hgt);
    const px = index % w, py = Math.floor(index / w);
    if (px < x || py < y || px >= x + imgW || py >= y + imgH) return;
    const i = ((py - y) * imgW + px - x) * 4;
    if (i + 3 >= data.length) return;
    if (data[i + 3] === 0) data[i + 3] = 1;
    else data[i + h % 3] ^= 1;
  }
  function perturb(image, canvas, x, y) {
    if (!(image.data instanceof Uint8ClampedArray)) throw failure('This canvas pixel format is not covered by the privacy guard');
    perturbBuffer(image.data, width(canvas), height(canvas), image.width, image.height, x, y, 'canvas');
  }
  function cloneWithNoise(canvas) {
    const w = width(canvas), h = height(canvas);
    if (w * h > 4194304) throw failure('Canvas privacy export exceeds its memory budget');
    const image = apply(getImageData, canvases.get(canvas), [0, 0, w, h]);
    perturb(image, canvas, 0, 0);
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
          if (!width(this) || !height(this)) return apply(toDataURL, this, args);
          if (photoCanvases?.imageOnly(this)) return apply(toDataURL, this, args);
          return apply(toDataURL, cloneWithNoise(this), args);
        }
        function guardedBlob(callback) {
          if (typeof callback !== 'function' || !tracked(this)) return apply(toBlob, this, arguments);
          const args = exportArguments(arguments, 1);
          if (!width(this) || !height(this)) return apply(toBlob, this, args);
          if (photoCanvases?.imageOnly(this)) return apply(toBlob, this, args);
          return apply(toBlob, cloneWithNoise(this), args);
        }
        const ok = replace(Canvas.prototype, 'getContext', guardedContext) && replace(Context.prototype, 'getImageData', guardedImageData) &&
          replace(Canvas.prototype, 'toDataURL', guardedURL) && replace(Canvas.prototype, 'toBlob', guardedBlob);
        if (ok) {
          photoCanvases = selectedPhotoCanvases();
          // Deterministic sub-pixel micro-perturbation on CanvasRenderingContext2D.measureText to defeat font-metrics fingerprinting.
          try {
            const origMeasure = Context.prototype.measureText;
            if (typeof origMeasure === 'function') {
              const textNoise = (((hash(salt + ':measureText') % 7) - 3) || 1) * 0.00001;
              function guardedMeasureText(text) {
                const metrics = apply(origMeasure, this, arguments);
                if (!metrics || typeof metrics.width !== 'number') return metrics;
                try {
                  return new Proxy(metrics, {
                    get(target, prop, receiver) {
                      const val = Reflect.get(target, prop, target);
                      if (prop === 'width' || prop === 'actualBoundingBoxRight') return typeof val === 'number' ? val + textNoise : val;
                      return typeof val === 'function' ? val.bind(target) : val;
                    }
                  });
                } catch (_) { return metrics; }
              }
              if (replace(Context.prototype, 'measureText', guardedMeasureText)) {
                installed.measureText = guardedMeasureText;
              }
            }
          } catch (_) {}
        }
        installed.canvas = {guardedImageData, guardedURL, guardedBlob, guardedContext}; statuses.canvas = ok ? 'installed' : 'failed';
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
        installed.offscreenCanvas = {guardedOffCtx, guardedOffImg, guardedOffBlob};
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
        installed.webgl.push({p, guardedExtension, guardedParameter, guardedExtensions, guardedReadPixels, realistic});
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
        installed.audio = {copiedAudio, guardedChannelData};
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
        if (typeof DOMRectCtor === 'function') {
          try { return new DOMRectCtor(r.x + rectNoiseX, r.y + rectNoiseY, r.width + rectNoiseX, r.height + rectNoiseY); } catch (_) {}
        }
        return r;
      }
      function shiftRectList(list) {
        if (!list || typeof list.length !== 'number') return list;
        const shifted = [];
        for (let i = 0; i < list.length; i++) shifted.push(shiftRect(list[i]));
        try {
          return new Proxy(list, {
            get(target, prop) {
              if (prop === 'length') return shifted.length;
              if (prop === 'item') return maskNative(function item(idx) { return shifted[idx >>> 0] || null; }, 'item', 1);
              if (prop === Symbol.iterator) return function () { return shifted[Symbol.iterator](); };
              if (typeof prop === 'string' && /^\d+$/.test(prop)) return shifted[Number(prop)];
              const v = Reflect.get(target, prop, target);
              return typeof v === 'function' ? v.bind(target) : v;
            }
          });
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
        installed.clientRects = {guardedBoundingRect, rangeOk};
        statuses.clientRects = ok ? 'installed' : 'failed';
      } else statuses.clientRects = 'unsupported';
    } catch (_) { statuses.clientRects = 'failed'; }
  } else statuses.clientRects = 'not-requested';

  // Coherent navigator.deviceMemory matching the environment's selected device profile.
  if (typeof policy.deviceMemory === 'number' && policy.deviceMemory > 0 && g.Navigator && g.Navigator.prototype) {
    try {
      const dmDesc = descriptor(g.Navigator.prototype, 'deviceMemory');
      if (dmDesc && dmDesc.configurable !== false) {
        const memVal = policy.deviceMemory;
        const dmGetter = maskNative(function getDeviceMemory() { return memVal; }, 'get deviceMemory', 0);
        define(g.Navigator.prototype, 'deviceMemory', {get: dmGetter, enumerable: dmDesc.enumerable, configurable: true});
      }
    } catch (_) {}
  }

  // Desktop mode suppresses Android hardware touch digitizer leakage (maxTouchPoints=0) with native-code stealth.
  if (policy.desktop && g.Navigator && g.Navigator.prototype) {
    try {
      const tpDesc = descriptor(g.Navigator.prototype, 'maxTouchPoints');
      if (tpDesc && tpDesc.configurable !== false) {
        const tpGetter = maskNative(function getMaxTouchPoints() { return 0; }, 'get maxTouchPoints', 0);
        define(g.Navigator.prototype, 'maxTouchPoints', {get: tpGetter, enumerable: tpDesc.enumerable, configurable: true});
      }
    } catch (_) {}
  }

  // Helper to cleanly override prototype getters with native-code toString stealth.
  function overrideGetter(proto, prop, getterImpl) {
    if (!proto) return false;
    try {
      const d = descriptor(proto, prop);
      if (d && d.configurable === false) return false;
      const fn = maskNative(getterImpl, 'get ' + prop, 0);
      define(proto, prop, {get: fn, enumerable: d ? d.enumerable : true, configurable: true});
      return true;
    } catch (_) { return false; }
  }

  // Ensure navigator.webdriver is strictly false and navigator.platform matches the active desktop/mobile profile.
  if (g.Navigator && g.Navigator.prototype) {
    overrideGetter(g.Navigator.prototype, 'webdriver', function getWebdriver() { return false; });
    if (policy.jsPlatform) {
      const jp = String(policy.jsPlatform);
      overrideGetter(g.Navigator.prototype, 'platform', function getPlatform() { return jp; });
    }
  }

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
              return new Proxy(mql, {
                get(target, prop) {
                  if (prop === 'matches') return forced;
                  const val = Reflect.get(target, prop, target);
                  return typeof val === 'function' ? val.bind(target) : val;
                }
              });
            } catch (_) { return mql; }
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
          addEventListener: maskNative(function addEventListener() {}, 'addEventListener', 2),
          removeEventListener: maskNative(function removeEventListener() {}, 'removeEventListener', 2),
          dispatchEvent: maskNative(function dispatchEvent() { return false; }, 'dispatchEvent', 1)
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
            toJSON: maskNative(function toJSON() { return {deviceId: '', kind: kind, label: '', groupId: ''}; }, 'toJSON', 0)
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

  // Warm non-blocking live caches for WebGPU & Battery AFTER wrappers are installed so synchronous self-test reads the real wrapped outcome.
  try {
    if (g.navigator && g.navigator.gpu && typeof g.navigator.gpu.requestAdapter === 'function') {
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
    } else {
      cachedWebGpuChecked = true;
    }
  } catch (_) { cachedWebGpuChecked = true; }
  try {
    if (g.navigator && typeof g.navigator.getBattery === 'function') {
      g.navigator.getBattery().then(b => {
        cachedBatteryChecked = true;
        cachedBatteryClean = !!(b && b.charging === true && b.level === 1 && b.chargingTime === 0);
      }).catch(() => { cachedBatteryChecked = true; });
    } else {
      cachedBatteryChecked = true;
    }
  } catch (_) { cachedBatteryChecked = true; }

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
      // Mask child Function.prototype.toString using shared nativeNames WeakMap.
      if (win.Function && win.Function.prototype) {
        const cOrigTs = win.Function.prototype.toString;
        const cDesc = descriptor(win.Function.prototype, 'toString');
        if (cDesc && cDesc.configurable !== false) {
          function cStealthToString() {
            if (typeof this === 'function' && nativeNames.has(this)) {
              return 'function ' + nativeNames.get(this) + '() { [native code] }';
            }
            return apply(cOrigTs, this, arguments);
          }
          maskNative(cStealthToString, 'toString', 0);
          define(win.Function.prototype, 'toString', Object.assign({}, cDesc, {value: cStealthToString}));
        }
      }

      // Navigator overrides in child realm
      const cNavProto = win.Navigator && win.Navigator.prototype;
      if (cNavProto) {
        overrideGetter(cNavProto, 'webdriver', function getWebdriver() { return false; });
        if (policy.jsPlatform) {
          const jp = String(policy.jsPlatform);
          overrideGetter(cNavProto, 'platform', function getPlatform() { return jp; });
        }
        if (typeof policy.deviceMemory === 'number' && policy.deviceMemory > 0) {
          const dm = policy.deviceMemory;
          overrideGetter(cNavProto, 'deviceMemory', function getDeviceMemory() { return dm; });
        }
        if (policy.desktop) {
          overrideGetter(cNavProto, 'maxTouchPoints', function getMaxTouchPoints() { return 0; });
          if (typeof cNavProto.getBattery === 'function') {
            const cFakeBattery = Object.freeze({
              charging: true, chargingTime: 0, dischargingTime: Infinity, level: 1.0,
              onchargingchange: null, onchargingtimechange: null, ondischargingtimechange: null, onlevelchange: null,
              addEventListener: maskNative(function addEventListener() {}, 'addEventListener', 2),
              removeEventListener: maskNative(function removeEventListener() {}, 'removeEventListener', 2),
              dispatchEvent: maskNative(function dispatchEvent() { return false; }, 'dispatchEvent', 1)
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
                return new Proxy(mql, {
                  get(target, prop) {
                    if (prop === 'matches') return forced;
                    const val = Reflect.get(target, prop, target);
                    return typeof val === 'function' ? val.bind(target) : val;
                  }
                });
              } catch (_) { return mql; }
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

      // Canvas 2D getImageData & measureText in child realm
      if (policy.canvas && win.CanvasRenderingContext2D && win.CanvasRenderingContext2D.prototype) {
        const cCtx = win.CanvasRenderingContext2D.prototype;
        if (typeof cCtx.getImageData === 'function') {
          const cGetImg = cCtx.getImageData;
          replace(cCtx, 'getImageData', function getImageData() {
            const res = apply(cGetImg, this, arguments);
            if (res && res.data && arguments.length >= 4) {
              const c = this.canvas;
              if (c) perturbBuffer(res.data, c.width, c.height, res.width, res.height, (+arguments[0]) | 0, (+arguments[1]) | 0, 'canvas');
            }
            return res;
          });
        }
        if (typeof cCtx.measureText === 'function') {
          const cOrigM = cCtx.measureText;
          const textNoise = (((hash(salt + ':measureText') % 7) - 3) || 1) * 0.00001;
          replace(cCtx, 'measureText', function measureText() {
            const m = apply(cOrigM, this, arguments);
            if (!m || typeof m.width !== 'number') return m;
            try {
              return new Proxy(m, {
                get(t, p) {
                  const v = Reflect.get(t, p, t);
                  if (p === 'width' || p === 'actualBoundingBoxRight') return typeof v === 'number' ? v + textNoise : v;
                  return typeof v === 'function' ? v.bind(t) : v;
                }
              });
            } catch (_) { return m; }
          });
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
        const wrappedCw = maskNative(function getContentWindow() {
          const cw = apply(origCw, this, []);
          if (cw) patchSubRealm(cw);
          return cw;
        }, 'get contentWindow', 0);
        define(IFrame.prototype, 'contentWindow', {get: wrappedCw, enumerable: cwDesc.enumerable, configurable: true});
      }
      if (cdDesc && typeof cdDesc.get === 'function' && cdDesc.configurable !== false) {
        const origCd = cdDesc.get;
        const wrappedCd = maskNative(function getContentDocument() {
          const cd = apply(origCd, this, []);
          try { if (cd && cd.defaultView) patchSubRealm(cd.defaultView); } catch (_) {}
          return cd;
        }, 'get contentDocument', 0);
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
      try {
        function wStealthTs() {
          if (typeof this === 'function' && nMap.has(this)) return 'function ' + nMap.get(this) + '() { [native code] }';
          return app(origTs, this, arguments);
        }
        mn(wStealthTs, 'toString', 0);
        const td = desc(Function.prototype, 'toString');
        if (td && td.configurable !== false) def(Function.prototype, 'toString', Object.assign({}, td, {value: wStealthTs}));
      } catch (_) {}
      function rep(target, name, fn) {
        const d = desc(target, name);
        if (!d || typeof d.value !== 'function') return false;
        mn(fn, d.value.name || name, d.value.length);
        def(target, name, Object.assign({}, d, {value: fn}));
        return target[name] === fn;
      }
      function og(proto, prop, impl) {
        if (!proto) return false;
        try {
          const d = desc(proto, prop);
          if (d && d.configurable === false) return false;
          def(proto, prop, {get: mn(impl, 'get ' + prop, 0), enumerable: d ? d.enumerable : true, configurable: true});
          return true;
        } catch (_) { return false; }
      }
      function wHash(text) { let h = 2166136261; for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619); return h >>> 0; }
      const wSalt = wHash(cfg.seed + '|' + cfg.origin);
      function wPerturb(bytes, fullW, fullH, w0, h0, ox, oy, tag) {
        const key = wHash(wSalt + ':' + tag + ':' + fullW + 'x' + fullH);
        for (let i = 0; i < 6; i++) {
          const idx = (key + Math.imul(i + 1, 2654435761)) >>> 0;
          const px = idx % fullW, py = ((idx >>> 12) ^ i) % fullH;
          if (px < ox || px >= ox + w0 || py < oy || py >= oy + h0) continue;
          const pos = ((py - oy) * w0 + (px - ox)) * 4 + (idx & 3);
          if (pos >= 0 && pos < bytes.length && ((pos & 3) !== 3)) {
            const delta = ((idx >>> 24) & 1) ? 1 : -1;
            const cur = bytes[pos];
            bytes[pos] = cur === 0 ? 1 : cur === 255 ? 254 : cur + delta;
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
            const brands = Object.freeze([Object.freeze({brand: 'Chromium', version: major}), Object.freeze({brand: 'Not;A=Brand', version: '24'})]);
            const fullBrands = Object.freeze([Object.freeze({brand: 'Chromium', version: cfg.chromiumVersion || (major + '.0.0.0')}), Object.freeze({brand: 'Not;A=Brand', version: '24.0.0.0'})]);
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
          if (typeof OffCtx.prototype.measureText === 'function') {
            const oMt = OffCtx.prototype.measureText;
            const tNoise = (((wHash(wSalt + ':measureText') % 7) - 3) || 1) * 0.00001;
            rep(OffCtx.prototype, 'measureText', function measureText() {
              const res = app(oMt, this, arguments);
              if (!res || typeof res.width !== 'number') return res;
              try {
                return new Proxy(res, {
                  get(t, p) {
                    const v = Reflect.get(t, p, t);
                    if (p === 'width' || p === 'actualBoundingBoxRight') return typeof v === 'number' ? v + tNoise : v;
                    return typeof v === 'function' ? v.bind(t) : v;
                  }
                });
              } catch (_) { return res; }
            });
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
            const sameOriginOrBlob = resolved.protocol === 'blob:' || (origin && origin !== 'null' && resolved.origin === origin);
            if (sameOriginOrBlob) {
              const preamble = buildWorkerPreamble();
              const isModule = !!(options && typeof options === 'object' && options.type === 'module');
              let wrapperSource;
              if (isModule) {
                wrapperSource = preamble + '\nconst __pcPending=[];const __pcBuf=(e)=>__pcPending.push(e);self.addEventListener("message",__pcBuf);'
                  + 'await import(' + JSON.stringify(resolved.href) + ');'
                  + 'self.removeEventListener("message",__pcBuf);'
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

  // Warm non-blocking live Worker consistency probe (runs through the wrapped g.Worker so live self-test verifies real Worker parity).
  if (workerMode === 'restrict') {
    cachedWorkerChecked = true;
    cachedWorkerOk = true;
    cachedWorkerStatus = 'restricted';
    cachedWorkerSample = '已禁止新建 Worker · 无线程穿帮风险';
  } else if (workerProxyInstalled && typeof g.Worker === 'function' && NativeBlob && typeof NativeCreateObjectURL === 'function') {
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
      const probeTimer = g.setTimeout(() => finishProbe(true, 'csp-blocked', '页面 CSP 或沙箱限制 Blob Worker · 无泄露'), 1500);
      probeW.onmessage = ev => {
        g.clearTimeout(probeTimer);
        const d = ev && ev.data;
        if (!d || typeof d !== 'object' || d.err) {
          finishProbe(true, 'csp-blocked', '页面限制 Worker 执行 · 无泄露');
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
        finishProbe(true, 'csp-blocked', '页面 CSP 拒绝 Blob Worker · 无泄露');
      };
    } catch (_) {
      cachedWorkerChecked = true;
      cachedWorkerOk = true;
      cachedWorkerStatus = 'csp-blocked';
      cachedWorkerSample = '页面 CSP 限制新建 Blob Worker · 无泄露';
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
        const methods = installed.canvas, canvas = createCanvas('canvas'); canvas.width = 8; canvas.height = 8;
        const context = canvas.getContext('2d'); context.fillStyle = '#517399'; context.fillRect(0, 0, 8, 8);
        const baseline = apply(getImageData, context, [0, 0, 8, 8]), observed = context.getImageData(0, 0, 8, 8);
        const preserved = apply(getImageData, context, [0, 0, 8, 8]);
        if (Context.prototype.getImageData === methods.guardedImageData && Canvas.prototype.toDataURL === methods.guardedURL && Canvas.prototype.toBlob === methods.guardedBlob && different(baseline.data, observed.data) && !different(baseline.data, preserved.data)) fields.canvas.state = 'page-observed';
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
    const measureTextOk = !!(installed.measureText && Context && Context.prototype.measureText === installed.measureText);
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
      toStringStealthOk: toStringStealthOk,
      toStringSample: toStringSample,
      webdriver: observedWebdriver
    };
    return {schema: 1, scope: 'document-start-frames', fingerprintProtectionVerified: false, fields, environment: env, workerCreation: workerObservation(),
      unsupported: workerProxyInstalled ? ['serviceWorker', 'fonts', 'tls', 'http2', 'audioWorklet'] : ['worker', 'serviceWorker', 'fonts', 'tls', 'http2', 'audioWorklet']};
  }
  define(g, '__pocketchatChromiumFingerprintObserve', {value: observation, configurable: false, enumerable: false});
  define(g, marker, {value: true, configurable: false, enumerable: false});
})();
