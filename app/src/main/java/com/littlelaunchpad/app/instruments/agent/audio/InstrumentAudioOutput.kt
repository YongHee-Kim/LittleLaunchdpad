package com.littlelaunchpad.app.instruments.agent.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import com.littlelaunchpad.app.instruments.agent.audio.RenderContext.Companion.QUANTUM
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

/**
 * Plays a [PlayEngine] through a low-latency float [AudioTrack] on its own thread at the device's
 * native sample rate. The screen sends touches with [noteOn], [noteOff] and [bend]; each reaches
 * the engine at the start of the next 128-frame quantum, as live input does in the browser.
 *
 * Create it when the screen starts and [stop] it when the screen stops, so nothing plays in the
 * background. If the engine or the audio device fails, [onError] runs on the main thread.
 */
class InstrumentAudioOutput(
    context: Context,
    private val createEngine: (sampleRate: Int) -> PlayEngine,
    private val onError: () -> Unit,
) {
    private sealed class Command {
        class NoteOn(val id: Int, val frequency: Double, val velocity: Double) : Command()
        class NoteOff(val id: Int) : Command()
        class Bend(val id: Int, val cents: Double) : Command()
        object Silence : Command()
    }

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val commands = ConcurrentLinkedQueue<Command>()
    private val nextId = AtomicInteger(1)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread(::run, "instrument-audio").apply { start() }
    }

    /** Starts a note and returns its id for [noteOff] and [bend]. */
    fun noteOn(frequency: Double, velocity: Double = 1.0): Int {
        val id = nextId.getAndIncrement()
        commands += Command.NoteOn(id, frequency, velocity)
        return id
    }

    fun noteOff(id: Int) {
        commands += Command.NoteOff(id)
    }

    fun bend(id: Int, cents: Double) {
        commands += Command.Bend(id, cents)
    }

    /** Releases every sounding note. */
    fun silence() {
        commands += Command.Silence
    }

    fun stop() {
        running = false
        thread?.let {
            it.interrupt()
            try {
                it.join(STOP_WAIT_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        thread = null
        commands.clear()
    }

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var track: AudioTrack? = null
        try {
            val sampleRate = property(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE, DEFAULT_SAMPLE_RATE)
            val burst = property(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER, DEFAULT_BURST)
            val engine = createEngine(sampleRate)
            track = openTrack(sampleRate, burst)
            track.play()
            render(engine, track, burst)
        } catch (e: Exception) {
            Log.e(TAG, "Instrument audio stopped", e)
            if (running) mainHandler.post(onError)
        } finally {
            track?.let {
                try {
                    it.pause()
                    it.flush()
                    it.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun render(engine: PlayEngine, track: AudioTrack, burst: Int) {
        val notes = HashMap<Int, Voice>()
        val mono = FloatArray(QUANTUM)
        val stereo = FloatArray(2 * QUANTUM)
        // Start with two bursts of buffering and grow by one burst whenever the device underruns.
        var bufferFrames = resize(track, max(2 * burst, 2 * QUANTUM))
        var underruns = track.underrunCount
        var quanta = 0
        while (running) {
            while (true) {
                when (val command = commands.poll() ?: break) {
                    is Command.NoteOn -> notes[command.id] = engine.strike(command.frequency, command.velocity)
                    is Command.NoteOff -> notes.remove(command.id)?.release(engine.context.time)
                    is Command.Bend -> notes[command.id]?.bend(command.cents, engine.context.time)
                    Command.Silence -> {
                        engine.silence()
                        notes.clear()
                    }
                }
            }
            engine.render(mono)
            for (i in 0 until QUANTUM) {
                stereo[2 * i] = mono[i]
                stereo[2 * i + 1] = mono[i]
            }
            var offset = 0
            while (offset < stereo.size && running) {
                val written = track.write(stereo, offset, stereo.size - offset, AudioTrack.WRITE_BLOCKING)
                if (written < 0) error("AudioTrack.write failed: $written")
                offset += written
            }
            if (++quanta % UNDERRUN_CHECK_QUANTA == 0) {
                val now = track.underrunCount
                if (now > underruns && bufferFrames < track.bufferCapacityInFrames) {
                    bufferFrames = resize(track, bufferFrames + burst)
                }
                underruns = now
            }
        }
    }

    /** Asks for a buffer of [frames] and returns the size the device granted. */
    private fun resize(track: AudioTrack, frames: Int): Int {
        val granted = track.setBufferSizeInFrames(frames)
        return if (granted > 0) granted else track.bufferSizeInFrames
    }

    private fun openTrack(sampleRate: Int, burst: Int): AudioTrack {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val minimum = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(max(minimum, MAX_BUFFER_BURSTS * burst * 2 * Float.SIZE_BYTES))
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            error("AudioTrack did not initialize")
        }
        return track
    }

    private fun property(name: String, fallback: Int): Int =
        audioManager?.getProperty(name)?.toIntOrNull()?.takeIf { it > 0 } ?: fallback

    private companion object {
        const val TAG = "InstrumentAudio"
        const val DEFAULT_SAMPLE_RATE = 48000
        const val DEFAULT_BURST = 256
        const val MAX_BUFFER_BURSTS = 8
        const val UNDERRUN_CHECK_QUANTA = 64
        const val STOP_WAIT_MS = 500L
    }
}
