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

class AutoRickshawActivity : AppCompatActivity() {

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

    private var riding = false
    private var turnsLeft = 0
    private var toTurn = 0f
    private var direction = 1
    private var warned = false
    private var hazard = 0
    private var hazardGap = 0f
    private var hazardWait = 0
    private var tiltTicks = 0
    private var fares = 0
    private var money = 0
    private var patience = 100
    private var health = 100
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

        Ui.text(this, root, L.tr("ऑटो-रिक्शा सिटी रश", "Auto-Rickshaw City Rush"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("एक्सेलरेट", "Accelerate")) { accelerate(4f, 50f) }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(12f) }
        Ui.button(this, root, L.tr("बाएँ मुड़ें", "Turn Left")) { turn(-1) }
        Ui.button(this, root, L.tr("दाएँ मुड़ें", "Turn Right")) { turn(1) }
        Ui.button(this, root, L.tr("रिवर्स", "Reverse")) { toggleReverse() }
        Ui.button(this, root, L.tr("झुकाव संभालें", "Counter-Balance Tilt")) { balance() }
        Ui.button(this, root, L.tr("मीटर डाउन / किराया लें", "Meter Down / Collect Fare")) { meter() }
        Ui.button(this, root, L.tr("सवारी: शॉर्टकट लेंगे!", "Passenger: We will take the shortcut!")) { shortcut() }
        Ui.button(this, root, L.tr("सवारी: आगे ट्रैफ़िक है!", "Passenger: Traffic ahead!")) { calm() }

        Ui.button(this, root, L.tr("इंजन चालू / बंद", "Engine on / off")) { toggleEngine() }
        Ui.button(this, root, L.tr("पीं-पीं हॉर्न", "Peep-Peep Horn")) { honk() }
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
            Log.e("AutoRickshaw", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_auto_rickshaw", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("AutoRickshaw", "Could not read score", e)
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
            Log.e("AutoRickshaw", "Could not save score", e)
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
        riding = false; turnsLeft = 0; toTurn = 0f; warned = false; hazard = 0; hazardWait = 0
        tiltTicks = 0; fares = 0; money = 0; patience = 100; health = 100; timeLeft = 300 * 4
    }

    private fun intro() = L.tr("300 सेकंड में तीन सवारियाँ पहुँचाएँ। सवारी लेने के लिए मीटर डाउन दबाएँ। मोड़ 25 से धीरे लें।", "Complete three rides in 300 seconds. Press Meter Down to pick up. Take turns below 25.")

    private fun canMove() = true

    private fun onBrake(amount: Float) {}

    private fun dirName(): String = if (direction < 0) L.tr("बाएँ", "left") else L.tr("दाएँ", "right")

    private fun newLeg() {
        direction = if (chance(0.5f)) 1 else -1
        toTurn = 120f + Random.nextInt(80)
        warned = false
    }

    private fun step() {
        timeLeft--
        if (tiltTicks > 0) {
            tiltTicks--
            if (tiltTicks % 4 == 0) Synth.play("beep", -direction.toFloat(), 1f)
            if (tiltTicks == 0) {
                speed = 0f
                Sfx.play("crash", 1f); buzz()
                damage(30, "ऑटो पलट गया!", "The auto toppled over!")
            }
        }
        if (over) return
        if (riding && turnsLeft > 0) {
            toTurn -= moved()
            if (!warned && toTurn <= 60f) {
                warned = true
                playAt("turn_chime", direction.toFloat())
                say(L.tr("60 मीटर आगे ${dirName()} मोड़।", "Turn ${dirName()} in 60 metres."))
            }
            if (toTurn < -30f) {
                newLeg()
                patience -= 25
                say(L.tr("मोड़ छूट गया! घूमकर जाना पड़ेगा।", "You missed the turn! You must go around."))
            }
        }
        if (riding) {
            if (hazard == 0 && speed > 10f && toTurn > 50f && chance(0.02f)) {
                hazard = if (chance(0.5f)) 1 else 2
                hazardGap = 40f; hazardWait = 0
                Sfx.play(if (hazard == 1) "pedestrian_shout" else "cow_moo", 1f)
                say(if (hazard == 1) L.tr("सामने कोई आदमी! हॉर्न या ब्रेक।", "Person ahead! Horn or brake.") else L.tr("सड़क पर गाय! रुकें।", "Cow on the road! Stop."))
            }
            if (hazard != 0) {
                hazardGap -= moved()
                if (speed < 1f) {
                    hazardWait++
                    if (hazardWait >= 12) { hazard = 0; say(L.tr("रास्ता साफ़ हो गया।", "The way is clear.")) }
                } else if (hazardGap <= 0f) {
                    val wasCow = hazard == 2
                    hazard = 0; speed = 0f
                    Sfx.play("crash", 1f); buzz()
                    if (wasCow) damage(20, "गाय से टकरा गए!", "You bumped into the cow!")
                    else damage(30, "आदमी को टक्कर लगने वाली थी, आपने ऑटो मोड़ दिया!", "You swerved hard to miss the person and hit a wall!")
                }
            }
            if (ticks % 40 == 0) patience -= 1
        }
        if (over) return
        if (patience <= 0) {
            finishGame(false, money, "सवारी गुस्से में उतर गई।", "Your passenger walked off angry.")
            return
        }
        if (timeLeft <= 0) finishGame(false, money, "शिफ़्ट का समय खत्म।", "Your shift is over.")
    }

    private fun damage(amount: Int, hi: String, en: String) {
        health -= amount; patience -= 15
        if (health <= 0) finishGame(false, money, "ऑटो टूट गया।", "The auto is broken.")
        else say(L.tr("$hi हालत $health।", "$en Health $health."))
    }

    private fun playAt(name: String, pan: Float) {
        Sfx.playLR(name, (1f - pan) / 2f, (1f + pan) / 2f, 1f)
    }

    private fun extraLoops() {
        loopSound("street_loop", engineOn && !over)
        loopSound("tilt_alarm_loop", tiltTicks > 0 && !over)
    }

    private fun turn(side: Int) {
        if (blocked()) return
        playAt("lane_change", side * 0.8f)
        if (!riding || turnsLeft == 0 || speed < 1f || reversing) {
            say(L.tr("यहाँ मुड़ने की जगह नहीं।", "There is nothing to turn into here."))
            return
        }
        if (toTurn > 25f) { say(L.tr("अभी मोड़ ${toTurn.toInt()} मीटर दूर है।", "The turn is still ${toTurn.toInt()} metres away.")); return }
        if (side != direction) {
            patience -= 20; newLeg()
            say(L.tr("गलत मोड़! लंबा रास्ता लेना पड़ा।", "Wrong way! You are taking the long route."))
            return
        }
        if (speed > 25f) {
            tiltTicks = 16
            buzz()
            say(L.tr("दो पहियों पर! झुकाव संभालें!", "Up on two wheels! Counter-balance!"))
        } else say(L.tr("बढ़िया मोड़।", "Clean turn."))
        turnsLeft--
        if (turnsLeft > 0) newLeg() else {
            toTurn = 0f
            say(L.tr("मंज़िल आ गई। रुककर किराया लें।", "Destination reached. Stop and collect the fare."), flush = false)
        }
    }

    private fun balance() {
        if (blocked()) return
        if (tiltTicks > 0) {
            tiltTicks = 0
            speed = (speed - 10f).coerceAtLeast(0f)
            Sfx.play("tyre_thud", 1f)
            say(L.tr("संभल गया! तीनों पहिए ज़मीन पर।", "Saved it! All three wheels down."))
        } else say(L.tr("ऑटो सीधा है।", "The auto is steady."))
        syncLoops()
    }

    private fun meter() {
        if (blocked()) return
        if (!engineOn) { say(L.tr("पहले इंजन चालू करें।", "Start the engine first.")); return }
        if (speed >= 1f) { say(L.tr("पहले रुकें।", "Stop first.")); return }
        if (!riding) {
            riding = true; turnsLeft = 3; patience = 100
            newLeg()
            Sfx.play("meter_ding", 1f)
            say(L.tr("सवारी बैठ गई। मीटर चालू। पहला मोड़ ${dirName()}, ${toTurn.toInt()} मीटर।", "Passenger aboard, meter running. First turn ${dirName()} in ${toTurn.toInt()} metres."))
        } else if (turnsLeft > 0) {
            say(L.tr("अभी मंज़िल नहीं आई।", "Not at the destination yet."))
        } else {
            riding = false; hazard = 0; fares++
            val fare = 60 + patience
            money += fare
            Sfx.play("coins", 1f)
            if (fares >= 3) finishGame(true, money * 3 + health * 5 + timeLeft / 4, "तीनों सवारियाँ पूरी! कमाई $money रुपये।", "All three rides done! You earned $money rupees.")
            else say(L.tr("$fare रुपये मिले। अगली सवारी के लिए मीटर डाउन दबाएँ।", "Collected $fare rupees. Press Meter Down for the next ride."))
        }
    }

    private fun shortcut() {
        if (blocked()) return
        if (!riding || turnsLeft < 2 || !ready("short", 30000L)) { say(L.tr("अभी कोई शॉर्टकट नहीं।", "No shortcut available now.")); return }
        if (chance(0.6f)) {
            turnsLeft--
            say(L.tr("गली वाला शॉर्टकट काम कर गया! एक मोड़ कम।", "The alley shortcut worked! One turn fewer."))
        } else {
            turnsLeft++; speed = 0f; patience -= 10
            say(L.tr("गली बंद निकली! एक मोड़ ज़्यादा।", "Dead end! One extra turn."))
        }
    }

    private fun calm() {
        if (blocked()) return
        if (!riding) { say(L.tr("ऑटो खाली है।", "The auto is empty.")); return }
        if (!ready("calm", 20000L)) { say(L.tr("सवारी: पता है भैया, जल्दी चलो।", "Passenger: I know, just hurry.")); return }
        patience = (patience + 15).coerceAtMost(100)
        say(L.tr("भैया, आगे ट्रैफ़िक है, थोड़ा सब्र करो। सवारी मान गई।", "Traffic ahead, please be patient. Your passenger relaxes."))
    }

    private fun honk() {
        if (!ready("horn", 600L)) return
        Sfx.play("auto_horn", 1f)
        handler.postDelayed({ if (running) Sfx.play("auto_horn", 0.3f) }, 350L)
        if (hazard == 1) { hazard = 0; say(L.tr("आदमी हट गया।", "The person moved aside.")) }
        else if (hazard == 2) say(L.tr("गाय को हॉर्न से फ़र्क नहीं पड़ता!", "The cow does not care about your horn!"))
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। ${if (!riding) "ऑटो खाली।" else if (turnsLeft > 0) "" + toTurn.toInt() + " मीटर पर " + dirName() + " मोड़, " + turnsLeft + " मोड़ बाकी।" else "मंज़िल पर, किराया लें।"} सवारियाँ पूरी $fares। कमाई $money। सब्र $patience। हालत $health। समय ${timeLeft / 4}। स्कोर $score।",
        "Speed ${speed.toInt()}. ${if (!riding) "Auto is empty." else if (turnsLeft > 0) "Turn " + dirName() + " in " + toTurn.toInt() + " metres, " + turnsLeft + " turns left." else "At destination, collect the fare."} Rides done $fares. Earnings $money. Patience $patience. Health $health. Time ${timeLeft / 4}. Score $score.")
}
