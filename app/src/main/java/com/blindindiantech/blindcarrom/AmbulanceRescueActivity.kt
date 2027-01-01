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

class AmbulanceRescueActivity : AppCompatActivity() {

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
    private var stability = 100f
    private var timeLeft = 0
    private var siren = false
    private var corridor = 0
    private var corridorUsed = false
    private var extended = false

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

        Ui.text(this, root, L.tr("हाईवे एम्बुलेंस रेस्क्यू", "Highway Ambulance Rescue"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("एक्सेलरेट", "Accelerate")) { accelerate(6f, 120f) }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(12f) }
        Ui.button(this, root, L.tr("बाईं लेन", "Left lane")) { changeLane(-1) }
        Ui.button(this, root, L.tr("दाईं लेन", "Right lane")) { changeLane(1) }
        Ui.button(this, root, L.tr("सायरन चालू / बंद", "Siren on / off")) { toggleSiren() }
        Ui.button(this, root, L.tr("हॉर्न (रास्ता साफ़)", "Horn (Clear lane)")) { honk() }
        Ui.button(this, root, L.tr("डिस्पैच: पहुँचने में 5 मिनट", "Dispatch: ETA 5 mins")) { sendEta() }
        Ui.button(this, root, L.tr("डिस्पैच: भारी ट्रैफ़िक", "Dispatch: Heavy traffic")) { reportTraffic() }
        Ui.button(this, root, L.tr("डिस्पैच: ग्रीन कॉरिडोर माँगें", "Dispatch: Request green corridor")) { requestCorridor() }
        Ui.button(this, root, L.tr("मरीज़ की जाँच", "Check Patient Vitals")) { checkVitals() }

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
        playIntro()
        super.onResume()
        running = true
        handler.removeCallbacks(loop)
        handler.post(loop)
    }

    private var introPlayed = false
    private fun playIntro() {
        if (introPlayed) return
        introPlayed = true
        val seq = listOf(0L to "ambulance_call_ring", 2000L to "ambulance_footsteps", 4000L to "ambulance_door_open", 5000L to "ambulance_stretcher_wheels", 6500L to "ambulance_stretcher_load", 8000L to "ambulance_door_close")
        for ((d, n) in seq) handler.postDelayed({ Sfx.play(n, 0.9f) }, d)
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
            Log.e("AmbulanceRescue", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_ambulance_rescue", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("AmbulanceRescue", "Could not read score", e)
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
            Log.e("AmbulanceRescue", "Could not save score", e)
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
        distance = 0f; stability = 100f; timeLeft = 220 * 4
        siren = false; corridor = 0; corridorUsed = false; extended = false
    }

    private fun intro() = L.tr("मरीज़ को 2500 मीटर दूर अस्पताल पहुँचाएँ। समय 220 सेकंड। झटकों से बचें।", "Take the patient to hospital, 2500 metres away, within 220 seconds. Avoid jolts.")

    private fun canMove() = true

    private fun onSteer(direction: Int) {
        if (speed > 90f) stability -= 1.5f
    }

    private fun onBrake(amount: Float) {
        if (speed > 60f) stability -= 0.5f
    }

    private fun step() {
        distance += moved()
        timeLeft--
        stability -= if (speed > 100f) 0.15f else 0.02f
        if (corridor > 0) {
            corridor--
            carGap = -1f
            if (corridor == 0) say(L.tr("ग्रीन कॉरिडोर खत्म।", "Green corridor has ended."))
        } else {
            if (siren && carGap in 60f..90f && carLane == lane && chance(0.04f)) moveCarAside()
            if (traffic(0.05f)) {
                stability -= 25f; speed = 10f
                Sfx.play("crash", 1f); buzz()
                say(L.tr("टक्कर! मरीज़ की स्थिरता ${stability.toInt()} प्रतिशत।", "Crash! Patient stability ${stability.toInt()} percent."))
            }
        }
        if (stability <= 0f) {
            finishGame(false, (distance / 10).toInt(), "मरीज़ की हालत बहुत बिगड़ गई।", "The patient's condition became critical.")
            return
        }
        if (distance >= 2500f) {
            finishGame(true, (stability * 10).toInt() + timeLeft / 4 * 5, "आप अस्पताल पहुँच गए। मरीज़ सुरक्षित है!", "You reached the hospital. The patient is safe!")
            return
        }
        if (timeLeft <= 0) {
            finishGame(false, (distance / 10).toInt(), "समय खत्म हो गया।", "Time is up.")
            return
        }
        if (ticks % 80 == 0) say(L.tr("${(2500 - distance).toInt()} मीटर बाकी, ${timeLeft / 4} सेकंड।", "${(2500 - distance).toInt()} metres left, ${timeLeft / 4} seconds."), flush = false, record = false)
    }

    private fun extraLoops() {
        loopSound("ambulance_siren_wail", siren && engineOn && !over)
    }

    private fun toggleSiren() {
        if (blocked()) return
        siren = !siren
        say(if (siren) L.tr("सायरन चालू।", "Siren on.") else L.tr("सायरन बंद।", "Siren off."))
        syncLoops()
    }

    private fun moveCarAside() {
        carLane = if (lane == 0) 1 else if (lane == 2) 1 else if (chance(0.5f)) 0 else 2
        playAt("horn_reply", panFor(carLane))
        say(L.tr("आगे की गाड़ी ${laneName(carLane)} में हट गई।", "The vehicle ahead moved to the ${laneName(carLane)}."))
    }

    private fun honk() {
        if (!ready("horn", 600L)) return
        Sfx.play("ambulance_horn", 1f)
        if (!over && carGap >= 0f && carLane == lane) moveCarAside()
    }

    private fun sendEta() {
        if (blocked()) return
        Sfx.play("radio_click", 1f)
        val eta = if (speed > 5f) ((2500 - distance) / (speed / 3.6f)).toInt() else -1
        say(if (eta < 0) L.tr("डिस्पैच: गाड़ी रुकी है, चलिए!", "Dispatch: You are stopped. Get moving!")
            else L.tr("डिस्पैच: संदेश मिला। आपकी रफ़्तार से लगभग $eta सेकंड लगेंगे।", "Dispatch: Copy. At this speed you need about $eta seconds."))
    }

    private fun reportTraffic() {
        if (blocked()) return
        Sfx.play("radio_click", 1f)
        if (carGap >= 0f && !extended) {
            extended = true
            timeLeft += 20 * 4
            say(L.tr("डिस्पैच: अस्पताल को बता दिया। 20 सेकंड अतिरिक्त।", "Dispatch: Hospital informed. 20 extra seconds."))
        } else {
            say(L.tr("डिस्पैच: कैमरे पर अभी अतिरिक्त समय की ज़रूरत नहीं दिखती।", "Dispatch: No extra time can be given right now."))
        }
    }

    private fun requestCorridor() {
        if (blocked()) return
        Sfx.play("radio_click", 1f)
        if (!siren) say(L.tr("डिस्पैच: पहले सायरन चालू करें।", "Dispatch: Switch the siren on first."))
        else if (corridorUsed) say(L.tr("डिस्पैच: कॉरिडोर एक ही बार मिलता है।", "Dispatch: The corridor is available only once."))
        else {
            corridorUsed = true; corridor = 30 * 4; carGap = -1f
            say(L.tr("डिस्पैच: 30 सेकंड के लिए रास्ता साफ़!", "Dispatch: Road cleared for 30 seconds!"))
        }
    }

    private fun checkVitals() {
        Sfx.play("heart_monitor", 1f)
        val state = if (stability > 70f) L.tr("स्थिर", "stable") else if (stability > 35f) L.tr("चिंताजनक", "worrying") else L.tr("गंभीर", "critical")
        say(L.tr("मरीज़ $state है। स्थिरता ${stability.toInt()} प्रतिशत।", "Patient is $state. Stability ${stability.toInt()} percent."))
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। अस्पताल ${(2500 - distance).toInt().coerceAtLeast(0)} मीटर। समय ${timeLeft / 4} सेकंड। स्थिरता ${stability.toInt()}। ${laneName(lane)}। ${if (carGap >= 0f) "गाड़ी " + laneName(carLane) + " में " + carGap.toInt() + " मीटर पर" else "रास्ता साफ़"}। स्कोर $score।",
        "Speed ${speed.toInt()}. Hospital ${(2500 - distance).toInt().coerceAtLeast(0)} metres. Time ${timeLeft / 4} seconds. Stability ${stability.toInt()}. ${laneName(lane)}. ${if (carGap >= 0f) "Vehicle in " + laneName(carLane) + " at " + carGap.toInt() + " metres" else "Road clear"}. Score $score.")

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
