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
