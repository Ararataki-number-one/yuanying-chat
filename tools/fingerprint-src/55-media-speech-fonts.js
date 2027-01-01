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
