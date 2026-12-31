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

class SnowplowActivity : AppCompatActivity() {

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
    private var position = 0f
    private var health = 100
    private var blade = false
    private var driftAt = 120f
    private var depth = 1
    private var stuckAt = -1f
    private var cleared = 0
    private var salt = 5
    private var grip = 0
    private var icy = false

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

        Ui.text(this, root, L.tr("पहाड़ी स्नोप्लाउ", "Mountain Snowplow"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("एक्सेलरेट", "Accelerate")) { accelerate(4f, 45f) }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(8f) }
        Ui.button(this, root, L.tr("बाएँ स्टीयर (पहाड़ की ओर)", "Steer Left (Mountain side)")) { steer(-2f) }
        Ui.button(this, root, L.tr("दाएँ स्टीयर (खाई की ओर)", "Steer Right (Cliff side)")) { steer(2f) }
        Ui.button(this, root, L.tr("रिवर्स", "Reverse")) { toggleReverse() }
        Ui.button(this, root, L.tr("स्नो ब्लेड नीचे / ऊपर", "Lower / Raise Snow Blade")) { toggleBlade() }
        Ui.button(this, root, L.tr("नमक / रेत फैलाएँ", "Spread Salt / Sand Grip")) { spreadSalt() }
        Ui.button(this, root, L.tr("बेस रेडियो: खाई और बर्फ़ जाँच", "Base Radio: Cliff & Ice check")) { radio() }
        Ui.button(this, root, L.tr("बर्फ़ की गहराई जाँचें", "Check Snow Depth")) { checkDepth() }

        Ui.button(this, root, L.tr("इंजन चालू / बंद", "Engine on / off")) { toggleEngine() }
        Ui.button(this, root, L.tr("हॉर्न", "Honk")) { honk() }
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
            Log.e("Snowplow", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_snowplow", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("Snowplow", "Could not read score", e)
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
            Log.e("Snowplow", "Could not save score", e)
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
        distance = 0f; position = 0f; health = 100; blade = false
        driftAt = 120f; depth = 1; stuckAt = -1f; cleared = 0; salt = 5; grip = 0; icy = false
    }

    private fun intro() = L.tr("1500 मीटर पहाड़ी सड़क साफ़ करें। दाईं तरफ़ गहरी खाई है। ब्लेड नीचे करें।", "Clear 1500 metres of mountain road. A sheer cliff is on your right. Lower the blade.")

    private fun canMove(): Boolean {
        if (stuckAt >= 0f && !reversing) {
            say(L.tr("बर्फ़ में अटके हैं। रिवर्स लगाकर पीछे हटें।", "Stuck in the drift. Reverse back."), flush = false)
            return false
        }
        return true
    }

    private fun onBrake(amount: Float) {
        if (icy && grip == 0 && speed > 15f) {
            position += 1f
            Sfx.play("skid", 1f)
        }
    }

    private fun step() {
        if (grip > 0) grip--
        distance = (distance + moved()).coerceAtLeast(0f)
        if (stuckAt >= 0f && distance <= stuckAt - 8f) {
            stuckAt = -1f
            say(L.tr("निकल गए। आगे का गियर लगाकर कम से कम 20 की रफ़्तार से टक्कर दें।", "Free. Shift forward and hit the drift at 20 or more."))
        }
        if (speed > 1f && ticks % 12 == 0 && chance(0.7f)) position += if (icy && grip == 0) 2f else 1f
        if (ticks % 60 == 0) {
            val now = chance(0.4f)
            if (now && !icy) say(L.tr("सड़क पर बर्फ़ की परत, फिसलन है।", "Ice on the road, it is slippery."))
            icy = now
        }
        if (!reversing && distance >= driftAt) hitDrift()
        if (over) return
        if (position >= 10f) {
            Sfx.play("cliff_fall", 1f)
            finishGame(false, cleared * 100, "गाड़ी खाई में गिर गई!", "The plow went over the cliff!")
            return
        }
        if (position <= -10f) {
            position = -8f; speed = 5f
            damage(10, "पहाड़ से रगड़ लगी!", "You scraped the mountain wall!")
        }
        if (over) return
        if (position >= 6f && ready("cliff", 3000L)) {
            buzz()
            say(L.tr("खाई पास है! बाएँ स्टीयर करें।", "Cliff close! Steer left."))
        }
        if (distance >= 1500f) {
            finishGame(true, cleared * 100 + health * 5, "सड़क साफ़ हो गई!", "The road is open!")
        }
    }

    private fun hitDrift() {
        if (!blade) {
            distance = driftAt - 5f; speed = 0f
            damage(10, "बर्फ़ के ढेर से टकराए! पहले ब्लेड नीचे करें।", "You rammed a snowdrift! Lower the blade first.")
        } else if (depth == 3 && speed < 20f) {
            distance = driftAt - 1f; speed = 0f; stuckAt = distance
            Sfx.play("snow_thud", 1f)
            say(L.tr("गहरी बर्फ़ में अटक गए। रिवर्स लें।", "Stuck in deep snow. Reverse."))
        } else {
            cleared++
            speed = (speed - depth * 6f).coerceAtLeast(3f)
            Sfx.play("blade_scrape", 1f)
            say(L.tr("बर्फ़ का ढेर साफ़! कुल $cleared।", "Drift cleared! Total $cleared."))
            driftAt = distance + 120 + Random.nextInt(80)
            depth = 1 + Random.nextInt(3)
        }
    }

    private fun damage(amount: Int, hi: String, en: String) {
        health -= amount
        Sfx.play("crash", 0.8f); buzz()
        if (health <= 0) finishGame(false, cleared * 100, "स्नोप्लाउ टूट गया।", "The plow broke down.")
        else say(L.tr("$hi हालत $health।", "$en Health $health."))
    }

    private fun extraLoops() {
        val live = started && !over
        loopSound("blade_loop", live && blade && speed > 1f, 0f, 0.8f + speed / 100f)
        loopSound("cliff_wind_loop", live && position >= 4f, 1f, 0.6f + position / 10f)
    }

    private fun steer(amount: Float) {
        if (blocked()) return
        position = (position + amount).coerceIn(-10f, 10f)
        Sfx.playLR("steer", if (amount < 0) 1f else 0.2f, if (amount > 0) 1f else 0.2f, 1f)
        say(L.tr("स्थिति ${position.toInt()}", "Position ${position.toInt()}"), flush = false, record = false)
    }

    private fun toggleBlade() {
        if (blocked()) return
        blade = !blade
        Sfx.play("hydraulic", 1f)
        say(if (blade) L.tr("ब्लेड नीचे।", "Blade lowered.") else L.tr("ब्लेड ऊपर।", "Blade raised."))
    }

    private fun spreadSalt() {
        if (blocked()) return
        if (salt <= 0) { say(L.tr("नमक खत्म।", "No salt left.")); return }
        if (grip > 0) { say(L.tr("अभी पकड़ अच्छी है।", "Grip is already good.")); return }
        salt--; grip = 20 * 4
        Sfx.play("salt_spread", 1f)
        say(L.tr("नमक फैलाया। 20 सेकंड पकड़। $salt थैले बाकी।", "Salt spread. 20 seconds of grip. $salt bags left."))
    }

    private fun radio() {
        Sfx.play("radio_click", 1f)
        val edge = (10 - position).toInt()
        say(L.tr("बेस: खाई से $edge कदम दूर। ${if (icy) "सड़क पर बर्फ़ है" else "सड़क ठीक है"}। पकड़ ${grip / 4} सेकंड।", "Base: $edge steps from the cliff edge. ${if (icy) "Road is icy" else "Road is fine"}. Grip ${grip / 4} seconds."))
    }

    private fun checkDepth() {
        val d = (driftAt - distance).toInt().coerceAtLeast(0)
        val size = if (depth == 1) L.tr("हल्का", "light") else if (depth == 2) L.tr("भारी", "heavy") else L.tr("बहुत गहरा, 20 से ऊपर रफ़्तार रखें", "very deep, keep speed 20 or more")
        say(L.tr("अगला ढेर $d मीटर पर, $size।", "Next drift in $d metres, $size."))
    }

    private fun honk() {
        if (ready("horn", 600L)) Sfx.play("truck_horn", 1f)
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। ${(1500 - distance).toInt().coerceAtLeast(0)} मीटर बाकी। स्थिति ${position.toInt()}, प्लस 10 खाई है। ब्लेड ${if (blade) "नीचे" else "ऊपर"}। हालत $health। नमक $salt। साफ़ ढेर $cleared। स्कोर $score।",
        "Speed ${speed.toInt()}. ${(1500 - distance).toInt().coerceAtLeast(0)} metres left. Position ${position.toInt()}, plus 10 is the cliff. Blade ${if (blade) "down" else "up"}. Health $health. Salt $salt. Drifts cleared $cleared. Score $score.")
}
