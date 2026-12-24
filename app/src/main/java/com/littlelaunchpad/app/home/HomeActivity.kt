package com.littlelaunchpad.app.home

import com.littlelaunchpad.app.settings.agent.BackBlocker
import com.littlelaunchpad.app.settings.agent.ScreenOrientation
import android.content.Intent
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.littlelaunchpad.app.settings.agent.SettingsActivity
import kotlin.math.abs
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

    override fun onStart() {
        super.onStart()
        ScreenOrientation.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableChildEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)

        val grid = findViewById<GridLayout>(R.id.home_grid)
        applySafeAreaPadding(grid)
        BackBlocker.install(this)
        populate(grid, LauncherConfig.tilesFor(LauncherConfig.currentPhase))
    }

    private var trackingRow = false
    private var dragged = false
    private var startX = 0f
    private var startY = 0f

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val grid = findViewById<GridLayout>(R.id.home_grid)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val row = grid.getChildAt(0)
                val bounds = android.graphics.Rect()
                row.getGlobalVisibleRect(bounds)
                trackingRow = event.rawY >= bounds.top && event.rawY < bounds.bottom &&
                    event.x >= grid.paddingLeft && event.x < grid.width - grid.paddingRight
                dragged = false
                startX = event.rawX
                startY = event.rawY
            }
            MotionEvent.ACTION_POINTER_DOWN -> trackingRow = false
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (trackingRow) {
                val dx = event.rawX - startX
                val dy = abs(event.rawY - startY)
                if (!dragged && maxOf(abs(dx), dy) > ViewConfiguration.get(this).scaledTouchSlop) {
                    dragged = true
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    trackingRow = false
                    val width = grid.width - grid.paddingLeft - grid.paddingRight
                    if (!launching && dx >= width / 3f && dx >= 2 * dy) {
                        launching = true
                        startActivity(Intent(this, SettingsActivity::class.java))
                    }
                }
                if (dragged) return true
            }
            MotionEvent.ACTION_CANCEL -> trackingRow = false
        }
        return super.dispatchTouchEvent(event) || trackingRow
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
        tile.findViewById<TextView>(R.id.tile_label).apply {
            text = label
            shrinkToFitWidth(this)
        }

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

    /**
     * Keeps a long label such as "키보드놀이" on one line without trailing dots: the label
     * starts at its style size and shrinks only as far as the tile's width needs.
     */
    private fun shrinkToFitWidth(label: TextView) {
        val fullSize = label.textSize
        label.addOnLayoutChangeListener { view, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left == oldRight - oldLeft) return@addOnLayoutChangeListener
            val text = view as TextView
            val available = text.width - text.totalPaddingLeft - text.totalPaddingRight
            val needed = Paint(text.paint).apply { textSize = fullSize }
                .measureText(text.text.toString())
            // A small margin keeps rounding from bringing the dots back.
            val size = if (available > 0 && needed > available) {
                fullSize * available * FIT_MARGIN / needed
            } else {
                fullSize
            }
            if (size != text.textSize) text.post { text.setTextSize(TypedValue.COMPLEX_UNIT_PX, size) }
        }
    }

    /** Plain background: no taps, no focus, invisible to accessibility services. */
    private fun createEmptyCell(): View = View(this).apply {
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private companion object {
        const val FIT_MARGIN = 0.97f
    }
}
