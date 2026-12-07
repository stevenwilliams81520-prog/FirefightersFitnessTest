package com.stevenwilliams.firefightersfitnesstest

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Runs the Chester Step Test: metronome, voice prompts, stage timing,
 * typed-in heart rates and the VO₂max estimate. One instance for the app,
 * so a running test survives the screen being rebuilt.
 */
object TestEngine {
    enum class Phase { SETUP, RUNNING, FINISHED }
    enum class EndReason { COMPLETED, THRESHOLD, STOPPED }

    const val LEAD_IN = 10.0
    val testLength: Double get() = LEAD_IN + Chester.STAGE_SECONDS * 5

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()

    // Settings
    var age: Int? = null
        set(v) { field = v; save(); changed() }
    var height: StepHeight = StepHeight.CM30
        set(v) { field = v; save(); changed() }
    var formula: MaxHRFormula = MaxHRFormula.TANAKA_OVER_40
        set(v) { field = v; save(); changed() }
    /** The VO₂max the user is aiming for (their service's pass mark). */
    var standard: Double = Chester.DEFAULT_STANDARD
        set(v) { field = v; save(); changed() }

    // Test state
    var restHR: Int? = null; private set
    val stageHR: MutableList<Int?> = MutableList(5) { null }
    var phase = Phase.SETUP; private set
    var elapsed = 0.0; private set
    var endReason: EndReason? = null; private set
    var notice: String? = null; private set

    val maxHR: Int? get() = age?.let { Chester.maxHR(it, formula) }
    val stopHR: Int? get() = age?.let { Chester.stopHR(it, formula) }
    val result: ChesterResult? get() = age?.let { Chester.estimate(it, height, stageHR, formula) }

    /** 0-based stage being stepped, or null during the lead-in. */
    val stageIndex: Int?
        get() {
            val t = elapsed - LEAD_IN
            return if (t < 0) null else minOf(4, (t / Chester.STAGE_SECONDS).toInt())
        }
    val secondsLeftInStage: Double
        get() {
            val s = stageIndex ?: return maxOf(0.0, LEAD_IN - elapsed)
            return maxOf(0.0, LEAD_IN + (s + 1) * Chester.STAGE_SECONDS - elapsed)
        }

    private val metronome = Metronome(LEAD_IN)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var startTime = 0L
    private var cues: List<Pair<Double, () -> Unit>> = emptyList()
    private var nextCue = 0
    private var focusRequest: AudioFocusRequest? = null

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val a = prefs.getInt("age", 0)
        age = if (a > 0) a else null
        height = StepHeight.fromCm(prefs.getInt("height", 30))
        formula = MaxHRFormula.fromKey(prefs.getString("formula", null))
        val s = prefs.getFloat("standard", 0f).toDouble()
        standard = if (s > 0) Math.round(s * 10) / 10.0 else Chester.DEFAULT_STANDARD
        tts = TextToSpeech(app) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.UK
                ttsReady = true
            }
        }
    }

    private fun save() {
        if (!::prefs.isInitialized) return
        prefs.edit()
            .putInt("age", age ?: 0)
            .putInt("height", height.cm)
            .putString("formula", formula.key)
            .putFloat("standard", standard.toFloat())
            .apply()
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun changed() { listeners.toList().forEach { it() } }

    /** Changes a stage reading (typed in or corrected). */
    fun setStageHR(i: Int, hr: Int?) {
        if (stageHR[i] == hr) return
        stageHR[i] = hr
        changed()
    }

    // ---- Running the test ----

    /** Starts the test. Returns an error message if it can't start. */
    fun start(restingHR: Int?): String? {
        if (phase == Phase.RUNNING) return "A test is already running."
        val a = age
        if (a == null || a < 16 || a > 80) return "Enter your age (16 to 80) first."
        if (restingHR != null && restingHR >= 100) {
            return "Starting heart rate $restingHR is high. Rest for a few minutes and try again."
        }
        restHR = restingHR
        for (i in 0 until 5) stageHR[i] = null
        endReason = null
        notice = null
        requestFocus()
        metronome.start()
        buildCues()
        startTime = SystemClock.elapsedRealtime()
        elapsed = 0.0
        phase = Phase.RUNNING
        main.post(ticker)
        changed()
        return null
    }

    fun finish(reason: EndReason, message: String? = null) {
        if (phase != Phase.RUNNING) return
        main.removeCallbacks(ticker)
        metronome.stop()
        endReason = reason
        if (message != null) notice = message
        phase = Phase.FINISHED
        when (reason) {
            EndReason.THRESHOLD -> say("Stop stepping. You've reached your target heart rate.")
            EndReason.COMPLETED -> say("Test complete. Stop stepping.")
            EndReason.STOPPED -> tts?.stop()
        }
        main.postDelayed({ abandonFocus() }, 4000)
        changed()
    }

    fun reset() {
        if (phase == Phase.RUNNING) finish(EndReason.STOPPED)
        phase = Phase.SETUP
        elapsed = 0.0
        for (i in 0 until 5) stageHR[i] = null
        restHR = null
        endReason = null
        notice = null
        changed()
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (phase != Phase.RUNNING) return
            elapsed = (SystemClock.elapsedRealtime() - startTime) / 1000.0
            while (nextCue < cues.size && cues[nextCue].first <= elapsed) {
                val action = cues[nextCue].second
                nextCue++
                action()
                if (phase != Phase.RUNNING) return
            }
            changed()
            main.postDelayed(this, 100)
        }
    }

    /**
     * A heart rate typed in with Record. In the first 15 seconds of a stage it
     * belongs to the stage just finished. Returns a short confirmation.
     */
    fun record(hr: Int): String {
        if (phase != Phase.RUNNING) return "No test running"
        val s = stageIndex ?: return "Stage 1 hasn't started"
        val intoStage = elapsed - LEAD_IN - s * Chester.STAGE_SECONDS
        val target = if (intoStage < 15 && s > 0) s - 1 else s
        stageHR[target] = hr
        changed()
        return "Stage ${target + 1}: $hr bpm"
    }

    /** True when a reading during the test is over the stop figure. */
    fun isOverStop(hr: Int?): Boolean {
        val stop = stopHR ?: return false
        return phase == Phase.RUNNING && hr != null && hr > stop
    }

    fun stopForThreshold(hr: Int) {
        val stop = stopHR ?: return
        val s = (stageIndex ?: 0) + 1
        finish(
            EndReason.THRESHOLD,
            "Your heart rate of $hr went over $stop bpm (80% of your max), so the test stopped in stage $s."
        )
    }

    private fun buildCues() {
        val numbers = listOf("one", "two", "three", "four", "five")
        val rates = listOf("fifteen", "twenty", "twenty five", "thirty", "thirty five")
        val list = ArrayList<Pair<Double, () -> Unit>>()
        list.add(0.0 to { say("Get ready. Stage one, fifteen steps a minute. Start stepping on the beat.") })
        for (i in 0 until 5) {
            val start = LEAD_IN + i * Chester.STAGE_SECONDS
            val end = start + Chester.STAGE_SECONDS
            if (i > 0) list.add((start + 0.5) to { say("Stage ${numbers[i]}. ${rates[i]} steps a minute.") })
            list.add((end - 15) to { say("Fifteen seconds. Get ready to record your heart rate.") })
            list.add(end to { if (i == 4) finish(EndReason.COMPLETED) })
        }
        cues = list.sortedBy { it.first }
        nextCue = 0
    }

    private fun say(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fft")
    }

    // ---- Audio focus: quieten other apps' music during the test ----

    private fun audioManager() = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun requestFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        focusRequest = req
        audioManager().requestAudioFocus(req)
    }

    private fun abandonFocus() {
        if (phase == Phase.RUNNING) return
        focusRequest?.let { audioManager().abandonAudioFocusRequest(it) }
        focusRequest = null
    }
}
