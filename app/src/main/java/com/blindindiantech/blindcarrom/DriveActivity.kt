package com.blindindiantech.blindcarrom

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.random.Random

/** ऑफ़लाइन आवाज़-आधारित ड्राइविंग: इंजन की गड़गड़ाहट, बाएँ/दाएँ पहियों की सतह, सड़क की हद, पास की गाड़ियों की चेतावनी.
 *  mode: free (खुली सड़क), garage (बिगड़ी बाइक चलाकर गैराज तक), petrol (पेट्रोल पंप तक). */
class DriveActivity : AppCompatActivity() {
    private class Car(var pos: Float, var x: Float, var v: Float)

    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private lateinit var root: LinearLayout
    private var status: TextView? = null
    private val audio = DriveAudio()
    private val rnd = Random(System.nanoTime())

    private var running = false
    private var mode = "free"
    private var targetPos = -1f
    private var pos = 0f
    private var x = 0f
    private var speed = 0f           // मीटर/सेकंड
    private var steer = 0
    private var gas = false
    private var brake = false
    private var fuel = 0.0
    private val cars = ArrayList<Car>()
    private var lastPing = 0L
    private var lastEdge = 0L
    private var lastCar = 0L
    private var lastBeacon = 0L
    private var lastBeaconSay = 3000
    private var lastFuelWarn = 0L
    private var lastStep = 0L
    private var dtotal = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this); TtsRouter.init(this)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 20)
        root.setPadding(pad, pad, pad, pad)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        menu()
    }

    private fun say(s: String, flush: Boolean = true) = Ui.say(this, status ?: root, s, flush)
    private fun clear() { root.removeAllViews(); status = null }

    private fun menu() {
        running = false; audio.stop(); handler.removeCallbacksAndMessages(null)
        clear()
        Ui.text(this, root, L.tr("ऑफ़लाइन ड्राइविंग", "Offline driving"), 24f, true)
        val bad = BikeState.damagedParts(this)
        val st = live(L.tr("पेट्रोल ${"%.2f".format(BikeState.fuel(this))} लीटर, यानी ${BikeState.rangeKm(this)} किलोमीटर. ", "Fuel ${"%.2f".format(BikeState.fuel(this))} litres, ${BikeState.rangeKm(this)} km range. ") +
            (if (bad.isEmpty()) L.tr("बाइक ठीक है.", "Bike is fine.") else L.tr("बिगड़े पुर्ज़े: ", "Damaged: ") + bad.joinToString(", ") { BikeState.name(it) }))
        Ui.text(this, root, L.tr("हेडफ़ोन लगाइए. बायाँ कान सड़क का बायाँ किनारा है, दायाँ कान दायाँ किनारा.", "Wear headphones. Your left ear is the left road edge, the right ear the right edge."))
        Ui.button(this, root, L.tr("खुली सड़क पर चलाइए", "Free drive")) { start("free") }
        Ui.button(this, root, L.tr("गैराज तक चलाइए (बाइक सुधरवाने)", "Drive to the garage")) { start("garage") }
        Ui.button(this, root, L.tr("पेट्रोल पंप तक चलाइए", "Drive to the petrol pump")) { start("petrol") }
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }
        say(st.text.toString())
    }

    private fun live(s: String): TextView {
        val t = Ui.text(this, root, s, 18f)
        t.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        status = t
        return t
    }

    private fun start(m: String) {
        mode = m
        fuel = BikeState.fuel(this)
        if (fuel <= 0.0 && m != "petrol") { say(L.tr("टंकी ख़ाली है. बाइक धक्का देकर पंप तक ले जानी पड़ेगी.", "The tank is empty. You must push the bike to the pump.")); }
        pos = 0f; x = 0f; speed = 0f; steer = 0; gas = false; brake = false; dtotal = 0f
        targetPos = when (m) { "garage" -> 1000f; "petrol" -> 800f; else -> -1f }
        cars.clear()
        for (i in 0 until 6) cars.add(Car(120f + i * 140f + rnd.nextInt(60), (rnd.nextInt(5) - 2) * 0.45f, 7f + rnd.nextFloat() * 6f))
        clear()
        Ui.text(this, root, when (m) { "garage" -> L.tr("गैराज की ओर", "To the garage"); "petrol" -> L.tr("पेट्रोल पंप की ओर", "To the petrol pump"); else -> L.tr("खुली सड़क", "Free drive") }, 22f, true)
        live(L.tr("तैयार. गैस चालू कीजिए.", "Ready. Turn the gas on."))
        Ui.button(this, root, L.tr("गैस चालू या बंद", "Gas on or off")) { gas = !gas; if (gas) brake = false; say(if (gas) L.tr("गैस चालू", "Gas on") else L.tr("गैस बंद", "Gas off")) }
        Ui.button(this, root, L.tr("ब्रेक लगाएँ या छोड़ें", "Brake on or off")) { brake = !brake; if (brake) gas = false; say(if (brake) L.tr("ब्रेक लगा", "Brake on") else L.tr("ब्रेक छूटा", "Brake released")) }
        Ui.button(this, root, L.tr("बाएँ मोड़ें", "Steer left")) { steer = (steer - 1).coerceAtLeast(-2); Synth.play("click", -0.8f, 0.7f); say(steerText(), false) }
        Ui.button(this, root, L.tr("दाएँ मोड़ें", "Steer right")) { steer = (steer + 1).coerceAtMost(2); Synth.play("click", 0.8f, 0.7f); say(steerText(), false) }
        Ui.button(this, root, L.tr("सीधा करें", "Straighten")) { steer = 0; Synth.play("click"); say(steerText(), false) }
        Ui.button(this, root, L.tr("हॉर्न", "Horn")) { Synth.play("horn", 0f, 1f) }
        Ui.button(this, root, L.tr("हालत बताइए", "Tell me the status")) { say(report()) }
        Ui.button(this, root, L.tr("रुकिए और बाहर आइए", "Stop and exit")) { save(); menu() }
        audio.start()
        running = true
        handler.postDelayed(tick, 100)
        say(L.tr("गैस चालू करके चलना शुरू कीजिए.", "Turn on the gas to start moving."))
    }

    private fun steerText(): String = when (steer) { -2 -> L.tr("तेज़ बाएँ", "Hard left"); -1 -> L.tr("हल्का बाएँ", "Slight left"); 0 -> L.tr("सीधा", "Straight"); 1 -> L.tr("हल्का दाएँ", "Slight right"); else -> L.tr("तेज़ दाएँ", "Hard right") }
    private fun laneText(): String = when { x < -0.85f -> L.tr("बाएँ किनारे पर", "at the left edge"); x > 0.85f -> L.tr("दाएँ किनारे पर", "at the right edge"); x < -0.3f -> L.tr("सड़क के बाएँ", "left side"); x > 0.3f -> L.tr("सड़क के दाएँ", "right side"); else -> L.tr("बीच में", "centred") }
    private fun report(): String {
        val kmh = (speed * 3.6f).toInt()
        val t = if (targetPos > 0) L.tr(" मंज़िल ${(targetPos - pos).toInt().coerceAtLeast(0)} मीटर आगे, दाईं ओर.", " Destination ${(targetPos - pos).toInt().coerceAtLeast(0)} metres ahead on the right.") else ""
        return L.tr("गति $kmh किलोमीटर प्रति घंटा, ${laneText()}. पेट्रोल ${"%.2f".format(fuel)} लीटर.$t", "Speed $kmh km/h, ${laneText()}. Fuel ${"%.2f".format(fuel)} litres.$t")
    }

    private fun surf(xp: Float): Int { val a = abs(xp); return when { a <= 0.85f -> 0; a <= 1.0f -> 3; a <= 1.3f -> 1; else -> 2 } }

    private val tick = object : Runnable {
        override fun run() {
            if (!running || destroyed) return
            step(0.1f)
            handler.postDelayed(this, 100)
        }
    }

    private fun step(dt: Float) {
        val now = System.currentTimeMillis()
        val maxMs = BikeState.maxKmh(this) / 3.6f
        val canGo = fuel > 0.0
        if (gas && canGo) speed += 6f * dt
        if (brake) speed -= 14f * dt
        if (!gas || !canGo) speed -= 1.2f * dt
        if (abs(x) > 1.0f) speed -= (if (abs(x) > 1.3f) 8f else 3f) * dt
        speed = speed.coerceIn(0f, maxMs)
        val tyreWear = 1f + BikeState.dmg(this, "tyres") / 100f
        x += steer * 0.05f * (speed / 8f).coerceAtMost(1f) * tyreWear
        pos += speed * dt
        dtotal += speed * dt
        if (speed > 0f && canGo) {
            fuel -= (speed * dt / 1000.0) / BikeState.KM_PER_L
            if (fuel < 0.0) { fuel = 0.0; Synth.play("empty"); say(L.tr("पेट्रोल ख़त्म! इंजन बंद हो गया.", "Out of fuel! The engine stalled.")); gas = false }
        }
        if (fuel in 0.001..0.2 && now - lastFuelWarn > 20000) { lastFuelWarn = now; say(L.tr("पेट्रोल कम है.", "Fuel is low."), false) }
        // सड़क की हद
        if (abs(x) > 1.6f) { crash(L.tr("सड़क से उतरकर गड्ढे में गिरे!", "You left the road and fell into the ditch!")); return }
        val sl = surf(x - 0.12f); val sr = surf(x + 0.12f)
        audio.surfL = sl; audio.surfR = sr
        audio.speed = (speed / 30f).coerceIn(0f, 1f)
        audio.load = if (gas && canGo) 1f else 0f
        audio.rpm = if (canGo) (0.12f + 0.85f * speed / maxMs.coerceAtLeast(1f)).coerceIn(0f, 1f) else 0f
        if (abs(x) > 0.85f && now - lastEdge > 1500) {
            lastEdge = now
            val side = if (x < 0) L.tr("बायाँ", "left") else L.tr("दायाँ", "right")
            say(if (abs(x) > 1.3f) L.tr("$side घास और मिट्टी! वापस सड़क पर आइए.", "$side grass and dirt! Get back on the road.") else L.tr("$side किनारा, रंबल पट्टी.", "$side road edge, rumble strip."), false)
        }
        // दूसरी गाड़ियाँ और नज़दीकी चेतावनी
        var nearest: Car? = null
        for (c in cars) {
            c.pos += c.v * dt
            if (c.pos < pos - 80f) { c.pos = pos + 250f + rnd.nextInt(200); c.x = (rnd.nextInt(5) - 2) * 0.45f; c.v = 7f + rnd.nextFloat() * 6f }
            val d = c.pos - pos
            if (d > 0 && abs(c.x - x) < 0.9f && (nearest == null || d < nearest.pos - pos)) nearest = c
            if (d in -2f..3f && abs(c.x - x) < 0.35f) { crash(L.tr("सामने की गाड़ी से टक्कर!", "You hit the car ahead!")); return }
        }
        if (nearest != null) {
            val d = nearest.pos - pos
            if (d < 60f) {
                val interval = (150 + d * 18).toLong()
                if (now - lastPing > interval) { lastPing = now; Synth.play("ping", (nearest.x - x).coerceIn(-1f, 1f), (1f - d / 70f).coerceIn(0.2f, 1f), 1f + (60f - d) / 100f) }
                if (d < 40f && now - lastCar > 2500) { lastCar = now
                    val dx = nearest.x - x
                    val side = if (dx < -0.15f) L.tr("बाएँ", "to the left") else if (dx > 0.15f) L.tr("दाएँ", "to the right") else L.tr("ठीक सामने", "dead ahead")
                    say(L.tr("गाड़ी $side, ${d.toInt()} मीटर. धीमे हों!", "Car $side, ${d.toInt()} metres. Slow down!"), false) }
            }
        }
        // मंज़िल (गैराज/पंप) दाईं तरफ़ सड़क के किनारे
        if (targetPos > 0) {
            val d = targetPos - pos
            if (d in 0f..300f && now - lastBeacon > 1200) { lastBeacon = now; Synth.play(if (mode == "garage") "hammer" else "fuel", 0.9f, (1f - d / 320f).coerceIn(0.25f, 1f)) }
            val marks = intArrayOf(300, 200, 100, 50)
            for (m in marks) if (d <= m && lastBeaconSay > m) { lastBeaconSay = m
                say(L.tr("${if (mode == "garage") "गैराज" else "पेट्रोल पंप"} $m मीटर आगे, दाईं तरफ़. धीमे हों.", "${if (mode == "garage") "Garage" else "Petrol pump"} $m metres ahead on the right. Slow down.")) }
            if (abs(d) < 30f && speed < 3f) { arrive(); return }
            if (d < -40f) { say(L.tr("आप आगे निकल गए! सड़क पर वापस पीछे भेजा जा रहा है.", "You drove past it! Sending you back down the road.")); pos = (targetPos - 300f); speed = 0f; lastBeaconSay = 3000; gas = false }
        }
        if (now - lastStep > 60000) { lastStep = now }
    }

    private fun crash(msg: String) {
        Synth.play("crash", 0f, 1f)
        speed = 0f; x = 0f; steer = 0; gas = false; brake = false
        val parts = ArrayList<String>()
        for (p in BikeState.PARTS.shuffled(rnd).take(2 + rnd.nextInt(2))) {
            BikeState.setDmg(this, p, BikeState.dmg(this, p) + 20 + rnd.nextInt(30)); parts.add(BikeState.name(p))
        }
        save()
        say("$msg " + L.tr("बिगड़े पुर्ज़े: ", "Damaged: ") + parts.joinToString(", ") + L.tr(". आपको सड़क के बीच में रखा गया. गैराज तक चलाकर जाइए.", ". You were put back mid-road. Drive to the garage."))
    }

    private fun save() { BikeState.setFuel(this, fuel) }

    private fun arrive() {
        running = false; audio.stop(); save()
        handler.removeCallbacksAndMessages(null)
        val m = mode
        say(if (m == "garage") L.tr("गैराज पहुँच गए.", "You reached the garage.") else L.tr("पेट्रोल पंप पहुँच गए.", "You reached the petrol pump."))
        Synth.play("ding")
        handler.postDelayed({ if (!destroyed) { startActivity(Intent(this, GarageActivity::class.java).putExtra("mode", if (m == "garage") "garage" else "petrol")); menu() } }, 1800)
    }

    override fun onPause() { if (running) save(); audio.stop(); super.onPause() }
    override fun onResume() { super.onResume(); if (running && !audio.on) audio.start() }
    override fun onDestroy() { destroyed = true; running = false; audio.stop(); handler.removeCallbacksAndMessages(null); super.onDestroy() }
}
