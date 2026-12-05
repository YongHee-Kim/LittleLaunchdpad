# 03 Instruments: how Tonalics makes its sounds

Research for a new instruments menu with a tuner, harmonica, kalimba, drum kit, piano and handpan. It records how [tonalics.com](https://tonalics.com/) produces each sound so we can rebuild the same sounds natively on Android. The work to do is in [tasks.md](tasks.md).

## Source and licence

The findings come from the site's production JavaScript bundles, downloaded on 2026-12-05 from `/play/kalimba`, `/play/harmonica`, `/play/piano`, `/play/drums`, `/play/handpan`, the home page tuner and `/pitch-processor.js`. The bundle file names change with every deploy. If the site needs to be checked again, search the bundles for the Turbopack module ids below.

| Part | Module id | Exported name |
| --- | --- | --- |
| Shared instrument engine | 20200 | `PlayEngine`, `buildRoom` |
| Kalimba voice | 85276 | `lamellophone` |
| Harmonica voice | 93403 | `harmonica`, `HARMONICS` |
| Harmonica holes, keyboard sizes | 3391 | `HARMONICA_HOLES`, `HARMONICA_KEYS`, `KEYBOARD_SIZES` |
| Kalimba sizes and keys | 23904 | `KALIMBA_SIZES`, `KALIMBA_KEYS` |
| Drum renderer | 79500 | `renderSound`, `variantsFor`, `RENDER_RATE` |
| Drum kit layout and grooves | 69541 | `GEOMETRY`, `DRUM_SOUNDS`, `GROOVES`, `hitTest` |
| Drum kit player | 52974 | unnamed class in the drums page |
| Piano voice and renderer | inline in the play-page config chunk | `voice` of the `piano` config |
| Handpan voice | inline in the play-page config chunk | `voice` of the `handpan` config |
| Tuner engine | `TunerEngine` export, plus `/pitch-processor.js` | `TunerEngine`, `detectPitch` |

The site's terms say its articles, design and code are copyrighted. This document describes techniques and parameter values in our own words so we can write our own Kotlin. Do not paste or transliterate the site's code into the app. The techniques themselves are standard: additive and modal synthesis, filtered noise and YIN pitch detection. Decision D1 in [tasks.md](tasks.md) records the approach: our own native Kotlin, tested against renders of the site's own code so the sound stays faithful to theirs.

No audio files are involved. Every instrument is synthesized at run time in the browser. Nothing has to be downloaded or licensed apart from the parameters.

## Summary

| Instrument | Technique | When the sound is made | Polyphony |
| --- | --- | --- | --- |
| Kalimba | Harmonic oscillator through a closing low-pass filter, a sine "clang" partial at 6.267 times the pitch, and a band-passed noise click | Real time in Web Audio. Each note is fixed once struck, so it can be pre-rendered | 16 |
| Handpan | Three sine modes at 1, 2 and 3 times the pitch with separate decays, plus a low-passed noise touch | Real time in Web Audio. Each note can be pre-rendered | 26 |
| Harmonica | Sustained additive tone with 24 harmonics, breath-dependent filter and pitch, looping band-passed breath noise, optional throat vibrato and downward bends | Real time. It must stay real time because the note lasts while the finger is held | 12 |
| Piano | Offline modal synthesis: up to 64 inharmonic partials, two or three detuned strings, multi-rate rendering and a hammer-noise transient. Dampers and the sustain pedal act at playback | Rendered per note into a buffer, cached in an LRU cache and pre-warmed around each played note | 32, with a 40-note damper limit |
| Drum kit | Offline modal synthesis for drums, clouds of decaying partials for cymbals and filtered noise bursts. A seeded random generator gives repeatable takes | Rendered per sound into 2 or 3 round-robin variants at 48 kHz, then played as samples | Unlimited. An open hi-hat is choked by the next hi-hat hit |
| Tuner | YIN pitch detection on 4096-sample frames every 2048 samples, a median of 3 readings, three-frame note confirmation and an eased needle. It also plays a reference tone | Live microphone | Not applicable |

## Shared engine (`PlayEngine`)

Every melodic instrument (kalimba, handpan, harmonica and piano) plays through one bus.

```
voice → per-note gain ─┬─ dry gain = cos(mix·π/2) ──────────────────┐
                       └─ wet gain = sin(mix·π/2) → convolver ───────┴→ compressor → master gain → output
```

- Default settings: master volume 0.8 and reverb mix 0.24. Both are user settings.
- Reverb impulse response: mono, 0.9 s of white noise multiplied by `(1 − t/T)^2.2`, generated again for each audio context. Web Audio's convolver normalizes it (see [Web Audio behaviour to match](#web-audio-behaviour-to-match)).
- Compressor: threshold −10 dB, knee 8 dB, ratio 9, attack 3 ms and release 120 ms.
- Voice limit: each voice type has a `maxVoices` value, 16 by default. When a new note would exceed it, the oldest sounding note is released.
- Voice interface: `strike(freq, velocity 0..1, time, {sustain?, vibrato?})` returns a handle with `endsAt`, `release(time)` and, for the harmonica, `bend(cents, time)`. Note frequency is `440 · 2^((midi − 69)/12)`.
  - `sustain` is a length in seconds, used by song playback. The voice schedules its own release at `time + sustain` as soon as it starts. Live touches pass no `sustain` and call `release` when the finger lifts.
  - The engine's constructor turns throat vibrato on, but the play page turns it off before the first note.
- A play-along metronome click is a sine blip at 2 kHz on the downbeat and 1.4 kHz otherwise. It rises from 0.0001 to 0.2 or 0.12 in 1.5 ms and decays in 30 or 22 ms.

The drum kit uses its own bus. See [Drum kit](#drum-kit).

## Web Audio behaviour to match

A native port only sounds the same if it reproduces these browser behaviours.

- **Biquad Q.** Web Audio `lowpass` and `highpass` filters read Q in decibels: `α = sin(ω0) / (2·10^(Q/20))`. `bandpass`, `peaking` and `notch` filters read a linear Q: `α = sin(ω0)/(2Q)`. A lowpass with "Q 0.6" is therefore slightly resonant, not overdamped. The drum renderer uses its own biquad with linear Q and constant-0-dB-peak band-pass.
- **PeriodicWave normalization.** With default options, the browser scales the generated single-cycle waveform so its peak is 1. Build the wavetable from the harmonic amplitudes, then divide by its maximum absolute sample.
- **Convolver normalization** (`normalize = true` by default). `scale = 10^(−58/20) · (44100 / sampleRate) / max(rms(IR), 0.000125)`, where `10^(−58/20) ≈ 0.001259`, where the RMS covers all IR samples in all channels. Without this scale, the reverb level will be wrong by tens of decibels.
- **DynamicsCompressor.** Chrome's implementation adds automatic make-up gain, roughly `(1 / compressed gain at full scale)^0.6`, and a 6 ms look-ahead. Match the loudness against reference recordings instead of assuming a textbook compressor.
- **AudioParam automation.**
  - `setValueAtTime` sets a step.
  - `exponentialRampToValueAtTime(v1, t1)` follows `v0·(v1/v0)^((t−t0)/(t1−t0))` from the previous event.
  - `setTargetAtTime(target, t0, τ)` follows `target + (v0 − target)·e^(−(t−t0)/τ)`.
  - `cancelAndHoldAtTime` freezes the current value, but only when a later event is pending. With nothing scheduled after it, it does nothing.
  - A ramp always starts from the previous event's time and value, not from the moment it is scheduled. Code that wants a ramp to start now has to schedule the current value first. See the harmonica's release below.
  - Chromium forgets old events. Once the last event is more than 1.5 render quanta (128 frames each) in the past, and it is not a `setTargetAtTime`, the timeline keeps only that last event.
  - Chromium computes `setTargetAtTime` four samples at a time with its own step constants, so a sample-exact port must do the same.
  - Every envelope below uses these shapes. Values of 0.0001 stand in for silence because exponential ramps cannot reach 0.

## Kalimba

Kalimba notes use the `lamellophone` voice, which the tongue-drum lessons also use.

**Shared per audio context**

- Wavetable: a sine series with amplitudes 1, 0.34, 0.14, 0.062, 0.03 and 0.014 for harmonics 1 to 6, normalized to a peak of 1.
- A 0.12 s white-noise buffer.

**Per strike** (`f` = frequency, `v` = velocity)

| Element | Recipe |
| --- | --- |
| Shared values | Ring time `u = clamp(900/f, 0.55, 4.2)` s. Random detune uniform in ±3 cents, shared by the body and the clang. Level `d = v·(0.92 + 0.16·rnd)`. |
| Body | Wavetable oscillator at `f` with that detune → low-pass with Q 0.6 in dB. The cutoff starts at `min(9f, 0.45·sr)` and ramps exponentially to `max(1.6f, 200 Hz)` over `0.75·u`. Gain rises exponentially from 0.0001 to `0.34·d` in 6 ms, then falls exponentially to 0.0001 at `u`. |
| Tine clang | Only if `6.267f < 0.42·sr`. A sine at `6.267·f`, the second bending mode of a clamped bar, with the same detune. Gain rises exponentially from 0.0001 to `0.085·d` in 4 ms, falls to 0.0001 at 0.13 s and stops at 0.2 s. |
| Click | 20 ms of the noise buffer from a random offset of 0 to 0.1 s → band-pass at `min(3.5f, 0.4·sr)` with Q 1.1 → gain `0.06·d`, falling exponentially to 0.0001 in 12 ms. |
| Stop and release | The note stops at `u + 0.05` s. Release, used only when a voice is stolen, is a 60 ms exponential fade. |

**Note layout**

- Major scale, plus a key shift in semitones: C 0, B −1, B♭ −2, A −3, G −5, F +5 and D +2.
- Sizes: 7 (C4–B4), 8 (C4–C5), 10 (C4–E5), 17 (C4–E6, the default) and 21 (F3–E6).

**Native note.** All levels scale with `d`, so velocity can be applied as playback gain on a buffer rendered at full level. Render 3 variants per note with different detune and noise offsets and play them round-robin.

## Handpan

The handpan uses the `pan` voice. Its modes are the fundamental, the octave and the compound fifth, which is how handpan fields are tuned.

**Shared per audio context:** a 60 ms white-noise buffer.

**Per strike**

| Element | Recipe |
| --- | --- |
| Shared values | Ring time `s = clamp(1900/f, 2.4, 12)` s. Level `o = v·(0.9 + 0.2·rnd)`. |
| Modes | Three sines: ratio 1 at level 0.34 with decay ×1, ratio 2 at 0.15 with ×0.62, and ratio 3 at 0.075 with ×0.4. Skip a mode if `f·ratio ≥ 0.45·sr`. Each rises exponentially from 0.0001 to `level·o` in `0.014/ratio` s, then falls exponentially to 0.0001 at `s·decay` s. |
| Touch | 50 ms of noise from a random offset of 0 to 5 ms → low-pass at `min(4f, 0.35·sr)` with Q 0.7 in dB → gain `0.035·o`, falling exponentially to 0.0001 in 50 ms. |
| Release | A 220 ms exponential fade. |

**Scales.** Each scale has a ding plus 8 tone fields ascending from the start note. Intervals are relative to the ding.

| Scale | Ding | Fields | Intervals |
| --- | --- | --- | --- |
| D Kurd (default) | D3 | A3 B♭3 C4 D4 E4 F4 G4 A4 | natural minor 0 2 3 5 7 8 10 |
| D Celtic Minor | D3 | A3 C4 D4 E4 F4 G4 A4 C5 | 0 2 3 5 7 10 |
| D Hijaz | D3 | A3 B♭3 C♯4 D4 E4 F4 G4 A4 | harmonic minor 0 2 3 5 7 8 11 |
| E Amara | E3 | B3 D4 E4 F♯4 G4 A4 B4 D5 | 0 2 3 5 7 10 |
| E Equinox | E3 | G3 B3 C4 D4 E4 F♯4 G4 B4 | 0 2 3 7 8 10 |

## Harmonica

The harmonica voice is the only melodic voice that must stay real time. The note sounds for as long as the hole is held, up to 14 s.

**Harmonic table:** 24 sine amplitudes. `h1 = 1`. For n ≥ 2, `hn = 0.9 / n^0.8 · e^(−(n−2)/14)`. A note uses harmonics up to the largest count `N ≤ 24` with `f·N < 0.45·sr`. Cache one wavetable per `N` and normalize each one.

**Per strike** (`v` = breath strength 0..1)

| Element | Recipe |
| --- | --- |
| Shared values | Attack `m = clamp(9/f, 0.012, 0.07)` s. Detune `−4·v` cents, so a harder breath plays flatter. |
| Tone path | Wavetable oscillator → low-pass at `min(0.45·sr, 2400·2.8333^v)` Hz, which is 2.4 to 6.8 kHz, with Q 0.6 in dB → peaking EQ at 1600 Hz, Q 1.1, +3 dB → envelope gain rising exponentially from 0.0001 to `0.14·(0.55 + 0.45v)` over `m`, then held → bend gain 1 → vibrato gain 1. |
| Breath noise | A 2 s noise buffer, looped from a random start of 0 to 1.5 s → band-pass at `min(0.4·sr, max(1800, 3f))` with Q 0.8 → gain rising exponentially from 0.0001 to `0.03v` in 10 ms, then falling exponentially to `0.006v` at `m + 0.06` s and held. |
| Throat vibrato | Off by default. A sine LFO at `5.2·(0.93 + 0.14·rnd)` Hz. Its depth on the vibrato gain approaches 0.28 and its depth on oscillator detune approaches 7 cents. Both start at 0.22 s with a 0.08 s time constant. |
| Release | `cancelAndHoldAtTime`, then both envelopes ramp exponentially to 0.0001 in 35 ms, and sources stop 20 ms later. This fades properly only during the attack. After the attack, nothing is scheduled after the release, so the hold does nothing, the ramp starts from the end of the attack, and the tone falls to about 0.0001 within one quantum: an abrupt cut. The app holds the current level first, so it always fades over 35 ms ([design.md](design.md#the-release)). |
| Bend | Downward only, `c ≤ 0`. Detune approaches `−4v + c` with a 14 ms time constant. Low-pass cutoff approaches `base·0.8^(−c/100)`, and the bend gain approaches `0.9^(−c/100)`, both with a 20 ms time constant. |

**Layout.** A 10-hole Richter harmonica in C. Other keys shift every note: G −5, A♭ −4, A −3, B♭ −2, B −1, D♭ +1, D +2, E♭ +3, E +4, F +5 and F♯ +6.

| Hole | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Blow MIDI | 60 | 64 | 67 | 72 | 76 | 79 | 84 | 88 | 91 | 96 |
| Draw MIDI | 62 | 67 | 71 | 74 | 77 | 81 | 83 | 86 | 89 | 93 |
| Blow, just-tuning cents | 0 | −14 | +2 | 0 | −14 | +2 | 0 | −14 | +2 | 0 |
| Draw, just-tuning cents | +2 | 0 | −14 | +2 | −31 | +4 | −14 | +2 | −31 | +4 |

- Equal tuning is the default. Just tuning applies the cents offsets in the table.
- The higher reed in a hole can bend down by `|draw − blow| − 1` semitones. That gives draw bends on holes 1–4 and 6, and blow bends on holes 8–10.

## Piano

The piano renders each note offline into a buffer. The renderer is pure arithmetic with a seeded random generator, so the same note always produces the same samples.

**Buffer length:** `clamp(4.8·2^(−(midi−60)/16), 0.8, 6)` s.

**Partials.** For k = 1…64, stop at the first partial at or above `min(0.45·sr, 16 kHz)`.

| Quantity | Formula |
| --- | --- |
| Inharmonicity | `B = 3.2e−4·2^((midi−60)/8.5) + 6e−5·2^((45−midi)/9)` |
| Partial frequency | `f_k = k·f·√((1 + B·k²) / (1 + B))` |
| Level | `1/√(1 + (f_k/fc)^4) · |sin(0.12·k·π)| · f_k²/(f_k² + 6400) / k^p`, where `fc = 2200·2^((midi−36)/30)` and `p = clamp(0.9 + (midi−36)/34, 0.9, 2)`. The sine term is the comb from a hammer striking at 0.12 of the string length, and the next term is a high-pass near 80 Hz. |
| Decay rate | `6.91 / clamp(13·2^(−(midi−60)/13), 0.6, 20) + 5e−9·(2π·f_k)²` per second |
| Cut-off | Drop partials quieter than 0.003 of the loudest one. |

**Strings and two-stage decay**

- String count by rounded MIDI note: 1 string up to 28, 2 strings up to 46, otherwise 3.
- Prompt share: 0.5, 0.65 or 0.72 for 1, 2 or 3 strings. Detune scale: 0, 0.45 or 0.7.
- Each partial becomes two resonators:
  - Prompt sound: level × share, decay × 2.2.
  - Aftersound: level × (1 − share), normal decay, detuned by `detuneScale·(0.5 + rnd)·(±1)` cents.
- The random generator is Park–Miller (`x = 48271·x mod (2^31 − 1)`), seeded with `round(100·f) + 1`.

**Rendering.** Each resonator is a decaying sine produced by the two-pole recursion `y[n] = 2r·cos(ω)·y[n−1] − r²·y[n−2]`, where `r = e^(−decay/rate)`. It runs for `6.3/decay` s.

To save work, the renderer uses three rates:

1. Render partials below `sr/32` at `sr/4`.
2. Upsample ×2 with the 4-tap half-band interpolator `(9(x0 + x1) − x−1 − x2)/16`.
3. Add partials below `sr/12` at `sr/2`.
4. Upsample ×2 again.
5. Add the remaining partials at full rate.

**Hammer noise.** Applied over the first 90 ms.

- Source: noise through a one-pole low-pass with coefficient `min(0.5, 2π·min(3200, 700 + 0.6f)/sr)`.
- Envelope: a 1 ms linear fade-in, then `e^(−t/τ)` with τ = 20 ms below MIDI 48 and 11 ms otherwise.
- Level: `peak·(0.035 + 0.05·clamp((midi−60)/48, 0, 1))·3`.

**Final buffer:** normalize to a peak of 0.85, then apply a raised-cosine fade over the last 15%.

**Playback per strike** (`u = clamp(v, 0.05, 1)`)

- Chain: buffer → low-pass at `min(0.45·sr, 600 + 17000·u²)` with Q 0.5 in dB → gain `0.6·u^1.4` → damper gain → bus.
- Damper on release: approaches 0 with τ = `clamp(0.09·2^(−(midi−40)/30), 0.03, 0.11)` s, and the source stops after 8τ. Notes above MIDI 89 have no damper and ring to the end of the buffer.
- Sustain pedal down: notes keep ringing and remember their release time. Pedal up damps them at that time, or immediately if it has passed.
- When more than 40 notes are sounding, the oldest is damped. The engine limit of 32 voices also applies.

**Cache.** Buffers are keyed by `round(100·f)` in an LRU cache with a 110 s audio budget, which is about 21 MB of float samples at 48 kHz. After each strike, notes within ±7 semitones (26–4300 Hz) are rendered in idle time. A note that is not cached when struck is rendered synchronously.

**Sizes:** 25 (C3–C5), 37 (C3–C6), 49 (C2–C6), 61 (C2–C7, the default), 73 (E1–E7), 76 (E1–G7) and 88 (A0–C8).

## Drum kit

Every drum sound is rendered offline at 48 kHz into a float array. The renderer does not use Web Audio, so its output can be reproduced exactly for testing.

**Seed:** mulberry32, seeded with the 32-bit FNV-1a hash of the string `"<kit>:<sound>:<variant>"`.

**Takes:** 3 variants per sound, but 2 for `crash`, `ride`, `bell` and `hhOpen`. Playback cycles through them round-robin.

### Building blocks

| Block | What it does |
| --- | --- |
| Modal bank | Adds decaying sines `{f, amp, τ}` until −80 dB, which is `τ·ln(10⁴)` s. Each amplitude is multiplied by `e^(−1/(τ·sr))` per sample. Partials at or above `0.47·sr` are skipped. With `bloom`, the amplitude is also multiplied by `(1 − e^(−t/bloom))`. With a glide `{ratio, τ}`, the frequency starts at `ratio·f` and settles to `f` exponentially with time constant τ, using a phase accumulator. |
| Noise burst | White noise through a chain of RBJ biquads. Low-pass and high-pass use the cookbook coefficients. Band-pass is the constant-0-dB-peak form. Q is linear, and cutoffs are clamped to `0.45·sr`. The level decays as `amp·e^(−t/τ)` and may start with a `(1 − e^(−t/attack))` swell. It lasts `τ·ln(10⁴)` s. |
| Membrane set | Modes at `f0·ratio·(1 ± 0.3% jitter)`, with amplitude `amp·(0.9 + 0.2·rnd)`. |
| Cymbal cloud | `n` partials spaced logarithmically from `lo` to `hi`, each at a jittered position. Amplitude is `amp·exp(−½·(ln(f/peak)/width)²)·(0.45 + 0.55·rnd)`. Time constant is `min(τMax, τ1k·(f/1000)^(−τExp))·(0.75 + 0.5·rnd)`. Bloom grows with position. |
| Metal cluster | Electro kit only. Six square waves at 205.3, 304.4, 369.6, 522.7, 540 and 800 Hz, optionally scaled, are summed and divided by 6. The sum goes through a band-pass at Q 1.1 and two high-passes at Q 0.7, then an exponential decay. This is the classic 808 cymbal. |
| Soft clip | `tanh(x·drive) / tanh(drive)` |
| Finish | Normalize the peak to the sound's level, then fade out linearly over the last 30 ms. |

### Sounds in the acoustic kits

In the recipes below, `f`, `r`, `τ` and the other symbols are the kit parameters from the next table. "Noise" entries use the noise-burst block.

| Sound | Recipe |
| --- | --- |
| Kick | Modes at ratios 1, 1.5, 2.1 and 2.6, keeping only the first `modes` of them. Amplitudes are 1, 0.32, 0.16 and 0.08. Time constants are τ, 0.4τ, 0.25τ and 0.18τ. Glide `{glide, 28 ms}`. Noise: low-pass 5.2 kHz and high-pass 500 Hz at `0.55·beater`, 4.5 ms. Noise: band-pass 2.6 kHz, Q 1.2, at `0.35·beater`, 9 ms. Noise: two low-passes at 160 Hz, Q 0.8, at `1.4·thump`, 30 ms. Soft clip with drive 1.4. |
| Snare and rim | Membrane ratios 1, 1.594, 2.136, 2.296, 2.653, 2.918, 3.156 and 3.501. Amplitudes are 1, 0.62, 0.48, 0.42, 0.3, 0.24, 0.2 and 0.15, multiplied by 1.25 for a rimshot. Time constants are 0.16, 0.11, 0.09, 0.08, 0.07, 0.06, 0.05 and 0.05 s, multiplied by `ring`. Glide `{1.07, 12 ms}`. Wires: noise through a 1.7 kHz high-pass and a 9.5 kHz low-pass at `0.95·wires`, τ `wireTau`, attack 1.2 ms. Wire tail: noise through a 3.5 kHz high-pass at `0.1·wires`, τ `2.4·wireTau`. Stick: noise through a band-pass at 3.6 kHz, Q 0.8, at 1.1 and 4 ms for a rimshot, otherwise 0.55 and 2.8 ms. A rimshot also adds noise through a band-pass at 1.3 kHz, Q 1.4, at 0.8 and 18 ms, plus rim modes at 880, 1515, 2330, 3710 and 5220 Hz with amplitudes 0.3, 0.26, 0.22, 0.16 and 0.1 and time constants 70, 50, 45, 35 and 25 ms. Soft clip with drive 1.2. |
| Toms | Ratios 1, 1.5, 1.98, 2.44, 2.9 and 3.4, amplitudes 1, 0.5, 0.32, 0.2, 0.12 and 0.08, and time constants `τtom/(1 + 0.85k)` for mode k = 0…5. Glide `{tomGlide, 45 ms}`. Noise: band-pass 2.8 kHz, Q 0.9, at 0.4, 4 ms. Noise: low-pass at `3·f`, Q 0.7, at 0.35, 20 ms. Soft clip with drive 1.2. |
| Hi-hat closed and open | Cloud: n 70, from `lo` to 17 kHz, centred on the kit's hi-hat `peak`, width 0.8, amplitude 0.14. For the open hat, τ1k 0.9, τExp 0.3 and τMax 0.7. For the closed hat, 0.06, 0.2 and 0.05. Noise through a 6.5 kHz high-pass and 16 kHz low-pass at 0.9, with τ 0.34 open or 0.028 closed. The open hat adds noise through a band-pass at 4.2 kHz, Q 1.2, at 0.35, 90 ms. Stick: noise through a band-pass at 8.5 kHz, Q 0.9, at 0.6, 3 ms. |
| Hi-hat pedal | Noise through a band-pass at 1.15 kHz, Q 1.6, at 0.9, 11 ms. Cloud: n 40, from `2·lo` to 15 kHz, width 0.7, τ1k 0.05, τExp 0.4, τMax 0.03, amplitude 0.1. Noise through a 7 kHz high-pass at 0.3, 18 ms. |
| Crash | Cloud: n 96, from `lo` to 15.5 kHz, width 1.25, τ1k as the kit parameter, τExp 0.45, τMax 3, amplitude 0.1, bloom 20 ms. Wash: noise through a 3 kHz high-pass and 14 kHz low-pass at 0.32, τ `0.7·τ1k`, attack 4 ms. Stick: noise through a band-pass at 5.5 kHz, Q 0.7, at 0.6, 8 ms. |
| Ride and bell | Cloud: n 80, from `lo` to 13 kHz, width 1.1, τExp 0.4, τMax 4, amplitude 0.035 for the bell and 0.05 for the ride. The bell adds modes at `bell·(1, 1.47, 1.95, 2.61, 3.2, 3.87, 4.6)` with amplitudes `0.5·(1, 0.8, 0.7, 0.55, 0.45, 0.35, 0.3)` and time constants 2.6, 2.2, 1.8, 1.5, 1.2, 1 and 0.8 s. The ride adds a ping cloud: n 14, from `0.7·ping` to `1.8·ping`, width 0.4, τ1k 0.9, τExp 0.6, τMax 0.6, amplitude 0.3. Both add a wash of noise through a 4.2 kHz high-pass at 0.08, 1.6 s, and a stick of noise through a band-pass at 6 kHz, Q 0.9, at 0.45 for the bell or 0.55 for the ride, 3 ms. |

### Kit parameters

| Parameter | Studio | Jazz |
| --- | --- | --- |
| Kick: f0, glide, τ, modes, beater, thump | 54 Hz, 1.9, 0.3 s, 3, 1, 1 | 68 Hz, 1.35, 0.55 s, 4, 0.55, 0.5 |
| Snare: f0, ring, wires, wireTau | 188 Hz, 1, 1, 0.13 s | 255 Hz, 1.5, 0.7, 0.1 s |
| Tom pitches: tom1, tom2, floor | 148, 112, 80 Hz | 196, 158, 118 Hz |
| Tom time constants | 0.42, 0.52, 0.72 s | 0.6, 0.7, 0.95 s |
| Tom glide | 1.1 | 1.05 |
| Hi-hat: lo, peak | 2400, 7500 Hz | 1900, 6000 Hz |
| Crash: lo, peak, τ1k | 300 Hz, 4200 Hz, 1.5 s | 240 Hz, 3200 Hz, 1.9 s |
| Ride: lo, peak, τ1k, bell, ping | 380 Hz, 3600 Hz, 2.4 s, 740 Hz, 3400 Hz | 300 Hz, 2800 Hz, 3.2 s, 640 Hz, 3000 Hz |

**Electro kit.** A drum machine, rendered without random jitter apart from its noise.

| Sound | Recipe |
| --- | --- |
| Kick | A 48 Hz sine with τ 0.5 and glide `{3.2, 45 ms}`. A click of noise through a 3 kHz low-pass at 0.25, 2 ms, always seeded with 7. Soft clip with drive 2.2. |
| Snare | Partials at 185 Hz (0.8, 70 ms) and 330 Hz (0.45, 50 ms) with glide `{1.25, 10 ms}`. Noise through a 1.3 kHz high-pass and 11 kHz low-pass at 0.95, 130 ms. Soft clip with drive 1.3. |
| Rim | Partials at 1720 Hz (0.8, 9 ms) and 470 Hz (0.6, 16 ms). Noise through a 2 kHz high-pass at 0.4, 2 ms. Soft clip with drive 2. |
| Toms | A sine at 150, 112 or 82 Hz with τ 0.32, 0.38 or 0.5 s and glide `{1.6, 60 ms}`. Noise through a 4 kHz low-pass at 0.12, 4 ms. Soft clip with drive 1.5. |
| Hi-hats | Metal cluster with high-pass 7 kHz. Band-pass 10 kHz, or 8 kHz for the pedal. τ is 0.32 s open, 35 ms closed and 14 ms pedal. |
| Crash | Metal cluster with band-pass 8.2 kHz, high-pass 5 kHz, scale 1.02 and τ 0.75 s, plus noise through a 6 kHz high-pass at 0.25, 0.6 s. |
| Ride | Metal cluster with band-pass 6.2 kHz, high-pass 4.5 kHz, scale 1.3 and τ 0.8 s, plus noise through a 7 kHz high-pass at 0.1, 0.5 s. The bell adds partials at 540 Hz (0.5, 0.5 s), 800 Hz (0.5, 0.45 s) and 1620 Hz (0.2, 0.3 s). |

### Lengths and peak levels

| Sound | kick | snare | rim | hhClosed | hhOpen | hhPedal | tom1 | tom2 | floor | crash | ride | bell |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Studio length (s) | 0.8 | 0.7 | 0.6 | 0.25 | 1.5 | 0.2 | 1.3 | 1.6 | 2.2 | 3.6 | 4.2 | 3.6 |
| Jazz length (s) | 1.1 | 0.8 | 0.6 | 0.25 | 1.5 | 0.2 | 1.8 | 2 | 2.6 | 4.4 | 5 | 3.6 |
| Electro length (s) | 1.4 | 0.5 | 0.2 | 0.25 | 1 | 0.2 | 0.9 | 1 | 1.2 | 2.2 | 2.4 | 1.4 |
| Peak level | 0.95 | 0.86 | 0.95 | 0.42 | 0.4 | 0.3 | 0.8 | 0.82 | 0.86 | 0.55 | 0.4 | 0.42 |

### Player and bus

**Per hit** (`v` = velocity, clamped to 0.05–1)

- Choose the next round-robin take.
- Except in the electro kit, change the playback rate randomly by up to ±0.6%.
- Chain: low-pass at `900 + 19000·v²` Hz with Q 0.5 in dB → gain `0.18 + 0.82·v^1.5` → the sound's stereo pan.
- Any hi-hat hit chokes a ringing open hi-hat: its gain approaches 0 with a 12 ms time constant, and it stops 100 ms later.

**Pans**

| kick | snare and rim | tom1 | tom2 | floor | hi-hat | hi-hat pedal | crash | ride and bell |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 0 | −0.22 | −0.18 | +0.16 | +0.38 | −0.48 | −0.45 | −0.36 | +0.42 |

**Bus**

- Each pan feeds a dry gain of `1 − 0.45·room` and a wet gain of `0.9·room`. Room defaults to 0.18.
- Reverb impulse response: stereo, 0.7 s of noise multiplied by `(1 − t/T)^3`, with a 60-sample fade-in.
- Compressor: threshold −8 dB, knee 6 dB, ratio 12, attack 1 ms, release 100 ms. Master volume 0.8.
- The audio context is created with the interactive latency hint.

**Hit zones** on the 1000 × 760 drawing. `r` is the distance from a circle's centre divided by its radius.

| Piece | Sound and velocity |
| --- | --- |
| Snare | Rimshot at velocity 1 if `r ≥ 0.86`, including hits up to 1.06 of the radius. Otherwise velocity 0.92 if `r < 0.55` and 0.8 elsewhere. |
| Toms | Velocity 0.92 if `r < 0.55`, otherwise 0.78. Hits up to 1.06 of the radius count. |
| Hi-hat | Open if `r ≥ 0.62`, otherwise closed. Velocity 0.85. |
| Ride | Bell if `r ≤ 0.3`. Velocity 0.85. |
| Crash | Velocity 0.95 if `r > 0.6`, otherwise 0.8. |
| Kick and hi-hat pedal | Velocity 0.9. |

**Grooves.** Rock, pop, funk, half-time, hip-hop, shuffle, jazz, bossa and reggae patterns use 12 or 16 steps. Cell levels map to velocities 0.32, 0.78 and 1. Grooves are optional for our app.

## Tuner

**Microphone input.** The site captures the microphone with echo cancellation, noise suppression and automatic gain control turned off. It runs detection in an AudioWorklet, or every 60 ms on the main thread as a fallback.

**Detection (YIN)**

- Frames of 4096 samples, analysed every 2048 samples. The integration window and maximum lag are both 2048.
- Silence gate: reject a frame whose RMS is below `minRms = 10^((−35 − sensitivity·0.4)/20)`. Sensitivity defaults to 70, which gives −63 dBFS, or about 0.0007.
- Steps:
  1. Compute the difference function `d(τ)`.
  2. Normalize it with the cumulative mean.
  3. Starting from `τ ≥ max(2, ⌊sr/4500⌋)`, take the first dip below 0.12 and follow it down to its local minimum. If no dip crosses 0.12, use the global minimum.
  4. Compute `clarity = 1 − cmndf(τ)` and reject the frame if clarity is below 0.9.
  5. Refine τ by parabolic interpolation on the raw `d`, not on the normalized function.
  6. Accept frequencies from 20 to 5000 Hz.

**Display pipeline**

1. Take the median of the last 3 frequencies.
2. Convert to cents relative to concert A, which defaults to 440 Hz and can be set from 400 to 500. Drop readings more than 60 cents outside MIDI 12–119.
3. Find the nearest note under the chosen temperament. Equal temperament is the default.
4. Accept a different note only after it has been nearest for 3 consecutive frames.
5. Clamp the deviation to ±50 cents for the note ruler and ±42 cents for the needle. On each animation frame, move both 16% of the way toward their targets.
6. The note is "in tune" when it is within the tolerance, which defaults to ±10 cents and can be set from 1 to 15.
7. Smooth the displayed frequency: move it 45% of the way toward each new reading, or jump if the reading is more than 6 Hz away. Update it at most every 50 ms.
8. Show a no-signal hint after 6 s without a reading.

**Reference tone**

- Oscillator: cosine series with amplitudes 1, 0.35, 0.18, 0.08 and 0.04, normalized → low-pass at 5 kHz with the default Q → gain → output. It bypasses the reverb and compressor.
- Start: gain rises linearly from 0 to 0.18 in 40 ms.
- Changing the note: the frequency glides with a 20 ms time constant.
- Stop: a linear fade over 60 ms.

## Native strategy

These choices are the starting point for [tasks.md](tasks.md).

- **Pre-render where the site's notes are fixed.** Kalimba and handpan notes, piano notes and drum hits do not depend on how long the finger stays down. Render them into float buffers on a background thread, keep 2 or 3 variants of each and play them through a simple sample voice with gain, a low-pass filter, a damper and pan. Only the harmonica and the tuner's reference tone need real-time oscillators.
- **One small mixer.** Use a Kotlin render thread writing float PCM to an `AudioTrack` in low-latency mode with `USAGE_GAME`. Run the bus there: dry and wet sends, convolution reverb, compressor and master gain. Measure tap-to-sound latency on the child's device. Move only the mixer to Oboe through the NDK if the latency is poor. The voice and renderer code stays in Kotlin either way.
- **Reverb.** A real-time partitioned FFT convolver over the 0.9 s impulse response costs about 35 million floating-point operations per second at 48 kHz, which is affordable. It treats every instrument the same, including the harmonica and damped piano tails. If it proves too heavy, bake the reverb into pre-rendered notes instead. Both the per-hit chain and the convolver are linear, so baking gives the same result for everything except damped piano tails.
- **Tuner input.** Use `AudioRecord` with the `UNPROCESSED` source where the device supports it, and `VOICE_RECOGNITION` otherwise. The YIN loop costs about 4 million multiply-adds per hop, about 100 million per second, so run it off the UI thread. An FFT-based difference function can reduce the cost if an older tablet struggles. It needs the `RECORD_AUDIO` permission, which a parent has to grant.
