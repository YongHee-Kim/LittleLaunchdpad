package com.littlelaunchpad.app.music.agent

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** Short drum hits on the media stream alongside the song. Owned by the visible player screen. */
internal class DrumSoundPlayer(context: Context) {

    private val pool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val samples: Map<DrumInstrument, Int>
    private val loadedSamples = HashSet<Int>()
    private var pendingSample = 0

    init {
        pool.setOnLoadCompleteListener { _, sample, status ->
            if (status == 0) loadedSamples += sample
            if (sample == pendingSample) {
                pendingSample = 0
                if (status == 0) playSample(sample)
            }
        }
        samples = DrumInstrument.entries.associateWith { pool.load(context, it.soundRes, 1) }
    }

    fun play(instrument: DrumInstrument) {
        val sample = samples.getValue(instrument)
        if (sample == 0) return
        pendingSample = 0
        if (sample in loadedSamples) playSample(sample) else pendingSample = sample
    }

    fun release() {
        pendingSample = 0
        pool.setOnLoadCompleteListener(null)
        pool.release()
    }

    private fun playSample(sample: Int) {
        pool.play(sample, HIT_VOLUME, HIT_VOLUME, 1, 0, 1f)
    }

    private companion object {
        const val HIT_VOLUME = 0.75f
    }
}
