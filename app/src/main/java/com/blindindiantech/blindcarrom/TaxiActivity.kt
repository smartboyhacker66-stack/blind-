package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.random.Random

/**
 * 3D ऑडियो सिटी टैक्सी: राइड लेना, मीटर चलाना, यात्री को छोड़ना.
 * सब कुछ आवाज़ और बटन से. स्वाइप से लेन बदलें, गैस/ब्रेक बटन दबाए रखें.
 * V1: एक शहर, राइड अनुरोध, मीटर, यात्री की रेटिंग, डीज़ल.
 */
class TaxiActivity : AppCompatActivity() {

    private class Ride(val pickup: String, val drop: String, val km: Int, val fare: Int, val passenger: String)

    private val places = listOf("रेलवे स्टेशन", "एयरपोर्ट", "बाज़ार चौक", "बीच रोड", "हाईवे एग्ज़िट")
    private val names = listOf("रमेश", "सुनीता", "अहमद", "प्रिया", "मोहन")

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var ticks = 0L

    private var started = false
    private var speed = 0f          // किमी/घंटा
    private var throttle = 0        // 0..100
    private var braking = false
    private var lane = 1            // 0 बाएँ, 1 बीच, 2 दाएँ
    private var fuel = 40f          // लीटर
    private var score = 0
    private var meterOn = false
    private var meterFare = 0
    private var meterTicks = 0
    private var ride: Ride? = null
    private var pickedUp = false
    private var rating = 5
    private var engineId = 0
    private var touchX = 0f
    private var touchY = 0f

    private lateinit var status: TextView

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            tick()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this)
        TtsRouter.init(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)
        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        Ui.text(this, root, L.tr("3D ऑडियो सिटी टैक्सी", "3D audio city taxi"), 24f, true)
        status = Ui.text(this, root, L.tr("ड्यूटी शुरू करने के लिए नीचे दबाइए.", "Press the button below to go on duty."), 18f)

        Ui.button(this, root, L.tr("ड्यूटी शुरू करें", "Go on duty")) { startDuty() }
        Ui.button(this, root, L.tr("नई राइड माँगें", "Request a ride")) { requestRide() }
        Ui.button(this, root, L.tr("मीटर शुरू / बंद", "Meter start / stop")) { toggleMeter() }
        Ui.holdButton(this, root, L.tr("गैस", "Accelerate")) {
            if (!started) say(L.tr("पहले ड्यूटी शुरू करें.", "Go on duty first."))
            else { braking = false; throttle = (throttle + 20).coerceAtMost(100) }
        }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) {
            if (started) { braking = true; throttle = 0; Sfx.play("taxi_screech", 0.4f) }
        }
        Ui.button(this, root, L.tr("हॉर्न", "Horn")) { Sfx.play("taxi_horn", 1f) }
        Ui.button(this, root, L.tr("बाईं लेन", "Left lane")) { changeLane(-1) }
        Ui.button(this, root, L.tr("दाईं लेन", "Right lane")) { changeLane(1) }
        Ui.button(this, root, L.tr("पेट्रोल भरवाएँ", "Refuel")) { refuel() }
        Ui.button(this, root, L.tr("स्थिति सुनें", "Read status")) { readStatus() }
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }

        // स्क्रीन पर स्वाइप: बाएँ/दाएँ स्वाइप से लेन बदलें
        root.setOnTouchListener { _: View, e: MotionEvent ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { touchX = e.x; touchY = e.y }
                MotionEvent.ACTION_UP -> {
                    val dx = e.x - touchX
                    if (abs(dx) > 120f && abs(dx) > abs(e.y - touchY)) changeLane(if (dx > 0) 1 else -1)
                }
            }
            false
        }
    }

    override fun onResume() {
        super.onResume()
        if (started && engineId == 0) engineId = Sfx.playLoopRate("taxi_engine_idle", 0f, 0.9f)
        if (!running) {
            running = true
            handler.post(loop)
        }
    }

    override fun onPause() {
        super.onPause()
        running = false
        handler.removeCallbacks(loop)
        if (engineId != 0) { Sfx.stop(engineId); engineId = 0 }
    }

    private fun say(s: String, flush: Boolean = true) {
        status.text = s
        TtsRouter.speak("game", s, flush)
    }

    private fun laneName(l: Int) = when (l) {
        0 -> L.tr("बाईं लेन", "left lane")
        1 -> L.tr("बीच की लेन", "middle lane")
        else -> L.tr("दाईं लेन", "right lane")
    }

    private fun startDuty() {
        if (started) { say(L.tr("ड्यूटी पर हैं.", "You are already on duty.")); return }
        started = true; score = 0; fuel = 40f; speed = 0f; throttle = 0; braking = false
        lane = 1; rating = 5
        if (engineId != 0) Sfx.stop(engineId)
        engineId = Sfx.playLoopRate("taxi_engine_idle", 0f, 0.9f)
        Sfx.play("taxi_horn", 0.5f)
        say(L.tr("ड्यूटी शुरू. नई राइड माँगें दबाइए.", "On duty. Press request a ride."))
    }

    private fun requestRide() {
        if (!started) { say(L.tr("पहले ड्यूटी शुरू करें.", "Go on duty first.")); return }
        if (ride != null) { say(L.tr("एक राइड पहले से चल रही है.", "A ride is already on.")); return }
        val p = places.random()
        var d = places.random()
        while (d == p) d = places.random()
        val km = Random.nextInt(3, 15)
        val r = Ride(p, d, km, 60 + km * 15, names.random())
        ride = r; pickedUp = false; rating = 5
        Sfx.play("taxi_ride_chime", 0.8f)
        say(L.tr("नई राइड: ${r.passenger}, ${r.pickup} से ${r.drop}, ${r.km} किलोमीटर, ${r.fare} रुपये.", "New ride: ${r.passenger}, from ${r.pickup} to ${r.drop}, ${r.km} kilometres, ${r.fare} rupees."))
    }

    private fun toggleMeter() {
        val r = ride
        if (r == null) { say(L.tr("पहले राइड लीजिए.", "Take a ride first.")); return }
        if (!meterOn) {
            if (!pickedUp) { pickedUp = true; say(L.tr("यात्री बैठ गया. मीटर चालू.", "Passenger is seated. Meter on.")) }
            else say(L.tr("मीटर चालू.", "Meter on."))
            meterOn = true; meterFare = 0; meterTicks = 0
        } else {
            meterOn = false
            score += r.fare + meterFare
            say(L.tr("मीटर बंद. ${r.drop} पहुँचे. कमाई ${r.fare + meterFare} रुपये. रेटिंग $rating सितारे.", "Meter off. Arrived at ${r.drop}. Earned ${r.fare + meterFare} rupees. Rating $rating stars."))
            ride = null; pickedUp = false
        }
    }

    private fun changeLane(dir: Int) {
        if (!started) return
        val next = (lane + dir).coerceIn(0, 2)
        if (next == lane) return
        lane = next
        Sfx.playLR("taxi_indicator", if (dir < 0) 0.8f else 0.15f, if (dir < 0) 0.15f else 0.8f, 1f)
        say(laneName(lane), false)
    }

    private fun refuel() {
        if (!started) return
        if (speed > 5f) { say(L.tr("पहले गाड़ी रोकिए.", "Stop the car first.")); return }
        val cost = ((40f - fuel) * 12).toInt().coerceAtLeast(0)
        fuel = 40f; score -= cost
        Sfx.play("taxi_pit_fill", 0.8f)
        say(L.tr("डीज़ल भरा. $cost रुपये लगे.", "Fuel filled. $cost rupees spent."))
    }

    private fun readStatus() {
        val r = ride
        val txt = L.tr(
            "गति ${speed.toInt()} किलोमीटर प्रति घंटा, डीज़ल ${fuel.toInt()} लीटर, कमाई $score रुपये, " +
                if (r == null) "कोई राइड नहीं." else "राइड ${r.drop} की ओर, मीटर ${if (meterOn) "चालू" else "बंद"}.",
            "Speed ${speed.toInt()} kilometres per hour, fuel ${fuel.toInt()} litres, earned $score rupees, " +
                if (r == null) "no ride." else "ride towards ${r.drop}, meter ${if (meterOn) "on" else "off"}."
        )
        say(txt)
    }

    private fun tick() {
        ticks++
        if (!started) return

        // गति: गैस से बढ़ती है, बिना दबाए धीरे कम होती है
        val target = throttle * 1.2f
        speed += ((target - speed) * 0.08f).coerceIn(-12f, 6f)
        if (braking) {
            throttle = 0
            speed = (speed - 8f).coerceAtLeast(0f)
            if (speed < 5f) braking = false
        }
        speed = speed.coerceIn(0f, 120f)
        if (engineId != 0) Sfx.tune(engineId, 0.12f + 0.6f * (speed / 120f), 0.6f + (speed / 120f))

        // डीज़ल
        fuel -= speed / 3600f * (TICK_MS / 1000f) * 2.5f
        if (fuel <= 0f) {
            fuel = 0f; speed = 0f; throttle = 0
            started = false
            say(L.tr("डीज़ल ख़त्म. ड्यूटी ख़त्म. फिर से शुरू करने के लिए ड्यूटी दबाइए.", "Out of fuel. Duty over. Press go on duty to start again."))
            return
        }

        // मीटर: हर 2 सेकंड पर tick और किराया बढ़ता है
        if (meterOn) {
            meterTicks++
            if (meterTicks % 8 == 0) {
                meterFare += 3
                Sfx.play("taxi_meter_tick", 0.5f)
            }
            if (speed < 2f && meterTicks % 40 == 0) { /* रुके हुए मीटर पर भी बिल चलता है */ meterFare += 2 }
        }

        // तेज़ चलाने से रेटिंग घटती है
        if (speed > 90f && ticks % 20L == 0L) {
            rating = (rating - 1).coerceAtLeast(1)
            say(L.tr("बहुत तेज़ चल रहे हो. यात्री डर गया, रेटिंग घट गई.", "Too fast. The passenger is scared, rating dropped."), false)
        }

        // मोड़ और लेन: यात्री की आवाज़ के साथ निर्देश
        if (ride != null && ticks % 60L == 0L && Random.nextInt(0, 3) == 0) {
            val hint = listOf(
                L.tr("यात्री: भैया, आगे से बाएँ लेना.", "Passenger: bhaiya, take the left ahead."),
                L.tr("यात्री: थोड़ा तेज़ चलाओ, फ़्लाइट मिस हो जाएगी.", "Passenger: drive a bit faster, I will miss my flight."),
                L.tr("यात्री: AC चला दो.", "Passenger: switch on the AC.")
            ).random()
            say(hint, false)
        }
    }

    companion object {
        private const val TICK_MS = 250L
    }
}
