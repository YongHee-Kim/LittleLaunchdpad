# 03 Instruments: design

The instruments feature recreates the sounds of [Tonalics](https://tonalics.com/) in native Kotlin. [sound-synthesis.md](sound-synthesis.md) describes how the site makes each sound, and [tasks.md](tasks.md) tracks the work. The harmonica is the first instrument. It has its own home tile until the instruments menu exists.

## Starting set

A young child sees one variant of each instrument. Other variants can come later through parent settings.

| Instrument | Starting variant |
| --- | --- |
| Harmonica | 10-hole Richter harmonica in C, equal tuning, no bends, throat vibrato off |
| Kalimba | 17 keys in C |
| Handpan | D Kurd |
| Drum kit | Studio kit |
| Piano | Two octaves, 25 keys, C3 to C5 |
| Tuner | With the reference tone |

## Home tile

The 하모니카 tile sits in the top-right cell, next to 키보드놀이. It is leaf green and shows a toy harmonica with ten holes. When the instruments menu arrives, the tile can become 악기 in the same cell.

## Harmonica screen

The harmonica is the only screen that runs in landscape. It follows the sensor between the two landscape directions. Layout uses a 560 x 400 reference, which is the portrait screens' 400 x 560 turned sideways, so 홈 keeps the same size as everywhere else.

- 홈 sits at (20, 20), 85 x 48 units, in the top-left corner. It returns to the grid.
- The harmonica body fills the rest of the screen, from y = 84 down to 16 units above the bottom edge, with 16 units at each side. It is a silver plate with a rounded outline.
- The slate-grey comb runs across the middle and shows the hole numbers 1 to 10 in dark windows.
- Ten blow keys sit above the comb and ten draw keys below it. The end cap on the left names the rows 불기 and 마시기.
- Each key is coloured and labelled by its scale degree: 도 red, 레 orange, 미 yellow, 파 green, 솔 sky blue, 라 indigo, 시 purple. The same degree has the same colour on both rows, so a child can find 도 by colour alone.
- A raised key has a darker edge underneath it. A pressed key sinks onto that edge and darkens.

If the sound cannot start, the harmonica stays on screen and "지금은 소리가 나지 않아요" appears beside 홈. 홈 still works.

### Touch

- Each finger plays its own note, so several fingers play a chord.
- A note sounds for as long as the finger stays on its key, up to the site's 14 s limit.
- Sliding along a row moves from note to note. Keys share their edges for hit-testing, and the two rows meet in the middle of the comb, so a sliding finger never lands in a gap.
- Lifting the finger releases the note.
- Touches play at full breath, as on the site.
- A lifted note fades out over 35 ms, as the site's recipe intends. The site itself cuts it off almost at once; see [The release](#the-release).

A connected keyboard also plays: the number row 1 to 0 blows holes 1 to 10, and Q to P draws them. Held keys do not repeat.

### Sound and other audio

- Opening the screen requests audio focus. Other apps' music pauses. If the app's own music player is still playing, it stops; the song starts again from its beginning next time, because the player only has Stop.
- Leaving the screen, or turning the screen off, releases every note and stops the audio thread, so nothing plays in the background.
- If a call or another app takes the sound, held notes are released.
- The volume keys control the media volume.

## How the sound is checked against the site

The Kotlin synthesizer is a port of the site's recipe, including the parts of Chromium's Web Audio that shape the sound: parameter automation, wavetables, filters, convolution reverb and the compressor. To check that it is faithful, we render the same scenarios with the site's own code and compare.

1. `tools/instruments-reference/render-tonalics.mjs` downloads the site's current scripts, loads them in a local Edge or Chrome, and plays each scenario from `app/src/test/resources/instruments/harmonica/scenarios.json` as live touches. Nothing from the site is stored in Git.
2. It writes `reference-fingerprints.json` next to the scenarios: a 10 ms RMS envelope and the first ten harmonic levels of each note. Raw renders go to the ignored `tools/instruments-reference/out/` folder.
3. `HarmonicaFidelityTest` renders the same scenarios in Kotlin with the site's release. It requires the envelope and harmonic levels to match within 0.1 dB. When raw renders are present, it also requires the difference signal to be at least 50 dB below the reference.
4. The same test renders the scenarios as the app plays them, with the 35 ms fade. Up to the first release, every sample must equal the site-release render. A held note must then fade: no more than 4 dB down in the first 2 ms, 22 to 40 dB down at 16–20 ms, and more than 45 dB down at 31–35 ms.

Renders go to `app/build/instruments-fidelity/harmonica/` for listening: `<scenario>.wav` with the site's release and `<scenario>_app.wav` as the app plays.

To refresh the references after the site changes:

```
cd tools/instruments-reference
npm install
npm run harmonica
cd ../..
.\gradlew.bat :app:testDebugUnitTest
```

The scenarios cover holes 1, 4 and 10, blow and draw, a G harmonica, half breath, just tuning, a short tap, two chords, a sliding melody, throat vibrato and a bend.

### Results on 2026-12-05

Rendered against Edge 158 at 48 kHz.

| Scenario | Envelope | Harmonics | Difference below the reference |
| --- | --- | --- | --- |
| Single notes, tap, chords and melody | ≤ 0.01 dB | 0.00 dB | 95 to 104 dB |
| Throat vibrato | 0.01 dB | 0.00 dB | 90 dB |
| Bend | 0.01 dB | 0.00 dB | 55 dB |

The bend differs most. Chromium computes `setTargetAtTime` four samples at a time with its own step constants; following that scheme took the bend from 45 to 55 dB below the reference. The rest of the difference has not been traced.

The fade measured on hole 4 blow, relative to the held level:

| Time after release | App | Site |
| --- | --- | --- |
| 0–2 ms | −0.8 dB | −59.5 dB |
| 16–20 ms | −32.3 dB | −61.8 dB |
| 31–35 ms | −59.5 dB | −62.5 dB |

### The release

The site's recipe fades a released note to 0.0001 over 35 ms. In the browser this only works while the attack is still running. Web Audio starts a ramp from the previous scheduled point, and `cancelAndHoldAtTime` only creates a new point when something is scheduled after the release. Once the attack has finished, nothing is, so the fade ramp starts from the end of the attack and is almost over by the time the finger lifts. A held note on the site therefore stops within a few milliseconds and can click.

The app plays the fade as intended. On release it schedules the current level at the current moment, then ramps from there. Notes released during the attack sound the same as on the site, because there the browser already holds the level correctly.

## Not yet checked

- The harmonica has not been tried on the child's device. Tap-to-sound latency and underruns are not measured yet.
- Bends, vibrato, other keys and just tuning are built and tested but not offered on screen.
