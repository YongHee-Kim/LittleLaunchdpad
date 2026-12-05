package com.littlelaunchpad.app.home

import android.app.Activity
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.littlelaunchpad.app.R
import com.littlelaunchpad.app.instruments.agent.harmonica.HarmonicaActivity
import com.littlelaunchpad.app.keyboard.KeyboardPlaygroundActivity
import com.littlelaunchpad.app.music.MusicActivity

/** What one activity looks like on the home grid and which screen it opens. */
data class HomeEntry(
    val id: String,
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val iconRes: Int,
    @param:ColorRes val accentColorRes: Int,
    val target: Class<out Activity>,
)

/** A cell on the fixed 3 x 3 home grid, counted from the top-left corner. */
data class GridPosition(val row: Int, val column: Int) {
    init {
        require(row in 0 until LauncherConfig.ROWS) { "row $row is outside the grid" }
        require(column in 0 until LauncherConfig.COLUMNS) { "column $column is outside the grid" }
    }
}

/** A stage of the child's development; each phase decides which activities appear. */
enum class Phase {
    /** 18 months to about 3 years. */
    TODDLER,
}

/**
 * Home grid configuration. Identity ([HomeEntry]), grid position and phase availability are
 * kept apart, so adding, moving or retiring a tile is a change to [layouts] only.
 */
object LauncherConfig {
    const val ROWS = 3
    const val COLUMNS = 3

    val music = HomeEntry(
        id = "music",
        labelRes = R.string.tile_music,
        iconRes = R.drawable.ic_drum,
        accentColorRes = R.color.accent_tangerine,
        target = MusicActivity::class.java,
    )

    val keyboard = HomeEntry(
        id = "keyboard",
        labelRes = R.string.tile_keyboard,
        iconRes = R.drawable.ic_keyboard,
        accentColorRes = R.color.accent_sky,
        target = KeyboardPlaygroundActivity::class.java,
    )

    val harmonica = HomeEntry(
        id = "harmonica",
        labelRes = R.string.tile_harmonica,
        iconRes = R.drawable.agent_instruments_ic_harmonica,
        accentColorRes = R.color.accent_leaf,
        target = HarmonicaActivity::class.java,
    )

    /** Which activity sits in which cell, per phase. Unlisted cells stay empty. */
    private val layouts: Map<Phase, Map<GridPosition, HomeEntry>> = mapOf(
        Phase.TODDLER to mapOf(
            GridPosition(row = 0, column = 0) to music,
            GridPosition(row = 0, column = 1) to keyboard,
            GridPosition(row = 0, column = 2) to harmonica,
        ),
    )

    /** The parent will choose the phase from the hidden parent page once it exists. */
    val currentPhase: Phase = Phase.TODDLER

    fun tilesFor(phase: Phase): Map<GridPosition, HomeEntry> = layouts[phase].orEmpty()
}
