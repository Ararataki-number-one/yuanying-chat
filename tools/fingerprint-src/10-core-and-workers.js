  function hash(text) { let h = 2166136261; for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619); return h >>> 0; }
  const salt = hash(policy.seed + '|' + origin);

  // Non-blocking high-entropy UA-CH & hardware caches populated ONLY on-demand via startLiveProbes()
  // (never at document-start, avoiding unnecessary Worker threads, WebGL contexts, and Dawn WebGPU spin-ups on every page/iframe).
  let cachedUaChHigh = null;
  let cachedWebGpuInfo = null, cachedWebGpuChecked = false;
  let cachedBatteryClean = false, cachedBatteryChecked = false;
  let workerTimezoneOk = null, workerGreaseOk = null, workerProbePending = false;
  let cachedWorkerChecked = false, cachedWorkerOk = false, cachedWorkerStatus = '', cachedWorkerSample = '';

  // Native Function.prototype.toString stealth masking using non-constructible ES6 concise methods (no .prototype, passes V8 & CreepJS/BrowserScan checks).
  const origFnToString = Function.prototype.toString;
  // The worker preamble serializes the same factory. Related windows share the weak name map.
  function createHooks() {
    const apply = Reflect.apply, define = Object.defineProperty, descriptor = Object.getOwnPropertyDescriptor;
    const nativeNames = new WeakMap();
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
    function makeNativeGetter(prop, impl) { return makeNativeMethod('get ' + prop, 0, impl); }
    function installToString(win) {
      try {
        const proto = win.Function.prototype, original = proto.toString;
        return replace(proto, 'toString', function () {
          const name = nativeNames.get(this);
          return name === undefined ? apply(original, this, arguments) : 'function ' + name + '() { [native code] }';
        });
      } catch (_) { return false; }
    }
    function replace(target, name, fn) {
      const d = descriptor(target, name);
      if (!d || typeof d.value !== 'function') return false;
      const wrapped = makeNativeMethod(d.value.name || name, d.value.length, fn);
      define(target, name, Object.assign({}, d, {value: wrapped}));
      return target[name] === wrapped;
    }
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
    return {installToString, maskNative, makeNativeMethod, makeNativeGetter, replace, overrideGetter};
  }
  const {installToString, maskNative, makeNativeMethod, makeNativeGetter, replace, overrideGetter} = createHooks();
  statuses.stealth = installToString(g) ? 'installed' : 'failed';
  const noArgs = [];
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
