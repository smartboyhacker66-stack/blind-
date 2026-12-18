package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs

/**
 * फ़्लाइट सिम्युलेटर: पूरी तरह आवाज़ से चलने वाला खेल.
 * नियंत्रण: थ्रॉटल, नाक (पिच) और मोड़ के बटन दबाए रखने पर लगातार बदलते हैं.
 * मिशन: 1. उड़ान भरना, 2. बीकन रन, 3. रनवे पर लैंडिंग, और रूट उड़ान (रूट चुनकर).
 * रूट पूरा करके सुरक्षित लैंडिंग पर एक Gem मिलता है, जो लॉगिन होने पर खाते में जुड़ता है.
 */
class FlightActivity : AppCompatActivity() {

    /** एक रूट: हर पैर की दिशा (डिग्री) और लंबाई (गेम इकाई). */
    private class Route(val name: String, val legs: List<Pair<Int, Float>>)

    private val routes = listOf(
        Route("Mumbai से Delhi", listOf(350 to 4f, 350 to 4f)),
        Route("Delhi से Karnataka", listOf(190 to 4f, 200 to 4f)),
        Route("Karnataka से Bangalore", listOf(200 to 2f, 210 to 2f)),
        Route("America से London", listOf(50 to 5f, 60 to 5f)),
        Route("Russia से London", listOf(280 to 5f, 270 to 5f)),
        Route("London से America", listOf(290 to 5f, 280 to 5f)),
        Route("California से San Francisco", listOf(330 to 3f, 330 to 3f)),
        Route("Pakistan से Afghanistan", listOf(300 to 4f, 310 to 4f)),
        Route("Afghanistan से Israel", listOf(290 to 4f, 300 to 4f)),
        Route("Israel से India", listOf(110 to 5f, 120 to 5f)),
        Route("America से India", listOf(70 to 5f, 80 to 5f)),
        Route("Russia से India", listOf(170 to 5f, 180 to 5f)),
        Route("London से India", listOf(100 to 5f, 110 to 5f))
    )

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var engineId = -1
    private var ticks = 0L
    private var stallWarned = false

    // विमान की स्थिति
    private var throttle = 0      // 0 से 100
    private var pitch = 0f        // -1 (नाक नीचे) से 1 (नाक ऊपर)
    private var speed = 0f        // नॉट
    private var altitude = 0f     // फ़ीट
    private var lastVs = 0f       // आख़िरी ऊपर/नीचे गति
    private var heading = 0       // 0 से 359 डिग्री
    private var airborne = false

    // मिशन
    private var mission = 0       // 0 = फ़्री फ़्लाइट, 1, 2, 3 = लैंडिंग, 4 = रूट उड़ान
    private val done = BooleanArray(5)
    private val beaconHeadings = intArrayOf(0, 90, 180)
    private val beaconLeg = 4f
    private var beaconIndex = 0
    private var beaconDist = 0f
    private var runwayDist = 0f
    private var runwayHeading = 0
    private var routeIdx = -1     // -1 मतलब कोई रूट नहीं
    private var legIndex = 0
    private var legDist = 0f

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
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)
        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        Ui.text(this, root, L.tr("फ़्लाइट सिम्युलेटर", "Flight Simulator"), 24f, true)
        status = Ui.text(this, root, L.tr("तैयार. मिशन या रूट चुनिए, या फ़्री फ़्लाइट शुरू कीजिए.", "Ready. Choose a mission or a route, or start free flight."), 18f)

        Ui.holdButton(this, root, L.tr("थ्रॉटल बढ़ाएँ", "Throttle up")) {
            throttle = (throttle + 5).coerceAtMost(100)
        }
        Ui.holdButton(this, root, L.tr("थ्रॉटल घटाएँ", "Throttle down")) {
            throttle = (throttle - 5).coerceAtLeast(0)
        }
        Ui.holdButton(this, root, L.tr("नाक ऊपर करें", "Nose up")) {
            pitch = (pitch + 0.1f).coerceAtMost(1f)
        }
        Ui.holdButton(this, root, L.tr("नाक नीचे करें", "Nose down")) {
            pitch = (pitch - 0.1f).coerceAtLeast(-1f)
        }
        Ui.holdButton(this, root, L.tr("बाएँ मुड़ें", "Turn left")) {
            heading = (heading + 355) % 360
        }
        Ui.holdButton(this, root, L.tr("दाएँ मुड़ें", "Turn right")) {
            heading = (heading + 5) % 360
        }
        Ui.button(this, root, L.tr("उपकरण पढ़ें", "Read instruments")) { readInstruments() }
        Ui.button(this, root, L.tr("नाक सीधी करें", "Level the nose")) {
            pitch = 0f
            say(L.tr("नाक सीधी", "Nose level"))
        }
        Ui.button(this, root, L.tr("मिशन 1: उड़ान भरना", "Mission 1: Takeoff")) { startMission(1) }
        Ui.button(this, root, L.tr("मिशन 2: बीकन रन", "Mission 2: Beacon run")) { startMission(2) }
        Ui.button(this, root, L.tr("मिशन 3: लैंडिंग", "Mission 3: Landing")) { startMission(3) }
        Ui.text(this, root, L.tr("रूट चुनें", "Choose a route"), 20f, true)
        for (i in routes.indices) {
            Ui.button(this, root, routes[i].name) { startRoute(i) }
        }
        Ui.button(this, root, L.tr("फ़्री फ़्लाइट", "Free flight")) { startMission(0) }
        Ui.button(this, root, L.tr("ट्यूटोरियल सुनें", "Hear the tutorial")) { say(tutorialText()) }
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }
    }

    override fun onResume() {
        super.onResume()
        if (!running) {
            running = true
            handler.post(loop)
        }
    }

    override fun onPause() {
        super.onPause()
        running = false
        handler.removeCallbacks(loop)
        stopEngine()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopEngine()
    }

    private fun say(s: String, flush: Boolean = true) {
        status.text = s
        TtsRouter.speak("game", s, flush)
    }

    private fun tutorialText(): String = L.tr(
        "फ़्लाइट सिम्युलेटर में आप एक छोटा विमान उड़ाते हैं. पहले थ्रॉटल बढ़ाइए, गति सत्तर नॉट से ऊपर होने पर नाक ऊपर कीजिए. ऊँचाई उपकरण पढ़ने से पता चलती है. मिशन एक में एक हज़ार फ़ीट तक चढ़िए. मिशन दो में हर बीकन की आवाज़ की तरफ़ मुड़िए, बाएँ से आए तो बाएँ मुड़िए. रूट में हर पैर की दिशा सुनिए और मुड़िए. आख़िर में रनवे पर लैंड कीजिए, बीप का स्वर बताता है कि आप ऊँचे हैं या नीचे. सुरक्षित लैंडिंग पर एक Gem मिलता है.",
        "In the flight simulator you fly a small plane. First raise the throttle, and when speed is above seventy knots, raise the nose. Altitude is read with Read instruments. Mission one: climb to one thousand feet. Mission two: turn toward each beacon sound, left ear means turn left. In a route, listen for the heading of each leg and turn to it. Finally land on the runway. The beep tells you if you are too high or too low. A safe landing earns one Gem."
    )

    private fun readInstruments() {
        val pitchText = when {
            pitch > 0.15f -> L.tr("ऊपर", "up")
            pitch < -0.15f -> L.tr("नीचे", "down")
            else -> L.tr("सीधी", "level")
        }
        val where = if (airborne) L.tr("हवा में", "airborne") else L.tr("ज़मीन पर", "on the ground")
        say(
            L.tr(
                "ऊँचाई ${altitude.toInt()} फ़ीट. गति ${speed.toInt()} नॉट. दिशा $heading डिग्री. थ्रॉटल $throttle प्रतिशत. नाक $pitchText. विमान $where.",
                "Altitude ${altitude.toInt()} feet. Speed ${speed.toInt()} knots. Heading $heading degrees. Throttle $throttle percent. Nose $pitchText. Aircraft $where."
            )
        )
    }

    /** स्थिति को शुरुआती हालत में लाता है. रूट का चुनाव (routeIdx) यहाँ नहीं बदलता. */
    private fun resetState() {
        throttle = 0
        pitch = 0f
        speed = 0f
        altitude = 0f
        lastVs = 0f
        heading = 0
        airborne = false
        stallWarned = false
        beaconIndex = 0
        beaconDist = 0f
        runwayDist = 0f
        runwayHeading = 0
        legIndex = 0
        legDist = 0f
    }

    private fun startMission(m: Int) {
        if (m != 4) routeIdx = -1
        mission = m
        resetState()
        when (m) {
            1 -> say(L.tr(
                "मिशन एक: उड़ान भरना. थ्रॉटल बढ़ाइए, गति सत्तर नॉट से ऊपर लाइए, फिर नाक ऊपर करके एक हज़ार फ़ीट तक चढ़िए.",
                "Mission one: Takeoff. Raise the throttle, get speed above seventy knots, then raise the nose and climb to one thousand feet."
            ))
            2 -> {
                airborne = true
                altitude = 1500f
                speed = 110f
                throttle = 70
                say(L.tr(
                    "मिशन दो: बीकन रन. विमान हवा में है. बीकन की आवाज़ की दिशा में मुड़िए और उड़ते रहिए. तीन बीकन पार करने हैं.",
                    "Mission two: Beacon run. You are airborne. Turn toward the beacon sound and keep flying. Pass three beacons."
                ))
            }
            3 -> {
                airborne = true
                altitude = 1800f
                speed = 100f
                throttle = 60
                runwayDist = 6f
                say(L.tr(
                    "मिशन तीन: लैंडिंग. रनवे छह नॉटिकल मील दूर है और सामने है. बीप का स्वर सुनिए. ऊँचे हों तो ऊँचा बीप, नीचे हों तो धीमा बीप आएगा. बीच का स्वर सही रास्ता है.",
                    "Mission three: Landing. The runway is six nautical miles ahead. Listen to the beep. A high beep means too high, a low beep means too low. A middle tone is on the path."
                ))
            }
            4 -> startRoute(routeIdx)
            else -> say(L.tr(
                "फ़्री फ़्लाइट शुरू. ज़मीन पर हैं. थ्रॉटल बढ़ाइए और उड़िए.",
                "Free flight started. You are on the ground. Raise the throttle and take off."
            ))
        }
    }

    /** चुने हुए रूट की उड़ान शुरू करता है. */
    private fun startRoute(idx: Int) {
        if (idx !in routes.indices) return
        routeIdx = idx
        mission = 4
        resetState()
        airborne = true
        altitude = 1500f
        speed = 110f
        throttle = 70
        heading = routes[idx].legs[0].first
        say(L.tr(
            "${routes[idx].name} का रूट शुरू. पहला पैर ${heading} डिग्री पर है. बीकन की आवाज़ की दिशा में उड़िए.",
            "Route ${routes[idx].name} started. The first leg is on heading $heading degrees. Follow the beacon sound."
        ))
    }

    /** मौजूदा मिशन या रूट को फिर से शुरू करता है. */
    private fun restartCurrent() {
        if (routeIdx >= 0) startRoute(routeIdx) else startMission(mission)
    }

    private fun tick() {
        ticks++
        val target = throttle * 1.6f
        speed += (target - speed) * 0.04f - pitch.coerceAtLeast(0f) * 0.15f
        speed = speed.coerceIn(0f, 160f)

        if (!airborne) {
            if (speed >= 70f && pitch > 0.2f) {
                airborne = true
                lastVs = 0f
                say(L.tr("उड़ान भर गए", "Airborne"))
            }
        } else {
            val lift = ((speed - 60f) / 60f).coerceIn(0f, 1.2f)
            var vs = (pitch * 20f - 3f) * lift
            if (speed < 60f) vs -= 8f
            lastVs = vs
            altitude += vs * DT
            if (altitude <= 0f) touchDown()
        }

        updateEngine()
        updateMission()
        if (airborne && speed < 60f) warnStall() else stallWarned = false
    }

    private fun touchDown() {
        airborne = false
        altitude = 0f
        val hard = lastVs < -6f || speed > 85f
        if (hard) {
            Sfx.play("crash")
            if (mission in 1..4) {
                say(L.tr("दुर्घटना! मिशन फिर से शुरू हो रहा है.", "Crash! Restarting the mission."))
                restartCurrent()
            } else {
                say(L.tr("दुर्घटना! विमान रीसेट हो गया.", "Crash! The aircraft has been reset."))
                startMission(0)
            }
            return
        }
        if (mission == 3) {
            if (abs(angleDiff(runwayHeading, heading)) <= 20 && runwayDist <= 0.5f) {
                completeMission(3)
            } else {
                Sfx.play("thud")
                say(L.tr("रनवे से चूक गए. फिर से शुरू.", "Missed the runway. Restarting."))
                restartCurrent()
            }
        } else {
            Sfx.play("thud")
            say(L.tr("सुरक्षित लैंडिंग", "Safe landing"))
        }
    }

    private fun updateMission() {
        when (mission) {
            1 -> if (airborne && altitude >= 1000f) completeMission(1)
            2 -> beaconTick()
            3 -> landingTick()
            4 -> routeTick()
        }
    }

    /** बीकन या रूट के पैर की दिशा से आती आवाज़: बाईं तरफ़ से आए तो बाएँ मुड़िए. */
    private fun pingBeacon(rel: Int) {
        val pan = (rel / 90f).coerceIn(-1f, 1f)
        Sfx.playLR("ding", 0.5f * (1f - pan), 0.5f * (1f + pan), 1f)
    }

    private fun beaconTick() {
        if (!airborne) return
        val rel = angleDiff(beaconHeadings[beaconIndex], heading)
        if (ticks % 2L == 0L) pingBeacon(rel)
        if (abs(rel) <= 15) beaconDist += speed * 0.0005f
        if (beaconDist >= beaconLeg) {
            beaconIndex++
            beaconDist = 0f
            Sfx.play("gem")
            if (beaconIndex >= beaconHeadings.size) {
                completeMission(2)
            } else {
                say(L.tr(
                    "बीकन $beaconIndex पार. अगला बीकन ${beaconHeadings[beaconIndex]} डिग्री पर है.",
                    "Beacon $beaconIndex passed. Next beacon is at heading ${beaconHeadings[beaconIndex]} degrees."
                ))
            }
        }
    }

    /** रूट का हर पैर पूरा होने पर अगला पैर; आख़िरी पैर के बाद लैंडिंग शुरू. */
    private fun routeTick() {
        if (!airborne || routeIdx < 0) return
        val legs = routes[routeIdx].legs
        val leg = legs[legIndex]
        val rel = angleDiff(leg.first, heading)
        if (ticks % 2L == 0L) pingBeacon(rel)
        if (abs(rel) <= 15) legDist += speed * 0.0005f
        if (legDist >= leg.second) {
            legIndex++
            legDist = 0f
            Sfx.play("ding")
            if (legIndex >= legs.size) {
                mission = 3
                runwayHeading = legs.last().first
                runwayDist = 2f
                say(L.tr(
                    "रनवे दिख रहा है. ${runwayHeading} डिग्री पर लैंड कीजिए. बीप का स्वर सुनिए.",
                    "Runway in sight. Land on heading $runwayHeading. Listen to the beep."
                ))
            } else {
                say(L.tr(
                    "अगला पैर: ${legs[legIndex].first} डिग्री की तरफ़ मुड़िए.",
                    "Next leg: turn to heading ${legs[legIndex].first}."
                ))
            }
        }
    }

    private fun landingTick() {
        if (!airborne) return
        runwayDist = (runwayDist - speed * 0.0004f).coerceAtLeast(0f)
        val ideal = runwayDist * 300f
        val dev = altitude - ideal
        if (ticks % 2L == 0L) {
            val rate = when {
                dev > 150f -> 1.4f
                dev < -150f -> 0.7f
                else -> 1.0f
            }
            Sfx.playRate("beep", 0.5f, rate)
        }
        if (abs(angleDiff(runwayHeading, heading)) > 20 && ticks % 8L == 0L) {
            Sfx.play("swish", 0.5f)
        }
    }

    private fun completeMission(m: Int) {
        val wasRoute = m == 3 && routeIdx >= 0
        done[m] = true
        mission = 0
        Sfx.play("win")
        if (wasRoute) {
            routeIdx = -1
            say(L.tr("रूट पूरा हुआ! Gem मिल रहा है.", "Route complete! Adding your Gem."))
            rewardGem()
        } else {
            say(L.tr(
                "मिशन $m पूरा हुआ! फ़्री फ़्लाइट में जारी रख सकते हैं.",
                "Mission $m complete! You can keep flying in free flight."
            ))
        }
    }

    /** सुरक्षित रूट लैंडिंग पर सर्वर से एक Gem जोड़ता है. */
    private fun rewardGem() {
        Thread {
            val r = Net.call("POST", "/api/flight/reward", null)
            runOnUiThread {
                if (r.code == 200) {
                    say(L.tr("एक Gem मिला और आपके खाते में जुड़ गया.", "You earned one Gem and it was added to your account."))
                } else {
                    say(L.tr(
                        "Gem तभी जुड़ेगा जब आप लॉगिन हों. एक मिनट बाद फिर कोशिश कीजिए.",
                        "Gems are added only when you are logged in. Try again after one minute."
                    ))
                }
            }
        }.start()
    }

    private fun warnStall() {
        if (!stallWarned) {
            stallWarned = true
            say(L.tr("स्टॉल चेतावनी! गति बढ़ाइए या नाक नीचे कीजिए.", "Stall warning! Add speed or lower the nose."))
        }
        if (ticks % 2L == 0L) Sfx.playRate("beep", 0.8f, 1.8f)
    }

    private fun updateEngine() {
        if (!Sfx.has("eng_fast_loop")) return
        val active = throttle > 0 || speed > 2f
        if (active && engineId < 0) {
            engineId = Sfx.playLoopRate("eng_fast_loop", 0.3f, 0.8f)
        }
        if (engineId >= 0) {
            if (!active) {
                stopEngine()
            } else {
                Sfx.tune(engineId, 0.25f + throttle / 100f * 0.45f, 0.7f + speed / 160f)
            }
        }
    }

    private fun stopEngine() {
        if (engineId >= 0) Sfx.stop(engineId)
        engineId = -1
    }

    /** दो दिशाओं का अंतर, -180 से 180 के बीच. धनात्मक मतलब लक्ष्य दाईं तरफ़ है. */
    private fun angleDiff(target: Int, from: Int): Int = ((target - from) % 360 + 540) % 360 - 180

    companion object {
        private const val TICK_MS = 250L
        private const val DT = 0.25f
    }
}