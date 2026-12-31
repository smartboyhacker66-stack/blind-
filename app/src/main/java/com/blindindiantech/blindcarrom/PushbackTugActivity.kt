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
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class PushbackTugActivity : AppCompatActivity() {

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

    private var back = 0f
    private var offset = 0f
    private var angle = 0f
    private var wheel = 0
    private var pulling = false
    private var locked = false
    private var cleared = false
    private var beacon = false
    private var held = false
    private var penalty = 0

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

        Ui.text(this, root, L.tr("एयरपोर्ट पुशबैक टग", "Airport Pushback Tug"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("पीछे धकेलें", "Push Reverse")) { drive(false) }
        Ui.holdButton(this, root, L.tr("आगे खींचें", "Pull Forward")) { drive(true) }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(3f) }
        Ui.button(this, root, L.tr("बाएँ स्टीयर", "Steer Left")) { steer(-10) }
        Ui.button(this, root, L.tr("दाएँ स्टीयर", "Steer Right")) { steer(10) }
        Ui.button(this, root, L.tr("टोबार लॉक / अनलॉक", "Lock / Unlock Towbar")) { towbarButton() }
        Ui.button(this, root, L.tr("ATC: पुशबैक अनुमति माँगें", "ATC: Request pushback clearance")) { clearance() }
        Ui.button(this, root, L.tr("ATC: टैक्सीवे दिशा पूछें", "ATC: Confirm taxiway heading")) { heading() }
        Ui.button(this, root, L.tr("ATC: रुकने की सूचना दें", "ATC: Hold position")) { holdPosition() }
        Ui.button(this, root, L.tr("अलाइनमेंट कोण जाँचें", "Check Alignment Angle")) { checkAngle() }

        Ui.button(this, root, L.tr("इंजन चालू / बंद", "Engine on / off")) { toggleEngine() }
        Ui.button(this, root, L.tr("एम्बर बीकन / हॉर्न", "Amber Beacon / Horn")) { honk() }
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
            Log.e("PushbackTug", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_pushback_tug", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("PushbackTug", "Could not read score", e)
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
            Log.e("PushbackTug", "Could not save score", e)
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
        back = 0f; angle = 0f; wheel = 0
        offset = (3 + Random.nextInt(4)) * (if (chance(0.5f)) 1f else -1f)
        pulling = false; locked = false; cleared = false; beacon = false; held = false; penalty = 0
    }

    private fun intro() = L.tr("विमान को 80 मीटर पीछे टैक्सीवे लाइन तक धकेलें। पहले ATC से अनुमति लें और टोबार लॉक करें।", "Push the airliner 80 metres back onto the taxiway line. First get ATC clearance and lock the towbar.")

    private fun canMove(): Boolean {
        if (!locked) {
            say(L.tr("पहले टोबार लॉक करें।", "Lock the towbar first."), flush = false)
            return false
        }
        return true
    }

    private fun drive(forward: Boolean) {
        if (blocked()) return
        if (pulling != forward) {
            if (speed > 0.5f) { say(L.tr("दिशा बदलने से पहले रुकें।", "Stop before changing direction."), flush = false); return }
            pulling = forward
        }
        held = false
        accelerate(1f, 8f)
        if (!cleared && speed > 0f && ready("noClear", 8000L)) {
            penalty += 100
            say(L.tr("ATC: बिना अनुमति मत चलें! 100 अंक कटे।", "ATC: You are moving without clearance! 100 points lost."))
        }
    }

    private fun onBrake(amount: Float) {}

    private fun step() {
        if (speed <= 0f) return
        val move = speed / 3.6f * 0.25f * (if (pulling) -1f else 1f)
        back += move
        angle = (angle - wheel * move * 0.15f).coerceIn(-90f, 90f)
        offset += sin(angle * 0.01745f) * move
        if (ticks % 4 == 0) {
            val pan = (-offset / 6f).coerceIn(-1f, 1f)
            val miss = abs(offset) + abs(angle) / 10f + abs(80f - back) / 20f
            Sfx.playLR("sonar_ping", (1f - pan) / 2f, (1f + pan) / 2f, (2f - miss * 0.15f).coerceIn(0.5f, 2f))
        }
        if (back > 100f || abs(offset) > 15f || back < -5f) {
            Sfx.play("crash", 1f); buzz()
            finishGame(false, (back.coerceIn(0f, 80f)).toInt(), "विमान टैक्सीवे से बाहर टकरा गया।", "The aircraft left the safe area and was damaged.")
            return
        }
        if (ticks % 24 == 0) say(L.tr("${(80 - back).toInt()} मीटर। ${side()}", "${(80 - back).toInt()} metres. ${side()}"), flush = false, record = false)
    }

    private fun side(): String = when {
        offset > 1.5f -> L.tr("पूँछ लाइन से ${offset.toInt()} मीटर दाईं ओर।", "Tail is ${offset.toInt()} metres right of the line.")
        offset < -1.5f -> L.tr("पूँछ लाइन से ${(-offset).toInt()} मीटर बाईं ओर।", "Tail is ${(-offset).toInt()} metres left of the line.")
        else -> L.tr("लाइन पर।", "On the line.")
    }

    private fun extraLoops() {
        loopSound("jet_idle_loop", started && !over)
        loopSound("beacon_loop", beacon && !over)
    }

    private fun steer(amount: Int) {
        if (blocked()) return
        wheel = (wheel + amount).coerceIn(-30, 30)
        Sfx.playLR("steer", if (amount < 0) 1f else 0.2f, if (amount > 0) 1f else 0.2f, 1f)
        say(if (wheel == 0) L.tr("पहिया सीधा।", "Wheel centred.") else if (wheel < 0) L.tr("पहिया ${-wheel} बाएँ। धकेलने पर पूँछ दाईं ओर जाएगी।", "Wheel ${-wheel} left. When pushing, the tail goes right.") else L.tr("पहिया $wheel दाएँ। धकेलने पर पूँछ बाईं ओर जाएगी।", "Wheel $wheel right. When pushing, the tail goes left."))
    }

    private fun towbarButton() {
        if (blocked()) return
        if (speed > 0.5f) { say(L.tr("चलते हुए टोबार नहीं खुलता।", "Stop before touching the towbar.")); return }
        locked = !locked
        speed = 0f
        Sfx.play("hook_clank", 1f)
        if (!locked && held) {
            val result = 1000 - (abs(offset) * 100).toInt() - (abs(angle) * 20).toInt() - (abs(80f - back) * 20).toInt() - penalty + if (beacon) 100 else 0
            finishGame(true, result.coerceAtLeast(100), "पुशबैक पूरा! विमान टैक्सी के लिए तैयार।", "Pushback complete! The aircraft is ready to taxi.")
        } else say(if (locked) L.tr("टोबार लॉक।", "Towbar locked.") else L.tr("टोबार अनलॉक।", "Towbar unlocked."))
    }

    private fun clearance() {
        if (blocked()) return
        Sfx.play("radio_click", 1f)
        if (!started) say(L.tr("ATC: पहले इंजन चालू करें।", "ATC: Start your engine first."))
        else if (!beacon) say(L.tr("ATC: पहले एम्बर बीकन चालू करें।", "ATC: Switch on your amber beacon first."))
        else {
            cleared = true
            say(L.tr("ATC: पुशबैक की अनुमति है। 80 मीटर, लाइन पर, नाक सीधी।", "ATC: Pushback approved. 80 metres, on the line, nose straight."))
        }
    }

    private fun heading() {
        Sfx.play("radio_click", 1f)
        say(L.tr("ATC: ${side()} कोण ${angle.toInt()} डिग्री। ${(80 - back).toInt()} मीटर बाकी।", "ATC: ${side()} Angle ${angle.toInt()} degrees. ${(80 - back).toInt()} metres to go."))
    }

    private fun holdPosition() {
        if (blocked()) return
        Sfx.play("radio_click", 1f)
        if (speed > 0.5f) say(L.tr("ATC: आप अभी चल रहे हैं।", "ATC: You are still moving."))
        else if (back in 75f..85f && abs(offset) <= 1.5f && abs(angle) <= 8f) {
            held = true; speed = 0f
            say(L.tr("ATC: बिल्कुल सही जगह। अब टोबार अनलॉक करें।", "ATC: Perfect position. Now unlock the towbar."))
        } else say(L.tr("ATC: अभी अलाइन नहीं। ${side()} कोण ${angle.toInt()}, दूरी ${(80 - back).toInt()}।", "ATC: Not aligned yet. ${side()} Angle ${angle.toInt()}, ${(80 - back).toInt()} metres to go."))
    }

    private fun checkAngle() {
        say(L.tr("कोण ${angle.toInt()} डिग्री। पहिया $wheel। ${side()}", "Angle ${angle.toInt()} degrees. Wheel $wheel. ${side()}"))
    }

    private fun honk() {
        if (!ready("horn", 600L)) return
        beacon = !beacon
        Sfx.play("horn", 1f)
        say(if (beacon) L.tr("एम्बर बीकन चालू।", "Amber beacon on.") else L.tr("एम्बर बीकन बंद।", "Amber beacon off."))
        syncLoops()
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। लक्ष्य ${(80 - back).toInt()} मीटर। ${side()} कोण ${angle.toInt()}। टोबार ${if (locked) "लॉक" else "खुला"}। अनुमति ${if (cleared) "मिली" else "नहीं"}। कटौती $penalty। स्कोर $score।",
        "Speed ${speed.toInt()}. Target ${(80 - back).toInt()} metres. ${side()} Angle ${angle.toInt()}. Towbar ${if (locked) "locked" else "unlocked"}. Clearance ${if (cleared) "given" else "not given"}. Penalty $penalty. Score $score.")
}
