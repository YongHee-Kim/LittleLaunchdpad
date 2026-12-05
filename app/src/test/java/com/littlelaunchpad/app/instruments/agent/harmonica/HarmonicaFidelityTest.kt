package com.littlelaunchpad.app.instruments.agent.harmonica

import com.littlelaunchpad.app.instruments.agent.audio.Mulberry32
import com.littlelaunchpad.app.instruments.agent.audio.PlayEngine
import com.littlelaunchpad.app.instruments.agent.audio.RenderContext.Companion.QUANTUM
import com.littlelaunchpad.app.instruments.agent.audio.Voice
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Checks that the Kotlin harmonica sounds like tonalics.com's. Each scenario in
 * src/test/resources/instruments/harmonica/scenarios.json is played through [PlayEngine] with
 * the same touches, at the same render quanta, and the same random seed as the reference
 * renders made by tools/instruments-reference/render-tonalics.mjs from the site's own code.
 *
 * Always: the 10 ms level envelope and the harmonic levels must match the committed fingerprints.
 * When the raw reference renders are present (after running the tool), every sample is compared
 * too. The Kotlin renders are written to app/build/instruments-fidelity/harmonica/ for listening.
 *
 * The app fades released notes over 35 ms, where the site cuts them almost at once. The site
 * comparison therefore uses the site's release, and separate tests check that the app's sound
 * is identical up to the first release and that its release is the intended fade.
 */
class HarmonicaFidelityTest {

    private val config = JSONObject(resource("scenarios.json"))
    private val references = JSONObject(resource("reference-fingerprints.json")).getJSONObject("scenarios")
    private val sampleRate = config.getInt("sampleRate")
    private val outDir = File("build/instruments-fidelity/harmonica").apply { mkdirs() }
    private val rawDir = File("../tools/instruments-reference/out/harmonica")

    @Test
    fun everyScenarioMatchesTheSite() {
        val report = StringBuilder()
        var failures = 0
        val scenarios = config.getJSONArray("scenarios")
        for (s in 0 until scenarios.length()) {
            val scenario = scenarios.getJSONObject(s)
            val name = scenario.getString("name")
            val ours = render(scenario, HarmonicaInstrument(releaseLikeSite = true))
            writeWav(File(outDir, "$name.wav"), ours)

            val reference = references.getJSONObject(name)
            val envelope = compareEnvelope(fingerprint(ours, scenario).first, reference.getJSONArray("rms"))
            val harmonics = compareHarmonics(fingerprint(ours, scenario).second, reference.getJSONArray("harmonics"))
            val raw = File(rawDir, "$name.f32").takeIf { it.isFile }?.let { errorToSignalDb(ours, readF32(it)) }

            val ok = envelope <= ENVELOPE_TOLERANCE_DB && harmonics <= HARMONIC_TOLERANCE_DB &&
                (raw == null || raw <= ERROR_TO_SIGNAL_LIMIT_DB)
            if (!ok) failures++
            report.append(
                String.format(
                    "%-16s envelope %.2f dB, harmonics %.2f dB, error-to-signal %s %s%n",
                    name, envelope, harmonics,
                    raw?.let { String.format("%.1f dB", it) } ?: "(no raw reference)",
                    if (ok) "" else "<-- FAIL",
                ),
            )
        }
        println(report)
        assertTrue("Harmonica differs from the site:\n$report", failures == 0)
    }

    @Test
    fun appSoundIsTheSitesUntilTheFirstRelease() {
        val scenarios = config.getJSONArray("scenarios")
        for (s in 0 until scenarios.length()) {
            val scenario = scenarios.getJSONObject(s)
            val name = scenario.getString("name")
            val app = render(scenario, HarmonicaInstrument())
            val site = render(scenario, HarmonicaInstrument(releaseLikeSite = true))
            writeWav(File(outDir, "${name}_app.wav"), app)
            val notes = scenario.getJSONArray("notes")
            val firstRelease = (0 until notes.length()).minOf { eventFrame(notes.getJSONObject(it).getDouble("up")) }
            for (i in 0 until firstRelease.toInt()) {
                assertTrue("$name differs from the site at sample $i, before any release", app[i] == site[i])
            }
        }
    }

    @Test
    fun releasedNoteFadesOver35Ms() {
        // Hole 4 blow held for a second, without reverb so the voice itself can be measured.
        val scenario = JSONObject("""{"seconds": 1.7, "notes": [{"midi": 72, "down": 0.48, "up": 1.48}]}""")
        val release = eventFrame(1.48) + PRE_DELAY_FRAMES
        fun levels(x: FloatArray): List<Double> {
            val held = rmsDb(x, release - ms(30), release - ms(10))
            return listOf(
                rmsDb(x, release, release + ms(2)) - held,
                rmsDb(x, release + ms(16), release + ms(20)) - held,
                rmsDb(x, release + ms(31), release + ms(35)) - held,
            )
        }
        val app = levels(render(scenario, HarmonicaInstrument(), reverbMix = 0.0))
        val site = levels(render(scenario, HarmonicaInstrument(releaseLikeSite = true), reverbMix = 0.0))
        val report = String.format(
            "level after release, 0-2 / 16-20 / 31-35 ms: app %.1f / %.1f / %.1f dB, site %.1f / %.1f / %.1f dB",
            app[0], app[1], app[2], site[0], site[1], site[2],
        )
        println(report)
        // An exponential fade to 0.0001 over 35 ms falls about 63 dB, so about 1.8 dB per ms.
        assertTrue(report, app[0] > -4.0)
        assertTrue(report, app[1] in -40.0..-22.0)
        assertTrue(report, app[2] < -45.0)
        // The site's release has already fallen silent in the first 2 ms.
        assertTrue(report, site[0] < -30.0)
    }

    /** Plays a scenario's touches live, one render quantum at a time. */
    private fun render(
        scenario: JSONObject,
        instrument: HarmonicaInstrument,
        reverbMix: Double = config.getDouble("reverb"),
    ): FloatArray {
        val engine = PlayEngine(
            sampleRate,
            instrument,
            Mulberry32(config.getInt("seed")),
            volume = config.getDouble("volume").toFloat(),
            reverbMix = reverbMix,
        )
        engine.vibrato = scenario.optBoolean("vibrato", false)

        // Events by quantum, in scenario order: note by note; down, then bends, then up.
        val events = sortedMapOf<Long, MutableList<() -> Unit>>()
        fun at(seconds: Double, run: () -> Unit) {
            events.getOrPut(eventFrame(seconds)) { mutableListOf() } += run
        }
        val notes = scenario.getJSONArray("notes")
        for (n in 0 until notes.length()) {
            val note = notes.getJSONObject(n)
            val frequency = 440 * 2.0.pow((note.getDouble("midi") + note.optDouble("cents", 0.0) / 100 - 69) / 12)
            var voice: Voice? = null
            at(note.getDouble("down")) { voice = engine.strike(frequency, note.optDouble("velocity", 1.0)) }
            val bends = note.optJSONArray("bends") ?: JSONArray()
            for (b in 0 until bends.length()) {
                val bend = bends.getJSONObject(b)
                at(bend.getDouble("at")) { voice!!.bend(bend.getDouble("cents"), engine.context.time) }
            }
            at(note.getDouble("up")) { voice!!.release(engine.context.time) }
        }

        val frames = (scenario.getDouble("seconds") * sampleRate).roundToInt()
        val out = FloatArray(frames)
        val quantum = FloatArray(QUANTUM)
        var frame = 0L
        while (frame < frames) {
            events[frame]?.forEach { it() }
            engine.render(quantum)
            val n = min(QUANTUM, (frames - frame).toInt())
            System.arraycopy(quantum, 0, out, frame.toInt(), n)
            frame += QUANTUM
        }
        return out
    }

    /** The quantum a live event at [seconds] lands on, as in the reference tool. */
    private fun eventFrame(seconds: Double): Long = (seconds * sampleRate / QUANTUM).roundHalfUp() * QUANTUM

    private fun ms(milliseconds: Int): Long = milliseconds * sampleRate / 1000L

    private fun rmsDb(x: FloatArray, from: Long, to: Long): Double {
        var sum = 0.0
        for (i in from.toInt() until to.toInt()) sum += x[i].toDouble() * x[i]
        return 10 * log10(sum / (to - from) + 1e-30)
    }

    /** The same measurements the reference tool stores; see render-tonalics.mjs. */
    private fun fingerprint(x: FloatArray, scenario: JSONObject): Pair<DoubleArray, List<DoubleArray>> {
        val window = (sampleRate / 100.0).roundToInt()
        val rms = DoubleArray(x.size / window) { w ->
            var sum = 0.0
            for (i in w * window until (w + 1) * window) sum += x[i].toDouble() * x[i]
            round2(10 * log10(sum / window + 1e-12))
        }
        val notes = scenario.getJSONArray("notes")
        val harmonics = (0 until notes.length()).map { n ->
            val note = notes.getJSONObject(n)
            val f0 = 440 * 2.0.pow((note.getDouble("midi") + note.optDouble("cents", 0.0) / 100 - 69) / 12)
            val down = note.getDouble("down")
            val centre = ((down + min(0.3, (note.getDouble("up") - down) / 2)) * sampleRate).roundHalfUp().toInt()
            DoubleArray(10) { k -> round2(harmonicLevel(x, centre - FFT_WINDOW / 2, (k + 1) * f0)) }
        }
        return rms to harmonics
    }

    private fun harmonicLevel(x: FloatArray, start: Int, frequency: Double): Double {
        val step = sampleRate.toDouble() / FFT_WINDOW / 8
        var best = 0.0
        var f = frequency * 0.988
        while (f <= frequency * 1.012) {
            best = max(best, toneMagnitude(x, start, f / sampleRate))
            f += step
        }
        return 20 * log10(best + 1e-12)
    }

    private fun toneMagnitude(x: FloatArray, start: Int, cyclesPerSample: Double): Double {
        var re = 0.0
        var im = 0.0
        var weights = 0.0
        for (i in 0 until FFT_WINDOW) {
            val w = 0.5 * (1 - cos(2 * PI * i / FFT_WINDOW))
            val v = x[start + i] * w
            val a = 2 * PI * cyclesPerSample * i
            re += v * cos(a)
            im -= v * sin(a)
            weights += w
        }
        return 2 * hypot(re, im) / weights
    }

    /** Largest level difference over the windows the reference can hear (above -70 dB). */
    private fun compareEnvelope(ours: DoubleArray, reference: JSONArray): Double {
        var worst = 0.0
        for (i in 0 until min(ours.size, reference.length())) {
            val ref = reference.getDouble(i)
            if (ref > AUDIBLE_DB || ours[i] > AUDIBLE_DB) worst = max(worst, abs(ours[i] - ref))
        }
        return worst
    }

    private fun compareHarmonics(ours: List<DoubleArray>, reference: JSONArray): Double {
        var worst = 0.0
        for (n in ours.indices) {
            val levels = reference.getJSONArray(n)
            for (k in 0 until levels.length()) {
                val ref = levels.getDouble(k)
                if (ref > AUDIBLE_DB || ours[n][k] > AUDIBLE_DB) worst = max(worst, abs(ours[n][k] - ref))
            }
        }
        return worst
    }

    private fun errorToSignalDb(ours: FloatArray, reference: FloatArray): Double {
        var error = 0.0
        var signal = 0.0
        for (i in 0 until min(ours.size, reference.size)) {
            val d = (ours[i] - reference[i]).toDouble()
            error += d * d
            signal += reference[i].toDouble() * reference[i]
        }
        return 10 * log10(error / signal + 1e-30)
    }

    private fun resource(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/instruments/harmonica/$name")) { "missing $name" }
            .bufferedReader().use { it.readText() }

    private fun readF32(file: File): FloatArray {
        val buffer = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun writeWav(file: File, samples: FloatArray) {
        val data = ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate)
            .putInt(sampleRate * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(samples.size * 2)
        for (v in samples) data.putShort((v * 32767).roundToInt().coerceIn(-32768, 32767).toShort())
        file.writeBytes(data.array())
    }

    private fun round2(v: Double) = Math.round(v * 100) / 100.0

    /** JavaScript's Math.round, which rounds halves up. */
    private fun Double.roundHalfUp(): Long = Math.floor(this + 0.5).toLong()

    private companion object {
        const val FFT_WINDOW = 4096
        const val AUDIBLE_DB = -70.0
        const val ENVELOPE_TOLERANCE_DB = 0.1
        const val HARMONIC_TOLERANCE_DB = 0.1
        const val ERROR_TO_SIGNAL_LIMIT_DB = -50.0

        /** The compressor's 6 ms look-ahead delays the output at 48 kHz. */
        const val PRE_DELAY_FRAMES = 288L
    }
}
