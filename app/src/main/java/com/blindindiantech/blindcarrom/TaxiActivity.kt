package com.blindindiantech.blindcarrom

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Vibrator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.random.Random

/**
 * 3D ऑडियो सिटी टैक्सी.
 * राइड लो, मीटर चलाओ, सिग्नल और पुलिस से बचो, यात्री को सही जगह छोड़ो.
 * मोड: करियर (रोज़ के टारगेट), नाइट शिफ़्ट (ज़्यादा किराया, थके यात्री), फ़्री रोम (बिना राइड).
 * लेन बदलना सिर्फ़ बटन से. सब कुछ आवाज़ और TTS से.
 */
class TaxiActivity : AppCompatActivity() {

    private class Car(val hi: String, val en: String, val price: Int, val maxSpeed: Float, val accel: Float)
    private class Landmark(val hi: String, val en: String, val km: Int)
    private class Ride(val pickup: Landmark, val drop: Landmark, val fare: Int, val passenger: String, val sleepy: Boolean)

    private val cars = listOf(
        Car("कली-पीली हैचबैक", "Kaali-Peeli hatchback", 0, 90f, 1.0f),
        Car("सेडान", "Sedan", 1500, 110f, 1.1f),
        Car("SUV", "SUV", 3000, 120f, 1.2f),
        Car("लग्ज़री कैब", "Luxury cab", 6000, 120f, 1.4f)
    )
    private val landmarks = listOf(
        Landmark("रेलवे स्टेशन", "Railway station", 0), Landmark("एयरपोर्ट", "Airport", 12),
        Landmark("बाज़ार चौक", "Market square", 5), Landmark("बीच रोड", "Beach road", 9),
        Landmark("हाईवे एग्ज़िट", "Highway exit", 18)
    )
    private val names = listOf("रमेश", "सुनीता", "अहमद", "प्रिया", "मोहन")
    private val namesEn = listOf("Ramesh", "Sunita", "Ahmed", "Priya", "Mohan")

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var ticks = 0L

    // स्थिति
    private var onDuty = false
    private var mode = 0                 // 0 करियर, 1 नाइट शिफ़्ट, 2 फ़्री रोम
    private var carIdx = 0
    private var owned = mutableSetOf(0)
    private var speed = 0f
    private var throttle = 0
    private var braking = false
    private var lane = 1
    private var fuel = 40f
    private var cash = 0                 // गेम रुपये
    private var todayRides = 0
    private var rating = 5f
    private var ride: Ride? = null
    private var pickedUp = false
    private var meterOn = false
    private var meterFare = 0
    private var meterTicks = 0
    private var fines = 0
    private var accidents = 0
    private var tripStarted = 0L
    private var nextSignalTick = 0L
    private var signalRed = false
    private var signalDue = false
    private var crossingWarn = false
    private var engineId = 0
    private var radioId = 0
    private var lastGps = 0L
    private var gpsSide = 0              // GPS का इशारा: -1 बाएँ, 0 सीधा, 1 दाएँ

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
        loadSaved()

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
        Ui.button(this, root, L.tr("मोड बदलें (करियर / नाइट / फ़्री रोम)", "Change mode (career / night / free roam)")) { changeMode() }
        Ui.button(this, root, L.tr("नई राइड माँगें", "Request a ride")) { requestRide() }
        Ui.button(this, root, L.tr("मीटर शुरू / बंद", "Meter start / stop")) { toggleMeter() }
        Ui.holdButton(this, root, L.tr("गैस", "Accelerate")) {
            if (!onDuty) say(L.tr("पहले ड्यूटी शुरू करें.", "Go on duty first."))
            else if (speed > 0f && !braking) { throttle = (throttle + 20).coerceAtMost(maxSpeedInt()) }
            else { braking = false; throttle = (throttle + 20).coerceAtMost(maxSpeedInt()) }
        }
        Ui.holdButton(this, root, L.tr("ब्रेक", "Brake")) {
            if (onDuty) { braking = true; throttle = 0; Sfx.play("taxi_screech", 0.4f) }
        }
        Ui.button(this, root, L.tr("हॉर्न", "Horn")) { Sfx.play("taxi_horn", 1f) }
        Ui.button(this, root, L.tr("बाईं लेन", "Left lane")) { changeLane(-1) }
        Ui.button(this, root, L.tr("दाईं लेन", "Right lane")) { changeLane(1) }
        Ui.button(this, root, L.tr("सिग्नल पर रुकें / चलें", "Signal: stop / go")) { signalAction() }
        Ui.button(this, root, L.tr("पेट्रोल भरवाएँ", "Refuel")) { refuel() }
        Ui.button(this, root, L.tr("गैराज: गाड़ी खरीदें / बदलें", "Garage: buy or switch car")) { garage() }
        Ui.button(this, root, L.tr("गैराज: मरम्मत", "Garage: repair")) { repair() }
        Ui.button(this, root, L.tr("GPS इशारा सुनें", "Hear GPS direction")) { gpsHint() }
        Ui.button(this, root, L.tr("स्थिति सुनें", "Read status")) { readStatus() }
        Ui.button(this, root, L.tr("लीडरबोर्ड (स्थानीय)", "Local leaderboard")) { leaderboard() }
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }
    }

    override fun onResume() {
        super.onResume()
        if (onDuty && engineId == 0) engineId = Sfx.playLoopRate("taxi_engine_idle", 0f, 0.9f)
        if (!running) { running = true; handler.post(loop) }
    }

    override fun onPause() {
        super.onPause()
        running = false
        handler.removeCallbacks(loop)
        if (engineId != 0) { Sfx.stop(engineId); engineId = 0 }
        saveAll()
    }

    // ---------- सेव (स्थानीय) ----------
    private fun prefs() = getSharedPreferences("taxi", Context.MODE_PRIVATE)

    private fun loadSaved() {
        try {
            val p = prefs()
            cash = p.getInt("cash", 0)
            carIdx = p.getInt("car", 0)
            owned = (p.getString("owned", "0") ?: "0").split(",").mapNotNull { it.toIntOrNull() }.toMutableSet()
            owned.add(0)
            val best = p.getInt("best", 0)
            if (cash > best) p.edit().putInt("best", cash).apply()
        } catch (e: Exception) {
            android.util.Log.e("Taxi", "load failed", e)
        }
    }

    private fun saveAll() {
        try {
            prefs().edit()
                .putInt("cash", cash)
                .putInt("car", carIdx)
                .putString("owned", owned.joinToString(","))
                .putInt("best", maxOf(prefs().getInt("best", 0), cash))
                .apply()
        } catch (e: Exception) {
            android.util.Log.e("Taxi", "save failed", e)
        }
    }

    private fun maxSpeedInt() = cars[carIdx].maxSpeed.toInt()

    private fun say(s: String, flush: Boolean = true) {
        status.text = s
        TtsRouter.speak("game", s, flush)
    }

    private fun buzz() {
        try { (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.vibrate(400) } catch (e: Exception) { android.util.Log.e("Taxi", "vibrate failed", e) }
    }

    private fun laneName(l: Int) = when (l) {
        0 -> L.tr("बाईं लेन", "left lane")
        1 -> L.tr("बीच की लेन", "middle lane")
        else -> L.tr("दाईं लेन", "right lane")
    }

    // ---------- ड्यूटी और मोड ----------
    private fun startDuty() {
        if (onDuty) { say(L.tr("ड्यूटी पर हैं.", "You are already on duty.")); return }
        onDuty = true; speed = 0f; throttle = 0; braking = false; lane = 1
        fuel = 40f; rating = 5f; fines = 0; accidents = 0; todayRides = 0
        tripStarted = ticks
        if (engineId != 0) Sfx.stop(engineId)
        engineId = Sfx.playLoopRate("taxi_engine_idle", 0f, 0.9f)
        if (mode == 2 && radioId == 0) radioId = Sfx.playLoopRate("taxi_rain", 0.5f, 1f)
        Sfx.play("taxi_horn", 0.5f)
        val modeName = when (mode) { 0 -> L.tr("करियर", "career"); 1 -> L.tr("नाइट शिफ़्ट", "night shift"); else -> L.tr("फ़्री रोम", "free roam") }
        say(L.tr("ड्यूटी शुरू. मोड: $modeName. ${if (mode == 0) "आज 5 राइड पूरी करें." else ""}", "On duty. Mode: $modeName. ${if (mode == 0) "Complete 5 rides today." else ""}"))
    }

    private fun changeMode() {
        if (onDuty) { say(L.tr("ड्यूटी ख़त्म करके मोड बदलें.", "End duty before changing mode.")); return }
        mode = (mode + 1) % 3
        val name = when (mode) { 0 -> L.tr("करियर", "career"); 1 -> L.tr("नाइट शिफ़्ट", "night shift"); else -> L.tr("फ़्री रोम", "free roam") }
        say(L.tr("मोड: $name", "Mode: $name"))
    }

    // ---------- राइड और मीटर ----------
    private fun requestRide() {
        if (!onDuty) { say(L.tr("पहले ड्यूटी शुरू करें.", "Go on duty first.")); return }
        if (mode == 2) { say(L.tr("फ़्री रोम में राइड नहीं. करियर या नाइट चुनें.", "No rides in free roam. Choose career or night.")); return }
        if (ride != null) { say(L.tr("एक राइड पहले से चल रही है.", "A ride is already on.")); return }
        val p = landmarks.random()
        var d = landmarks.random()
        while (d == p) d = landmarks.random()
        val km = kotlin.math.abs(p.km - d.km) + 4
        val sleepy = mode == 1 && Random.nextBoolean()
        val fare = (60 + km * 15) * (if (mode == 1) 2 else 1)
        val n = Random.nextInt(names.size)
        val r = Ride(p, d, fare, L.tr(names[n], namesEn[n]), sleepy)
        ride = r; pickedUp = false; rating = 5f
        Sfx.play("taxi_ride_chime", 0.8f)
        say(L.tr("नई राइड: ${r.passenger}, ${p.hi} से ${d.hi}, $km किलोमीटर, ${fare} रुपये.${if (sleepy) " यात्री नींद में है." else ""}",
            "New ride: ${r.passenger}, from ${p.en} to ${d.en}, $km kilometres, ${fare} rupees.${if (sleepy) " The passenger is sleepy." else ""}"))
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
            finishRide(r)
        }
    }

    private fun finishRide(r: Ride) {
        val total = r.fare + meterFare - fines
        cash += total.coerceAtLeast(0)
        todayRides++
        val stars = rating.toInt().coerceIn(1, 5)
        say(L.tr("राइड पूरी. ${r.drop.hi} पहुँचे. कमाई ${total} रुपये. रेटिंग $stars सितारे.",
            "Ride over. Reached ${r.drop.en}. Earned ${total} rupees. Rating $stars stars."))
        if (mode == 0 && todayRides == 5) {
            cash += 500
            say(L.tr("आज के 5 टारगेट पूरे! 500 रुपये बोनस.", "Five rides done! 500 rupees bonus."), false)
        }
        ride = null; pickedUp = false; fines = 0
        saveAll()
    }

    // ---------- गाड़ी ----------
    private fun changeLane(dir: Int) {
        if (!onDuty) return
        val next = (lane + dir).coerceIn(0, 2)
        if (next == lane) return
        lane = next
        Sfx.playLR("taxi_indicator", if (dir < 0) 0.8f else 0.15f, if (dir < 0) 0.15f else 0.8f, 1f)
        say(laneName(lane), false)
    }

    private fun refuel() {
        if (!onDuty) return
        if (speed > 5f) { say(L.tr("पहले गाड़ी रोकिए.", "Stop the car first.")); return }
        val cost = ((40f - fuel) * 12).toInt().coerceAtLeast(0)
        if (cash < cost) { say(L.tr("पैसे कम हैं. $cost रुपये चाहिए.", "Not enough money. $cost rupees needed.")); return }
        fuel = 40f; cash -= cost
        Sfx.play("taxi_pit_fill", 0.8f)
        say(L.tr("डीज़ल भरा. $cost रुपये लगे.", "Fuel filled. $cost rupees spent."))
    }

    private fun garage() {
        if (onDuty) { say(L.tr("ड्यूटी ख़त्म करके गैराज जाइए.", "End duty to visit the garage.")); return }
        // अगली गाड़ी चुनें; अगर उसके पैसे हों तो ख़रीदें
        val next = (carIdx + 1) % cars.size
        val c = cars[next]
        if (!owned.contains(next)) {
            if (cash < c.price) { say(L.tr("${c.hi} के लिए ${c.price} रुपये चाहिए. अभी $cash रुपये हैं.", "${c.en} costs ${c.price} rupees. You have $cash.")); return }
            cash -= c.price; owned.add(next)
            say(L.tr("${c.hi} खरीदी गई.", "${c.en} bought."))
        }
        carIdx = next
        say(L.tr("गाड़ी: ${c.hi}. अधिकतम गति ${c.maxSpeed.toInt()}.", "Car: ${c.en}. Top speed ${c.maxSpeed.toInt()}."), false)
        saveAll()
    }

    private fun repair() {
        if (onDuty) { say(L.tr("ड्यूटी ख़त्म करके मरम्मत कराइए.", "End duty to repair.")); return }
        if (accidents == 0) { say(L.tr("गाड़ी ठीक है.", "The car is fine.")); return }
        val cost = accidents * 300
        if (cash < cost) { say(L.tr("मरम्मत के लिए $cost रुपये चाहिए.", "Repair needs $cost rupees.")); return }
        cash -= cost; accidents = 0
        say(L.tr("मरम्मत हो गई. $cost रुपये लगे.", "Repaired. $cost rupees spent."))
        saveAll()
    }

    // ---------- सिग्नल, पुलिस, ज़ेब्रा ----------
    private fun signalAction() {
        if (!onDuty) return
        if (!signalDue) { say(L.tr("अभी कोई सिग्नल नहीं.", "No signal right now.")); return }
        if (signalRed) {
            if (speed > 5f) { say(L.tr("लाल बत्ती पर पूरी तरह रोकें.", "Stop fully at the red light.")); return }
            signalDue = false
            say(L.tr("सिग्नल पार. अब चलें.", "Signal passed. Go."))
        } else {
            signalDue = false
            say(L.tr("हरी बत्ती. आगे बढ़ें.", "Green light. Go ahead."))
        }
    }

    private fun fine(amount: Int, reason: String) {
        fines += amount
        Sfx.play("taxi_siren", 0.6f)
        say(L.tr("जुर्माना: $reason. $amount रुपये.", "Fine: $reason. $amount rupees."), false)
        rating = (rating - 0.5f).coerceAtLeast(1f)
    }

    private fun crash() {
        accidents++
        speed = 0f; throttle = 0; braking = false
        Sfx.play("taxi_crash", 1f); buzz()
        rating = (rating - 1f).coerceAtLeast(1f)
        say(L.tr("टक्कर! गाड़ी का नुकसान. यात्री चिल्लाया.", "Crash! The car is damaged. The passenger screamed."), false)
    }

    // ---------- GPS और रास्ता ----------
    private fun gpsHint() {
        val r = ride
        if (r == null) { say(L.tr("कोई राइड नहीं, GPS बंद.", "No ride, GPS off.")); return }
        val dir = when (gpsSide) { -1 -> L.tr("बाएँ", "left"); 1 -> L.tr("दाएँ", "right"); else -> L.tr("सीधे", "straight") }
        Sfx.playLR("taxi_ride_chime", if (gpsSide < 0) 0.9f else 0.1f, if (gpsSide > 0) 0.9f else 0.1f, 0.6f)
        say(L.tr("GPS: ${r.drop.hi} की ओर $dir चलें.", "GPS: towards ${r.drop.en}, go $dir."), false)
    }

    private fun readStatus() {
        val r = ride
        val txt = L.tr(
            "गति ${speed.toInt()} किलोमीटर प्रति घंटा, डीज़ल ${fuel.toInt()} लीटर, नकद $cash रुपये, रेटिंग ${rating.toInt()} सितारे, " +
                if (r == null) "कोई राइड नहीं." else "राइड ${r.drop.hi} की ओर, मीटर ${if (meterOn) "चालू" else "बंद"}.",
            "Speed ${speed.toInt()} kilometres per hour, fuel ${fuel.toInt()} litres, cash $cash rupees, rating ${rating.toInt()} stars, " +
                if (r == null) "no ride." else "ride towards ${r.drop.en}, meter ${if (meterOn) "on" else "off"}."
        )
        say(txt)
    }

    private fun leaderboard() {
        val best = prefs().getInt("best", 0)
        say(L.tr("आपका सबसे अच्छा स्कोर: $best रुपये. नकद अभी: $cash.", "Your best score: $best rupees. Cash now: $cash."))
    }

    // ---------- मुख्य लूप ----------
    private fun tick() {
        ticks++
        if (!onDuty) return

        // गति
        val accelCap = cars[carIdx].maxSpeed
        val target = (throttle * accelCap / 100f) * 1.2f
        speed += ((target - speed) * 0.08f * cars[carIdx].accel).coerceIn(-12f, 6f)
        if (braking) {
            throttle = 0
            speed = (speed - 8f).coerceAtLeast(0f)
            if (speed < 5f) braking = false
        }
        speed = speed.coerceIn(0f, accelCap)
        if (engineId != 0) Sfx.tune(engineId, 0.12f + 0.6f * (speed / accelCap), 0.6f + (speed / accelCap))

        // डीज़ल
        fuel -= speed / 3600f * (TICK_MS / 1000f) * 2.5f
        if (fuel <= 0f) {
            fuel = 0f; speed = 0f; throttle = 0
            onDuty = false
            say(L.tr("डीज़ल ख़त्म. ड्यूटी ख़त्म. पेट्रोल चाहिए.", "Out of fuel. Duty over. You need petrol."))
            saveAll()
            return
        }

        // मीटर
        if (meterOn) {
            meterTicks++
            if (meterTicks % 8 == 0) { meterFare += 3; Sfx.play("taxi_meter_tick", 0.5f) }
        }

        // सिग्नल: हर कुछ देर में लाल या हरी बत्ती
        if (ticks >= nextSignalTick && mode != 2) {
            nextSignalTick = ticks + 80 + Random.nextInt(60)
            signalDue = true
            signalRed = Random.nextBoolean()
            say(if (signalRed) L.tr("लाल बत्ती! रुकें (सिग्नल बटन से).", "Red light! Stop (use the signal button).")
                else L.tr("हरी बत्ती. बटन से आगे बढ़ें.", "Green light. Use the signal button to go."), false)
        }
        if (signalDue && signalRed && speed > 5f && ticks % 8L == 0L) {
            signalDue = false
            fine(100, L.tr("लाल बत्ती पार", "jumped the red light"))
        }
        if (signalDue && signalRed && speed > 5f && ticks % 40L == 0L) {
            // टालने पर लगातार चलने पर पुलिस की सीटी
            Sfx.play("taxi_siren", 0.4f)
        }

        // ओवरस्पीड कैमरा
        if (speed > 90f && ticks % 40L == 0L) fine(50, L.tr("ओवरस्पीड", "overspeeding"))

        // ज़ेब्रा क्रॉसिंग: धीमा न किया तो चेतावनी
        if (!crossingWarn && ticks % 120L == 0L && Random.nextInt(0, 5) == 0) {
            crossingWarn = true
            say(L.tr("ज़ेब्रा क्रॉसिंग पर पैदल यात्री. धीमे चलाइए.", "Pedestrians on the zebra crossing. Slow down."), false)
        }
        if (crossingWarn && speed > 40f && ticks % 60L == 0L) {
            crossingWarn = false
            fine(80, L.tr("ज़ेब्रा क्रॉसिंग पर तेज़ चलाना", "fast on the zebra crossing"))
        }

        // गड्ढा या स्पीड ब्रेकर: तेज़ हो तो झटका
        if (speed > 50f && ticks % 90L == 0L && Random.nextInt(0, 4) == 0) {
            Sfx.play("taxi_speedbump", 0.7f)
            passengerMood(-1f)
            say(L.tr("स्पीड ब्रेकर पर झटका.", "A jolt over the speed breaker."), false)
        }

        // टक्कर: तेज़ चल रहे हों और रास्ते में रुकावट
        if (speed > 70f && ticks % 150L == 0L && Random.nextInt(0, 12) == 0) crash()

        // बारिश और टायर की आवाज़
        if (speed > 30f && ticks % 12L == 0L) {
            val rough = (ticks / 200L) % 2L == 0L
            Sfx.playRate("taxi_rain", if (rough) 0.12f else 0.04f, if (rough) 0.8f else 1.3f)
        }

        // नाइट शिफ़्ट: यात्री थके हैं, रेटिंग धीरे घटती है
        val r = ride
        if (r != null && r.sleepy && ticks % 100L == 0L) {
            rating = (rating - 0.2f).coerceAtLeast(1f)
            say(L.tr("यात्री नींद में है, धीमे चलाइए.", "The passenger is sleepy. Drive gently."), false)
        }

        // GPS इशारा: रास्ते के हिसाब से बदलता है
        if (r != null && ticks - lastGps >= 80L) {
            lastGps = ticks
            gpsSide = Random.nextInt(-1, 2)
            Sfx.playLR("taxi_ride_chime", if (gpsSide < 0) 0.9f else 0.1f, if (gpsSide > 0) 0.9f else 0.1f, 0.4f)
        }

        // यात्री की बातें
        if (r != null && ticks % 60L == 0L && Random.nextInt(0, 3) == 0) {
            val hint = listOf(
                L.tr("यात्री: भैया, आगे से बाएँ लेना.", "Passenger: bhaiya, take the left ahead."),
                L.tr("यात्री: थोड़ा तेज़ चलाओ, फ़्लाइट मिस हो जाएगी.", "Passenger: drive a bit faster, I will miss my flight."),
                L.tr("यात्री: AC चला दो.", "Passenger: switch on the AC.")
            ).random()
            say(hint, false)
        }
    }

    private fun passengerMood(d: Float) {
        rating = (rating + d).coerceIn(1f, 5f)
    }

    companion object {
        private const val TICK_MS = 250L
    }
}
