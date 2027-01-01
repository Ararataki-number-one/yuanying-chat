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
  for (const key of ['WebGLRenderingContext', 'WebGL2RenderingContext']) {
    globalThis[key] = class {
      extensions = ['WEBGL_compressed_texture_etc', 'WEBGL_compressed_texture_etc1',
        'WEBGL_compressed_texture_astc', 'WEBGL_compressed_texture_pvrtc',
        'WEBKIT_WEBGL_compressed_texture_pvrtc', 'WEBGL_compressed_texture_s3tc', 'WEBGL_debug_renderer_info'];
      limits = {3379:32768, 34076:8192, 34024:32768, 36347:4096, 36349:512, 35658:16384, 35657:2048};
      getExtension(key) {
        return this.extensions.some(x => x.toLowerCase() === key.toLowerCase()) ? {key} : null;
      }
      getSupportedExtensions() { return this.extensions.slice(); }
      getParameter(key) {
        if (this.lost) return null;
        return key === 3386 ? new Int32Array([32768,8192]) : this.limits[key] ?? null;
      }
      getShaderPrecisionFormat(stage, kind) {
        if (this.lost) return null;
        return kind === 0x8df0 ? {rangeMin:14, rangeMax:14, precision:10} : {rangeMin:255, rangeMax:255, precision:52};
      }
    };
  }
  globalThis.TextMetrics = class {
    constructor(width) { this.value = width; }
    get width() { return this.value; }
    get actualBoundingBoxRight() { return this.value; }
  };
  globalThis.CanvasRenderingContext2D = class {
    measureText(text) { return new TextMetrics(text.length * 5); }
  };
  globalThis.OffscreenCanvas = class {};
  globalThis.OffscreenCanvasRenderingContext2D = class extends CanvasRenderingContext2D {};
  globalThis.originalMeasure = CanvasRenderingContext2D.prototype.measureText;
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
  globalThis.SpeechSynthesis = class {
    voices = ['en-US', 'fr-CA', 'fr-FR', 'fr-FR'].map(lang =>
      ({name:'Android TTS ' + lang, voiceURI:'com.android.tts', lang, localService:true, default:false}));
    getVoices() { return this.voices.slice(); }
  };
  globalThis.speechSynthesis = new SpeechSynthesis();
  globalThis.MediaDevices = class {
    rows = ['videoinput','audiooutput','videoinput','audioinput'].map(kind =>
      ({kind, label:'', deviceId:'hardware', groupId:'group'}));
    async enumerateDevices() {
      if (this.denied) throw new DOMException('blocked', 'NotAllowedError');
      return this.rows;
    }
  };
  navigator.mediaDevices = new MediaDevices();
  globalThis.FontFaceSet = class extends Set {
    check(spec, text) {
      if (spec === 'invalid') throw new SyntaxError();
      return text !== 'loading';
    }
  };
  document.fonts = new FontFaceSet();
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
  assert.ok(Buffer.byteLength(asset) <= 124000);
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

const profile = {...defaults, canvas:true, webglVendor:'NVIDIA', webglRenderer:'ANGLE (NVIDIA)'};
const mobile = {...profile, desktop:false, osPlatform:'Android', jsPlatform:'Linux armv8l'};

function frames(win) {
  const child = new win.HTMLIFrameElement().contentDocument.defaultView;
  return [win, child, new child.HTMLIFrameElement().contentWindow];
}

test('desktop WebGL1/2 use consistent extension, precision and safe capability ceilings including workers', () => {
  const {win, blob} = openPage(render(profile));
  for (const w of [...frames(win), new win.Worker(blob()).realm, new win.SharedWorker(blob()).realm]) {
    for (const Context of [w.WebGLRenderingContext, w.WebGL2RenderingContext]) {
      const gl = new Context();
      const allowed = gl.extensions.slice(-2);
      assert.deepEqual(plain(gl.getSupportedExtensions()), plain(allowed));
      for (const name of gl.extensions.slice(0,-2)) assert.equal(gl.getExtension(name.toUpperCase()), null);
      for (const name of allowed) assert.equal(gl.getExtension(name).key, name);
      assert.equal(gl.getParameter(37446), profile.webglRenderer);
      for (const [key, target] of [[3379,16384],[34076,8192],[34024,16384],[36347,1024],[36349,512],
        [35658,4096],[35657,2048]]) assert.equal(gl.getParameter(key), target);
      const dims = gl.getParameter(3386);
      assert.ok(dims instanceof w.Int32Array);
      dims[0] = 0;
      assert.deepEqual([...gl.getParameter(3386)], [16384,8192]);
      assert.deepEqual(plain(gl.getShaderPrecisionFormat(35633,0x8df2)), {rangeMin:127,rangeMax:127,precision:23});
      assert.equal(gl.getShaderPrecisionFormat(35632,0x8df0).precision,10);
      assert.equal(gl.getShaderPrecisionFormat(35632,0x8df5).precision,52);
      gl.lost = true;
      assert.equal(gl.getParameter(3379), null);
      assert.equal(gl.getShaderPrecisionFormat(35633,0x8df2), null);
    }
  }
});

test('mobile and off modes retain native GPU capabilities, block mode still hides debug info', () => {
  for (const cfg of [mobile, {...profile,webglMode:'off'}, {...profile,webglMode:'block'}]) {
    for (const w of frames(openPage(render(cfg)).win)) {
      const gl = new w.WebGLRenderingContext();
      assert.ok(gl.getExtension('WEBGL_compressed_texture_etc'));
      assert.ok(gl.getSupportedExtensions().includes('WEBGL_compressed_texture_astc'));
      assert.equal(gl.getParameter(3379),32768);
      assert.equal(gl.getShaderPrecisionFormat(35633,0x8df2).precision,52);
      assert.equal(!!gl.getExtension('WEBGL_debug_renderer_info'),cfg.webglMode !== 'block');
    }
  }
});

test('locale voices keep a selectable native object and never disclose Android engine identifiers', () => {
  for (const [cfg, engine] of [[profile,'Microsoft'], [{...profile,osPlatform:'macOS'},'Apple'],
    [{...profile,osPlatform:'Linux'},'Google'], [mobile,'Google']]) {
    for (const w of frames(openPage(render(cfg)).win)) {
      const synth = w.speechSynthesis;
      const rows = synth.getVoices();
      assert.ok(rows instanceof w.Array);
      assert.equal(rows.length,1);
      const voice = rows[0];
      assert.equal(voice,synth.voices[2]);
      assert.equal(voice.name, engine + ' fr-FR');
      assert.equal(voice.voiceURI,voice.name);
      assert.equal(voice.lang,'fr-FR');
      assert.equal(voice.default,true);
      rows.pop();
      assert.equal(synth.getVoices()[0],voice);
      const available = synth.voices;
      synth.voices = [];
      assert.equal(synth.getVoices().length,0);
      synth.voices = [available[0]];
      assert.equal(synth.getVoices().length,0);
      synth.voices = [available[1]];
      assert.equal(synth.getVoices()[0].lang,'fr-FR');
    }
  }
});

test('media enumerations normalize unlabelled hardware, respect permissions and preserve granted IDs', async () => {
  for (const cfg of [profile,mobile]) for (const w of frames(openPage(render(cfg)).win)) {
    const devices = w.navigator.mediaDevices;
    const rows = await devices.enumerateDevices();
    assert.ok(rows instanceof w.Array);
    const expected = ['audioinput','videoinput','audiooutput'].map(kind => ({deviceId:'',kind,label:'',groupId:''}));
    assert.deepEqual(plain(rows),expected);
    rows.pop();
    assert.deepEqual(plain(await devices.enumerateDevices()),expected);
    devices.rows[0].label = 'camera';
    assert.equal(await devices.enumerateDevices(),devices.rows);
    devices.rows = devices.rows.slice(-1);
    assert.deepEqual(plain(await devices.enumerateDevices()),[expected[0]]);
    devices.rows = [];
    assert.equal((await devices.enumerateDevices()).length,0);
    devices.denied = true;
    await assert.rejects(devices.enumerateDevices(),{name:'NotAllowedError'});
  }
});

test('sub-pixel TextMetrics keep native measureText, zero widths and deterministic values in related frames', () => {
  for (const cfg of [profile,mobile]) {
    const {win, blob} = openPage(render(cfg));
    const values = [...frames(win), new win.Worker(blob()).realm].map(w => {
      const ctx = new w.CanvasRenderingContext2D();
      assert.equal(ctx.measureText,w.originalMeasure);
      assert.equal(ctx.measureText('').width,0);
      const text = ctx.measureText('test');
      assert.ok(text instanceof w.TextMetrics);
      assert.ok(Math.abs(text.width - 20) < 0.0001 && text.width !== 20);
      assert.equal(text.actualBoundingBoxRight,text.width);
      assert.equal(new w.OffscreenCanvasRenderingContext2D().measureText('test').width,text.width);
      for (let i=0; i<100; i++) assert.equal(ctx.measureText('test').width,text.width);
      return text.width;
    });
    assert.equal(new Set(values).size,1);
  }
  const {win} = openPage(render({...profile,canvas:false}));
  assert.equal(new win.CanvasRenderingContext2D().measureText('test').width,20);
});

test('font checks defer to dynamic webfonts, loading, fallback lists and syntax errors on every platform', () => {
  for (const [cfg,local,foreign] of [[profile,'Segoe UI','Roboto'],[mobile,'Roboto','Segoe UI'],
    [{...profile,osPlatform:'macOS'},'Menlo','Calibri'],[{...profile,osPlatform:'Linux'},'Ubuntu','Menlo']]) {
    for (const w of frames(openPage(render(cfg)).win)) {
      const fonts = w.document.fonts;
      const spec = 'italic 700 16px "' + foreign + '"';
      assert.equal(fonts.check('16px ' + local),true);
      assert.equal(fonts.check(spec),false);
      assert.equal(fonts.check(spec + ', sans-serif'),true);
      assert.equal(fonts.check('16px ExampleWebFont'),true);
      assert.throws(() => fonts.check('invalid'),{name:'SyntaxError'});
      const web = {family:'"' + foreign + '"'};
      fonts.add(web);
      assert.equal(fonts.check(spec),true);
      assert.equal(fonts.check(spec,'loading'),false);
      fonts.delete(web);
      assert.equal(fonts.check(spec),false);
    }
  }
});

test('auth pages and inherited auth frames retain native media, text, fonts and GPU behavior', async () => {
  const win = openPage(render(profile),'accounts.google.com').win;
  const host = openPage(render(profile)).win;
  const frame = new host.HTMLIFrameElement();
  frame.win.location = {protocol:'about:',ancestorOrigins:['https://accounts.google.com']};
  const blank = new host.HTMLIFrameElement();
  blank.win.location = {protocol:'about:',hostname:''};
  blank.win.document.referrer = 'https://accounts.google.com/auth';
  for (const w of [win,frame.contentWindow,blank.contentDocument.defaultView]) {
    assert.equal(w.speechSynthesis.getVoices().length,4);
    assert.equal((await w.navigator.mediaDevices.enumerateDevices()).length,4);
    assert.equal(new w.CanvasRenderingContext2D().measureText('test').width,20);
    assert.equal(w.document.fonts.check('12px Roboto'),true);
    assert.equal(new w.WebGLRenderingContext().getParameter(3379),32768);
  }
});
