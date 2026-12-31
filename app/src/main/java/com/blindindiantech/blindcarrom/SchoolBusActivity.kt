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

class SchoolBusActivity : AppCompatActivity() {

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
    private var stop = 0
    private val stops = floatArrayOf(400f, 850f, 1300f, 1800f)
    private val breakers = floatArrayOf(220f, 650f, 1100f, 1600f)
    private var breaker = 0
    private val waiting = IntArray(3)
    private var onBoard = 0
    private var doorOpen = false
    private var served = false
    private var chaos = 0f
    private var penalty = 0
    private var timeLeft = 0
    private var lastMark = 999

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

        Ui.text(this, root, L.tr("स्कूल बस सुबह का रूट", "School Bus Morning Route"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("एक्सेलरेट", "Accelerate")) { accelerate(4f, 50f) }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(8f) }
        Ui.button(this, root, L.tr("बाईं लेन", "Left lane")) { changeLane(-1) }
        Ui.button(this, root, L.tr("दाईं लेन", "Right lane")) { changeLane(1) }
        Ui.button(this, root, L.tr("दरवाज़ा खोलें", "Open door")) { openDoor() }
        Ui.button(this, root, L.tr("दरवाज़ा बंद करें", "Close door")) { closeDoor() }
        Ui.button(this, root, L.tr("बच्चों: चुपचाप बैठो!", "Students: Sit down quietly!")) { quiet() }
        Ui.button(this, root, L.tr("बच्चों: स्कूल आने वाला है!", "Students: Almost at school!")) { almost() }
        Ui.button(this, root, L.tr("बच्चों की गिनती और अगला स्टॉप", "Check Student Count & Next Stop")) { count() }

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
            Log.e("SchoolBus", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_school_bus", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("SchoolBus", "Could not read score", e)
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
            Log.e("SchoolBus", "Could not save score", e)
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
        distance = 0f; stop = 0; breaker = 0; onBoard = 0; doorOpen = false; served = false
        chaos = 0f; penalty = 0; timeLeft = 300 * 4; lastMark = 999
        for (i in 0..2) waiting[i] = 3 + Random.nextInt(6)
    }

    private fun intro() = L.tr("तीन स्टॉप से बच्चे लेकर 300 सेकंड में स्कूल पहुँचें। हर स्टॉप के 5 मीटर के अंदर रुकें।", "Pick up children at three stops and reach school within 300 seconds. Stop within 5 metres of each stop.")

    private fun canMove(): Boolean {
        if (doorOpen) {
            say(L.tr("पहले दरवाज़ा बंद करें।", "Close the door first."), flush = false)
            return false
        }
        return true
    }

    private fun onBrake(amount: Float) {}

    private fun onSteer(direction: Int) {}

    private fun stopName(): String = if (stop < 3) L.tr("स्टॉप ${stop + 1}", "stop ${stop + 1}") else L.tr("स्कूल", "school")

    private fun step() {
        timeLeft--
        val before = distance
        distance += moved()
        if (breaker < breakers.size) {
            val b = breakers[breaker]
            if (before < b - 80f && distance >= b - 80f) {
                Sfx.play("warning_beep", 1f)
                say(L.tr("80 मीटर आगे स्पीड ब्रेकर। 20 से धीरे।", "Speed breaker in 80 metres. Slow below 20."))
            }
            if (distance >= b) {
                breaker++
                if (speed > 20f) {
                    penalty += 50; chaos += 25f
                    Sfx.play("bump", 1f); buzz()
                    say(L.tr("झटका! बच्चे उछल गए। 50 अंक कटे।", "Big jolt! The children bounced. 50 points lost."))
                } else Sfx.play("bump", 0.3f)
            }
        }
        val left = stops[stop] - distance
        if (!served) {
            val mark = intArrayOf(5, 10, 20, 50, 100, 200).firstOrNull { left <= it && left > -5f }
            if (mark != null && mark < lastMark) {
                lastMark = mark
                Synth.play("beep", 0f, 1f)
                say(if (mark == 5) L.tr("स्टॉप पर हैं, रोकें!", "You are at the stop, brake now!") else L.tr("${stopName()} $mark मीटर।", "${stopName()} in $mark metres."))
            }
            if (left < -5f) missStop()
        }
        if (onBoard > 0 && speed > 1f) chaos = (chaos + 0.08f * (onBoard / 6f)).coerceAtMost(100f)
        if (chaos > 75f && ready("noisy", 8000L)) {
            penalty += 10
            Sfx.play("kids_noise", 1f)
            say(L.tr("बच्चे बहुत शोर कर रहे हैं!", "The children are getting very noisy!"), flush = false)
        }
        if (traffic(0.02f)) {
            penalty += 100; speed = 0f; chaos += 30f
            Sfx.play("crash", 1f); buzz()
            say(L.tr("टक्कर! 100 अंक कटे।", "Collision! 100 points lost."))
        }
        if (timeLeft == 60 * 4) say(L.tr("स्कूल की घंटी में 60 सेकंड।", "60 seconds to the school bell."))
        if (timeLeft <= 0) {
            Sfx.play("school_bell", 1f)
            finishGame(false, onBoard * 20 - penalty, "घंटी बज गई, आप देर से पहुँचे।", "The bell rang, you are late.")
        }
    }

    private fun missStop() {
        if (stop < 3) {
            penalty += 100
            stop++
            lastMark = 999
            say(L.tr("स्टॉप छूट गया! 100 अंक कटे।", "You missed the stop! 100 points lost."))
        } else {
            distance = stops[3] - 100f; speed = 0f; lastMark = 999
            say(L.tr("स्कूल का गेट निकल गया। घूमकर आए, गेट 100 मीटर आगे।", "You passed the school gate. You circled back; it is 100 metres ahead."))
        }
    }

    private fun extraLoops() {
        loopSound("kids_chatter_loop", onBoard > 0 && !over, 0f, 0.8f + chaos / 200f)
    }

    private fun openDoor() {
        if (blocked()) return
        if (!started) { say(L.tr("पहले इंजन चालू करें।", "Start the engine first.")); return }
        if (speed >= 1f) { say(L.tr("बस चलते हुए दरवाज़ा नहीं खुलेगा।", "The door will not open while moving.")); return }
        if (abs(stops[stop] - distance) > 5f) { say(L.tr("स्टॉप अभी ${(stops[stop] - distance).toInt()} मीटर दूर है। दरवाज़ा लॉक है।", "The stop is still ${(stops[stop] - distance).toInt()} metres away. Door stays locked.")); return }
        if (doorOpen) { say(L.tr("दरवाज़ा पहले से खुला है।", "The door is already open.")); return }
        speed = 0f; doorOpen = true
        Sfx.play("door_open", 1f)
        if (stop == 3) {
            finishGame(true, onBoard * 50 + timeLeft / 4 * 2 - penalty, "$onBoard बच्चे समय पर स्कूल पहुँचे!", "$onBoard children reached school on time!")
        } else {
            onBoard += waiting[stop]
            served = true
            say(L.tr("${waiting[stop]} बच्चे चढ़े। अब दरवाज़ा बंद करें।", "${waiting[stop]} children boarded. Now close the door."))
        }
    }

    private fun closeDoor() {
        if (blocked()) return
        if (!doorOpen) { say(L.tr("दरवाज़ा बंद ही है।", "The door is already closed.")); return }
        doorOpen = false
        Sfx.play("door_close", 1f)
        if (served) { served = false; stop++; lastMark = 999 }
        say(L.tr("दरवाज़ा बंद। अगला: ${stopName()}, ${(stops[stop] - distance).toInt()} मीटर।", "Door closed. Next: ${stopName()}, ${(stops[stop] - distance).toInt()} metres."))
    }

    private fun quiet() {
        if (blocked() || !ready("quiet", 5000L)) return
        chaos = (chaos - 40f).coerceAtLeast(0f)
        say(L.tr("सब बच्चे चुपचाप बैठ जाओ!", "Everyone sit down quietly!"))
    }

    private fun almost() {
        if (blocked()) return
        if (stop == 3 && ready("almost", 20000L)) {
            chaos = (chaos - 25f).coerceAtLeast(0f)
            Sfx.play("kids_cheer", 1f)
            say(L.tr("स्कूल आने वाला है! बच्चे बस्ते संभाल रहे हैं।", "Almost at school! The children are picking up their bags."))
        } else say(L.tr("बच्चे: अभी तो दूर है!", "Children: Not yet, we are still far!"))
    }

    private fun count() {
        say(L.tr("बस में $onBoard बच्चे। अगला ${stopName()}, ${(stops[stop] - distance).toInt()} मीटर। घंटी में ${timeLeft / 4} सेकंड।", "$onBoard children on board. Next ${stopName()}, ${(stops[stop] - distance).toInt()} metres. ${timeLeft / 4} seconds to the bell."))
    }

    private fun honk() {
        if (!ready("horn", 600L)) return
        Sfx.play("horn", 1f)
        if (!over && carGap >= 0f && carLane == lane && chance(0.5f)) {
            carLane = if (lane == 1) 2 else 1
            say(L.tr("आगे की गाड़ी हट गई।", "The vehicle ahead moved over."))
        }
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। ${stopName()} ${(stops[stop] - distance).toInt()} मीटर। बच्चे $onBoard। शोर ${chaos.toInt()}। दरवाज़ा ${if (doorOpen) "खुला" else "बंद"}। ${laneName(lane)}। घंटी ${timeLeft / 4} सेकंड। कटौती $penalty। स्कोर $score।",
        "Speed ${speed.toInt()}. ${stopName()} ${(stops[stop] - distance).toInt()} metres. Children $onBoard. Noise ${chaos.toInt()}. Door ${if (doorOpen) "open" else "closed"}. ${laneName(lane)}. Bell in ${timeLeft / 4} seconds. Penalty $penalty. Score $score.")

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
