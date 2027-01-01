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
