# 03 Instruments: tasks

These tasks rebuild the Tonalics sounds described in [sound-synthesis.md](sound-synthesis.md) as native Android code. The harmonica is built; [design.md](design.md) describes its screen and how its sound is checked against the site. The other instruments have not been started.

Put new code under `app/src/main/java/com/littlelaunchpad/app/instruments/agent/`, following the file-ownership rule in the root README.

## Decisions

| # | Decision | Outcome |
| --- | --- | --- |
| D1 | Licence. The site's code is copyrighted. | Decided: we write our own native Kotlin from the recipes, and no site code ships in the app. To stay respectful of the site's sound, every instrument is tested against renders made with the site's own code (T11). |
| D2 | Which variants a young child sees | Decided as recommended: kalimba 17-key in C, handpan D Kurd, studio drum kit, a two-octave piano (25 keys, C3–C5), harmonica in C with equal tuning, no bends and vibrato off, and the tuner with its reference tone. The other variants can come later from parent settings. |
| D3 | Microphone access for the tuner | Deferred until the tuner is built. The earlier suggestion: a parent grants `RECORD_AUDIO` once, and without it the tuner offers only the reference tone. |
| D4 | Music player interaction | Decided: opening an instrument takes audio focus, which stops music that is still playing. The player has no pause, so the song starts again from its beginning. |

## Order

```
T1 output engine ─→ T2 DSP blocks ─→ T3 bus ─→ T4 sample voice and cache ─┬→ T5 kalimba (do first: proves the whole pipeline)
                                                                         ├→ T6 handpan
                                                                         ├→ T7 drum kit
                                                                         └→ T8 piano
                                     T3 ──────────────────────────────────→ T9 harmonica (real time)
T1 ──────────────────────────────────────────────────────────────────────→ T10 tuner
T11 verification runs alongside T5–T10.  T12 menu design can start at any time; wiring it up comes last.
```

## T1: Audio output engine

`InstrumentAudioOutput` and `PlayEngine` in `instruments/agent/audio/` cover this task for the harmonica.

- [x] Open an `AudioTrack` with stereo float PCM.
  - Use the device's native sample rate from `AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE`.
  - Use `PERFORMANCE_MODE_LOW_LATENCY` and `USAGE_GAME`.
  - Start with two bursts of `PROPERTY_OUTPUT_FRAMES_PER_BUFFER` and grow by one burst when the device underruns.
- [x] Render on a dedicated thread at `THREAD_PRIORITY_URGENT_AUDIO`. The mix reuses its buffers; starting a voice still creates objects.
- [x] Pass commands from the UI thread to the render thread through a lock-free queue. Strike, release, bend and silence are done; each applies at the start of the next 128-frame quantum, as live input does in the browser. Control, volume and reverb-mix commands come with the instruments that need them.
- [ ] Define the voice interface:
  - [x] `render`, `release(time)`, `bend` and `endsAt`.
  - [x] Per-instrument `maxVoices`. A new note beyond the limit releases the oldest voice.
  - [ ] An optional group, where a new note releases the previous note in the same group. The harmonica does not use groups.
- [x] Start when the screen starts and stop when it stops, so nothing plays in the background.

**Done when**

- A voice plays. The harmonica is built but has not been tried on a device yet.
- The measured tap-to-sound latency on the child's device is recorded in this folder. If it is poor, move only the mixer to Oboe through the NDK.
- 32 simultaneous voices play without underruns on that device.

## T2: DSP building blocks that behave like Web Audio

- [x] Parameter automation: a port of Chromium's `AudioParam` timeline, including how it forgets past events and its four-sample `setTargetAtTime` steps.
- [ ] Biquad filter with Web Audio rules: Q in decibels for low-pass and high-pass, linear Q for band-pass and peaking, and peaking gain in decibels. These four types are done. The drum renderer's linear-Q variant is not.
- [x] Wavetable oscillator built from a sine harmonic series, with Chromium's band-limited tables and peak normalization. It accepts a frequency, a detune in cents and a modulated detune for vibrato. Cosine series come with the tuner.
- [ ] Shared noise buffers and mulberry32 are done. FNV-1a and Park–Miller are not.
- [ ] Soft clip, peak normalization and fade helpers.

The harmonica's fidelity test checks these blocks together against the site's output, which is stricter than the closed-form checks below.

**Done when** JVM unit tests confirm:

- Biquad coefficients match the Web Audio spec formulas.
- Ramp and target curves match their closed forms.
- Every wavetable peaks at 1.
- The random generators produce known sequences.

## T3: Bus with reverb, compressor and master gain

- [x] Melodic instrument bus: equal-power dry and wet sends with a default mix of 0.24.
- [ ] Drum bus: a dry gain of `1 − 0.45·room` and a wet gain of `0.9·room` with room at 0.18, plus a stereo pan per sound.
- [ ] Impulse response generation. The melodic one is done:
  - Melodic: mono, 0.9 s, shaped by `(1−t)^2.2`.
  - Drums: stereo, 0.7 s, shaped by `(1−t)^3`, with a 60-sample fade-in.
  - Both: apply Web Audio's convolver normalization.
- [x] Partitioned FFT convolver in Kotlin with no added latency: 128-frame blocks for the first 1024 samples, then 1024-frame blocks.
- [ ] Compressor ported from Chrome's `DynamicsCompressor`: knee, ratio, attack, release, 6 ms look-ahead and automatic make-up gain. The melodic preset is done; the drum preset is not.
- [x] Master gain of 0.8. Volume changes come later with their settings.

**Done when**

- The bus's CPU cost is measured on the child's device. Not yet done.
- Output levels are within about 1 dB of the reference recordings from T11. The harmonica is within 0.01 dB.

## T4: Pre-rendered sample voice and render cache

- [ ] One background render worker with a priority queue. Notes needed now go before warm-up work.
- [ ] Cache keyed by instrument, note and variant, evicted least-recently-used by total seconds of audio. Each instrument has its own budget; the piano's is 110 s.
- [ ] On a cache miss at strike time, render synchronously as the site does.
- [ ] Sample voice:
  - Playback rate with linear interpolation, to cover the ±0.6% drum jitter and 48 kHz drum buffers on 44.1 kHz devices.
  - Per-voice gain and optional Web-Audio-style low-pass filter.
  - Damper envelope and release fade.
  - Pan.
  - Round-robin variants.

**Done when**

- Rendered buffers play at the correct pitch on 44.1 kHz and 48 kHz output.
- The first strike after a screen opens stays within the latency budget from T1.

## T5: Kalimba (start here)

- [ ] Renderer for the `lamellophone` recipe. Render 3 variants per note at velocity 1, each with its own detune and click offset, and apply velocity as gain.
- [ ] Voice stealing with a 60 ms fade and a limit of 16 voices.
- [ ] Note map with every size and key, defaulting to the 17-key kalimba in C.

**Done when**

- C4, G4 and E6 sound the same as the site's recordings from T11.
- A glissando across all 17 tines plays without glitches.

## T6: Handpan

- [ ] Renderer for the three modes and the touch noise, with 3 variants per note. Release over 220 ms. Limit 26 voices.
- [ ] Scale table including the ding, defaulting to D Kurd.

**Done when** D3 (the ding), A3 and A4 match the reference recordings.

## T7: Drum kit

- [ ] Offline renderer:
  - The building blocks.
  - All 12 sounds for the studio, jazz and electro kits.
  - The seed scheme, variant counts, peak normalization and fade-out.
- [ ] Player:
  - The per-hit filter and gain chain.
  - Hi-hat choke and per-sound pans.
  - The drum bus preset.
- [ ] Render every take of the selected kit when the screen opens. The studio kit is about 49 s of audio, or roughly 9 MB as 32-bit floats.
- [ ] Hit zones for rimshot, open hi-hat and ride bell. The alternative is simpler pads for a toddler; decide this in T12.
- [ ] Optional later: the groove patterns.

**Done when** every studio-kit sound and variant matches the site's output fingerprint from T11.

The reverted sample-based kit from commit 459b755 is not needed for this task.

## T8: Piano

- [ ] Renderer:
  - Inharmonic partials and the per-string split into prompt sound and aftersound.
  - Multi-rate rendering with ×2 half-band upsampling.
  - Hammer noise.
  - Normalization and the cosine tail fade.
  - Park–Miller seeding.
- [ ] Cache with a 110 s LRU budget. After a strike, warm notes within ±7 semitones. When the screen opens, render the visible keys.
- [ ] Playback:
  - Velocity-dependent low-pass filter and gain.
  - Damper time constants, with no dampers above MIDI 89.
  - Sustain pedal.
  - Damp the oldest note when more than 40 are sounding, with an engine limit of 32 voices.
- [ ] Measure the render time per note on the child's device. A0 is the worst case, with a 6 s buffer.

**Done when**

- C2, C4 and C6 match the site's output fingerprints.
- Low notes are ready in time on the child's device, because they render quickly or are warmed in advance.

## T9: Harmonica

Built. See [design.md](design.md).

- [x] Real-time voice:
  - A wavetable chosen by harmonic count.
  - Low-pass and peaking filters with breath-dependent cutoff and detune.
  - Attack envelope and looping breath noise.
  - A 35 ms release.
  - A limit of 12 voices and a 14 s maximum note length.
- [x] Optional throat vibrato and downward bends in the synthesizer. Neither is on screen in the starting set.
- [x] Hole map for blow and draw, key shift, and equal or just tuning.
- [x] Breath value for touch: 1, as in the site's live play.
- [x] A real 35 ms fade on release, where the site cuts held notes off. Chosen on 2026-12-06.
- [ ] Bending by dragging on screen, if it is wanted later.

**Done when**

- Holding hole 4 blow and hole 4 draw sounds the same as the site's renders. Done: the difference is more than 100 dB below the signal.
- Bends change smoothly without zipper noise. The bend matches the site's to 55 dB; listen on the device when bends reach the screen.

## T10: Tuner

- [ ] Microphone capture with `AudioRecord` in mono float at 48 kHz. Use the `UNPROCESSED` source when the device supports it, otherwise `VOICE_RECOGNITION`. Feed a ring buffer and run detection every 2048 samples off the UI thread.
- [ ] Port YIN with the same frame size, hop size, thresholds and sensitivity mapping.
- [ ] Unit tests with synthetic sines and harmonic tones from 30 to 4000 Hz. Readings must be accurate to within a cent, and noise must be rejected.
- [ ] Note tracker:
  - Median of the last 3 readings, then the nearest note.
  - Three frames to confirm a new note.
  - Clamping and needle easing.
  - In-tune tolerance and smoothing of the displayed frequency.
  - The 6 s no-signal hint.
- [ ] Reference tone voice: the cosine series through a 5 kHz low-pass, 40 ms and 60 ms ramps and a 20 ms glide. It goes straight to the output, without the reverb and compressor.
- [ ] Permission flow for the parent, with a Korean prompt.

**Done when**

- On a sine generator and a kalimba, readings agree with a reference tuner to within ±1 cent.
- The tuner works on the child's device.

## T11: Verification

The harmonica set the method: `tools/instruments-reference/render-tonalics.mjs` plays scenarios with the site's own code in a local browser, with a seeded random generator, so even the noisy voices render the same every time. [design.md](design.md#how-the-sound-is-checked-against-the-site) explains how to run it.

- [ ] Reference renders for every instrument. Done for the harmonica. Keep the audio out of Git.
- [ ] Fingerprints and JVM tests for every instrument. Done for the harmonica: a 10 ms RMS envelope and ten harmonic levels per note, plus a sample-by-sample comparison when the raw renders are present.
- [x] Level differences in decibels: the fidelity test prints them and writes our renders as WAV files for listening.
- [ ] A listening session on the child's device, with both the speaker and headphones.

## T12: Instruments menu (design first)

The harmonica has its own home tile for now, in the top-right cell. [design.md](design.md) covers its screen.

- [ ] Write the menu into `design.md`, with a `screen.html` mockup, as the other features do:
  - The home tile, for example 악기, and its grid position.
  - The menu with six large choices: 튜너, 하모니카, 칼림바, 드럼, 피아노 and 핸드팬.
  - Touch interactions a toddler can manage.
- [x] Add the tile in `LauncherConfig`. If the sound fails to start, the screen says so and 홈 still works.
- [x] Build with `.\build-debug.bat minor`, because this is a new feature.
