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

class OffRoadSafariActivity : AppCompatActivity() {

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
    private var health = 100f
    private var tilt = 0f
    private var drift = 0f
    private var fourWd = false
    private var lowGear = false
    private var stuck = false
    private var winching = 0
    private var zone = 0
    private var nextZone = 1
    private var zoneEnd = 200f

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

        Ui.text(this, root, L.tr("ऑफ़-रोड 4x4 जंगल सफ़ारी", "Off-Road 4x4 Jungle Safari"), 24f, true)
        status = Ui.text(this, root, L.tr("इंजन चालू करने के लिए बटन दबाएँ। सबसे अच्छा स्कोर: ${bestScore()}", "Press Engine on to start. Best score: ${bestScore()}"), 18f, false)

        Ui.holdButton(this, root, L.tr("एक्सेलरेट", "Accelerate")) { gas() }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) { brake(8f) }
        Ui.button(this, root, L.tr("बाएँ स्टीयर", "Steer Left")) { steer(-10f) }
        Ui.button(this, root, L.tr("दाएँ स्टीयर", "Steer Right")) { steer(10f) }
        Ui.button(this, root, L.tr("4WD / डिफ़ लॉक बदलें", "Toggle 4WD / Diff-Lock")) { toggle4wd() }
        Ui.button(this, root, L.tr("लो / हाई गियर बदलें", "Shift Low / High Gear")) { toggleGear() }
        Ui.button(this, root, L.tr("विंच लगाएँ (निकालें)", "Deploy Winch (Unstuck)")) { winch() }
        Ui.button(this, root, L.tr("स्पॉटर: आगे का रास्ता", "Spotter: Check terrain ahead")) { spotTerrain() }
        Ui.button(this, root, L.tr("स्पॉटर: गाड़ी का झुकाव", "Spotter: Check vehicle tilt")) { spotTilt() }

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
            Log.e("OffRoadSafari", "Vibration failed", e)
        }
    }

    private fun prefs() = getSharedPreferences("blindhub_offroad_safari", MODE_PRIVATE)

    private fun bestScore(): Int = try {
        prefs().getInt("best", 0)
    } catch (e: Exception) {
        Log.e("OffRoadSafari", "Could not read score", e)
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
            Log.e("OffRoadSafari", "Could not save score", e)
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
        distance = 0f; health = 100f; tilt = 0f; drift = 0f
        fourWd = false; lowGear = false; stuck = false; winching = 0
        zone = 0; nextZone = 1 + Random.nextInt(3); zoneEnd = 200f
    }

    private fun zoneName(z: Int): String = when (z) {
        0 -> L.tr("सूखी मिट्टी", "dry dirt")
        1 -> L.tr("गहरा कीचड़", "deep mud")
        2 -> L.tr("खड़ी चट्टानें", "steep rocks")
        else -> L.tr("नदी पार", "river crossing")
    }

    private fun tip(z: Int): String = when (z) {
        1 -> L.tr("4WD चालू रखें।", "Use four wheel drive.")
        2 -> L.tr("लो गियर लगाएँ और धीरे चलें।", "Use low gear and go slow.")
        3 -> L.tr("रफ़्तार 20 से कम रखें।", "Keep speed under 20.")
        else -> L.tr("रास्ता आसान है।", "Easy going.")
    }

    private fun intro() = L.tr("जंगल में 1500 मीटर का सफ़र। कीचड़, चट्टान और नदी से सावधान।", "A 1500 metre jungle trail. Watch out for mud, rocks and the river.")

    private fun canMove(): Boolean {
        if (stuck) {
            playSpin()
            say(L.tr("पहिए घूम रहे हैं! 4WD लगाएँ या विंच लगाएँ।", "Wheels are spinning! Engage four wheel drive or use the winch."), flush = false)
            return false
        }
        return winching == 0
    }

    private fun playSpin() { Sfx.playRate("wheel_spin", 1f, 1.4f) }

    private fun gas() { accelerate(5f, if (lowGear) 30f else 70f) }

    private fun onBrake(amount: Float) {}

    private fun step() {
        if (winching > 0) {
            winching--
            if (winching == 0) {
                stuck = false; distance += 10f
                say(L.tr("विंच ने गाड़ी निकाल दी।", "The winch pulled you free."))
            }
            return
        }
        if (lowGear && speed > 30f) speed = 30f
        distance += moved()
        if (distance >= 1500f) {
            finishGame(true, (health * 10).toInt() + (600 - ticks / 4).coerceAtLeast(0), "कैंप पहुँच गए!", "You reached the camp!")
            return
        }
        if (distance >= zoneEnd) {
            zone = nextZone
            nextZone = (zone + 1 + Random.nextInt(3)) % 4
            zoneEnd = distance + 150 + Random.nextInt(100)
            drift = if (chance(0.5f)) 1f else -1f
            Sfx.play("zone_chime", 1f)
            say(zoneName(zone) + "। " + tip(zone))
        }
        if (speed < 1f) return
        if (zone == 1 && !fourWd && !stuck && chance(0.03f)) {
            stuck = true; speed = 0f
            playSpin(); buzz()
            say(L.tr("कीचड़ में फँस गए!", "Stuck in the mud!"))
            return
        }
        if (zone == 2) {
            tilt += drift * speed * 0.03f
            if ((!lowGear && speed > 15f) && ticks % 8 == 0) {
                health -= 5f
                Sfx.play("rock_hit", 1f)
                say(L.tr("नीचे चट्टान लगी! हालत ${health.toInt()}।", "Rock strike underneath! Health ${health.toInt()}."), flush = false)
            }
        } else if (zone == 3) {
            tilt += drift * speed * 0.015f
            if (speed > 20f) {
                health -= 10f; speed = 0f; engineOn = false
                Sfx.play("splash", 1f); buzz()
                say(L.tr("पानी इंजन में गया! इंजन बंद हो गया। हालत ${health.toInt()}।", "Water hit the engine! It stalled. Health ${health.toInt()}."))
            } else if (ticks % 8 == 0) Sfx.play("splash", 0.4f)
        } else {
            tilt *= 0.9f
        }
        if (chance(0.01f)) drift = -drift
        if (abs(tilt) > 35f) {
            health -= 30f; tilt = 0f; speed = 0f
            Sfx.play("crash", 1f); buzz()
            say(L.tr("गाड़ी पलट गई! हालत ${health.toInt()}।", "The vehicle rolled over! Health ${health.toInt()}."))
        } else if (abs(tilt) > 20f && ready("tilt", 2500L)) {
            val pan = if (tilt > 0) 1f else -1f
            Synth.play("beep", pan, 1f)
            say(if (tilt > 0) L.tr("दाईं तरफ़ झुकाव! बाएँ स्टीयर करें।", "Tipping right! Steer left.") else L.tr("बाईं तरफ़ झुकाव! दाएँ स्टीयर करें।", "Tipping left! Steer right."))
        }
        if (health <= 0f) {
            finishGame(false, (distance / 5).toInt(), "गाड़ी खराब हो गई।", "Your 4x4 broke down.")
            return
        }
        if (ticks % 100 == 0) say(L.tr("${(1500 - distance).toInt()} मीटर बाकी।", "${(1500 - distance).toInt()} metres to camp."), flush = false, record = false)
    }

    private fun extraLoops() {
        val live = engineOn && !over
        loopSound("mud_loop", live && zone == 1 && speed > 1f)
        loopSound("river_loop", live && zone == 3)
    }

    private fun steer(amount: Float) {
        if (blocked()) return
        tilt += amount
        Sfx.playLR("steer", if (amount < 0) 1f else 0.2f, if (amount > 0) 1f else 0.2f, 1f)
        say(if (amount < 0) L.tr("बाएँ। झुकाव ${tilt.toInt()}", "Left. Tilt ${tilt.toInt()}") else L.tr("दाएँ। झुकाव ${tilt.toInt()}", "Right. Tilt ${tilt.toInt()}"), flush = false, record = false)
    }

    private fun toggle4wd() {
        if (blocked()) return
        fourWd = !fourWd
        Sfx.play("gear_shift", 1f)
        if (fourWd && stuck && chance(0.6f)) {
            stuck = false
            say(L.tr("4WD चालू। गाड़ी कीचड़ से निकल गई!", "Four wheel drive on. You are free of the mud!"))
        } else say(if (fourWd) L.tr("4WD और डिफ़ लॉक चालू।", "Four wheel drive and diff lock on.") else L.tr("4WD बंद।", "Four wheel drive off."))
    }

    private fun toggleGear() {
        if (blocked()) return
        lowGear = !lowGear
        Sfx.play("gear_shift", 1f)
        say(if (lowGear) L.tr("लो गियर।", "Low gear.") else L.tr("हाई गियर।", "High gear."))
    }

    private fun winch() {
        if (blocked()) return
        if (!stuck) say(L.tr("गाड़ी फँसी नहीं है।", "You are not stuck."))
        else if (winching == 0) {
            winching = 16
            Sfx.play("winch", 1f)
            say(L.tr("विंच पेड़ से बाँधी, खींच रहे हैं।", "Winch tied to a tree, pulling."))
        }
    }

    private fun spotTerrain() {
        val left = (zoneEnd - distance).toInt().coerceAtLeast(0)
        say(L.tr("अभी ${zoneName(zone)}। $left मीटर बाद ${zoneName(nextZone)}। ${tip(nextZone)}", "Now on ${zoneName(zone)}. In $left metres, ${zoneName(nextZone)}. ${tip(nextZone)}"))
    }

    private fun spotTilt() {
        val t = tilt.toInt()
        say(if (abs(t) < 8) L.tr("गाड़ी सीधी है।", "The vehicle is level.") else if (t > 0) L.tr("दाईं तरफ़ $t डिग्री झुकाव।", "Tilted $t degrees right.") else L.tr("बाईं तरफ़ ${-t} डिग्री झुकाव।", "Tilted ${-t} degrees left."))
    }

    private fun honk() {
        if (ready("horn", 600L)) Sfx.play("horn", 1f)
    }

    private fun summary() = L.tr(
        "रफ़्तार ${speed.toInt()}। ${zoneName(zone)}। कैंप ${(1500 - distance).toInt().coerceAtLeast(0)} मीटर। हालत ${health.toInt()}। झुकाव ${tilt.toInt()}। 4WD ${if (fourWd) "चालू" else "बंद"}। ${if (lowGear) "लो" else "हाई"} गियर। ${if (stuck) "गाड़ी फँसी है।" else ""} स्कोर $score।",
        "Speed ${speed.toInt()}. ${zoneName(zone)}. Camp ${(1500 - distance).toInt().coerceAtLeast(0)} metres. Health ${health.toInt()}. Tilt ${tilt.toInt()}. Four wheel drive ${if (fourWd) "on" else "off"}. ${if (lowGear) "Low" else "High"} gear. ${if (stuck) "You are stuck." else ""} Score $score.")
}
