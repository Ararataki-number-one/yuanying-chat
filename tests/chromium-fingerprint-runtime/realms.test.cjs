const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const asset = fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/chromium-fingerprint.js'), 'utf8');
const token = '__POCKETCHAT_CHROMIUM_FINGERPRINT_CONFIG__';
const render = cfg => asset.replace(token, JSON.stringify(cfg));
const defaults = {
  seed: '1'.repeat(64), desktop: true, chromiumVersion: '158.0.8127.18', osPlatform: 'Windows',
  jsPlatform: 'Win32', webglMode: 'realistic', webgpuVendor: 'nvidia', webgpuArchitecture: 'ada-lovelace',
  webgpuDescription: 'NVIDIA GeForce RTX 4060', timezone: 'America/New_York', locale: 'fr-FR',
  audio: true, clientRects: true
};
const rendered = process.env.POCKETCHAT_RENDERED ? fs.readFileSync(process.env.POCKETCHAT_RENDERED, 'utf8') : render(defaults);
const plain = obj => JSON.parse(JSON.stringify(obj));

const platform = `
  globalThis.stats = {high: 0, gpu: 0, workers: 0, frames: 0};
  globalThis.NavigatorUAData = class {
    get brands() { return [{brand:'Original', version:'1'}]; }
    get mobile() { return true; }
    get platform() { return 'Android'; }
    toJSON() { return {brands:this.brands, mobile:this.mobile, platform:this.platform}; }
    async getHighEntropyValues(hints) {
      stats.high++;
      if (hints === null) throw new TypeError('invalid hints');
      return Object.fromEntries(hints.filter(h => h !== 'denied').map(h => [h, 'Original']));
    }
  };
  globalThis.GPU = class {
    async requestAdapter(options) {
      stats.gpu++;
      return options?.absent ? null : {info:{vendor:'actual'}, id:1, read(){return this.id;}};
    }
  };
  globalThis.WorkerNavigator = globalThis.Navigator = class {
    userAgentData = new NavigatorUAData();
    gpu = new GPU();
  };
  globalThis.navigator = new Navigator();
`;

const windowApis = `
  globalThis.Screen = class {};
  globalThis.screen = new Screen();
  globalThis.matchMedia = query => ({matches:false, media:query});
  globalThis.DOMRect = class {
    constructor(x, y, width, height) { Object.assign(this, {x,y,width,height}); }
  };
  function rect() { return new DOMRect(3, 4, 20, 10); }
  function rects() { return [rect(), new DOMRect(0,0,0,0)]; }
  for (const name of ['Element', 'Range']) {
    globalThis[name] = class {
      getBoundingClientRect() { return this.hidden ? new DOMRect(0,0,0,0) : rect(); }
      getClientRects() { return rects(); }
    };
  }
  globalThis.AudioBuffer = class {
    constructor({length, sampleRate}) { this.length = length; this.sampleRate = sampleRate; this.samples = new Float32Array(length); }
    getChannelData() { return this.samples; }
    copyFromChannel(dest, channel, offset=0) { dest.set(this.samples.subarray(offset, offset + dest.length)); }
  };
  globalThis.AnalyserNode = class {
    getFloatFrequencyData(out) { out.fill(0.25); }
    getFloatTimeDomainData(out) { out.fill(0.25); }
    getByteFrequencyData(out) { out.fill(4); }
    getByteTimeDomainData(out) { out.fill(4); }
  };
  globalThis.HTMLIFrameElement = class {
    style = {};
    constructor() { stats.frames++; this.win = newChild(); }
    get contentWindow() { return this.win; }
    get contentDocument() { return this.win.document; }
  };
  globalThis.document = {
    defaultView: globalThis, body: {appendChild(f){f.parentNode=this;},removeChild(f){f.parentNode=null;}},
    createElement(tag) {
      if (tag === 'iframe') return new HTMLIFrameElement();
      if (tag === 'div') return Object.assign(new Element(), {style:{}});
      return {getContext(){return null;}};
    },
    createRange() { return Object.assign(new Range(), {selectNode(){}}); }
  };
  globalThis.parent = globalThis;
  globalThis.Worker = class {
    constructor(url) { stats.workers++; this.url = url; this.realm = startWorker(this, url); }
    terminate() {}
  };
  globalThis.SharedWorker = class extends Worker {};
`;

// Resolve in-memory Blob URLs synchronously, including the wrapper's importScripts call.
function openPage(script = rendered, hostname = 'host.test', mutateWorker = x => x) {
  const blobs = new Map();
  let seq = 0;
  class Blob { constructor(parts) { this.src = parts.join(''); } }
  class LocalURL extends URL {
    static createObjectURL(blob) {
      const url = 'blob:https://host.test/' + (++seq);
      blobs.set(url, blob.src);
      return url;
    }
    static revokeObjectURL(url) { blobs.delete(url); }
  }
  function startWorker(instance, url) {
    if (!blobs.has(url) || blobs.get(url).includes('await import(')) return null;
    const context = vm.createContext({
      postMessage: data => queueMicrotask(() => instance.onmessage?.({data: mutateWorker(plain(data))})),
      importScripts: original => vm.runInContext(blobs.get(original), context)
    });
    vm.runInContext('globalThis.self = globalThis;' + platform, context);
    vm.runInContext(blobs.get(url), context);
    return vm.runInContext('globalThis', context);
  }
  function makeWindow() {
    const context = vm.createContext({
      DOMException, Blob, URL: LocalURL, startWorker, newChild: makeWindow,
      location: {origin:'https://' + hostname, href:'https://' + hostname + '/', hostname},
      setTimeout(fn, ms) { return setTimeout(fn, ms).unref(); }, clearTimeout
    });
    vm.runInContext(platform + windowApis, context);
    return vm.runInContext('globalThis', context);
  }
  const win = makeWindow();
  win.eval(script);
  return {win, blobs, blob: () => LocalURL.createObjectURL(new Blob(['self.loaded = true;']))};
}

test('rendered asset stays within budget, defers probes and leaves auth context untouched', () => {
  assert.ok(Buffer.byteLength(asset) < 262144);
  assert.ok(!rendered.includes(token));
  const {win} = openPage();
  assert.deepEqual(plain(win.stats), {high:0, gpu:0, workers:0, frames:0});
  const auth = openPage(rendered, 'accounts.google.com').win;
  assert.equal(auth.__pocketchatStartLiveProbes, undefined);
  assert.equal(auth.navigator.userAgentData.platform, 'Android');
  assert.equal(auth.Intl.DateTimeFormat().resolvedOptions().timeZone, Intl.DateTimeFormat().resolvedOptions().timeZone);
});

test('main, contentDocument, nested contentWindow, Worker and SharedWorker agree on UA-CH and WebGPU', async () => {
  const {win, blob} = openPage();
  const frame = new win.HTMLIFrameElement();
  const child = frame.contentDocument.defaultView;
  assert.equal(child, frame.contentWindow);
  const nested = new child.HTMLIFrameElement().contentWindow;
  const dedicated = new win.Worker(blob()).realm;
  const shared = new child.SharedWorker(blob()).realm;
  assert.ok(dedicated.loaded && shared.loaded);
  for (const w of [win, child, nested, dedicated, shared]) {
    const uad = w.navigator.userAgentData;
    const brands = [{brand:'Chromium',version:'158'}, {brand:'Not.A/Brand',version:'24'}, {brand:'Google Chrome',version:'158'}];
    assert.deepEqual(plain(uad.toJSON()), {brands, mobile:false, platform:'Windows'});
    assert.ok(uad.brands instanceof w.Array);
    assert.ok(Object.isFrozen(uad.brands));
    const high = await uad.getHighEntropyValues(['fullVersionList','architecture','denied']);
    assert.deepEqual(plain(high.fullVersionList), brands.map((b, i) => ({brand:b.brand, version:i === 1 ? '24.0.0.0' : '158.0.8127.18'})));
    assert.equal(high.architecture, 'x86');
    assert.equal('denied' in high, false);
    assert.equal('model' in high, false);
    await assert.rejects(uad.getHighEntropyValues(null), {name:'TypeError'});
    const gpu = w.navigator.gpu;
    assert.equal(await gpu.requestAdapter({absent:true}), null);
    const adapter = await gpu.requestAdapter();
    assert.equal(adapter.read(), 1);
    assert.equal(adapter.info, await adapter.requestAdapterInfo());
    assert.equal(adapter.info.description, 'NVIDIA GeForce RTX 4060');
    assert.equal(adapter.info.architecture, 'ada-lovelace');
  }
});

test('configured lists take precedence over dynamic fallback in every realm', async () => {
  const uaBrands = [{brand:'Fixture', version:'12'}], uaFullVersionList = [{brand:'Fixture', version:'12.3.4.5'}];
  const {win, blob} = openPage(render({...defaults, uaBrands, uaFullVersionList}));
  for (const w of [win, new win.HTMLIFrameElement().contentWindow, new win.Worker(blob()).realm]) {
    const uad = w.navigator.userAgentData;
    assert.deepEqual(plain(uad.brands), uaBrands);
    assert.deepEqual(plain((await uad.getHighEntropyValues(['fullVersionList'])).fullVersionList), uaFullVersionList);
  }
});

test('fallback uses destination permutations and full GREASE versions', async () => {
  for (const [version, names, v] of [
    [148, ['Chromium','Google Chrome','Not/A)Brand'], '99'],
    [150, ['Not;A=Brand','Chromium','Google Chrome'], '8'],
    [158, ['Chromium','Not.A/Brand','Google Chrome'], '24'],
    [159, ['Google Chrome','Not/A)Brand','Chromium'], '8'],
    ['invalid', ['Chromium','Not.A/Brand','Google Chrome'], '24']
  ]) {
    const {win, blob} = openPage(render({...defaults, chromiumVersion:version+'.0.1.2'}));
    for (const w of [win, new win.Worker(blob()).realm]) {
      const uad = w.navigator.userAgentData;
      const high = await uad.getHighEntropyValues(['fullVersionList', 'uaFullVersion']);
      assert.equal(high.uaFullVersion, version === 'invalid' ? '158.0.0.0' : version + '.0.1.2');
      assert.deepEqual(plain(uad.brands).map(b=>b.brand), names);
      const i = names.findIndex(name=>name.startsWith('Not'));
      assert.equal(uad.brands[i].version, v);
      assert.equal(high.fullVersionList[i].version, v+'.0.0.0');
    }
  }
});

test('locale defaults, explicit overrides, DST, invalid dates and date strings agree', () => {
  const {win, blob} = openPage();
  for (const w of [win, new win.HTMLIFrameElement().contentWindow, new win.Worker(blob()).realm, new win.SharedWorker(blob()).realm]) {
    const dt = w.Intl.DateTimeFormat;
    for (const key of ['NumberFormat','DateTimeFormat','Collator','RelativeTimeFormat','PluralRules','ListFormat','Segmenter','DisplayNames']) {
      const Ctor = w.Intl[key];
      const opts = key === 'DisplayNames' ? {type:'language'} : undefined;
      assert.match(new Ctor(undefined, opts).resolvedOptions().locale, /^fr\b/);
      assert.match(new Ctor('ja-JP', opts).resolvedOptions().locale, /^ja\b/);
      assert.ok(Ctor.supportedLocalesOf(['de']).length);
    }
    assert.equal(dt().resolvedOptions().timeZone, 'America/New_York');
    assert.equal(new dt('en', Object.freeze({timeZone:'UTC'})).resolvedOptions().timeZone, 'UTC');
    let reads = 0;
    const options = Object.freeze({get timeZone() { reads++; assert.equal(this, options); return 'UTC'; }});
    assert.equal(dt('en', options).resolvedOptions().timeZone, 'UTC');
    assert.equal(reads, 1);
    assert.ok(dt() instanceof dt);
    for (const [instant, offset, stamp] of [
      ['2026-03-08T06:59:59.999Z', 300, 'Sun Mar 08 2026 01:59:59 GMT-0500'],
      ['2026-03-08T07:00:00Z', 240, 'Sun Mar 08 2026 03:00:00 GMT-0400'],
      ['2026-01-01T00:00:00Z', 300, 'Wed Dec 31 2025 19:00:00 GMT-0500']
    ]) {
      const date = new w.Date(instant);
      assert.equal(date.getTimezoneOffset(), offset);
      assert.ok(date.toString().startsWith(stamp), date.toString());
      assert.equal(date.toString(), date.toDateString() + ' ' + date.toTimeString());
      for (const key of ['toLocaleString','toLocaleDateString','toLocaleTimeString']) {
        assert.equal(date[key](), new Date(instant)[key]('fr-FR', {timeZone:'America/New_York'}));
        assert.equal(date[key]('en-GB',{timeZone:'UTC'}), new Date(instant)[key]('en-GB',{timeZone:'UTC'}));
      }
    }
    assert.ok(Number.isNaN(new w.Date(NaN).getTimezoneOffset()));
    assert.equal(new w.Date(NaN).toString(), 'Invalid Date');
  }
});

test('timezone only, locale only and system settings preserve unrelated defaults', () => {
  const zone = openPage(render({timezone:'Asia/Kathmandu'})).win;
  const date = new zone.Date('2026-01-01T00:00:00Z');
  assert.equal(date.getTimezoneOffset(), -345);
  assert.match(date.toString(), /05:45:00 GMT\+0545/);
  const lang = openPage(render({locale:'de-DE'})).win;
  assert.equal(lang.Intl.DateTimeFormat().resolvedOptions().timeZone, Intl.DateTimeFormat().resolvedOptions().timeZone);
  assert.match(lang.Intl.NumberFormat().resolvedOptions().locale, /^de\b/);
  const system = openPage(render({})).win;
  assert.equal(new system.Date(0).toString(), new Date(0).toString());
});

test('blank frame audio and all four analysers match without repeated noise', () => {
  const {win} = openPage(), frame = new win.HTMLIFrameElement(), child = frame.contentWindow;
  const sample = w => {
    const b = new w.AudioBuffer({length:64, sampleRate:48000});
    const out = new win.Float32Array(64);
    b.copyFromChannel(out,0);
    assert.equal(out.filter(Boolean).length, 1);
    const live = b.getChannelData(0);
    assert.deepEqual([...live], [...out]);
    assert.deepEqual([...win.AudioBuffer.prototype.getChannelData.call(b,0)], [...out]);
    b.copyFromChannel(out,0);
    assert.deepEqual([...live], [...out]);
    const analyser = new w.AnalyserNode();
    const data = [[...out]];
    for (const name of ['getFloatTimeDomainData','getFloatFrequencyData','getByteTimeDomainData','getByteFrequencyData']) {
      const bytes = name.includes('Byte');
      const dest = bytes ? new w.Uint8Array(32) : new w.Float32Array(32);
      analyser[name](dest);
      assert.equal(dest.filter(v => v !== (bytes ? 4 : 0.25)).length, 1);
      data.push([...dest]);
    }
    return data;
  };
  assert.deepEqual(sample(win), sample(child));
  assert.deepEqual(sample(child), sample(frame.contentDocument.defaultView));
});

test('Element and Range offsets match for bounding, list indexing, item and iteration, preserving hidden rects', () => {
  const {win} = openPage(), child = new win.HTMLIFrameElement().contentWindow;
  const expected = plain(new win.Element().getBoundingClientRect());
  assert.notEqual(expected.x, 3);
  for (const w of [win,child]) for (const key of ['Element','Range']) {
    const el = new w[key](), list = el.getClientRects();
    for (const rect of [el.getBoundingClientRect(), list[0], list.item(0), [...list][0]]) {
      assert.ok(rect instanceof w.DOMRect);
      assert.deepEqual(plain(rect), expected);
    }
    el.hidden = true;
    for (const rect of [list[1], el.getBoundingClientRect()]) assert.deepEqual(plain(rect), {x:0,y:0,width:0,height:0});
  }
});

test('module worker wrappers parse and network workers are passed through', () => {
  const {win, blobs, blob} = openPage();
  for (const Ctor of [win.Worker, win.SharedWorker]) {
    const worker = new Ctor(blob(), {type:'module'});
    const js = blobs.get(worker.url);
    assert.match(js, /await import\(/);
    execFileSync(process.execPath,['--input-type=module','--check'],{input:js});
    assert.equal(new Ctor('https://host.test/worker.js').url,'https://host.test/worker.js');
  }
});

test('deferred self-test reports alignment and detects a mismatching worker', async () => {
  for (const corrupt of [false,true]) {
    const {win} = openPage(rendered, 'host.test', d => corrupt ? {...d, brands:[], offset:160} : d);
    const observe = () => win.__pocketchatChromiumFingerprintObserve().environment;
    const before = observe();
    assert.equal(before.workerGuardChecked, false);
    assert.equal(win.stats.workers, 0);
    assert.equal(win.stats.high, 0);
    assert.equal(win.stats.gpu, 0);
    for (const key of ['iframeGuardOk','iframeUaChOk','iframeClientRectsOk','iframeAudioOk','dateOffsetOk']) assert.equal(before[key], true, key);
    win.__pocketchatStartLiveProbes();
    await new Promise(resolve => setImmediate(resolve));
    const after = observe();
    assert.equal(after.uaChFullVersionListOk,true);
    assert.equal(after.workerGuardChecked,true);
    assert.equal(after.workerTimezoneOk,!corrupt);
    assert.equal(after.workerGreaseOk,!corrupt);
    assert.equal(after.workerGuardOk,!corrupt,after.workerSample);
    assert.equal(win.stats.workers,1);
  }
});

test('independently initialized blank frames use the inherited origin and verify guard behavior', () => {
  const {win} = openPage();
  const create = win.newChild;
  let damaged = false;
  win.newChild = () => {
    const child = create();
    child.origin = win.location.origin;
    child.location = {protocol:'about:', origin:'null', href:'about:blank'};
    child.eval(rendered);
    if (damaged) {
      child.AudioBuffer.prototype.copyFromChannel = () => {};
      child.Range.prototype.getClientRects = () => [];
    }
    return child;
  };
  for (damaged of [false, true]) {
    const env = win.__pocketchatChromiumFingerprintObserve().environment;
    assert.equal(env.iframeAudioOk, !damaged);
    assert.equal(env.iframeClientRectsOk, !damaged);
    assert.equal(env.iframeGuardOk, !damaged);
  }
});

test('a blocked worker releases probe URLs and never claims a successful check', () => {
  const {win, blobs} = openPage();
  win.startWorker = () => { throw new DOMException('blocked', 'SecurityError'); };
  win.__pocketchatStartLiveProbes();
  const env = win.__pocketchatChromiumFingerprintObserve().environment;
  assert.equal(env.workerGuardStatus, 'csp-blocked');
  assert.equal(env.workerGuardOk, false);
  assert.equal(blobs.size, 0);
});
