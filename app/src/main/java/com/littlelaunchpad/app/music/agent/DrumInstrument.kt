package com.littlelaunchpad.app.music.agent

import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import com.littlelaunchpad.app.R
import java.security.MessageDigest

internal enum class DrumInstrument(
    @param:DrawableRes val pictureRes: Int,
    @param:RawRes val soundRes: Int,
    @param:StringRes val nameRes: Int,
) {
    KICK(R.drawable.agent_music_kick, R.raw.agent_music_kick, R.string.music_instrument_kick),
    SNARE(R.drawable.agent_music_snare, R.raw.agent_music_snare, R.string.music_instrument_snare),
    HIGH_TOM(R.drawable.agent_music_high_tom, R.raw.agent_music_high_tom, R.string.music_instrument_high_tom),
    MID_TOM(R.drawable.agent_music_mid_tom, R.raw.agent_music_mid_tom, R.string.music_instrument_mid_tom),
    FLOOR_TOM(R.drawable.agent_music_floor_tom, R.raw.agent_music_floor_tom, R.string.music_instrument_floor_tom),
    HI_HAT(R.drawable.agent_music_hi_hat, R.raw.agent_music_hi_hat, R.string.music_instrument_hi_hat),
    CRASH(R.drawable.agent_music_crash, R.raw.agent_music_crash, R.string.music_instrument_crash),
    RIDE(R.drawable.agent_music_ride, R.raw.agent_music_ride, R.string.music_instrument_ride),
    ;

    companion object {
        /** Keep this order stable so an existing filename gets the same instrument on every visit. */
        private val filenameChoices = listOf(KICK, SNARE, HIGH_TOM, MID_TOM, FLOOR_TOM, HI_HAT, CRASH, RIDE)

        fun forFilename(filename: String): DrumInstrument {
            val digest = MessageDigest.getInstance("SHA-256").digest(filename.toByteArray())
            return filenameChoices[(digest[0].toInt() and 0xff) % filenameChoices.size]
        }
    }
}
