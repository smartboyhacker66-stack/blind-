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

class TowTruckActivity : AppCompatActivity() {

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
    private var phase = 1
    private var gap = 12f
    private var boom = 0
    private var target = 3
    private var hookDown = false
    private var attached = false
    private var winding = false
    private var tension = 0f
    private var lift = 0f
    private var sway = 0f
    private var distance = 0f
    private var health = 100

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

        Ui.text(this, root, L.tr("भारी क्रेन टो-ट्रक रिकवरी", "Heavy Crane Tow-Truck Recovery"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("एक्सेलरेट", "Accelerate")) { accelerate(3f, if (phase == 1) 8f else 70f) }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(if (phase == 1) 8f else 5f) }
        Ui.button(this, root, L.tr("बाईं लेन", "Left lane")) { changeLane(-1) }
        Ui.button(this, root, L.tr("दाईं लेन", "Right lane")) { changeLane(1) }
        Ui.button(this, root, L.tr("रिवर्स", "Reverse")) { toggleReverse() }
        Ui.button(this, root, L.tr("क्रेन बूम बाएँ", "Crane Boom Left")) { boomMove(-1) }
        Ui.button(this, root, L.tr("क्रेन बूम दाएँ", "Crane Boom Right")) { boomMove(1) }
        Ui.button(this, root, L.tr("हुक नीचे / ऊपर", "Lower / Raise Hook")) { hookButton() }
        Ui.button(this, root, L.tr("टो केबल जोड़ें / खोलें", "Attach / Release Tow Cable")) { cableButton() }
        Ui.button(this, root, L.tr("ट्रेलर का झूलना रोकें", "Stabilize Trailer Sway")) { stabilize() }
        Ui.button(this, root, L.tr("केबल तनाव जाँचें", "Check Cable Tension")) { checkTension() }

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
            Log.e("TowTruck", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_tow_truck", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("TowTruck", "Could not read score", e)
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
            Log.e("TowTruck", "Could not save score", e)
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
        phase = 1; gap = 12f; boom = 0; hookDown = false; attached = false; winding = false
        target = (2 + Random.nextInt(4)) * (if (chance(0.5f)) 1 else -1)
        tension = 0f; lift = 0f; sway = 0f; distance = 0f; health = 100
    }

    private fun intro() = L.tr("खराब कार 12 मीटर पीछे है। रिवर्स लगाकर पास जाएँ, राडार बीप से क्रेन सीधी करें, हुक नीचे करें और केबल जोड़ें।", "A wrecked car is 12 metres behind you. Reverse close to it, line up the crane using the radar beeps, lower the hook and attach the cable.")

    private fun canMove(): Boolean {
        if (phase == 1 && attached) {
            say(L.tr("पहले कार को पूरा उठाएँ।", "Lift the car fully first."))
            return false
        }
        return true
    }

    private fun onBrake(amount: Float) {
        if (phase == 2 && speed > 40f) sway += 6f
    }

    private fun onSteer(direction: Int) {
        if (phase == 2) sway += 15f + speed / 3f
    }

    private fun step() {
        if (phase == 1) {
            gap = (gap + moved()).coerceIn(0f, 25f)
            if (!attached && ticks % 5 == 0) {
                val diff = target - boom
                val rate = 1.8f - (abs(diff) * 0.12f + abs(gap - 2f) * 0.03f)
                Synth.play("beep", (diff / 4f).coerceIn(-1f, 1f), 0.8f)
                Sfx.playRate("radar_beep", 0.6f, rate.coerceIn(0.5f, 2f))
            }
            if (attached) lifting()
            return
        }
        distance += moved()
        sway = (sway - 1.5f).coerceAtLeast(0f)
        if (speed > 60f) sway += 2f
        if (sway > 60f && ready("sway", 3000L)) {
            Sfx.play("warning_beep", 1f)
            say(L.tr("ट्रेलर झूल रहा है! स्थिर करें।", "The trailer is swaying! Stabilize it."))
        }
        if (sway >= 100f) {
            sway = 40f; speed = 10f
            damage("ट्रेलर रेलिंग से टकराया!", "The trailer hit the barrier!")
        }
        if (!over && traffic(0.03f)) damage("आगे की गाड़ी से टक्कर!", "You hit the vehicle ahead!")
        if (over) return
        if (distance >= 1260f && speed >= 5f) {
            distance = 1200f; speed = 0f
            damage("आप गैराज की दीवार से टकरा गए। लदा ट्रक देर से रुकता है!", "You hit the garage wall. A loaded truck stops slowly!")
            if (over) return
        }
        if (distance >= 1190f && speed < 5f) {
            finishGame(true, health * 10 + (600 - ticks / 4).coerceAtLeast(0), "कार गैराज पहुँच गई!", "The car is safely at the garage!")
            return
        }
        if (distance >= 1000f && ready("garage", 6000L)) {
            say(L.tr("गैराज ${(1200 - distance).toInt().coerceAtLeast(0)} मीटर। अभी से ब्रेक लगाएँ।", "Garage in ${(1200 - distance).toInt().coerceAtLeast(0)} metres. Start braking now."), flush = false)
        } else if (ticks % 100 == 0) say(L.tr("गैराज ${(1200 - distance).toInt()} मीटर।", "Garage ${(1200 - distance).toInt()} metres."), flush = false, record = false)
    }

    private fun damage(hi: String, en: String) {
        health -= 34
        Sfx.play("crash", 1f); buzz()
        if (health <= 0) finishGame(false, (distance / 5).toInt(), "ट्रक और कार बुरी तरह टूट गए।", "The truck and the car are wrecked.")
        else say(L.tr("$hi हालत $health।", "$en Health $health."))
    }

    private fun lifting() {
        if (winding) {
            tension += 4f; lift += 2f
            if (ticks % 4 == 0 && tension > 60f) Sfx.play(if (tension > 80f) "overload_beep" else "metal_creak", 1f)
            if (tension >= 100f) {
                attached = false; winding = false; tension = 0f; lift = 0f
                Sfx.play("cable_snap", 1f)
                damage("केबल टूट गई! दोबारा जोड़ें।", "The cable snapped! Attach it again.")
                return
            }
        } else {
            tension = (tension - 6f).coerceAtLeast(0f)
        }
        if (lift >= 100f) {
            phase = 2; winding = false; reversing = false; speed = 0f; tension = 40f
            Sfx.play("hook_clank", 1f)
            say(L.tr("कार लद गई! अब 1200 मीटर दूर गैराज ले जाएँ। मोड़ पर धीरे, ब्रेक जल्दी लगाएँ।", "Car loaded! Drive 1200 metres to the garage. Turn gently and brake early."))
        }
    }

    private fun extraLoops() {
        loopSound("winch_loop", winding && !over)
        loopSound("chain_rattle_loop", phase == 2 && sway > 30f && !over, 0f, 0.8f + sway / 100f)
    }

    private fun boomMove(direction: Int) {
        if (blocked()) return
        if (phase != 1 || attached) {
            say(L.tr("क्रेन अभी लॉक है।", "The crane is locked now."))
            return
        }
        boom = (boom + direction).coerceIn(-6, 6)
        Sfx.playLR("crane_motor", if (direction < 0) 1f else 0.2f, if (direction > 0) 1f else 0.2f, 1f)
        val diff = target - boom
        say(if (diff == 0) L.tr("बूम कार की सीध में है!", "Boom is lined up with the car!") else if (diff < 0) L.tr("कार और बाईं ओर है।", "The car is further left.") else L.tr("कार और दाईं ओर है।", "The car is further right."))
    }

    private fun hookButton() {
        if (blocked()) return
        if (!started) { say(L.tr("पहले इंजन चालू करें।", "Start the engine first.")); return }
        if (phase != 1) { say(L.tr("कार लदी हुई है।", "The car is already loaded.")); return }
        Sfx.play("hook_clank", 0.8f)
        if (!attached) {
            hookDown = !hookDown
            say(if (hookDown) L.tr("हुक नीचे।", "Hook lowered.") else L.tr("हुक ऊपर।", "Hook raised."))
        } else if (!engineOn) {
            say(L.tr("क्रेन के लिए इंजन चालू करें।", "Start the engine to run the crane."))
        } else {
            winding = !winding
            say(if (winding) L.tr("कार उठ रही है। तनाव बढ़े तो यही बटन दबाकर रुकें।", "Lifting. Press again to pause when tension gets high.") else L.tr("विंच रुकी, तनाव घट रहा है।", "Winch paused, tension easing."))
            syncLoops()
        }
    }

    private fun cableButton() {
        if (blocked()) return
        if (phase != 1) { say(L.tr("रास्ते में केबल नहीं खोल सकते।", "You cannot release the cable on the road.")); return }
        if (attached) {
            attached = false; winding = false; tension = 0f; lift = 0f
            syncLoops()
            say(L.tr("केबल खोल दी।", "Cable released."))
            return
        }
        val problem = when {
            !started -> L.tr("पहले इंजन चालू करें।", "Start the engine first.")
            speed > 0f -> L.tr("ट्रक रोकें।", "Stop the truck.")
            gap > 3f -> L.tr("कार ${gap.toInt()} मीटर दूर है। रिवर्स करें।", "The car is ${gap.toInt()} metres away. Reverse closer.")
            boom != target -> L.tr("बूम सीध में नहीं है।", "The boom is not lined up.")
            !hookDown -> L.tr("हुक नीचे करें।", "Lower the hook.")
            else -> ""
        }
        if (problem.isNotEmpty()) { say(problem); return }
        attached = true
        Sfx.play("hook_clank", 1f)
        say(L.tr("केबल जुड़ गई। अब हुक ऊपर करें।", "Cable attached. Now raise the hook."))
    }

    private fun stabilize() {
        if (blocked()) return
        if (phase != 2) { say(L.tr("ट्रेलर अभी लदा नहीं है।", "Nothing is on tow yet.")); return }
        if (!ready("stab", 2000L)) return
        sway = (sway - 40f).coerceAtLeast(0f)
        speed = (speed - 5f).coerceAtLeast(0f)
        Sfx.play("air_brake", 1f)
        say(L.tr("ट्रेलर संभाला। झूलना ${sway.toInt()}।", "Trailer steadied. Sway ${sway.toInt()}."))
    }

    private fun checkTension() {
        say(if (!attached && phase == 1) L.tr("केबल जुड़ी नहीं है।", "No cable attached.")
            else L.tr("केबल तनाव ${tension.toInt()} प्रतिशत। उठान ${lift.toInt().coerceAtMost(100)} प्रतिशत।", "Cable tension ${tension.toInt()} percent. Lift ${lift.toInt().coerceAtMost(100)} percent."))
    }

    private fun honk() {
        if (ready("horn", 600L)) Sfx.play("horn", 1f)
    }

    private fun summary() = if (phase == 1) L.tr(
        "रिकवरी चरण। कार ${gap.toInt()} मीटर। बूम ${if (boom == target) "सीध में" else "सीध में नहीं"}। हुक ${if (hookDown) "नीचे" else "ऊपर"}। तनाव ${tension.toInt()}। उठान ${lift.toInt()}। हालत $health। स्कोर $score।",
        "Recovery phase. Car ${gap.toInt()} metres. Boom ${if (boom == target) "lined up" else "not lined up"}. Hook ${if (hookDown) "down" else "up"}. Tension ${tension.toInt()}. Lift ${lift.toInt()}. Health $health. Score $score.")
    else L.tr(
        "रफ़्तार ${speed.toInt()}। गैराज ${(1200 - distance).toInt().coerceAtLeast(0)} मीटर। झूलना ${sway.toInt()}। हालत $health। ${laneName(lane)}। ${if (carGap >= 0f) "गाड़ी " + laneName(carLane) + " में" else "रास्ता साफ़"}। स्कोर $score।",
        "Speed ${speed.toInt()}. Garage ${(1200 - distance).toInt().coerceAtLeast(0)} metres. Sway ${sway.toInt()}. Health $health. ${laneName(lane)}. ${if (carGap >= 0f) "Vehicle in " + laneName(carLane) else "Road clear"}. Score $score.")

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
