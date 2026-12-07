package com.stevenwilliams.firefightersfitnesstest

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {
    private val engine = TestEngine
    private lateinit var ui: Ui
    private lateinit var p: Palette
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var adContainer: FrameLayout
    private lateinit var ads: Ads
    private lateinit var store: Store

    private var shownPhase: TestEngine.Phase? = null
    private var refreshers = ArrayList<() -> Unit>()
    private var stopPromptFor: Int? = null

    private val listener: () -> Unit = { onEngineChanged() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine.init(this)
        p = Palette.of(this)
        ui = Ui(this, p)
        buildFrame()
        store = Store(this) { runOnUiThread { onStoreChanged() } }
        ads = Ads(this, adContainer)
        ads.onPrivacyOptionsChanged = { runOnUiThread { rebuild() } }
        engine.addListener(listener)
        rebuild()
        store.connect()
        ads.prepare()
    }

    override fun onResume() {
        super.onResume()
        ads.resume()
    }

    override fun onPause() {
        ads.pause()
        super.onPause()
    }

    override fun onDestroy() {
        engine.removeListener(listener)
        ads.destroy()
        store.end()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (engine.phase == TestEngine.Phase.RUNNING) confirmStop()
        else if (engine.phase == TestEngine.Phase.FINISHED) engine.reset()
        else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ---- Frame: title bar, scrolling content, advert ----

    private fun buildFrame() {
        val root = ui.vertical().apply { setBackgroundColor(p.bg) }
        val title = ui.text("Firefighters Fitness Test", 19f, p.text, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(10))
        }
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        content = ui.vertical().apply { setPadding(0, 0, 0, ui.dp(28)) }
        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        adContainer = FrameLayout(this).apply { visibility = View.GONE }
        root.addView(adContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)

        // Draw behind the status and navigation bars, then pad for them and the keyboard.
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val light = if (isNight()) 0 else
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(light,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                (if (isNight()) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
        }
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = if (Build.VERSION.SDK_INT >= 29) android.graphics.Color.TRANSPARENT else p.bg
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int; val bottom: Int; val left: Int; val right: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                top = bars.top; bottom = maxOf(bars.bottom, ime.bottom); left = bars.left; right = bars.right
            } else {
                @Suppress("DEPRECATION")
                run {
                    top = insets.systemWindowInsetTop; bottom = insets.systemWindowInsetBottom
                    left = insets.systemWindowInsetLeft; right = insets.systemWindowInsetRight
                }
            }
            v.setPadding(left, top, right, bottom)
            insets
        }
    }

    private fun isNight(): Boolean =
        (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun onEngineChanged() {
        if (engine.phase != shownPhase) rebuild() else refreshers.forEach { it() }
    }

    private fun onStoreChanged() {
        store.message?.let { msg ->
            store.message = null
            AlertDialog.Builder(this).setTitle("Purchases").setMessage(msg).setPositiveButton("OK", null).show()
        }
        if (engine.phase == TestEngine.Phase.SETUP) rebuild()
        updateAds()
    }

    private fun updateAds() {
        ads.setVisible(engine.phase != TestEngine.Phase.RUNNING && !store.adsRemoved)
    }

    private fun rebuild() {
        hideKeyboard()
        shownPhase = engine.phase
        refreshers = ArrayList()
        content.removeAllViews()
        when (engine.phase) {
            TestEngine.Phase.SETUP -> buildSetup()
            TestEngine.Phase.RUNNING -> buildRunning()
            TestEngine.Phase.FINISHED -> buildResult()
        }
        if (engine.phase == TestEngine.Phase.RUNNING) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updateAds()
        scroll.scrollTo(0, 0)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        currentFocus?.let { imm.hideSoftInputFromWindow(it.windowToken, 0); it.clearFocus() }
    }

    // ---- Setup ----

    private fun buildSetup() {
        content.addView(ui.header("Your details"))
        val details = ui.card()
        val ageField = ui.numberField("Years").apply { setText(engine.age?.toString() ?: "") }
        ui.onText(ageField) { s ->
            val v = s.toIntOrNull()
            if (v != engine.age) engine.age = v
        }
        ui.add(details, ui.row("Age", ageField))
        val heightValue = ui.value(engine.height.label)
        ui.add(details, ui.row("Step height", heightValue).also { r ->
            ui.tappable(r) {
                val options = StepHeight.entries
                choose("Step height", options.map { it.label }, options.indexOf(engine.height)) { engine.height = options[it] }
            }
        })
        val maxValue = ui.value("–")
        val stopValue = ui.value("–")
        ui.add(details, ui.row("Max heart rate", maxValue))
        ui.add(details, ui.row("Test stops above", stopValue))
        content.addView(details)

        content.addView(ui.header("Your service's standard"))
        val standardCard = ui.card()
        val formulaValue = ui.value(engine.formula.title)
        ui.add(standardCard, ui.row("Max heart rate formula", formulaValue).also { r ->
            ui.tappable(r) {
                val options = MaxHRFormula.entries
                choose("Max heart rate formula", options.map { it.title }, options.indexOf(engine.formula)) { engine.formula = options[it] }
            }
        })
        val passField = ui.numberField("42.3", decimal = true, maxLen = 5, widthDp = 64).apply {
            setText(Chester.formatStandard(engine.standard))
        }
        ui.onText(passField) { s ->
            val v = s.replace(',', '.').toDoubleOrNull()
            if (v != null && v in 10.0..90.0 && v != engine.standard) engine.standard = v
        }
        val passRight = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(passField)
            addView(ui.text(" ml/kg/min", 15f, p.secondary))
        }
        ui.add(standardCard, ui.row("Pass mark (VO₂max)", passRight))
        content.addView(standardCard)
        val standardFooter = ui.footer()
        content.addView(standardFooter)

        val setupRefresh = {
            heightValue.text = engine.height.label
            formulaValue.text = engine.formula.title
            maxValue.text = engine.maxHR?.let { "$it bpm" } ?: "–"
            stopValue.text = engine.stopHR?.let { "$it bpm" } ?: "–"
            val ageLine = engine.age?.takeIf { it in 16..80 }?.let { " " + engine.formula.explain(it) } ?: ""
            standardFooter.text = engine.formula.detail + ageLine +
                " The fire service pass mark is 42.3 by default. Change it if your service uses a different one."
        }
        setupRefresh()
        refreshers.add(setupRefresh)

        engine.notice?.let { n ->
            content.addView(ui.gap(16))
            val c = ui.card()
            ui.add(c, ui.row(n, labelColor = p.accent))
            content.addView(c)
        }

        content.addView(ui.header("Start the test"))
        val startCard = ui.card()
        val restField = ui.numberField("bpm")
        ui.add(startCard, ui.row("Starting heart rate", restField))
        ui.add(startCard, ui.button("Start test") {
            val error = engine.start(restField.text.toString().toIntOrNull())
            if (error != null) {
                AlertDialog.Builder(this).setTitle("Can't start").setMessage(error).setPositiveButton("OK", null).show()
            }
        })
        content.addView(startCard)
        content.addView(ui.footer("Take your pulse at rest (optional), then press Start test. Follow the beat, and at the end of each stage type in your heart rate. If it goes over the stop figure, the test ends and you get your score."))

        content.addView(ui.header("App"))
        val appCard = ui.card()
        if (store.adsRemoved) {
            ui.add(appCard, ui.row("Ads removed. Thank you!", labelColor = p.green))
        } else {
            val price = ui.value(if (store.busy) "…" else store.price ?: "99p")
            ui.add(appCard, ui.row("Remove ads", price, labelColor = p.accent).also { r ->
                ui.tappable(r) { if (!store.busy) store.buy(this) }
            })
        }
        ui.add(appCard, ui.button("Restore purchase") { if (!store.busy) store.restore() })
        if (ads.privacyOptionsRequired) {
            ui.add(appCard, ui.button("Ad privacy choices") { ads.showPrivacyOptions() })
        }
        content.addView(appCard)
        content.addView(ui.footer("This app gives an estimate of aerobic fitness. Stop if you feel unwell, dizzy or in pain, or if the effort feels hard."))
    }

    private fun choose(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, which ->
                onPick(which)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---- Running ----

    private fun buildRunning() {
        content.addView(ui.gap(8))
        val top = ui.card()
        val box = ui.vertical().apply { setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(18)) }
        val stage = ui.text("", 40f, p.text, bold = true)
        val rate = ui.text("", 16f, p.secondary)
        val timeRow = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        val time = ui.text("", 26f, p.text, bold = true).apply { fontFeatureSettings = "tnum" }
        val timeLabel = ui.text("", 15f, p.secondary).apply { setPadding(ui.dp(8), 0, 0, ui.dp(3)) }
        timeRow.addView(time); timeRow.addView(timeLabel)
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
        }
        box.addView(stage); box.addView(rate); box.addView(timeRow)
        box.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(12)).apply { topMargin = ui.dp(10) })
        top.addView(box)
        content.addView(top)

        // Record box: the quick way to log a stage's heart rate.
        content.addView(ui.header("Record heart rate"))
        val rec = ui.card()
        val recBox = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(18), ui.dp(10), ui.dp(12), ui.dp(10))
        }
        val heart = ui.text("♥", 26f, p.accent)
        val recField = ui.numberField("bpm", widthDp = 110, size = 30f).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(p.text)
            setPadding(ui.dp(12), ui.dp(4), 0, ui.dp(4))
        }
        val recButton = ui.text("Record", 17f, android.graphics.Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(22), ui.dp(12), ui.dp(22), ui.dp(12))
            background = GradientDrawable().apply { setColor(p.accent); cornerRadius = ui.dp(24).toFloat() }
        }
        recBox.addView(heart)
        recBox.addView(recField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        recBox.addView(recButton)
        rec.addView(recBox)
        content.addView(rec)
        val recNote = ui.footer()
        content.addView(recNote)
        val doRecord = {
            val hr = recField.text.toString().toIntOrNull()
            recNote.tag = "msg"
            if (hr == null || hr < 30 || hr > 230) {
                recNote.text = "Type your heart rate in beats per minute, then press Record."
            } else {
                recNote.text = engine.record(hr) + " recorded."
                recField.setText("")
                checkStop(hr)
            }
        }
        recButton.setOnClickListener { doRecord() }
        recField.setOnEditorActionListener { _, _, _ -> doRecord(); true }

        content.addView(ui.header("Stage readings"))
        val stagesCard = ui.card()
        val fields = stageRows(stagesCard, live = true)
        content.addView(stagesCard)

        content.addView(ui.gap(22))
        val stopCard = ui.card()
        ui.add(stopCard, ui.button("Stop test") { confirmStop() })
        content.addView(stopCard)

        val refresh = {
            val s = engine.stageIndex
            stage.text = s?.let { "Stage ${it + 1}" } ?: "Get ready"
            rate.text = s?.let { "${Chester.stepRates[it]} steps a minute" } ?: "Stage 1 starts soon"
            val secs = Math.ceil(engine.secondsLeftInStage).toInt()
            time.text = String.format(Locale.UK, "%d:%02d", secs / 60, secs % 60)
            timeLabel.text = if (s == null) "to start" else "left in stage"
            progress.progress = (minOf(1.0, engine.elapsed / TestEngine.testLength) * 1000).toInt()
            if (recNote.tag != "msg") {
                recNote.text = "At the end of each stage, type your heart rate and press Record." +
                    (engine.stopHR?.let { " The test stops above $it bpm." } ?: "")
            }
            syncStageFields(fields)
            fields.forEachIndexed { i, f -> f.second.setTextColor(if (i == s) p.accent else p.text) }
        }
        ui.onText(recField) { if (it.isNotEmpty()) recNote.tag = null }
        refresh()
        refreshers.add(refresh)
    }

    /** Stage rows with editable readings. Returns (field, title) for each stage. */
    private fun stageRows(card: LinearLayout, live: Boolean): List<Pair<EditText, TextView>> {
        val out = ArrayList<Pair<EditText, TextView>>()
        for (i in 0 until 5) {
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ui.dp(58)
                setPadding(ui.dp(18), ui.dp(8), ui.dp(18), ui.dp(8))
            }
            val labels = ui.vertical()
            val title = ui.text("Stage ${i + 1}", 16f, p.text, bold = true)
            val sub = ui.text("${Chester.stepRates[i]} steps/min · ${engine.height.costs[i].toInt()} ml/kg/min", 12.5f, p.secondary)
            labels.addView(title); labels.addView(sub)
            row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val field = ui.numberField("bpm", size = 19f).apply {
                setTextColor(p.text)
                setText(engine.stageHR[i]?.toString() ?: "")
            }
            ui.onText(field) { s ->
                val v = s.toIntOrNull()
                if (v != engine.stageHR[i]) {
                    engine.setStageHR(i, v)
                    if (live) checkStop(v)
                }
            }
            row.addView(field)
            ui.add(card, row)
            out.add(field to title)
        }
        return out
    }

    /** Puts readings recorded elsewhere into boxes the user isn't typing in. */
    private fun syncStageFields(fields: List<Pair<EditText, TextView>>) {
        fields.forEachIndexed { i, (f, _) ->
            val want = engine.stageHR[i]?.toString() ?: ""
            if (!f.hasFocus() && f.text.toString() != want) f.setText(want)
        }
    }

    private fun checkStop(hr: Int?) {
        if (hr == null || !engine.isOverStop(hr) || stopPromptFor == hr) return
        stopPromptFor = hr
        val stop = engine.stopHR ?: return
        AlertDialog.Builder(this)
            .setTitle("Stop stepping")
            .setMessage("$hr bpm is over your stop figure of $stop bpm (80% of your max heart rate).")
            .setPositiveButton("Stop and see my score") { _, _ -> engine.stopForThreshold(hr) }
            .setNegativeButton("Fix the reading", null)
            .setOnDismissListener { stopPromptFor = null }
            .show()
    }

    private fun confirmStop() {
        AlertDialog.Builder(this)
            .setTitle("Stop the test now?")
            .setPositiveButton("Stop and work out my score") { _, _ -> engine.finish(TestEngine.EndReason.STOPPED) }
            .setNegativeButton("Keep going", null)
            .show()
    }

    // ---- Result ----

    private fun buildResult() {
        content.addView(ui.gap(8))
        val top = ui.card()
        val box = ui.vertical().apply { setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(18)) }
        val caption = ui.text("Estimated VO₂max", 15f, p.secondary)
        val numberRow = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        val number = ui.text("", 60f, p.text, bold = true).apply { fontFeatureSettings = "tnum" }
        numberRow.addView(number)
        numberRow.addView(ui.text(" ml/kg/min", 15f, p.secondary).apply { setPadding(0, 0, 0, ui.dp(12)) })
        val verdict = ui.text("", 17f, p.green, bold = true)
        val formulaLine = ui.text("", 13f, p.secondary).apply { setPadding(0, ui.dp(6), 0, 0) }
        val reliability = ui.text("", 13f, p.secondary).apply { setPadding(0, ui.dp(4), 0, 0) }
        val none = ui.text("Not enough readings to estimate VO₂max. You need heart rates from at least two stages, rising from one stage to the next.", 16f)
        listOf(caption, numberRow, verdict, formulaLine, reliability, none).forEach { box.addView(it) }
        engine.notice?.let { box.addView(ui.text(it, 13f, p.text).apply { setPadding(0, ui.dp(10), 0, 0) }) }
        top.addView(box)
        content.addView(top)

        content.addView(ui.gap(14))
        val chartCard = ui.card()
        val chart = ResultChart(this, p)
        chartCard.addView(chart, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(260)).apply {
            setMargins(ui.dp(8), ui.dp(12), ui.dp(12), ui.dp(8))
        })
        content.addView(chartCard)

        content.addView(ui.header("Stage readings"))
        val stagesCard = ui.card()
        stageRows(stagesCard, live = false)
        content.addView(stagesCard)
        content.addView(ui.footer("You can correct a reading and the score updates."))

        content.addView(ui.gap(16))
        val info = ui.card()
        ui.add(info, ui.row("Starting heart rate", ui.value(engine.restHR?.let { "$it bpm" } ?: "–")))
        ui.add(info, ui.row("Step height", ui.value("${engine.height.cm} cm")))
        content.addView(info)

        content.addView(ui.gap(16))
        val again = ui.card()
        ui.add(again, ui.button("New test") { engine.reset() })
        content.addView(again)

        val refresh = {
            val r = engine.result
            val show = if (r != null) View.VISIBLE else View.GONE
            listOf(caption, numberRow, verdict, formulaLine, reliability).forEach { it.visibility = show }
            none.visibility = if (r == null) View.VISIBLE else View.GONE
            chartCard.visibility = show
            if (r != null) {
                number.text = String.format(Locale.UK, "%.1f", r.vo2max)
                val mark = Chester.formatStandard(engine.standard)
                if (r.vo2max >= engine.standard) {
                    verdict.text = "✓ Pass: meets your $mark standard"
                    verdict.setTextColor(p.green)
                } else {
                    verdict.text = String.format(Locale.UK, "⚠ %.1f below your %s standard", engine.standard - r.vo2max, mark)
                    verdict.setTextColor(p.orange)
                }
                val age = engine.age ?: 0
                formulaLine.text = "Max heart rate: ${engine.formula.title}. ${engine.formula.explain(age)}"
                reliability.text = when {
                    r.pointsUsed < 3 -> "Based on ${r.pointsUsed} stages. Three or more give a more reliable estimate."
                    r.r2 < 0.9 -> "Your readings don't sit close to a straight line, so treat this result with caution."
                    else -> ""
                }
                reliability.visibility = if (reliability.text.isEmpty()) View.GONE else View.VISIBLE
                chart.costs = engine.height.costs
                chart.hrs = engine.stageHR.toList()
                chart.result = r
                chart.maxHR = (engine.maxHR ?: 0).toDouble()
                chart.stopHR = (engine.stopHR ?: 0).toDouble()
                chart.standard = engine.standard
                chart.invalidate()
            }
        }
        refresh()
        refreshers.add(refresh)
    }
}
