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
