package com.ronnie.texasmarkers

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/**
 * Reads markers aloud with Android's built-in, offline text-to-speech (free, no AI service).
 * Speaks as navigation guidance so music ducks instead of stopping. Remembers what it has read
 * only for this drive (so it doesn't loop on a marker you're parked beside); nothing is saved.
 */
class Announcer(context: Context, private val onStateChanged: () -> Unit) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    /** Read on this drive. Kept in memory only; the next drive starts fresh. */
    private val heard = HashSet<Long>()

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(audioAttributes)
        .build()

    @Volatile private var ready = false
    @Volatile var speakingMarker: Marker? = null
        private set
    @Volatile var muted = false

    private var failedSpeaks = 0
    private var connectedAt = 0L
    // Declared after the fields connect() sets; `progress` is a getter so it's safe to use here.
    private var tts: TextToSpeech = connect()

    /** Binds to Android's speech engine. Called again if the engine goes away mid-drive. */
    private fun connect(): TextToSpeech {
        connectedAt = System.currentTimeMillis()
        lateinit var engine: TextToSpeech
        engine = TextToSpeech(appContext) { status ->
            if (engine !== tts) return@TextToSpeech
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                engine.language = Locale.US
                applyVoice()
                Log.i(TAG, "Voice: ${engine.voice?.name}")
                engine.setAudioAttributes(audioAttributes)
            }
        }
        engine.setOnUtteranceProgressListener(progress)
        return engine
    }

    /** After a few failed tries in a row, drop the connection and bind again. */
    private fun reconnectIfStuck() {
        failedSpeaks++
        if (failedSpeaks < 3 || System.currentTimeMillis() - connectedAt < 15_000) return
        Log.w(TAG, "Reconnecting to the speech engine")
        failedSpeaks = 0
        ready = false
        runCatching { tts.shutdown() }
        tts = connect()
    }

    private val settings = Settings(appContext)

    /** Uses the voice and speed chosen on the phone screen (or the best voice), read fresh each time. */
    private fun applyVoice() {
        Voices.choose(tts, settings.voiceName)?.let { if (tts.voice?.name != it.name) tts.voice = it }
        tts.setSpeechRate(settings.speechRate)
    }

    private val progress: UtteranceProgressListener
        get() = object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { lastActivity = System.currentTimeMillis() }
            // A marker is several utterances (one per sentence); it's finished after the last.
            override fun onDone(utteranceId: String?) {
                lastActivity = System.currentTimeMillis()
                if (utteranceId?.endsWith(LAST) == true) finished()
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { if (isCurrent(utteranceId)) finished() }
            // Starting another marker flushes this one; only finish if it's still the current marker.
            override fun onStop(utteranceId: String?, interrupted: Boolean) { if (isCurrent(utteranceId)) finished() }
        }

    private fun isCurrent(utteranceId: String?): Boolean {
        val m = speakingMarker ?: return false
        return utteranceId?.startsWith("marker-${m.atlasNumber}-") == true
    }

    /** Last time the engine showed signs of life (start, or a sentence started or finished). */
    @Volatile private var lastActivity = 0L

    /**
     * True while a marker is being read. If the engine dropped it without telling us (it can
     * restart in the background and lose queued speech), notice after a few quiet seconds
     * and free up so the next marker isn't blocked forever.
     */
    val isSpeaking: Boolean
        get() {
            if (speakingMarker == null) return false
            if (!tts.isSpeaking && System.currentTimeMillis() - lastActivity > STALL_MS) {
                Log.w(TAG, "Speech engine went quiet without finishing; moving on")
                finished()
                return false
            }
            return true
        }

    fun alreadyHeard(marker: Marker) = marker.atlasNumber in heard

    /**
     * Reads a marker aloud: where it is, its title, a short pause, then the inscription one
     * sentence at a time (natural pauses, and Skip cuts in quickly). Returns false if speech
     * isn't ready yet. [where] is e.g. "on your right, about a quarter mile ahead".
     */
    fun announce(marker: Marker, where: String? = null): Boolean {
        if (!ready) return false
        val countyLine = marker.kind == "county"
        speakingMarker = marker
        lastActivity = System.currentTimeMillis()
        audioManager.requestAudioFocus(focusRequest)
        applyVoice()
        val id = "marker-${marker.atlasNumber}"
        val first = if (countyLine) "Now entering ${Pronunciations.apply(marker.spokenTitle)}."
            else if (where != null) "${marker.kindLabel} $where." else "${marker.kindLabel}."
        // Fails while the engine is reconnecting; then nothing was queued, so try again on a later fix.
        if (tts.speak(first, TextToSpeech.QUEUE_FLUSH, null, "$id-intro") != TextToSpeech.SUCCESS) {
            Log.w(TAG, "Speech engine not ready; will retry")
            reconnectIfStuck()
            speakingMarker = null
            audioManager.abandonAudioFocusRequest(focusRequest)
            return false
        }
        Log.i(TAG, "Reading ${marker.kind}: ${marker.title}")
        failedSpeaks = 0
        // The tracker decides when to repeat county lines.
        if (!countyLine) heard.add(marker.atlasNumber)
        if (!countyLine) {
            tts.speak(Pronunciations.apply(marker.spokenTitle) + ".", TextToSpeech.QUEUE_ADD, null, "$id-title")
        }
        tts.playSilentUtterance(600, TextToSpeech.QUEUE_ADD, "$id-pause")
        val sentences = sentences(Pronunciations.apply(marker.speechText))
        sentences.forEachIndexed { i, sentence ->
            val sid = if (i == sentences.lastIndex) "$id-$i$LAST" else "$id-$i"
            tts.speak(sentence, TextToSpeech.QUEUE_ADD, null, sid)
        }
        if (sentences.isEmpty()) tts.playSilentUtterance(1, TextToSpeech.QUEUE_ADD, "$id-0$LAST")
        onStateChanged()
        return true
    }

    private fun sentences(text: String): List<String> =
        text.split(SENTENCE_BREAK).map { it.trim() }.filter { it.isNotEmpty() }

    fun stop() {
        tts.stop()
        finished()
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
        audioManager.abandonAudioFocusRequest(focusRequest)
    }

    private fun finished() {
        if (speakingMarker == null) return
        speakingMarker = null
        audioManager.abandonAudioFocusRequest(focusRequest)
        onStateChanged()
    }
}

private const val TAG = "Announcer"
private const val LAST = "-last"
private const val STALL_MS = 10_000L
// After . ! or ? (and an optional closing quote or bracket), before the next sentence's capital.
private val SENTENCE_BREAK = Regex("(?<=[.!?][\"')]?)\\s+(?=[\"(]?[A-Z0-9])")
