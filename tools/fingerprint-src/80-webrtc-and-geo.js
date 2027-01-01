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
