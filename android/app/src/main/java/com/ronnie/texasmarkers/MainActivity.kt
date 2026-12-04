package com.ronnie.texasmarkers

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The phone screen. Home: what's set up, anything still to allow, and one Start/Stop button
 * for drive mode. Settings (the sliders button): your cars, the voice and county lines.
 * On Android Auto, the app runs on the car screen instead and needs none of this.
 */
class MainActivity : ComponentActivity() {
    private lateinit var settings: Settings
    private lateinit var content: LinearLayout
    private lateinit var driveButton: TextView
    private var showSettings = false

    // Separate from the reader in drive mode: lists voices and plays samples on this screen.
    private var previewTts: TextToSpeech? = null
    private var previewReady = false

    private val requestPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { render() }

    private val closeSettings = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { showSettings = false; render() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        driveButton = text("", 20f, bold = true).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setOnClickListener {
                if (DriveService.running) DriveService.stop(this@MainActivity) else DriveService.start(this@MainActivity)
                postDelayed({ render() }, 400)
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(CREAM)
            addView(ScrollView(this@MainActivity).apply { addView(content) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(driveButton, LinearLayout.LayoutParams(MATCH, dp(60)).apply { setMargins(dp(20), dp(8), dp(20), dp(16)) })
        }
        setContentView(root)
        // Keep clear of the status bar and the navigation bar.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        // Dark clock and icons on the cream background.
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        onBackPressedDispatcher.addCallback(this, closeSettings)

        Executors.newSingleThreadExecutor().execute {
            MarkerRepository.load(this)
            runOnUiThread { render() }
        }
        // Tapped the "Tap to start" notification: we're in the foreground now, so start.
        if (intent?.action == DriveService.ACTION_START_FROM_NOTIFICATION && hasLocation()) DriveService.start(this)
        previewTts = TextToSpeech(this) { status ->
            previewReady = status == TextToSpeech.SUCCESS
            if (previewReady) previewTts?.language = Locale.US
            runOnUiThread { render() }
        }
    }

    override fun onDestroy() {
        previewTts?.shutdown()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        DriveService.onChange = { if (!showSettings) render() }
        render()
    }

    override fun onPause() {
        DriveService.onChange = null
        super.onPause()
    }

    private fun render() {
        content.removeAllViews()
        closeSettings.isEnabled = showSettings
        if (showSettings) renderSettings() else renderHome()

        val on = DriveService.running
        driveButton.visibility = if (showSettings) View.GONE else View.VISIBLE
        driveButton.text = if (on) "■  Stop" else "▶  Start"
        driveButton.background = rounded(if (on) RED else NAVY, 30)
        driveButton.isEnabled = hasLocation()
        driveButton.alpha = if (hasLocation()) 1f else 0.4f
    }

    // ---------- Home ----------

    private fun renderHome() {
        header("Texas Markers", 32f) {
            ImageView(this).apply {
                setImageResource(R.drawable.ic_settings)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = rounded(CARD, 22)
                contentDescription = "Settings"
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                setOnClickListener { showSettings = true; render() }
            }
        }

        val tracker = DriveService.tracker.takeIf { DriveService.running }
        val speaking = tracker?.speakingMarker
        card {
            when {
                speaking != null -> addView(
                    LinearLayout(this@MainActivity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(
                            LinearLayout(this@MainActivity).apply {
                                orientation = LinearLayout.VERTICAL
                                addView(eyebrow(if (speaking.kind == "county") "Now entering" else speaking.kindLabel))
                                addView(title(speaking.title))
                            },
                            LinearLayout.LayoutParams(0, WRAP, 1f),
                        )
                        addView(
                            ImageView(this@MainActivity).apply {
                                setImageResource(R.drawable.ic_skip)
                                setPadding(dp(10), dp(10), dp(10), dp(10))
                                background = rounded(CREAM, 22)
                                contentDescription = "Skip"
                                setOnClickListener { tracker.stopReading() }
                            },
                            LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(12) },
                        )
                    },
                )
                tracker != null && !tracker.hasFix -> { addView(eyebrow("Listening")); addView(title("Finding you…")) }
                tracker != null -> { addView(eyebrow("Listening")); addView(title(tracker.county?.name ?: "On the road")) }
                DriveService.running -> { addView(eyebrow("Listening")); addView(title("Drive mode is on")) }
                else -> {
                    addView(eyebrow("Ready"))
                    addView(title(if (MarkerRepository.isLoaded) "%,d places to hear".format(MarkerRepository.count) else "Loading…"))
                }
            }
        }

        // What's around you, closest first; tap one to hear it now.
        val nearby = tracker?.nearby.orEmpty().take(NEARBY_COUNT)
        if (nearby.isNotEmpty()) {
            card {
                setPadding(dp(20), dp(6), dp(20), dp(6))
                nearby.forEachIndexed { i, item ->
                    if (i > 0) addView(divider())
                    addView(nearbyRow(item) { tracker?.readNow(item) })
                }
            }
        }

        // Only what still needs allowing; the card disappears once everything is.
        val missing = buildList {
            if (!hasLocation()) add("Location" to Manifest.permission.ACCESS_FINE_LOCATION)
            else if (!granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) add("Location, all the time" to Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            if (!granted(Manifest.permission.BLUETOOTH_CONNECT)) add("Bluetooth" to Manifest.permission.BLUETOOTH_CONNECT)
            if (!granted(Manifest.permission.POST_NOTIFICATIONS)) add("Notifications" to Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isNotEmpty()) {
            card {
                addView(eyebrow("Set up"))
                missing.forEachIndexed { i, (label, permission) ->
                    if (i > 0) addView(divider())
                    addView(row(label) { pill("Allow") { requestPermission.launch(permission) } })
                }
            }
        }
    }

    // ---------- Settings ----------

    private fun renderSettings() {
        header("Settings", 28f) { pill("Done") { showSettings = false; render() } }

        card {
            addView(eyebrow("Cars"))
            if (granted(Manifest.permission.BLUETOOTH_CONNECT)) cars(this)
            else addView(row("Bluetooth") { pill("Allow") { requestPermission.launch(Manifest.permission.BLUETOOTH_CONNECT) } })
        }

        card {
            addView(eyebrow("Voice"))
            voices(this)
        }

        card {
            addView(switch("County lines", settings.announceCounties, true) { settings.announceCounties = it })
        }

        content.addView(
            text("Data: Texas Historical Commission · Wikipedia (CC BY-SA)", 12f).apply {
                gravity = Gravity.CENTER
                alpha = 0.6f
                setPadding(0, dp(12), 0, 0)
            },
        )
    }

    /** Check each paired device that's a car; drive mode can start when the phone connects to one. */
    @SuppressLint("MissingPermission") // only called once BLUETOOTH_CONNECT is granted
    private fun cars(card: LinearLayout) {
        val bonded = getSystemService(BluetoothManager::class.java).adapter?.bondedDevices.orEmpty()
            .sortedBy { it.name ?: "" }
        if (bonded.isEmpty()) {
            card.addView(text("No paired devices", 16f).apply { alpha = 0.6f })
            return
        }
        val chosen = settings.carAddresses
        bonded.forEach { device ->
            val name = device.name ?: device.address
            card.addView(choice(name, null, device.address in chosen) {
                settings.setCar(device.address, name, device.address !in chosen)
                render()
            })
            card.addView(divider())
        }
        card.addView(switch("Start with car", settings.autoStart && chosen.isNotEmpty(), chosen.isNotEmpty()) { settings.autoStart = it })
    }

    /** Pick the voice and speed that read markers; tapping one plays a sample. */
    private fun voices(card: LinearLayout) {
        val tts = previewTts
        val voices = if (tts != null && previewReady) Voices.usable(tts) else emptyList()
        if (tts == null || voices.isEmpty()) {
            card.addView(text(if (previewReady) "No offline US English voices installed" else "Loading…", 16f).apply { alpha = 0.6f })
            return
        }
        val chosen = Voices.choose(tts, settings.voiceName)
        card.addView(choice("Automatic", null, settings.voiceName == null) { settings.voiceName = null; preview(); render() })
        voices.forEachIndexed { i, v ->
            card.addView(divider())
            card.addView(choice("Voice ${i + 1}", Voices.qualityLabel(v), settings.voiceName != null && v.name == chosen?.name) {
                settings.voiceName = v.name
                preview()
                render()
            })
        }

        // Speed: three segments.
        val speeds = LinearLayout(this).apply {
            background = rounded(CREAM, 12)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        Voices.SPEEDS.forEach { (label, rate) ->
            val selected = kotlin.math.abs(settings.speechRate - rate) < 0.01f
            speeds.addView(
                text(label, 15f, bold = selected).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, dp(8))
                    if (selected) background = rounded(Color.WHITE, 10)
                    setOnClickListener { settings.speechRate = rate; preview(); render() }
                },
                LinearLayout.LayoutParams(0, WRAP, 1f),
            )
        }
        card.addView(speeds, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
    }

    private fun preview() {
        val tts = previewTts ?: return
        Voices.choose(tts, settings.voiceName)?.let { tts.voice = it }
        tts.setSpeechRate(settings.speechRate)
        tts.speak(Voices.SAMPLE, TextToSpeech.QUEUE_FLUSH, null, "preview")
    }

    // ---------- Building blocks ----------

    /** A big serif title with one control at the right. */
    private fun header(title: String, sp: Float, trailing: () -> View) {
        content.addView(
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(4))
                addView(text(title, sp).apply { typeface = SERIF_BOLD }, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(trailing())
            },
        )
    }

    private fun card(build: LinearLayout.() -> Unit) {
        content.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(CARD, 24)
                setPadding(dp(20), dp(18), dp(20), dp(18))
                build()
            },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) },
        )
    }

    private fun eyebrow(s: String) = text(s.uppercase(), 12f, bold = true).apply {
        setTextColor(RED)
        letterSpacing = 0.08f
        setPadding(0, 0, 0, dp(8))
    }

    private fun title(s: String) = text(s, 22f).apply { typeface = SERIF_BOLD }

    /** An icon for the kind of place, its name, and how far away it is. */
    private fun nearbyRow(item: NearbyMarker, onTap: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(12), 0, dp(12))
        addView(
            ImageView(context).apply {
                setImageResource(
                    when (item.marker.kind) {
                        "courthouse" -> R.drawable.ic_kind_courthouse
                        "historic_site" -> R.drawable.ic_kind_site
                        else -> R.drawable.ic_kind_marker
                    },
                )
                contentDescription = item.marker.kindLabel
            },
            LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(12) },
        )
        addView(text(item.marker.title, 16f), LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(
            text(miles(item.distanceM), 14f).apply { alpha = 0.6f; setPadding(dp(8), 0, 0, 0) },
        )
        setOnClickListener { onTap() }
    }

    private fun miles(m: Double): String {
        val mi = Geo.metersToMiles(m)
        return if (mi < 0.1) "here" else String.format(Locale.US, if (mi < 10) "%.1f mi" else "%.0f mi", mi)
    }

    /** A label with one control at the right. */
    private fun row(label: String, trailing: () -> View) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, dp(8))
        addView(text(label, 16f), LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(trailing())
    }

    /** A tappable row with an optional small tag and a red check when chosen. */
    private fun choice(label: String, tag: String?, checked: Boolean, onPick: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(12), 0, dp(12))
        addView(text(label, 16f))
        if (tag != null) {
            addView(
                text(tag, 12f, bold = true).apply {
                    background = rounded(CREAM, 10)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(8) },
            )
        }
        addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        if (checked) addView(text("✓", 18f, bold = true).apply { setTextColor(RED) })
        setOnClickListener { onPick() }
    }

    private fun pill(label: String, onClick: () -> Unit) = text(label, 15f, bold = true).apply {
        setTextColor(Color.WHITE)
        background = rounded(NAVY, 18)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        setOnClickListener { onClick() }
    }

    private fun switch(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(NAVY)
        isChecked = checked
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(NAVY, Color.WHITE))
        trackTintList = ColorStateList(states, intArrayOf(NAVY, Color.GRAY))
        setPadding(0, dp(8), 0, dp(8))
        setOnCheckedChangeListener { _, on -> onChange(on) }
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(DIVIDER)
        layoutParams = LinearLayout.LayoutParams(MATCH, dp(1))
    }

    private fun text(s: String, sp: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(NAVY)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun hasLocation() = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val NEARBY_COUNT = 20 // same as iOS
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        private val CREAM = Color.parseColor("#F4EBD9")
        private val CARD = Color.parseColor("#FBF8F2")
        private val NAVY = Color.parseColor("#1F3A5F")
        private val RED = Color.parseColor("#B22234")
        private val DIVIDER = Color.parseColor("#1A1F3A5F")
        private val SERIF_BOLD: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
}
