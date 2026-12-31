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
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.atan2
import kotlin.math.sqrt
import kotlin.random.Random

class MonsterTruckActivity : AppCompatActivity() {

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

    private var x = 100f
    private var y = 20f
    private var facing = 0
    private val rampX = FloatArray(3)
    private val rampY = FloatArray(3)
    private var air = 0
    private var jumpPoints = 0
    private var nitro = 3
    private var nitroTicks = 0
    private var hype = 0
    private var damage = 0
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

        Ui.text(this, root, L.tr("मॉन्स्टर ट्रक एरीना", "Monster Truck Arena"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("एक्सेलरेट", "Accelerate")) { accelerate(6f, 70f) }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(12f) }
        Ui.button(this, root, L.tr("बाएँ मुड़ें", "Turn Left")) { turn(-15) }
        Ui.button(this, root, L.tr("दाएँ मुड़ें", "Turn Right")) { turn(15) }
        Ui.button(this, root, L.tr("रिवर्स", "Reverse")) { toggleReverse() }
        Ui.button(this, root, L.tr("नाइट्रो बूस्ट", "Nitro Boost")) { nitroBoost() }
        Ui.button(this, root, L.tr("सबसे पास का रैंप खोजें (सोनार)", "Scan Nearest Ramp (Sonar)")) { scan() }
        Ui.button(this, root, L.tr("इंजन गरजाएँ (भीड़ में जोश)", "Rev Engine (Hype Crowd)")) { rev() }
        Ui.button(this, root, L.tr("स्टंट स्कोर और नुकसान", "Check Stunt Score & Damage")) { checkScore() }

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
            Log.e("MonsterTruck", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_monster_truck", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("MonsterTruck", "Could not read score", e)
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
            Log.e("MonsterTruck", "Could not save score", e)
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
        x = 100f; y = 20f; facing = 0; air = 0; jumpPoints = 0
        nitro = 3; nitroTicks = 0; hype = 0; damage = 0; timeLeft = 180 * 4
        for (i in 0..2) placeRamp(i)
    }

    private fun placeRamp(i: Int) {
        rampX[i] = 25f + Random.nextInt(150)
        rampY[i] = 45f + Random.nextInt(130)
    }

    private fun intro() = L.tr("180 सेकंड में 3000 स्टंट अंक बनाएँ। बीप की दिशा में रैंप है। 40 से तेज़ टकराएँ तो छलांग।", "Score 3000 stunt points in 180 seconds. Follow the beeps to a ramp and hit it above 40 to jump.")

    private fun canMove() = air == 0

    private fun onBrake(amount: Float) {}

    private fun gapTo(i: Int): Float = sqrt((rampX[i] - x) * (rampX[i] - x) + (rampY[i] - y) * (rampY[i] - y))

    private fun nearest(): Int = (0..2).minByOrNull { gapTo(it) } ?: 0

    /** Angle of the ramp relative to where the truck faces: -180..180, positive is right. */
    private fun bearing(i: Int): Int {
        val absolute = atan2(rampX[i] - x, rampY[i] - y) * 57.2958f
        return ((absolute - facing + 540f) % 360f - 180f).toInt()
    }

    private fun step() {
        timeLeft--
        if (air > 0) {
            air--
            if (air == 0) land()
        } else {
            if (nitroTicks > 0) nitroTicks-- else if (speed > 70f) speed = 70f
            val rad = facing * 0.01745f
            val move = moved()
            x += sin(rad) * move
            y += cos(rad) * move
            if (x < 0f || x > 200f || y < 0f || y > 200f) {
                x = x.coerceIn(2f, 198f); y = y.coerceIn(2f, 198f); speed = 0f
                damage += 8
                Sfx.play("crash", 0.8f); buzz()
                say(L.tr("दीवार से टकराए! मुड़ें या रिवर्स लें।", "You hit the arena wall! Turn or reverse."))
            }
            val i = nearest()
            if (gapTo(i) < 8f && speed > 1f) {
                if (speed >= 40f && !reversing) {
                    air = (speed / 8f).toInt()
                    jumpPoints = (speed * 8f).toInt() + hype * 100 + if (nitroTicks > 0) 200 else 0
                    Sfx.play("ramp_hit", 1f)
                    say(L.tr("हवा में!", "Airborne!"))
                } else {
                    damage += 3
                    Sfx.play("ramp_thud", 1f)
                    say(L.tr("रैंप पर रफ़्तार कम थी।", "Too slow for the ramp."))
                }
                placeRamp(i)
            } else if (ticks % (if (gapTo(i) < 40f) 3 else 6) == 0) {
                val b = bearing(i)
                val pan = sin(b * 0.01745f)
                Sfx.playLR("sonar_ping", (1f - pan) / 2f, (1f + pan) / 2f, if (abs(b) < 20) 1.5f else if (abs(b) > 100) 0.6f else 1f)
            }
        }
        if (damage >= 100) {
            finishGame(false, score, "ट्रक चकनाचूर हो गया।", "Your truck is destroyed.")
            return
        }
        if (score >= 3000) {
            finishGame(true, score + timeLeft / 4 * 5, "भीड़ खुशी से झूम उठी!", "The crowd goes wild!")
            return
        }
        if (timeLeft <= 0) finishGame(false, score, "समय खत्म।", "Time is up.")
    }

    private fun land() {
        score += jumpPoints
        damage += if (speed > 65f) 12 else 5
        hype = 0
        Sfx.play("car_crush", 1f); buzz()
        say(L.tr("धमाकेदार लैंडिंग! $jumpPoints अंक। कुल $score।", "Crushing landing! $jumpPoints points. Total $score."))
    }

    private fun extraLoops() {
        loopSound("air_wind_loop", air > 0 && !over)
        loopSound("crowd_loop", started && !over, 0f, 0.9f + hype * 0.1f)
    }

    private fun turn(amount: Int) {
        if (blocked()) return
        if (air > 0) return
        facing = (facing + amount + 360) % 360
        Sfx.playLR("steer", if (amount < 0) 1f else 0.2f, if (amount > 0) 1f else 0.2f, 1f)
        val b = bearing(nearest())
        say(if (abs(b) <= 10) L.tr("रैंप सीधे सामने।", "Ramp dead ahead.") else if (b < 0) L.tr("रैंप ${-b} डिग्री बाएँ।", "Ramp ${-b} degrees left.") else L.tr("रैंप $b डिग्री दाएँ।", "Ramp $b degrees right."))
    }

    private fun nitroBoost() {
        if (blocked()) return
        if (!engineOn) { say(L.tr("पहले इंजन चालू करें।", "Start the engine first.")); return }
        if (nitro <= 0) { say(L.tr("नाइट्रो खत्म।", "No nitro left.")); return }
        if (!ready("nitro", 4000L)) return
        nitro--; nitroTicks = 16
        speed = (speed + 30f).coerceAtMost(100f)
        Sfx.play("nitro", 1f)
        say(L.tr("नाइट्रो! $nitro बाकी।", "Nitro! $nitro left."))
    }

    private fun scan() {
        val i = nearest()
        val b = bearing(i)
        val pan = sin(b * 0.01745f)
        Sfx.playLR("sonar_ping", (1f - pan) / 2f, (1f + pan) / 2f, 1f)
        val d = gapTo(i).toInt()
        say(if (abs(b) <= 10) L.tr("रैंप सामने, $d मीटर।", "Ramp straight ahead, $d metres.") else if (b < 0) L.tr("रैंप ${-b} डिग्री बाएँ, $d मीटर।", "Ramp ${-b} degrees left, $d metres.") else L.tr("रैंप $b डिग्री दाएँ, $d मीटर।", "Ramp $b degrees right, $d metres."))
    }

    private fun rev() {
        if (blocked()) return
        if (!engineOn) { say(L.tr("पहले इंजन चालू करें।", "Start the engine first.")); return }
        Sfx.playRate("engine_rev", 1f, 1.2f)
        if (ready("rev", 10000L)) {
            hype = (hype + 1).coerceAtMost(3)
            Sfx.play("crowd_cheer", 1f)
            say(L.tr("भीड़ जोश में! अगली छलांग पर ${hype * 100} बोनस।", "Crowd is hyped! ${hype * 100} bonus on your next jump."))
        }
    }

    private fun checkScore() {
        say(L.tr("स्टंट स्कोर $score। नुकसान $damage प्रतिशत। नाइट्रो $nitro। समय ${timeLeft / 4} सेकंड।", "Stunt score $score. Damage $damage percent. Nitro $nitro. Time ${timeLeft / 4} seconds."))
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। दिशा $facing डिग्री। रैंप ${gapTo(nearest()).toInt()} मीटर, कोण ${bearing(nearest())}। नुकसान $damage। समय ${timeLeft / 4}। जोश $hype। स्कोर $score।",
        "Speed ${speed.toInt()}. Heading $facing degrees. Ramp ${gapTo(nearest()).toInt()} metres at angle ${bearing(nearest())}. Damage $damage. Time ${timeLeft / 4}. Hype $hype. Score $score.")
}
