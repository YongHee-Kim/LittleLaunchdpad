package com.littlelaunchpad.app.home

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.littlelaunchpad.app.R
import com.littlelaunchpad.app.ui.applySafeAreaPadding
import com.littlelaunchpad.app.ui.enableChildEdgeToEdge

/** The child's home screen: a still 3 x 3 grid where each occupied tile opens one activity. */
class HomeActivity : ComponentActivity() {

    /** Ignores repeated taps while an activity is already opening. */
    private var launching = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableChildEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)

        val grid = findViewById<GridLayout>(R.id.home_grid)
        applySafeAreaPadding(grid)
        populate(grid, LauncherConfig.tilesFor(LauncherConfig.currentPhase))
    }

    override fun onResume() {
        super.onResume()
        launching = false
    }

    private fun populate(grid: GridLayout, tiles: Map<GridPosition, HomeEntry>) {
        val margin = resources.getDimensionPixelSize(R.dimen.home_cell_margin)
        for (row in 0 until LauncherConfig.ROWS) {
            for (column in 0 until LauncherConfig.COLUMNS) {
                val entry = tiles[GridPosition(row, column)]
                val cell = if (entry != null) createTile(grid, entry) else createEmptyCell()
                cell.layoutParams = GridLayout.LayoutParams(
                    GridLayout.spec(row, 1f),
                    GridLayout.spec(column, 1f),
                ).apply {
                    width = 0
                    height = 0
                    setMargins(margin, margin, margin, margin)
                }
                grid.addView(cell)
            }
        }
    }

    private fun createTile(parent: ViewGroup, entry: HomeEntry): View {
        val tile = layoutInflater.inflate(R.layout.item_home_tile, parent, false)
        val label = getString(entry.labelRes)

        tile.background = GradientDrawable().apply {
            cornerRadius = resources.getDimension(R.dimen.tile_corner_radius)
            setColor(getColor(entry.accentColorRes))
        }
        tile.findViewById<ImageView>(R.id.tile_icon).setImageResource(entry.iconRes)
        tile.findViewById<TextView>(R.id.tile_label).text = label

        // The whole tile is one button named by its label.
        tile.contentDescription = label
        ViewCompat.setAccessibilityDelegate(tile, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(
                host: View,
                info: AccessibilityNodeInfoCompat,
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        })

        tile.setOnClickListener {
            if (launching) return@setOnClickListener
            launching = true
            startActivity(Intent(this, entry.target))
        }
        return tile
    }

    /** Plain background: no taps, no focus, invisible to accessibility services. */
    private fun createEmptyCell(): View = View(this).apply {
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
}
