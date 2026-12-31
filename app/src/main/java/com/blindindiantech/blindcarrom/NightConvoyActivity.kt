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

class NightConvoyActivity : AppCompatActivity() {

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
    private var fuel = 100f
    private var fatigue = 0f
    private var health = 100
    private var drift = 0f
    private var driftSide = 1f
    private val dhabas = floatArrayOf(1200f, 2400f, 3600f, 4600f)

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

        Ui.text(this, root, L.tr("नाइट हाईवे फ़्यूल कॉन्वॉय", "Night Highway Fuel Convoy"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("एक्सेलरेट", "Accelerate")) { accelerate(5f, 90f) }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(12f) }
        Ui.button(this, root, L.tr("बाईं लेन", "Left lane")) { changeLane(-1) }
        Ui.button(this, root, L.tr("दाईं लेन", "Right lane")) { changeLane(1) }
        Ui.button(this, root, L.tr("मुँह धोएँ (चुस्ती)", "Wash Face (Alertness Boost)")) { washFace() }
        Ui.button(this, root, L.tr("रुकें: चाय / ढाबे पर खाना", "Stop: Drink Chai / Eat at Dhaba")) { dhaba() }
        Ui.button(this, root, L.tr("रुकें: डीज़ल भरवाएँ", "Stop: Refuel Diesel")) { refuel() }
        Ui.button(this, root, L.tr("को-ड्राइवर: मुझसे बात करते रहो", "Co-driver: Keep me talking")) { talk() }
        Ui.button(this, root, L.tr("को-ड्राइवर: अगला ढाबा कितनी दूर?", "Co-driver: Next Dhaba distance?")) { askDhaba() }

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
            Log.e("NightConvoy", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_night_convoy", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("NightConvoy", "Could not read score", e)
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
            Log.e("NightConvoy", "Could not save score", e)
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
        distance = 0f; fuel = 100f; fatigue = 10f; health = 100; drift = 0f; driftSide = 1f
    }

    private fun intro() = L.tr("रात में 5000 मीटर का सफ़र। डीज़ल और थकान पर नज़र रखें। रास्ते में ढाबे और पंप हैं।", "A 5000 metre night haul. Watch your diesel and fatigue. Dhabas with fuel pumps are on the way.")

    private fun canMove(): Boolean {
        if (fuel <= 0f) return false
        return true
    }

    private fun onBrake(amount: Float) {}

    private fun onSteer(direction: Int) {
        if (direction * driftSide < 0f) drift = 0f
    }

    private fun nextDhaba(): Float = dhabas.firstOrNull { it >= distance - 150f } ?: -1f

    private fun atDhaba(): Boolean = dhabas.any { abs(it - distance) <= 150f }

    private fun step() {
        val before = distance
        distance += moved()
        fuel -= speed * 0.0019f
        if (speed > 1f) fatigue = (fatigue + 0.1f).coerceAtMost(100f)
        for (d in dhabas) if (before < d - 400f && distance >= d - 400f) {
            Sfx.play("zone_chime", 1f)
            say(L.tr("400 मीटर आगे ढाबा और डीज़ल पंप।", "Dhaba and diesel pump 400 metres ahead."))
        }
        if (fatigue > 60f && speed > 10f) {
            if (drift == 0f) driftSide = if (chance(0.5f)) 1f else -1f
            drift += (fatigue - 55f) / 1500f
            if (drift > 0.4f && ready("rumble", 1800L)) {
                playAt("rumble_strip", driftSide * 0.9f)
                say(if (driftSide > 0) L.tr("झपकी! गाड़ी दाईं ओर जा रही है। बाईं लेन दबाएँ।", "Drowsy! Drifting right. Press Left lane.") else L.tr("झपकी! गाड़ी बाईं ओर जा रही है। दाईं लेन दबाएँ।", "Drowsy! Drifting left. Press Right lane."))
            }
            if (drift >= 1f) {
                drift = 0f; speed = 20f
                damage("गाड़ी डिवाइडर से टकराई!", "You hit the divider!")
            }
        } else drift = 0f
        if (!over && traffic(0.025f)) { speed = 15f; damage("टक्कर!", "Crash!") }
        if (over) return
        if (distance >= 5000f) {
            finishGame(true, health * 10 + fuel.toInt() * 5 + (100 - fatigue.toInt()) * 5, "कॉन्वॉय मंज़िल पर पहुँच गया!", "The convoy has arrived!")
            return
        }
        if (fuel <= 0f) {
            fuel = 0f
            finishGame(false, (distance / 10).toInt(), "डीज़ल खत्म हो गया।", "You ran out of diesel.")
            return
        }
        if (fuel < 25f && ready("lowFuel", 15000L)) say(L.tr("डीज़ल कम है, ${fuel.toInt()} प्रतिशत।", "Low diesel, ${fuel.toInt()} percent."), flush = false)
        if (ticks % 120 == 0) say(L.tr("${(5000 - distance).toInt()} मीटर बाकी।", "${(5000 - distance).toInt()} metres to go."), flush = false, record = false)
    }

    private fun damage(hi: String, en: String) {
        health -= 25
        Sfx.play("crash", 1f); buzz()
        if (health <= 0) finishGame(false, (distance / 10).toInt(), "ट्रक बुरी तरह टूट गया।", "The truck is wrecked.")
        else say(L.tr("$hi हालत $health।", "$en Health $health."))
    }

    private fun extraLoops() {
        loopSound("night_crickets_loop", started && !over)
    }

    private fun washFace() {
        if (blocked()) return
        if (!ready("wash", 45000L)) { say(L.tr("पानी की बोतल अभी भरी नहीं। थोड़ी देर बाद।", "Give it a while before washing again.")); return }
        fatigue = (fatigue - 20f).coerceAtLeast(0f); drift = 0f
        Sfx.play("water_splash", 1f)
        say(L.tr("ठंडे पानी से ताज़गी! थकान ${fatigue.toInt()}।", "Cold water, fresh again! Fatigue ${fatigue.toInt()}."))
    }

    private fun canStopHere(): Boolean {
        if (blocked()) return false
        if (speed > 5f) { say(L.tr("पहले ट्रक रोकें।", "Stop the truck first.")); return false }
        if (!atDhaba()) { say(L.tr("यहाँ कोई ढाबा या पंप नहीं।", "There is no dhaba or pump here.")); return false }
        speed = 0f
        return true
    }

    private fun dhaba() {
        if (!canStopHere() || !ready("chai", 8000L)) return
        fatigue = (fatigue - 55f).coerceAtLeast(0f); drift = 0f
        Sfx.play("chai_pour", 1f)
        say(L.tr("गरमा गरम चाय और रोटी। थकान ${fatigue.toInt()}।", "Hot chai and roti. Fatigue ${fatigue.toInt()}."))
    }

    private fun refuel() {
        if (!canStopHere()) return
        fuel = 100f
        Sfx.play("fuel_pump", 1f)
        say(L.tr("टंकी फ़ुल।", "Tank full."))
    }

    private fun talk() {
        if (blocked()) return
        if (!ready("talk", 20000L)) { say(L.tr("को-ड्राइवर: अभी तो बात की, उस्ताद।", "Co-driver: We just talked, boss.")); return }
        fatigue = (fatigue - 8f).coerceAtLeast(0f)
        Sfx.play("radio_click", 0.8f)
        say(L.tr("को-ड्राइवर: घर पहुँचकर क्या खाओगे, उस्ताद? जागते रहो!", "Co-driver: What will you eat when we get home, boss? Stay with me!"))
    }

    private fun askDhaba() {
        val d = nextDhaba()
        say(if (d < 0) L.tr("को-ड्राइवर: अब कोई ढाबा नहीं, सीधा मंज़िल।", "Co-driver: No more dhabas, straight to the finish.")
            else if (atDhaba()) L.tr("को-ड्राइवर: ढाबा यहीं है, रोको!", "Co-driver: The dhaba is right here, stop!")
            else L.tr("को-ड्राइवर: अगला ढाबा ${(d - distance).toInt()} मीटर।", "Co-driver: Next dhaba in ${(d - distance).toInt()} metres."))
    }

    private fun honk() {
        if (ready("horn", 600L)) Sfx.play("truck_horn", 1f)
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। ${(5000 - distance).toInt().coerceAtLeast(0)} मीटर बाकी। डीज़ल ${fuel.toInt()}। थकान ${fatigue.toInt()}। हालत $health। ${laneName(lane)}। ${if (carGap >= 0f) "गाड़ी " + laneName(carLane) + " में" else "रास्ता साफ़"}। स्कोर $score।",
        "Speed ${speed.toInt()}. ${(5000 - distance).toInt().coerceAtLeast(0)} metres left. Diesel ${fuel.toInt()}. Fatigue ${fatigue.toInt()}. Health $health. ${laneName(lane)}. ${if (carGap >= 0f) "Vehicle in " + laneName(carLane) else "Road clear"}. Score $score.")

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
