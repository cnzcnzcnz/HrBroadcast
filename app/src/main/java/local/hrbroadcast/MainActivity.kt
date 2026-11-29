package local.hrbroadcast

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private companion object {
        const val BG_OLED = 0xFF000000.toInt()
        const val CARD_BG = 0xFF14171E.toInt()
        const val CARD_BORDER = 0xFF232834.toInt()
        const val TEXT_PRIMARY = 0xFFF8FAFC.toInt()
        const val TEXT_SECONDARY = 0xFF94A3B8.toInt()
        const val TEXT_MUTED = 0xFF64748B.toInt()

        const val ACCENT_HEART = 0xFFF43F5E.toInt()
        const val ACCENT_START_BORDER = 0xFFFB7185.toInt()
        const val BTN_STOP_BG = 0xFF1E2430.toInt()
        const val BTN_STOP_BORDER = 0xFF334155.toInt()

        const val PILL_IDLE_BG = 0xFF171B22.toInt()
        const val PILL_IDLE_BORDER = 0xFF282E3A.toInt()
        const val DOT_IDLE = 0xFF64748B.toInt()

        const val PILL_WAIT_BG = 0xFF0F2233.toInt()
        const val PILL_WAIT_BORDER = 0xFF1E4060.toInt()
        const val DOT_WAIT = 0xFF38BDF8.toInt()

        const val PILL_LIVE_BG = 0xFF0D261D.toInt()
        const val PILL_LIVE_BORDER = 0xFF19513B.toInt()
        const val DOT_LIVE = 0xFF34D399.toInt()

        const val PILL_ERR_BG = 0xFF2B1217.toInt()
        const val PILL_ERR_BORDER = 0xFF5C222C.toInt()
        const val DOT_ERR = 0xFFF87171.toInt()
    }

    private lateinit var statusPill: LinearLayout
    private lateinit var statusDot: View
    private lateinit var statusView: TextView
    private lateinit var heartView: ImageView
    private lateinit var bpmView: TextView
    private lateinit var bpmUnitView: TextView
    private lateinit var button: Button
    private lateinit var samplesValueView: TextView
    private lateinit var clientsValueView: TextView
    private lateinit var lastGapValueView: TextView
    private lateinit var maxGapValueView: TextView

    private lateinit var statusPillBg: GradientDrawable
    private lateinit var statusDotBg: GradientDrawable
    private lateinit var buttonBg: GradientDrawable

    private var lastRenderedSamples = -1

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val denied = result.filterValues { !it }.keys
            if (denied.isEmpty()) {
                startOrAskBackground()
            } else {
                HrState.state.update {
                    it.copy(status = "Permission needed: " + denied.joinToString { p -> p.substringAfterLast('.') })
                }
            }
        }

    // "Allow all the time" sensor access, needed to keep reading while the screen is off (Wear OS 4 / API 33+)
    private val bgPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                HrState.state.update {
                    it.copy(status = "Sensor access is not \"all the time\" (may stop when the screen is off)")
                }
            }
            startHr()
        }

    private fun startOrAskBackground() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS_BACKGROUND)
            != PackageManager.PERMISSION_GRANTED
        ) {
            bgPermLauncher.launch(Manifest.permission.BODY_SENSORS_BACKGROUND)
        } else {
            startHr()
        }
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.BODY_SENSORS,
            Manifest.permission.ACTIVITY_RECOGNITION,
        )
        if (Build.VERSION.SDK_INT >= 31) {
            list += Manifest.permission.BLUETOOTH_ADVERTISE
            list += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= 33) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list.toTypedArray()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()

        button.setOnClickListener {
            if (HrState.state.value.running) {
                startService(Intent(this, HrService::class.java).setAction(HrService.ACTION_STOP))
            } else {
                val missing = requiredPermissions().filter {
                    ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
                }
                if (missing.isEmpty()) startOrAskBackground() else permLauncher.launch(missing.toTypedArray())
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                HrState.state.collect { render(it) }
            }
        }
    }

    private fun startHr() {
        ContextCompat.startForegroundService(
            this, Intent(this, HrService::class.java).setAction(HrService.ACTION_START)
        )
    }

    private fun render(s: HrState.Ui) {
        val hasBpm = s.bpm > 0
        bpmView.text = if (hasBpm) "${s.bpm}" else "--"
        bpmView.setTextColor(if (hasBpm) TEXT_PRIMARY else TEXT_MUTED)
        bpmUnitView.setTextColor(if (hasBpm) TEXT_SECONDARY else TEXT_MUTED)

        val heartColor = when {
            hasBpm -> ACCENT_HEART
            s.running -> 0xFF9F1239.toInt()
            else -> TEXT_MUTED
        }
        heartView.setColorFilter(heartColor)

        if (s.samples != lastRenderedSamples) {
            val shouldPulse = lastRenderedSamples >= 0 && s.samples > lastRenderedSamples && hasBpm
            lastRenderedSamples = s.samples
            if (shouldPulse) pulseHeart()
        }

        statusView.text = s.status
        val isError = !s.running && (
            s.status.startsWith("Error", ignoreCase = true) ||
                s.status.startsWith("Permission", ignoreCase = true) ||
                s.status.contains("failed", ignoreCase = true) ||
                s.status.contains("not \"all the time\"", ignoreCase = true)
            )
        val (pillBg, pillBorder, dotColor, statusTextColor) = when {
            isError -> Quad(PILL_ERR_BG, PILL_ERR_BORDER, DOT_ERR, 0xFFFCA5A5.toInt())
            s.running && s.subscribed > 0 -> Quad(PILL_LIVE_BG, PILL_LIVE_BORDER, DOT_LIVE, 0xFFA7F3D0.toInt())
            s.running -> Quad(PILL_WAIT_BG, PILL_WAIT_BORDER, DOT_WAIT, 0xFFBAE6FD.toInt())
            else -> Quad(PILL_IDLE_BG, PILL_IDLE_BORDER, DOT_IDLE, TEXT_SECONDARY)
        }
        statusPillBg.setColor(pillBg)
        statusPillBg.setStroke(dpInt(1), pillBorder)
        statusDotBg.setColor(dotColor)
        statusView.setTextColor(statusTextColor)

        samplesValueView.text = "${s.samples}"
        clientsValueView.text = "${s.subscribed} / ${s.connected}"
        lastGapValueView.text = "%.1fs".format(s.lastGapMs / 1000.0)
        maxGapValueView.text = "%.1fs".format(s.maxGapMs / 1000.0)

        if (s.running) {
            button.text = "Stop"
            buttonBg.setColor(BTN_STOP_BG)
            buttonBg.setStroke(dpInt(1), BTN_STOP_BORDER)
            button.setTextColor(0xFFFCA5A5.toInt())
        } else {
            button.text = "Start"
            buttonBg.setColor(ACCENT_HEART)
            buttonBg.setStroke(dpInt(1), ACCENT_START_BORDER)
            button.setTextColor(TEXT_PRIMARY)
        }
        // Intentionally does not keep the screen on, so screen-off behavior can be tested.
    }

    private fun pulseHeart() {
        heartView.animate().cancel()
        heartView.scaleX = 1f
        heartView.scaleY = 1f
        heartView.animate()
            .scaleX(1.22f)
            .scaleY(1.22f)
            .setDuration(110L)
            .withEndAction {
                heartView.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(180L)
                    .start()
            }
            .start()
    }

    private fun buildUi() {
        val isRound = resources.configuration.isScreenRound
        val sidePad = dpInt(if (isRound) 24 else 16)
        val vertPad = dpInt(if (isRound) 26 else 18)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(sidePad, vertPad, sidePad, vertPad)
        }

        // Status pill
        statusDotBg = roundedRect(DOT_IDLE, Color.TRANSPARENT, dp(4f), 0)
        statusDot = View(this).apply {
            background = statusDotBg
            val size = dpInt(7)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = dpInt(6)
            }
        }
        statusView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        statusPillBg = roundedRect(PILL_IDLE_BG, PILL_IDLE_BORDER, dp(14f), dpInt(1))
        statusPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = statusPillBg
            setPadding(dpInt(10), dpInt(5), dpInt(10), dpInt(5))
            addView(statusDot)
            addView(statusView)
        }
        col.addView(
            statusPill,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dpInt(8)
            }
        )

        // Hero BPM row
        heartView = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            val size = dpInt(22)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = dpInt(6)
            }
        }
        bpmView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            gravity = Gravity.CENTER
        }
        bpmUnitView = TextView(this).apply {
            text = "BPM"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dpInt(5)
                topMargin = dpInt(10)
            }
        }
        val bpmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(heartView)
            addView(bpmView)
            addView(bpmUnitView)
        }
        col.addView(
            bpmRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dpInt(12)
            }
        )

        // Primary Start / Stop pill button
        buttonBg = roundedRect(ACCENT_HEART, ACCENT_START_BORDER, dp(22f), dpInt(1))
        button = Button(this).apply {
            text = "Start"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = buttonBg
            stateListAnimator = null
            minHeight = 0
            minimumHeight = 0
            setPadding(dpInt(16), dpInt(10), dpInt(16), dpInt(10))
        }
        col.addView(
            button,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dpInt(12)
            }
        )

        // 2x2 metrics grid
        val (samplesCard, samplesVal) = metricCard("SAMPLES")
        val (clientsCard, clientsVal) = metricCard("SUB / CONN")
        val (lastCard, lastVal) = metricCard("LAST GAP")
        val (maxCard, maxVal) = metricCard("MAX GAP")
        samplesValueView = samplesVal
        clientsValueView = clientsVal
        lastGapValueView = lastVal
        maxGapValueView = maxVal

        col.addView(metricRow(samplesCard, clientsCard, bottomGapDp = 6))
        col.addView(metricRow(lastCard, maxCard, bottomGapDp = 0))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(BG_OLED)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusable = true
            isFocusableInTouchMode = true
            addView(col)
        }
        setContentView(scroll)
        scroll.requestFocus()
        render(HrState.state.value)
    }

    private fun metricRow(left: View, right: View, bottomGapDp: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dpInt(bottomGapDp)
            }
            addView(
                left,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dpInt(3)
                }
            )
            addView(
                right,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dpInt(3)
                }
            )
        }
    }

    private fun metricCard(label: String): Pair<LinearLayout, TextView> {
        val labelView = TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.06f
            setTextColor(TEXT_MUTED)
            gravity = Gravity.CENTER
        }
        val valueView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(TEXT_PRIMARY)
            gravity = Gravity.CENTER
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = roundedRect(CARD_BG, CARD_BORDER, dp(12f), dpInt(1))
            setPadding(dpInt(6), dpInt(6), dpInt(6), dpInt(6))
            addView(labelView)
            addView(valueView)
        }
        return card to valueView
    }

    private fun roundedRect(fill: Int, stroke: Int, radiusPx: Float, strokePx: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, stroke)
        }
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun dpInt(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private data class Quad(val bg: Int, val border: Int, val dot: Int, val text: Int)
}
