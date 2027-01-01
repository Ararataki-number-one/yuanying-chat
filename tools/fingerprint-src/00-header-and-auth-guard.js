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
