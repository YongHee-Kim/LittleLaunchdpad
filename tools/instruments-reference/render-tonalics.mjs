// Renders reference audio from tonalics.com's own instrument code, so the native Kotlin
// synthesizers can be checked against what the site really plays.
//
//   cd tools/instruments-reference && npm install && npm run harmonica
//
// What it does, for each scenario in app/src/test/resources/instruments/<instrument>/scenarios.json:
//   1. Downloads the site's current JavaScript bundles (nothing from the site is stored in Git).
//   2. Opens a blank page in a local Chromium browser (Edge or Chrome) and registers the
//      bundles there, then takes the site's PlayEngine and the instrument's voice unchanged.
//   3. Replaces Math.random with mulberry32(seed), points the engine at an OfflineAudioContext
//      and plays the scenario's notes as live touches, the way the site's key handler does:
//      strike() when a finger goes down, bend() for each bend and release() when it lifts.
//      Each event runs at a suspend() on its 128-frame quantum, as live input reaches a
//      running AudioContext. Sound goes through the site's full chain: voice, reverb,
//      compressor and master gain.
//   4. Writes out/<instrument>/<scenario>.f32 (raw little-endian float32, left channel) and a
//      .wav copy for listening, plus reference-fingerprints.json next to scenarios.json.
//
// Set TONALICS_BROWSER to a Chromium executable if Edge and Chrome are not in their usual places.

import { chromium } from 'playwright-core';
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, '..', '..');
const SITE = 'https://tonalics.com';

// Which page carries each instrument, and how to recognise the modules in its bundles.
const INSTRUMENTS = {
  harmonica: {
    page: '/play/harmonica',
    voiceMarker: 'id:"harmonica",maxVoices',
    voiceExport: 'harmonica',
  },
};
const ENGINE_MARKER = '"PlayEngine",0,class';

const BROWSERS = [
  process.env.TONALICS_BROWSER,
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  '/usr/bin/google-chrome',
  '/usr/bin/chromium',
].filter(Boolean);

async function main() {
  const name = process.argv[2];
  const instrument = INSTRUMENTS[name];
  if (!instrument) throw new Error(`Usage: node render-tonalics.mjs <${Object.keys(INSTRUMENTS).join('|')}>`);

  const resourceDir = join(repo, 'app', 'src', 'test', 'resources', 'instruments', name);
  const config = JSON.parse(readFileSync(join(resourceDir, 'scenarios.json'), 'utf8'));
  const outDir = join(here, 'out', name);
  mkdirSync(outDir, { recursive: true });

  const { engineChunk, voiceChunk } = await fetchBundles(instrument);
  const executablePath = BROWSERS.find((p) => existsSync(p));
  const browser = await chromium.launch({ headless: true, ...(executablePath ? { executablePath } : { channel: 'chrome' }) });
  const fingerprints = { source: SITE + instrument.page, renderedAt: new Date().toISOString(), browser: browser.version(), scenarios: {} };
  try {
    const page = await browser.newPage();
    await page.setContent('<!doctype html><title>reference</title>');
    await page.addScriptTag({ content: TURBOPACK_STUB });
    await page.addScriptTag({ content: engineChunk });
    if (voiceChunk !== engineChunk) await page.addScriptTag({ content: voiceChunk });
    await page.addScriptTag({ content: PAGE_RENDERER });

    for (const scenario of config.scenarios) {
      const base64 = await page.evaluate(
        ([cfg, scn, voiceExport]) => window.renderScenario(cfg, scn, voiceExport),
        [config, scenario, instrument.voiceExport],
      );
      const samples = new Float32Array(Buffer.from(base64, 'base64').buffer.slice(0));
      writeFileSync(join(outDir, `${scenario.name}.f32`), Buffer.from(samples.buffer));
      writeFileSync(join(outDir, `${scenario.name}.wav`), wav(samples, config.sampleRate));
      fingerprints.scenarios[scenario.name] = fingerprint(samples, config.sampleRate, scenario);
      console.log(`${scenario.name}: ${samples.length} frames, peak ${peak(samples).toFixed(4)}`);
    }
  } finally {
    await browser.close();
  }
  writeFileSync(join(resourceDir, 'reference-fingerprints.json'), JSON.stringify(fingerprints) + '\n');
  console.log(`Wrote ${outDir} and ${join(resourceDir, 'reference-fingerprints.json')}`);
}

/** Finds the bundles that hold PlayEngine and the instrument voice on the instrument's page. */
async function fetchBundles(instrument) {
  const html = await get(SITE + instrument.page);
  const urls = [...new Set(html.match(/\/_next\/static\/chunks\/[A-Za-z0-9_.-]+\.js/g) ?? [])];
  const chunks = await Promise.all(urls.map((u) => get(SITE + u)));
  const engineChunk = chunks.find((c) => c.includes(ENGINE_MARKER));
  const voiceChunk = chunks.find((c) => c.includes(instrument.voiceMarker));
  if (!engineChunk || !voiceChunk) {
    throw new Error('The site no longer ships PlayEngine or the voice where expected; update the markers in render-tonalics.mjs.');
  }
  return { engineChunk, voiceChunk };
}

async function get(url) {
  const res = await fetch(url, { headers: { 'User-Agent': 'Mozilla/5.0 (reference renderer)' } });
  if (!res.ok) throw new Error(`${url}: HTTP ${res.status}`);
  return res.text();
}

// Collects Turbopack chunk registrations instead of running them, so a module can be
// instantiated on its own later.
const TURBOPACK_STUB = `
  window.__factories = new Map();
  globalThis.TURBOPACK = { push(entry) {
    for (let i = 1; i < entry.length; i++) {
      if (typeof entry[i] === 'function' && typeof entry[i - 1] === 'number') window.__factories.set(entry[i - 1], entry[i]);
    }
  } };
  window.__findModule = (marker) => {
    for (const [id, factory] of window.__factories) if (factory.toString().includes(marker)) return window.__load(id);
    throw new Error('module not found: ' + marker);
  };
  window.__load = (id) => {
    const exports = {};
    const api = {
      s(list) {
        for (let i = 0; i < list.length;) {
          if (list[i + 1] === 0) { exports[list[i]] = list[i + 2]; i += 3; }
          else if (typeof list[i + 1] === 'function') { Object.defineProperty(exports, list[i], { get: list[i + 1], enumerable: true }); i += 2; }
          else throw new Error('unexpected export list');
        }
      },
      i() { throw new Error('module ' + id + ' has dependencies'); },
    };
    window.__factories.get(id)(api);
    return exports;
  };
`;

// Runs one scenario inside the page with the site's own PlayEngine and voice. Touches are played
// live: the offline render suspends at each touch's render quantum, and the page then calls
// strike, bend or release at the context's current time, as the site's touch handlers do. Within
// one quantum, events run in scenario order: note by note, and for each note down, bends, up.
const PAGE_RENDERER = `
  window.renderScenario = async (cfg, scn, voiceExport) => {
    let state = cfg.seed | 0;
    Math.random = () => {
      state = (state + 0x6D2B79F5) | 0;
      let t = state;
      t = Math.imul(t ^ (t >>> 15), t | 1);
      t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
    const { PlayEngine } = window.__findModule('"PlayEngine",0,class');
    const voice = window.__findModule('id:"' + voiceExport + '",maxVoices')[voiceExport];
    const sr = cfg.sampleRate;
    const ctx = new OfflineAudioContext(2, Math.round(scn.seconds * sr), sr);
    window.AudioContext = function () { return ctx; };
    const engine = new PlayEngine(voice, cfg.volume, cfg.reverb);
    engine.start();
    engine.setPlaying({ vibrato: !!scn.vibrato });

    const byFrame = new Map();
    const at = (seconds, run) => {
      const frame = Math.round((seconds * sr) / 128) * 128;
      if (!byFrame.has(frame)) byFrame.set(frame, []);
      byFrame.get(frame).push(run);
    };
    for (const note of scn.notes) {
      const freq = 440 * Math.pow(2, (note.midi + (note.cents ?? 0) / 100 - 69) / 12);
      let handle = null;
      at(note.down, () => { handle = engine.strike(freq, note.velocity ?? 1, undefined, {}); });
      for (const bend of note.bends ?? []) at(bend.at, () => handle.bend(bend.cents, ctx.currentTime));
      at(note.up, () => handle.release(ctx.currentTime));
    }
    const late = [];
    for (const [frame, runs] of byFrame) {
      // Half a frame later than the boundary, because Chromium rounds a suspend time down to a quantum.
      ctx.suspend((frame + 0.5) / sr).then(() => {
        const drift = Math.round(ctx.currentTime * sr) - frame;
        if (drift !== 0) late.push(drift);
        for (const run of runs) run();
        ctx.resume();
      });
    }
    const rendered = await ctx.startRendering();
    if (late.length) throw new Error('events landed off their quantum: ' + late.join(','));
    const bytes = new Uint8Array(rendered.getChannelData(0).buffer);
    let binary = '';
    for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
    return btoa(binary);
  };
`;

// Fingerprint: the same measurements HarmonicaFidelityTest computes from the Kotlin render.
//   rms: the level of each 10 ms window in dB.
//   harmonics: for each note, the levels of harmonics 1 to 10 in a 4096-sample periodic Hann
//   window centred min(0.3 s, half the touch) after the touch. Each level is the highest
//   windowed-DFT magnitude within 1.2% of the nominal harmonic, searched in 1/8-bin steps,
//   so the voice's small detune and vibrato do not move a partial out of the measurement.
function fingerprint(x, sampleRate, scenario) {
  const win = Math.round(sampleRate / 100);
  const rms = [];
  for (let w = 0; (w + 1) * win <= x.length; w++) {
    let sum = 0;
    for (let i = w * win; i < (w + 1) * win; i++) sum += x[i] * x[i];
    rms.push(round2(10 * Math.log10(sum / win + 1e-12)));
  }
  const n = 4096;
  const harmonics = scenario.notes.map((note) => {
    const f0 = 440 * Math.pow(2, (note.midi + (note.cents ?? 0) / 100 - 69) / 12);
    const centre = Math.round((note.down + Math.min(0.3, (note.up - note.down) / 2)) * sampleRate);
    const levels = [];
    for (let k = 1; k <= 10; k++) levels.push(round2(harmonicLevel(x, centre - n / 2, n, sampleRate, k * f0)));
    return levels;
  });
  return { rms, harmonics };
}

function harmonicLevel(x, start, n, sampleRate, freq) {
  const step = sampleRate / n / 8;
  let best = 0;
  for (let f = freq * 0.988; f <= freq * 1.012; f += step) best = Math.max(best, toneMagnitude(x, start, n, f / sampleRate));
  return 20 * Math.log10(best + 1e-12);
}

function toneMagnitude(x, start, n, cyclesPerSample) {
  let re = 0, im = 0, wsum = 0;
  for (let i = 0; i < n; i++) {
    const w = 0.5 * (1 - Math.cos((2 * Math.PI * i) / n));
    const v = x[start + i] * w;
    const a = 2 * Math.PI * cyclesPerSample * i;
    re += v * Math.cos(a);
    im -= v * Math.sin(a);
    wsum += w;
  }
  return (2 * Math.hypot(re, im)) / wsum;
}

const round2 = (v) => Math.round(v * 100) / 100;
const peak = (x) => x.reduce((m, v) => Math.max(m, Math.abs(v)), 0);

function wav(samples, sampleRate) {
  const data = Buffer.alloc(samples.length * 2);
  for (let i = 0; i < samples.length; i++) data.writeInt16LE(Math.max(-32768, Math.min(32767, Math.round(samples[i] * 32767))), i * 2);
  const header = Buffer.alloc(44);
  header.write('RIFF', 0); header.writeUInt32LE(36 + data.length, 4); header.write('WAVE', 8);
  header.write('fmt ', 12); header.writeUInt32LE(16, 16); header.writeUInt16LE(1, 20); header.writeUInt16LE(1, 22);
  header.writeUInt32LE(sampleRate, 24); header.writeUInt32LE(sampleRate * 2, 28); header.writeUInt16LE(2, 32); header.writeUInt16LE(16, 34);
  header.write('data', 36); header.writeUInt32LE(data.length, 40);
  return Buffer.concat([header, data]);
}

main().catch((error) => {
  console.error(error);
  process.exit(1);
});
