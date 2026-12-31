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
import kotlin.random.Random

class OilTankerActivity : AppCompatActivity() {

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

    private var lane = 1
    private var carLane = 1
    private var carGap = -1f
    private var distance = 0f
    private var sloshMomentum = 0f
    private var sloshSpeed = 0f
    private var fuel = 60f
    private var cargo = 100
    private var bend = 0
    private var bendSide = 1f
    private var bendIn = 0
    private val pumps = floatArrayOf(700f, 1400f)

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

        Ui.text(this, root, L.tr("ऑयल टैंकर और नाज़ुक माल", "Oil Tanker Fragile Cargo"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("धीरे एक्सेलरेट", "Gentle Accelerate")) { accelerate(3f, 70f) }
        Ui.holdButton(this, root, L.tr("तेज़ एक्सेलरेट", "Hard Accelerate")) { hardGas() }
        Ui.holdButton(this, root, L.tr("हल्का ब्रेक", "Gentle Brake")) { brake(5f) }
        Ui.holdButton(this, root, L.tr("इमरजेंसी ब्रेक", "Emergency Brake")) { brake(30f) }
        Ui.button(this, root, L.tr("बाईं लेन", "Left lane")) { changeLane(-1) }
        Ui.button(this, root, L.tr("दाईं लेन", "Right lane")) { changeLane(1) }
        Ui.button(this, root, L.tr("टैंक वाल्व स्थिर करें", "Stabilize Tank Valve")) { valve() }
        Ui.button(this, root, L.tr("लिक्विड उछाल और दबाव जाँचें", "Check Liquid Slosh & Pressure")) { checkSlosh() }
        Ui.button(this, root, L.tr("डीज़ल भरवाएँ", "Refuel Diesel")) { refuel() }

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
            Log.e("OilTanker", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_oil_tanker", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("OilTanker", "Could not read score", e)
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
            Log.e("OilTanker", "Could not save score", e)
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
        lane = 1; carGap = -1f
        distance = 0f; sloshMomentum = 0f; sloshSpeed = 0f; fuel = 60f; cargo = 100
        bend = 0; bendSide = 1f; bendIn = 120
    }

    private fun intro() = L.tr("2000 मीटर तक तेल पहुँचाएँ। झटके से तरल उछलेगा और टैंकर पलट सकता है। रास्ते में डीज़ल भरवाएँ।", "Deliver the oil 2000 metres. Jerky driving sloshes the liquid and can roll the tanker. Refuel on the way.")

    private fun canMove() = fuel > 0f

    /** Adds energy to the liquid in the direction it is already moving. */
    private fun kick(amount: Float) {
        val sign = if (sloshSpeed > 0f) 1f else if (sloshSpeed < 0f) -1f else if (chance(0.5f)) 1f else -1f
        sloshSpeed += sign * amount
    }

    private fun hardGas() {
        val before = speed
        accelerate(10f, 70f)
        if (speed > before) kick(3f)
    }

    private fun onBrake(amount: Float) {
        if (amount > 20f) { kick(7f); Sfx.play("tyre_screech", 1f) }
        else if (amount > 4f && speed > 30f) kick(0.5f)
    }

    private fun onSteer(direction: Int) {
        sloshSpeed += direction * (3f + speed / 8f)
    }

    private fun step() {
        val before = distance
        distance += moved()
        fuel -= speed * 0.003f
        sloshSpeed = (sloshSpeed - sloshMomentum * 0.08f) * 0.93f
        if (bend > 0) {
            bend--
            if (speed > 35f) sloshSpeed += bendSide * (speed - 35f) * 0.05f
            if (bend == 0) say(L.tr("मोड़ पूरा।", "Bend finished."), flush = false)
        } else if (speed > 5f) {
            bendIn--
            if (bendIn == 24) {
                bendSide = if (chance(0.5f)) 1f else -1f
                Sfx.play("zone_chime", 1f)
                say(L.tr("आगे तीखा मोड़, 35 से धीरे करें।", "Sharp bend ahead, slow below 35."))
            }
            if (bendIn <= 0) { bend = 28; bendIn = 100 + Random.nextInt(80) }
        }
        sloshMomentum = (sloshMomentum + sloshSpeed).coerceIn(-100f, 100f)
        for (p in pumps) if (before < p - 200f && distance >= p - 200f) say(L.tr("200 मीटर आगे डीज़ल पंप।", "Diesel pump 200 metres ahead."))
        if (abs(sloshMomentum) >= 100f) {
            Sfx.play("crash", 1f)
            finishGame(false, (distance / 10).toInt(), "तरल के ज़ोर से टैंकर पलट गया!", "The sloshing liquid rolled the tanker!")
            return
        }
        if (abs(sloshMomentum) > 65f && ready("slosh", 2000L)) {
            cargo -= 5
            buzz()
            playAt("warning_beep", if (sloshMomentum > 0) 1f else -1f)
            say(L.tr("ख़तरनाक उछाल! धीरे करें और वाल्व स्थिर करें।", "Dangerous slosh! Ease off and use the valve."))
        }
        if (traffic(0.025f)) {
            cargo -= 35; speed = 5f; kick(10f)
            Sfx.play("crash", 1f); buzz()
            say(L.tr("टक्कर! माल $cargo प्रतिशत।", "Collision! Cargo $cargo percent."))
        }
        if (cargo <= 0) {
            finishGame(false, (distance / 10).toInt(), "माल बर्बाद हो गया।", "The cargo was lost.")
            return
        }
        if (distance >= 2000f) {
            finishGame(true, cargo * 10 + (600 - ticks / 4).coerceAtLeast(0), "तेल सुरक्षित पहुँच गया!", "The oil was delivered safely!")
            return
        }
        if (fuel <= 0f) {
            fuel = 0f
            finishGame(false, (distance / 10).toInt(), "डीज़ल खत्म।", "You ran out of diesel.")
            return
        }
        if (fuel < 20f && ready("lowFuel", 15000L)) say(L.tr("डीज़ल कम है।", "Low diesel."), flush = false)
        if (ticks % 100 == 0) say(L.tr("${(2000 - distance).toInt()} मीटर बाकी।", "${(2000 - distance).toInt()} metres to go."), flush = false, record = false)
    }

    private fun extraLoops() {
        loopSound("slosh_loop", started && !over && abs(sloshMomentum) > 10f, (sloshMomentum / 100f).coerceIn(-1f, 1f), 0.7f + abs(sloshMomentum) / 100f)
    }

    private fun valve() {
        if (blocked()) return
        if (!ready("valve", 12000L)) { say(L.tr("वाल्व का दबाव अभी बन रहा है।", "The valve is still recharging.")); return }
        sloshMomentum *= 0.3f; sloshSpeed *= 0.3f
        Sfx.play("valve_hiss", 1f)
        say(L.tr("वाल्व से टैंक स्थिर हुआ।", "Valve adjusted, the tank has settled."))
    }

    private fun checkSlosh() {
        val level = abs(sloshMomentum).toInt()
        val where = if (level < 10) L.tr("बीच में", "centred") else if (sloshMomentum > 0) L.tr("दाईं ओर", "to the right") else L.tr("बाईं ओर", "to the left")
        say(L.tr("उछाल $level प्रतिशत, $where। दबाव ${100 + level} पी एस आई।", "Slosh $level percent, $where. Pressure ${100 + level} P S I."))
    }

    private fun refuel() {
        if (blocked()) return
        if (speed > 5f) { say(L.tr("पहले टैंकर रोकें।", "Stop the tanker first.")); return }
        if (pumps.none { abs(it - distance) <= 100f }) {
            val next = pumps.firstOrNull { it > distance }
            say(if (next == null) L.tr("आगे कोई पंप नहीं।", "No more pumps ahead.") else L.tr("पंप ${(next - distance).toInt()} मीटर आगे है।", "The pump is ${(next - distance).toInt()} metres ahead."))
            return
        }
        speed = 0f; fuel = 100f
        Sfx.play("fuel_pump", 1f)
        say(L.tr("डीज़ल फ़ुल।", "Diesel tank full."))
    }

    private fun honk() {
        if (ready("horn", 600L)) Sfx.play("truck_horn", 1f)
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। ${(2000 - distance).toInt().coerceAtLeast(0)} मीटर बाकी। उछाल ${sloshMomentum.toInt()}। डीज़ल ${fuel.toInt()}। माल $cargo। ${laneName(lane)}। ${if (bend > 0) "मोड़ पर हैं।" else ""} ${if (carGap >= 0f) "गाड़ी " + laneName(carLane) + " में" else "रास्ता साफ़"}। स्कोर $score।",
        "Speed ${speed.toInt()}. ${(2000 - distance).toInt().coerceAtLeast(0)} metres left. Slosh ${sloshMomentum.toInt()}. Diesel ${fuel.toInt()}. Cargo $cargo. ${laneName(lane)}. ${if (bend > 0) "In a bend." else ""} ${if (carGap >= 0f) "Vehicle in " + laneName(carLane) else "Road clear"}. Score $score.")

    private fun laneName(l: Int): String = when (l) {
        0 -> L.tr("बाईं लेन", "left lane")
        1 -> L.tr("बीच की लेन", "middle lane")
        else -> L.tr("दाईं लेन", "right lane")
    }

    private fun panFor(l: Int): Float = ((l - lane) * 0.9f).coerceIn(-1f, 1f)

    private fun playAt(name: String, pan: Float) {
        Sfx.playLR(name, ((1f - pan) / 2f).coerceIn(0f, 1f), ((1f + pan) / 2f).coerceIn(0f, 1f), 1f)
    }

    /** Moves the vehicle ahead. Returns true on a collision. */
    private fun traffic(spawn: Float): Boolean {
        if (carGap < 0f) {
            if (speed > 25f && chance(spawn)) {
                carLane = if (chance(0.7f)) lane else Random.nextInt(3)
                carGap = 150f
                playAt("car_pass", panFor(carLane))
                say(L.tr("आगे ${laneName(carLane)} में गाड़ी, 150 मीटर।", "Vehicle ahead in the ${laneName(carLane)}, 150 metres."))
            }
            return false
        }
        carGap -= (speed - 20f) / 3.6f * (TICK_MS / 1000f)
        if (carGap > 250f) carGap = -1f
        else if (carGap <= 0f) {
            carGap = -1f
            if (carLane == lane) return true
            playAt("car_pass", panFor(carLane))
        } else if (carLane == lane && carGap < 60f && ready("near", 2500L)) {
            playAt("warning_beep", 0f)
            say(L.tr("सावधान! गाड़ी ${carGap.toInt()} मीटर पर।", "Careful! Vehicle at ${carGap.toInt()} metres."), flush = false)
        }
        return false
    }

    private fun changeLane(direction: Int) {
        if (blocked()) return
        val next = (lane + direction).coerceIn(0, 2)
        if (next == lane) {
            Sfx.play("rumble_strip", 0.8f)
            say(L.tr("सड़क का किनारा।", "Edge of the road."))
            return
        }
        lane = next
        playAt("lane_change", direction * 0.8f)
        say(laneName(lane))
        onSteer(direction)
    }
}
