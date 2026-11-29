package com.littlelaunchpad.app.keyboard

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import java.io.IOException

/**
 * Short animal clips through [SoundPool], so a press is heard at once. Only one clip plays at a
 * time: each [play] stops the previous one. Create it when the screen becomes visible and
 * [release] it when the screen stops; nothing keeps playing in the background.
 */
class AnimalSoundPlayer(private val assets: AssetManager) {

    private val pool = SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    /** Sample ids by asset path, and the samples whose decoding has finished. */
    private val samples = HashMap<String, Int>()
    private val loaded = HashSet<Int>()

    /** The sample requested before it finished loading; it starts as soon as it is ready. */
    private var pendingSample = 0
    private var stream = 0
    private var released = false

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (released) return@setOnLoadCompleteListener
            if (status == 0) loaded += sampleId
            if (sampleId == pendingSample) {
                pendingSample = 0
                if (status == 0) start(sampleId)
            }
        }
    }

    /** Starts decoding [paths] (relative to the asset folder) so first presses are quick. */
    fun preload(paths: Collection<String>) {
        paths.forEach(::sampleFor)
    }

    /** Stops the current clip and plays one of [paths], chosen at random. */
    fun play(paths: List<String>) {
        stop()
        val sample = paths.randomOrNull()?.let(::sampleFor) ?: return
        if (sample in loaded) start(sample) else pendingSample = sample
    }

    fun stop() {
        pendingSample = 0
        if (stream != 0) {
            pool.stop(stream)
            stream = 0
        }
    }

    fun release() {
        if (released) return
        stop()
        released = true
        pool.release()
    }

    private fun start(sample: Int) {
        stream = pool.play(sample, 1f, 1f, 1, 0, 1f)
    }

    private fun sampleFor(path: String): Int? {
        if (released) return null
        samples[path]?.let { return it }
        return try {
            assets.openFd("${AnimalCatalog.ASSET_DIR}/$path").use { fd ->
                pool.load(fd, 1).also { samples[path] = it }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Missing sound $path", e)
            null
        }
    }

    private companion object {
        const val TAG = "AnimalSoundPlayer"
    }
}
