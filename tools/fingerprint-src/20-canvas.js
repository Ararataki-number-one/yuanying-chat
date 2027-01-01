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
