package com.blindindiantech.blindcarrom

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Vibrator
import android.util.Log
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.random.Random

class BorderPursuitActivity : AppCompatActivity() {

    companion object {
        private const val TICK_MS = 250L
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private var lastAnnouncement: String = ""

    private var running = false
    private var started = false
    private var engineOn = false
    private var over = false
    private var reversing = false
    private var speed = 0f
    private var ticks = 0
    private var score = 0
    private val loopIds = HashMap<String, Int>()
    private val LOOP_VOL = 0.6f
    private val lastPress = HashMap<String, Long>()

    private var distance = 0f
    private var noise = 0f
    private var heat = 0f
    private var trail = 0
    private var hidden = false
    private var chopperIn = 0
    private var chopperTicks = 0
    private var jeep = 0
    private var jeepTrail = 0
    private var timeLeft = 0

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            if (started && !over) {
                ticks++
                if (speed > 0f) speed = (speed - if (engineOn) 0.25f else 2f).coerceAtLeast(0f)
                step()
            }
            syncLoops()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this)
        TtsRouter.init(this)

        val scrollView = ScrollView(this)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        scrollView.addView(root)

        Ui.text(this, root, L.tr("बॉर्डर नाइट परस्यूट", "Border Night Pursuit"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("धीरे सरकें (शांत)", "Creep Forward (Quiet)")) { accelerate(3f, 15f) }
        Ui.holdButton(this, root, L.tr("तेज़ भागें (शोर)", "Boost Speed (Loud)")) { accelerate(8f, 60f) }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(12f) }
        Ui.button(this, root, L.tr("बायाँ रास्ता", "Left trail")) { trailTo(0) }
        Ui.button(this, root, L.tr("दायाँ रास्ता", "Right trail")) { trailTo(1) }
        Ui.button(this, root, L.tr("रिवर्स", "Reverse")) { toggleReverse() }
        Ui.button(this, root, L.tr("पुलिस और हेलिकॉप्टर रडार", "Scan Police & Chopper Radar")) { radar() }
        Ui.button(this, root, L.tr("झाड़ियों में छिपें (पूरा रुकें)", "Hide in Bushes (Full Stop)")) { hide() }
        Ui.button(this, root, L.tr("शोर और हीट स्तर जाँचें", "Check Noise & Heat Level")) { levels() }

        Ui.button(this, root, L.tr("इंजन चालू / बंद", "Engine on / off")) { toggleEngine() }

        Ui.button(this, root, L.tr("स्थिति पढ़ें", "Read the status")) { say(summary()) }
        Ui.button(this, root, L.tr("पिछली घोषणा दोहराएँ", "Repeat last announcement")) {
            say(if (lastAnnouncement.isEmpty()) L.tr("अभी कोई घोषणा नहीं है।", "No announcement yet.") else lastAnnouncement, record = false)
        }
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }

        setContentView(scrollView)
        resetGame()
    }

    override fun onResume() {
        super.onResume()
        running = true
        handler.removeCallbacks(loop)
        handler.post(loop)
    }

    override fun onPause() {
        running = false
        handler.removeCallbacks(loop)
        handler.removeCallbacksAndMessages(null)
        stopAllLoops()
        super.onPause()
    }

    private fun say(text: String, flush: Boolean = true, record: Boolean = true) {
        status.text = text
        if (record) lastAnnouncement = text
        TtsRouter.speak("game", text, flush)
    }

    private fun buzz() {
        try {
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            @Suppress("DEPRECATION")
            vibrator?.vibrate(400)
        } catch (e: Exception) {
            Log.e("BorderPursuit", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_border_pursuit", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("BorderPursuit", "Could not read score", e)
        0
    }

    private fun saveScore(value: Int) {
        try {
            val p = prefs()
            val edit = p.edit()
            edit.putInt("plays", p.getInt("plays", 0) + 1)
            if (value > p.getInt("best", 0)) edit.putInt("best", value)
            edit.apply()
        } catch (e: Exception) {
            Log.e("BorderPursuit", "Could not save score", e)
        }
    }

    private fun loopSound(name: String, on: Boolean, pan: Float = 0f, rate: Float = 1f) {
        val id = loopIds[name]
        if (on && running) {
            if (id == null) loopIds[name] = Sfx.playLoopRate(name, LOOP_VOL, rate)
            else Sfx.tune(id, LOOP_VOL, rate)
        } else if (id != null) {
            Sfx.stop(id)
            loopIds.remove(name)
        }
    }

    private fun stopAllLoops() {
        for (id in loopIds.values) Sfx.stop(id)
        loopIds.clear()
    }

    private fun syncLoops() {
        val live = engineOn && !over
        loopSound("engine_loop", live, 0f, 0.7f + speed / 100f)
        extraLoops()
    }

    private fun ready(key: String, gapMs: Long): Boolean {
        val now = System.currentTimeMillis()
        if (now - (lastPress[key] ?: 0L) < gapMs) return false
        lastPress[key] = now
        return true
    }

    private fun blocked(): Boolean {
        if (over) say(L.tr("खेल खत्म। नया खेल शुरू करने के लिए इंजन चालू दबाएँ।", "Game over. Press Engine on to play again."))
        return over
    }

    private fun resetGame() {
        over = false
        started = false
        engineOn = false
        reversing = false
        speed = 0f
        ticks = 0
        score = 0
        lastPress.clear()
        reset()
    }

    private fun startEngine() {
        if (over) resetGame()
        if (engineOn) return
        engineOn = true
        Sfx.play("engine_start", 1f)
        if (!started) {
            started = true
            say(intro())
        } else {
            say(L.tr("इंजन चालू।", "Engine on."))
        }
        syncLoops()
    }

    private fun toggleEngine() {
        if (engineOn && !over) {
            engineOn = false
            Sfx.play("engine_stop", 1f)
            say(L.tr("इंजन बंद।", "Engine off."))
            syncLoops()
        } else {
            startEngine()
        }
    }

    private fun accelerate(amount: Float, max: Float) {
        if (blocked()) return
        if (!engineOn) startEngine()
        if (!canMove() || !ready("gas", 200L)) return
        if (speed < max) speed = (speed + amount).coerceAtMost(max)
        if (ready("gasTalk", 1500L)) say(L.tr("रफ़्तार ${speed.toInt()}", "Speed ${speed.toInt()}"), flush = false, record = false)
    }

    private fun brake(amount: Float) {
        if (blocked() || !ready("brake", 200L)) return
        if (speed > 20f) Sfx.play("brake", 0.8f)
        speed = (speed - amount).coerceAtLeast(0f)
        onBrake(amount)
        if (ready("brakeTalk", 1200L) || speed == 0f) {
            say(if (speed == 0f) L.tr("गाड़ी रुक गई।", "Stopped.") else L.tr("ब्रेक, रफ़्तार ${speed.toInt()}", "Braking, speed ${speed.toInt()}"), flush = false, record = false)
        }
    }

    private fun toggleReverse() {
        if (blocked()) return
        if (speed > 1f) {
            say(L.tr("रिवर्स लगाने से पहले गाड़ी रोकें।", "Stop before changing gear."))
            return
        }
        reversing = !reversing
        Sfx.play("gear_shift", 1f)
        say(if (reversing) L.tr("रिवर्स गियर। पीछे जाने के लिए एक्सेलरेट दबाएँ।", "Reverse gear. Press accelerate to move back.") else L.tr("आगे का गियर।", "Forward gear."))
    }

    /** Metres moved during one tick; negative while reversing. */
    private fun moved(): Float = speed / 3.6f * (TICK_MS / 1000f) * (if (reversing) -1f else 1f)

    private fun chance(p: Float): Boolean = Random.nextFloat() < p

    private fun finishGame(won: Boolean, finalScore: Int, hindi: String, english: String) {
        over = true
        engineOn = false
        speed = 0f
        score = finalScore.coerceAtLeast(0)
        saveScore(score)
        stopAllLoops()
        Sfx.play(if (won) "win" else "game_over", 1f)
        if (!won) buzz()
        say(L.tr("$hindi स्कोर $score। दोबारा खेलने के लिए इंजन चालू दबाएँ।", "$english Score $score. Press Engine on to play again."))
    }

    private fun reset() {
        distance = 0f; noise = 0f; heat = 0f; trail = 0; hidden = false
        chopperIn = 100; chopperTicks = 0; jeep = 0; jeepTrail = 0; timeLeft = 300 * 4
    }

    private fun intro() = L.tr("आप एक तस्कर हैं और बिना हेडलाइट के 1000 मीटर दूर ठिकाने तक जा रहे हैं। हेलिकॉप्टर आए तो इंजन बंद करें।", "You are a smuggler running without headlights to a hideout 1000 metres away. Kill the engine when the helicopter passes over.")

    private fun canMove(): Boolean {
        hidden = false
        return true
    }

    private fun onBrake(amount: Float) {}

    private fun step() {
        timeLeft--
        distance = (distance + moved()).coerceAtLeast(0f)
        val target = if (!engineOn) 0f else if (hidden) 5f else 10f + speed * 1.4f
        noise += (target - noise) * 0.2f
        if (chopperTicks > 0) {
            chopperTicks--
            if (engineOn) heat += if (hidden) 0.5f else 2.5f
            else if (!hidden && speed > 0f) heat += 1f
            if (chopperTicks == 0) {
                say(L.tr("हेलिकॉप्टर चला गया।", "The helicopter has moved away."))
                chopperIn = 100 + Random.nextInt(80)
            }
        } else {
            chopperIn--
            if (chopperIn == 28) say(L.tr("हेलिकॉप्टर पास आ रहा है! इंजन बंद करें।", "Helicopter approaching! Kill the engine."))
            if (chopperIn <= 0) {
                chopperTicks = 32
                Sfx.play("searchlight", 1f)
                say(L.tr("सर्चलाइट ऊपर है!", "Searchlight overhead!"))
            }
        }
        if (jeep > 0) {
            jeep--
            if (jeep % 8 == 0 && jeep > 0) playAt("police_radio", if (jeepTrail == trail) 0f else if (jeepTrail == 0) -1f else 1f)
            if (jeep == 0) {
                if (jeepTrail == trail && !hidden && noise > 8f) {
                    heat += 35f
                    Sfx.play("police_siren", 1f); buzz()
                    say(L.tr("पुलिस जीप ने आपको देख लिया!", "The police jeep spotted you!"))
                } else say(L.tr("पुलिस जीप निकल गई।", "The police jeep passed by."))
            }
        } else if (chance(0.004f + noise / 6000f)) {
            jeep = 40
            jeepTrail = if (chance(0.6f)) trail else 1 - trail
            say(if (jeepTrail == 0) L.tr("बाएँ रास्ते पर जीप आ रही है, 10 सेकंड।", "A jeep is coming on the left trail, 10 seconds.") else L.tr("दाएँ रास्ते पर जीप आ रही है, 10 सेकंड।", "A jeep is coming on the right trail, 10 seconds."))
        }
        if (noise > 60f) heat += 0.4f
        else if (chopperTicks == 0) heat = (heat - 0.15f).coerceAtLeast(0f)
        if (heat >= 100f) {
            Sfx.play("police_siren", 1f)
            finishGame(false, (distance / 10).toInt(), "पुलिस ने आपको पकड़ लिया।", "The police caught you.")
            return
        }
        if (distance >= 1000f) {
            finishGame(true, ((100 - heat) * 10).toInt() + timeLeft / 4 * 3, "आप ठिकाने पर पहुँच गए!", "You made it to the hideout!")
            return
        }
        if (timeLeft <= 0) {
            finishGame(false, (distance / 10).toInt(), "सुबह हो गई, आप पकड़े गए।", "Dawn broke and you were caught.")
            return
        }
        if (ticks % 80 == 0) say(L.tr("${(1000 - distance).toInt()} मीटर बाकी।", "${(1000 - distance).toInt()} metres to go."), flush = false, record = false)
    }

    private fun playAt(name: String, pan: Float) {
        Sfx.playLR(name, (1f - pan) / 2f, (1f + pan) / 2f, 1f)
    }

    private fun extraLoops() {
        val live = started && !over
        loopSound("chopper_loop", live && (chopperTicks > 0 || chopperIn <= 28), 0f, if (chopperTicks > 0) 1.1f else 0.8f)
        loopSound("jeep_hum_loop", live && jeep > 0, if (jeepTrail == trail) 0f else if (jeepTrail == 0) -1f else 1f, 0.8f + (40 - jeep) / 80f)
    }

    private fun trailTo(side: Int) {
        if (blocked()) return
        hidden = false
        trail = side
        playAt("lane_change", if (side == 0) -0.8f else 0.8f)
        say(if (side == 0) L.tr("बायाँ रास्ता।", "Left trail.") else L.tr("दायाँ रास्ता।", "Right trail."))
    }

    private fun radar() {
        Sfx.play("radar_beep", 1f)
        val jeepText = if (jeep > 0) L.tr("जीप ${if (jeepTrail == 0) "बाएँ" else "दाएँ"} रास्ते पर, ${jeep / 4} सेकंड।", "Jeep on the ${if (jeepTrail == 0) "left" else "right"} trail, ${jeep / 4} seconds.") else L.tr("कोई जीप नहीं।", "No jeep nearby.")
        val chopperText = if (chopperTicks > 0) L.tr("हेलिकॉप्टर ऊपर है।", "Helicopter overhead.") else L.tr("हेलिकॉप्टर ${chopperIn / 4} सेकंड दूर।", "Helicopter ${chopperIn / 4} seconds away.")
        say("$jeepText $chopperText")
    }

    private fun hide() {
        if (blocked()) return
        speed = 0f; hidden = true
        Sfx.play("bush_rustle", 1f)
        say(L.tr("झाड़ियों में छिप गए। पूरी चुप्पी के लिए इंजन भी बंद करें।", "Hidden in the bushes. Kill the engine too for total silence."))
    }

    private fun levels() {
        say(L.tr("शोर ${noise.toInt()} प्रतिशत। हीट ${heat.toInt()} प्रतिशत।", "Noise ${noise.toInt()} percent. Heat ${heat.toInt()} percent."))
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। ठिकाना ${(1000 - distance).toInt().coerceAtLeast(0)} मीटर। शोर ${noise.toInt()}। हीट ${heat.toInt()}। ${if (trail == 0) "बायाँ" else "दायाँ"} रास्ता। ${if (hidden) "छिपे हुए।" else ""} ${if (chopperTicks > 0) "हेलिकॉप्टर ऊपर!" else ""} समय ${timeLeft / 4}। स्कोर $score।",
        "Speed ${speed.toInt()}. Hideout ${(1000 - distance).toInt().coerceAtLeast(0)} metres. Noise ${noise.toInt()}. Heat ${heat.toInt()}. ${if (trail == 0) "Left" else "Right"} trail. ${if (hidden) "Hidden." else ""} ${if (chopperTicks > 0) "Helicopter overhead!" else ""} Time ${timeLeft / 4}. Score $score.")
}
