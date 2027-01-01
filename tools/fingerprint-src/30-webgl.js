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
