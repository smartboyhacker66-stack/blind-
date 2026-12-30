package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.random.Random

/**
 * लक्ज़री बस: मुंबई से दिल्ली. यात्री लेना, उतारना, रुकावटों से बचना और सुरक्षित पहुँचना.
 * सब कुछ आवाज़ और स्क्रीन पर. कोई मुफ़्त सलाह नहीं: फ़ैसले आपके.
 * V1: एक रूट, चार तरह की रुकावटें, यात्रियों का मूड और किराया, डीज़ल.
 */
class BusActivity : AppCompatActivity() {

    private class Stop(val hi: String, val en: String, val km: Float)
    private class Route(val hi: String, val en: String, val stops: List<Stop>)
    private class Passenger(val name: String, var mood: Int, val fromStop: Int, var toStop: Int, val fare: Int)
    private class Obstacle(val km: Float, val lane: Int, val kind: String)

    // km between stops are game figures; only the Bangalore total (about 990 km, savaari.com) is sourced
    private val baseRoutes = listOf(
        Route("मुंबई से दिल्ली", "Mumbai to Delhi", listOf(
            Stop("मुंबई", "Mumbai", 0f), Stop("पुणे", "Pune", 150f), Stop("नासिक", "Nashik", 360f),
            Stop("इंदौर", "Indore", 860f), Stop("जयपुर", "Jaipur", 1440f), Stop("दिल्ली", "Delhi", 1720f))),
        Route("मुंबई से जींद", "Mumbai to Jind", listOf(
            Stop("मुंबई", "Mumbai", 0f), Stop("सूरत", "Surat", 280f), Stop("वडोदरा", "Vadodara", 420f),
            Stop("उदयपुर", "Udaipur", 770f), Stop("जयपुर", "Jaipur", 1170f), Stop("रोहतक", "Rohtak", 1450f), Stop("जींद", "Jind", 1520f))),
        Route("मुंबई से बेंगलुरु", "Mumbai to Bangalore", listOf(
            Stop("मुंबई", "Mumbai", 0f), Stop("पुणे", "Pune", 150f), Stop("कोल्हापुर", "Kolhapur", 385f),
            Stop("बेलगाम", "Belgaum", 495f), Stop("धारवाड़", "Dharwad", 575f), Stop("दावणगेरे", "Davanagere", 720f),
            Stop("चित्रदुर्ग", "Chitradurga", 785f), Stop("तुमकूर", "Tumakuru", 920f), Stop("बेंगलुरु", "Bangalore", 990f)))
    )
    // वापसी के रूट: हर रूट का उल्टा (स्टॉप उल्टे क्रम में, दूरी सही उल्टी)
    private val routes: List<Route> = baseRoutes + baseRoutes.map { r ->
        val total = r.stops.last().km
        Route(
            r.stops.last().hi + " से " + r.stops.first().hi,
            r.stops.last().en + " to " + r.stops.first().en,
            r.stops.reversed().map { Stop(it.hi, it.en, total - it.km) }
        )
    }
    private var routeIdx = 0
    private var reversing = 0
    private var pendingOutside = 0     // दरवाज़ा बंद होने पर बाहर छूटे यात्री (फ़ोन करते हैं)
    private var quietMode = false      // "हंगामा कम": यात्रियों की बातचीत बंद
    private var fogTicks = 0           // कोहरे के बचे ticks
    private var arrivalAsked = false   // कोई यात्री "कब आएगा?" पूछ रहा है और जवाब बाकी है
    private var arrivalAskTick = 0L
    private var nightDrive = false     // रात का सफ़र
    private var fuelUsed = 0f          // कुल खर्च हुआ डीज़ल (माइलेज के लिए)
    private fun roughRoad() = (km / 60f).toInt() % 2 == 0   // सड़क की सतह: कभी खुरदरी, कभी चिकनी
    private var stops = routes[0].stops

    private fun chooseRoute() {
        if (started && !finished) { say(L.tr("रूट सफ़र ख़त्म होने के बाद बदलें.", "Change the route after the trip.")); return }
        routeIdx = (routeIdx + 1) % routes.size
        val r = routes[routeIdx]
        stops = r.stops
        val km = stops.last().km.toInt()
        val hours = km / 55
        val via = stops.drop(1).joinToString(", ") { L.tr(it.hi, it.en) }
        say(L.tr("रूट: ${r.hi}. $km किलोमीटर, सड़क से लगभग $hours घंटे. स्टॉप: $via.", "Route: ${r.en}. $km kilometres, about $hours hours by road. Stops: $via."))
    }    private val names = listOf("रमेश", "सुनीता", "अहमद", "गुरप्रीत", "प्रिया", "जॉन", "फ़ातिमा", "मोहन", "रीता", "इमरान")
    private val namesEn = listOf("Ramesh", "Sunita", "Ahmed", "Gurpreet", "Priya", "John", "Fatima", "Mohan", "Rita", "Imran")

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var ticks = 0L

    // बस की हालत
    private var throttle = 0          // 0 से 100
    private var speed = 0f            // किलोमीटर प्रति घंटा
    private var lane = 1              // 0 बाएँ, 1 बीच, 2 दाएँ
    private var km = 0f               // कुल दूरी
    private var fuel = 160f           // लीटर
    private var hardBrakeThisTick = false
    private var nextStop = 1          // अगला स्टॉप (index)
    private var started = false
    private var finished = false
    private var score = 0
    private var busLoop = 0
    private var atStop = -1
    private var doorOpen = false
    private var boardingTicks = 0
    private var doorWait = 0
    private var bangs = 0
    private var leaveWarned = false
    private var quickStreak = 0
    private var accidents = 0
    private var startTick = 0L
    private var moodSum = 0
    private var moodCount = 0
    private var rainTicks = 0
    private var nextRainTick = 0L
    private var nextChatTick = 0L
    private var nextTrafficTick = 0L
    private var stopCue = 0             // अगली दूरी-सूचना (CUES_KM का index)
    private var stopShortTold = false
    private var policeCue = 0
    private var policeShortTold = false
    private var policeWarnKm = -1f
    private var policeHoldTicks = 0
    private var lastBeepTick = 0L
    private var seats = 20
    private var engineOn = true        // इंजन कभी भी चालू/बंद हो सकता है
    private var engineWarmTicks = 0    // इंजन चालू होने में लगने वाले ticks (लगभग 3 सेकंड)
    private var depot = false          // बस डिपो में है, रवाना होने तक नहीं चलती
    private var departTick = 0L        // रवाना होने का तय समय (ticks)

    private val passengers = ArrayList<Passenger>()
    private val obstacles = ArrayList<Obstacle>()
    private var nextObstacleKm = 0f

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

        Ui.text(this, root, L.tr("लक्ज़री बस", "Luxury bus"), 24f, true)
        status = Ui.text(this, root, L.tr("सफ़र शुरू करने के लिए नीचे का बटन दबाइए.", "Press the button below to start the trip."), 18f)

        Ui.button(this, root, L.tr("रूट बदलें", "Change route")) { chooseRoute() }
        Ui.button(this, root, L.tr("सफ़र शुरू करें", "Start the trip")) { startTrip() }
        Ui.holdButton(this, root, L.tr("गैस बढ़ाएँ", "Accelerate")) {
            if (started && !finished && atStop >= 0 && !doorOpen) say(L.tr("पहले दरवाज़ा खोलिए.", "Open the door first."))
            else if (started && !finished && boardingTicks > 0) say(L.tr("रुकिए, यात्री चढ़ रहे हैं.", "Wait, passengers are boarding."))
            else if (started && !finished && depot) say(L.tr("पहले बस रवाना कीजिए.", "Depart the bus first."))
            else if (started && !finished && !engineOn) say(L.tr("इंजन बंद है. पहले इंजन चालू कीजिए.", "Engine is off. Start the engine first."))
            else if (started && !finished && engineWarmTicks > 0) say(L.tr("इंजन चालू हो रहा है.", "Engine is starting."))
            else if (started && !finished) { braking = false; throttle = (throttle + 20).coerceAtMost(100) }
            else say(L.tr("पहले सफ़र शुरू करें दबाइए.", "Press Start the trip first."))
        }
        Ui.holdButton(this, root, L.tr("ब्रेक लगाएँ", "Brake")) {
            if (started && !finished) {
                braking = true; throttle = 0; hardBrakeThisTick = speed > 60f; Sfx.play("bus_brake", 0.5f)
            }
        }
        Ui.holdButton(this, root, L.tr("बाईं लेन", "Left lane"), null, 400L) {
            if (started && !finished) { lane = (lane - 1).coerceAtLeast(0); pressTurn(-1); sayLane() }
        }
        Ui.holdButton(this, root, L.tr("दाईं लेन", "Right lane"), null, 400L) {
            if (started && !finished) { lane = (lane + 1).coerceAtMost(2); pressTurn(1); sayLane() }
        }
        Ui.button(this, root, L.tr("यात्री: कब आएगा? — दस मिनट में", "Passenger: when? — Ten minutes")) { answerArrival(0) }
        Ui.button(this, root, L.tr("कब आएगा? — रुको, खाना खाकर", "When? — Wait, after food")) { answerArrival(1) }
        Ui.button(this, root, L.tr("कब आएगा? — अगला stop आ रहा है", "When? — Next stop is coming")) { answerArrival(2) }
        Ui.button(this, root, L.tr("कब आएगा? — मुझे नहीं पता", "When? — I don't know")) { answerArrival(3) }
        Ui.button(this, root, L.tr("हंगामा कम / ज़्यादा", "Less or more chatter")) {
            quietMode = !quietMode
            say(L.tr(if (quietMode) "हंगामा कम किया." else "यात्रियों की बातचीत चालू.", if (quietMode) "Chatter lowered." else "Passenger chatter on."))
        }
        Ui.button(this, root, L.tr("पेट्रोल भरवाएँ", "Refuel diesel")) { refuel() }
        Ui.button(this, root, L.tr("ढाबे पर खाना", "Eat at dhaba")) { dhabaStop() }
        Ui.holdButton(this, root, L.tr("रिवर्स", "Reverse"), null, 300L) { doReverse() }
        Ui.button(this, root, L.tr("रवाना करें", "Depart")) { departBus() }.apply { textSize = 26f; minHeight = 220 }
        Ui.button(this, root, L.tr("इंजन चालू / बंद", "Engine on / off")) { toggleEngine() }
        Ui.button(this, root, L.tr("दरवाज़ा खोलें", "Open door")) { openDoor() }.apply { textSize = 26f; minHeight = 220 }
        Ui.button(this, root, L.tr("दरवाज़ा बंद करें", "Close door")) { closeDoor() }.apply { textSize = 26f; minHeight = 220 }
        Ui.button(this, root, L.tr("हॉर्न बजाएँ", "Honk")) { Sfx.play("bus_horn", 1f) }
        Ui.button(this, root, L.tr("स्थिति सुनें", "Read the status")) { readStatus() }
        Ui.button(this, root, L.tr("आख़िरी घोषणा दोहराएँ", "Repeat last announcement")) { say(lastAnnounce.ifEmpty { L.tr("अभी कोई घोषणा नहीं.", "No announcement yet.") }) }
        Ui.button(this, root, L.tr("यात्रियों की सूची", "Passenger list")) { readPassengers() }
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }
    }

    override fun onResume() {
        super.onResume()
        if (started && !finished && engineOn && busLoop == 0) busLoop = Sfx.playLoopRate("bus_engine_loop", 0f, 0.8f)
        if (!running) {
            running = true
            handler.post(loop)
        }
    }

    override fun onPause() {
        super.onPause()
        running = false
        handler.removeCallbacks(loop)
        if (busLoop != 0) { Sfx.stop(busLoop); busLoop = 0 }
    }

    private var turnDir = 0
    private var turnDeadlineTicks = 0
    private var nextTurnKm = 200f
    private var stopCountdownFor = -1
    private var stopCountdownTicks = 0

    private fun pressTurn(dir: Int) {
        if (turnDir != 0 && turnDir == dir) {
            turnDir = 0
            turnDeadlineTicks = 0
            score += 30
            Sfx.play("ui_apply", 0.6f)
            say(L.tr("मोड़ सही लिया.", "Turn taken."))
        } else if (turnDir != 0) {
            say(L.tr(
                if (turnDir == 1) "गलत लेन. दाईं लेन दबाइए." else "गलत लेन. बाईं लेन दबाइए.",
                if (turnDir == 1) "Wrong lane. Press the right lane." else "Wrong lane. Press the left lane."
            ))
        }
    }

    private var lastAnnounce = ""

    /** Train game style: chime first, then the announcement voice. */
    private fun pa(text: String, idx: Int) {
        Sfx.play("bus_stop_chime", 0.8f)
        handler.postDelayed({
            if (running && !finished && nextStop == idx && stopCountdownFor != idx) {
                lastAnnounce = text; status.text = text
                TtsRouter.speak("announce", text, true)
            }
        }, 1500)
    }

    private fun say(s: String, flush: Boolean = true) {
        status.text = s
        if (flush && s.length > 3) lastAnnounce = s
        TtsRouter.speak("game", s, flush)
    }

    private var braking = false
    private var obsWarnKm = -1f

    private fun laneName(l: Int) = when (l) {
        0 -> L.tr("बाईं लेन", "left lane")
        1 -> L.tr("बीच की लेन", "middle lane")
        else -> L.tr("दाईं लेन", "right lane")
    }

    private fun sayLane() {
        if (turnDir == 0 && stopCountdownFor < 0) say(laneName(lane), false)
    }

    private fun warnObstacles() {
        if (turnDir != 0 || stopCountdownFor >= 0) return
        val ob = obstacles.firstOrNull { !isHalt(it.kind) && it.km > km && it.km - km <= 40f && it.km > obsWarnKm } ?: return
        obsWarnKm = ob.km
        val what = when (ob.kind) {
            "pothole" -> L.tr("गड्ढा", "Pothole")
            "breaker" -> L.tr("स्पीड ब्रेकर", "Speed breaker")
            else -> L.tr("गाय", "Cow")
        }
        val where = laneName(ob.lane)
        say(L.tr("आगे $where में $what. लेन बदलें या ब्रेक लगाएँ.", "$what ahead in the $where. Change lane or brake."), false)
    }

    /** पेट्रोल पंप पर: पैसे लगते हैं और समय भी (लगभग 2 सेकंड). */
    private fun refuel() {
        if (!started || finished || depot || atStop < 0 || doorOpen) { say(L.tr("पेट्रोल के लिए स्टॉप पर रुकिए.", "Stop at a stop to refuel.")); return }
        if (fuel >= 160f) { say(L.tr("टंकी पहले से भरी है.", "The tank is already full.")); return }
        val cost = ((160f - fuel) * 1.2f).toInt()
        fuel = 160f
        score -= cost; policeHoldTicks = 8
        Sfx.play("bus_coin", 0.8f)
        say(L.tr("डीज़ल भरा. $cost रुपये लगे. 2 सेकंड रुकिए.", "Diesel filled. $cost rupees spent. Wait 2 seconds."))
    }

    /** ढाबे पर: ड्राइवर और यात्री खाना खाते हैं, मूड सुधरता है, पैसे और समय लगते हैं. */
    private fun dhabaStop() {
        if (!started || finished || depot || atStop < 0 || doorOpen) { say(L.tr("ढाबे के लिए स्टॉप पर रुकिए.", "Stop at a stop to eat at the dhaba.")); return }
        score -= 80; policeHoldTicks = 12
        passengers.forEach { it.mood = (it.mood + 10).coerceAtMost(100) }
        Sfx.play("bus_coin", 0.6f)
        val rate = Random.nextInt(1, 6); score += rate * 10
        say(L.tr("ढाबे का खाना: $rate/5. 80 रुपये लगे. 3 सेकंड रुकिए.", "Dhaba food rating: $rate out of 5. 80 rupees spent. Wait 3 seconds."))
    }

    /** "कब आएगा" का जवाब: यात्रियों का मूड बदलता है. */
    private fun answerArrival(i: Int) {
        if (passengers.isEmpty()) { say(L.tr("अभी कोई यात्री नहीं पूछ रहा.", "No passenger is asking right now.")); return }
        arrivalAsked = false
        val delta = when (i) { 0 -> 5; 1 -> -5; 2 -> 10; else -> -15 }
        passengers.forEach { it.mood = (it.mood + delta).coerceIn(0, 100) }
        val text = when (i) {
            0 -> L.tr("दस मिनट में पहुँचेंगे.", "We will arrive in ten minutes.")
            1 -> L.tr("रुको, खाना खाकर चलेंगे.", "Wait, we will go after food.")
            2 -> L.tr("अगला स्टॉप आ रहा है.", "The next stop is coming.")
            else -> L.tr("मुझे नहीं पता.", "I don't know.")
        }
        say(L.tr("ड्राइवर: ", "Driver: ") + text)
    }

    /** डिपो हेड ऑफ़िस में शिकायत: स्कोर घटता है. */
    private fun headOfficeComplaint(reason: String) {
        score -= 100
        Sfx.play("bus_passenger_complaint", 1f)
        say(L.tr("डिपो हेड ऑफ़िस में शिकायत गई: $reason. 100 रुपये कटे.", "Complaint sent to head office: $reason. 100 rupees deducted."))
    }

    /** रिवर्स: सिर्फ़ रुकी हुई बस में, दरवाज़ा बंद होने पर. */
    private fun doReverse() {
        if (!started || finished || depot) return
        if (speed > 0f || !engineOn || doorOpen || boardingTicks > 0) {
            say(L.tr("रिवर्स के लिए बस रोकिए, इंजन चालू रखिए और दरवाज़ा बंद कीजिए.", "To reverse, stop the bus, keep the engine on and close the door."))
            return
        }
        reversing = 4
        say(L.tr("रिवर्स.", "Reversing."), false)
    }

    /** रवाना: समय से पहले दबाने पर डिपो इंस्पेक्टर रोकता है और जुर्माना लगता है. */
    private fun departBus() {
        if (!started || finished || !depot) { say(L.tr("बस पहले से सड़क पर है.", "The bus is already on the road.")); return }
        if (!engineOn) { say(L.tr("पहले इंजन चालू कीजिए.", "Start the engine first.")); return }
        if (ticks < departTick) {
            score -= 100; Sfx.play("bus_police_whistle", 0.8f); buzz()
            say(L.tr("रुको! अभी departure का समय नहीं हुआ. डिपो इंस्पेक्टर ने रोका. 100 रुपये जुर्माना.", "Wait! It is not departure time yet. The depot inspector stopped you. 100 rupees fine."))
            return
        }
        depot = false
        Sfx.play("bus_brake_signal", 0.5f)
        say(L.tr("बस रवाना. गैस बढ़ाइए.", "Bus departing. Press accelerate."))
    }

    /** इंजन बटन: बंद करने पर बस धीरे रुकती है; चालू करने में लगभग 3 सेकंड लगते हैं. */
    private fun toggleEngine() {
        if (!started || finished) { say(L.tr("पहले सफ़र शुरू करें.", "Start the trip first.")); return }
        if (engineOn) {
            engineOn = false; engineWarmTicks = 0; throttle = 0
            if (speed > 5f) braking = true
            if (busLoop != 0) { Sfx.stop(busLoop); busLoop = 0 }
            say(L.tr("इंजन बंद.", "Engine off."))
        } else if (engineWarmTicks == 0) {
            engineWarmTicks = 12
            Sfx.play("bus_engine_start", 1f)
            say(L.tr("इंजन चालू हो रहा है, 3 सेकंड.", "Engine starting, 3 seconds."), false)
        }
    }

    private fun startTrip() {
        if (started && !finished) { say(L.tr("सफ़र पहले से चल रहा है.", "The trip is already running.")); return }
        if (busLoop != 0) { Sfx.stop(busLoop); busLoop = 0 }
        stopCue = 0; stopShortTold = true; policeCue = 0; policeShortTold = false; policeWarnKm = -1f; policeHoldTicks = 0
        stopCountdownFor = -1; stopCountdownTicks = 0; hardBrakeThisTick = false
        started = true; engineOn = true; engineWarmTicks = 0; fuelUsed = 0f; nightDrive = false
        Sfx.play("bus_engine_start", 1f); busLoop = Sfx.playLoopRate("bus_engine_loop", 0f, 0.8f)
        finished = false
        km = 0f
        fuel = 160f
        speed = 0f
        throttle = 0
        lane = 1
        nextStop = 1
        score = 0
        seats = 20
        passengers.clear()
        obstacles.clear()
        nextObstacleKm = 120f
        nextTurnKm = 200f
        turnDir = 0
        braking = false; obsWarnKm = -1f
        atStop = -1; doorOpen = false; boardingTicks = 0; accidents = 0; moodSum = 0; moodCount = 0; quickStreak = 0; startTick = ticks
        rainTicks = 0; nextRainTick = ticks + 400; nextChatTick = ticks + 120; nextTrafficTick = ticks + 30
        boardPassengers(0)
        depot = true; departTick = ticks + 60   // लगभग 15 सेकंड बाद रवाना का समय
        val r = routes[routeIdx]
        say(L.tr(
            "डिपो में ${r.hi} बस तैयार है. यात्री चढ़ रहे हैं. इंजन कभी भी चालू कर सकते हैं. समय आने पर रवाना करें दबाइए.",
            "At the depot, ${r.en} bus is ready. Passengers are boarding. You can start the engine any time. Press depart when it is time."
        ))
    }

    /** स्टॉप पर नए यात्री चढ़ते हैं. मंज़िल हमेशा आगे वाला स्टॉप होती है. */
    private fun boardPassengers(stopIdx: Int): Int {
        val room = seats - passengers.size
        if (room <= 0 || stopIdx >= stops.size - 1) return 0
        val count = Random.nextInt(0, minOf(4, room) + 1)
        repeat(count) {
            val to = Random.nextInt(stopIdx + 1, stops.size)
            val fare = 80 + 40 * (to - stopIdx)
            val n = Random.nextInt(names.size)
            passengers.add(Passenger(L.tr(names[n], namesEn[n]), 70 + Random.nextInt(0, 30), stopIdx, to, fare))
        }
        return count
    }

    private fun tick() {
        ticks++
        if (!started || finished) { if (busLoop != 0) { Sfx.stop(busLoop); busLoop = 0 }; return }
        if (engineWarmTicks > 0) {
            engineWarmTicks--
            if (engineWarmTicks == 0) {
                engineOn = true
                busLoop = Sfx.playLoopRate("bus_engine_loop", 0f, 0.8f)
                say(L.tr("इंजन चालू. गैस बढ़ा सकते हैं.", "Engine on. You can accelerate."), false)
            }
        }
        if (!engineOn && throttle != 0) throttle = 0
        if (depot) {
            speed = 0f; throttle = 0
            if (ticks % 24L == 0L) say(L.tr("डिपो में. बस में ${passengers.size} यात्री. समय आने पर रवाना करें दबाइए.", "At depot. ${passengers.size} passengers on board. Press depart when it is time."), false)
            return
        }

        // यात्रियों का झगड़ा: कभी-कभी दो यात्री आपस में भिड़ते हैं (कार्टून जैसी आवाज़, कोई हिंसा का दृश्य नहीं)
        if (!quietMode && passengers.size >= 2 && ticks % 200L == 0L && Random.nextInt(0, 6) == 0) {
            passengers.forEach { it.mood = (it.mood - 4).coerceAtLeast(0) }
            Sfx.play("bus_box_drop", 0.6f)
            val a = passengers.random().name; val b = passengers.random().name
            Sfx.play("accident_crash", 0.3f)
            say(L.tr("$a और $b भिड़ गए! थप्पड़, फिर गिरने की आवाज़. बस में हंगामा, मूड गिरा.", "$a and $b are fighting! A slap, then a fall. The bus is in an uproar, mood dropped."), false)
        }

        // इंजन खराब: चलते समय कभी-कभी, इंजन दोबारा चालू करना पड़ता है
        if (engineOn && speed > 40f && ticks % 700L == 0L && Random.nextInt(0, 10) == 0) {
            engineOn = false; engineWarmTicks = 0; throttle = 0; braking = true; score -= 40
            if (busLoop != 0) { Sfx.stop(busLoop); busLoop = 0 }
            passengers.forEach { it.mood = (it.mood - 8).coerceAtLeast(0) }
            Sfx.play("accident_crash", 0.5f)
            say(L.tr("इंजन खराब हो गया! बस धीमी हो रही है. इंजन चालू कीजिए दबाकर.", "The engine has failed! The bus is slowing. Press engine on."), false)
        }
        // टिकट चेकर: कभी-कभी चढ़ता है, नाराज़ यात्री हों तो जुर्माना
        if (speed > 10f && ticks % 900L == 0L && passengers.isNotEmpty() && Random.nextInt(0, 4) == 0) {
            val angry = passengers.count { it.mood < 40 }
            score += if (angry > 0) -50 * angry else 30
            say(if (angry > 0) L.tr("टिकट चेकर: $angry यात्री नाराज़ हैं, जुर्माना.", "Ticket checker: $angry passengers are upset, fine.")
                else L.tr("टिकट चेकर: सबके टिकट सही, 30 रुपये इनाम.", "Ticket checker: all tickets fine, 30 rupees bonus."), false)
        }
        // सड़क की सतह की आवाज़: खुरदरी सड़क पर ज़्यादा, चिकनी पर कम
        if (speed > 30f && ticks % 12L == 0L) {
            val rough = roughRoad()
            Sfx.playRate("bus_rain", if (rough) 0.14f else 0.05f, if (rough) 0.8f else 1.3f)
        }
        // दिन-रात: हर कुछ देर में रात या सुबह बदलती है
        if (ticks > 0L && ticks % 1500L == 0L) {
            nightDrive = !nightDrive
            say(if (nightDrive) L.tr("रात हो गई. धीमे और सावधानी से चलाइए.", "Night has come. Drive slowly and carefully.") else L.tr("सुबह हो गई.", "Morning has come."), false)
        }
        if (nightDrive && speed > 80f && ticks % 40L == 0L) passengers.forEach { it.mood = (it.mood - 1).coerceAtLeast(0) }

        // टायर पंक्चर: चलते समय कभी-कभी, पहिया बदलने में समय और पैसा लगता है
        if (speed > 40f && ticks % 500L == 0L && Random.nextInt(0, 8) == 0) {
            speed = 0f; throttle = 0; policeHoldTicks = 24; score -= 60
            passengers.forEach { it.mood = (it.mood - 8).coerceAtLeast(0) }
            Sfx.play("accident_crash", 0.6f)
            say(L.tr("टायर पंक्चर! ड्राइवर पहिया बदल रहा है. 6 सेकंड रुकिए, 60 रुपये का खर्च.", "Tyre puncture! The driver is changing the wheel. Wait 6 seconds. 60 rupees spent."), false)
        }
        // कोहरा: कभी-कभी आता है, कोहरे में तेज़ चलने से यात्री परेशान होते हैं
        if (fogTicks > 0) {
            fogTicks--
            if (speed > 50f && fogTicks % 40 == 0) passengers.forEach { it.mood = (it.mood - 2).coerceAtLeast(0) }
            if (fogTicks == 0) say(L.tr("कोहरा छँट गया.", "The fog has cleared."), false)
        } else if (ticks % 600L == 0L && speed > 10f && Random.nextInt(0, 4) == 0) {
            fogTicks = 200
            say(L.tr("कोहरा शुरू. 50 से कम गति रखें.", "Fog ahead. Keep below 50."), false)
        }
        // "कब आएगा": जवाब न मिले तो यात्री बार-बार पूछता है और मूड गिरता है
        if (arrivalAsked && ticks - arrivalAskTick >= 240L) {
            arrivalAskTick = ticks
            passengers.forEach { it.mood = (it.mood - 5).coerceAtLeast(0) }
            say(L.tr("यात्री फिर पूछ रहा है: कब आएगा? जवाब दीजिए.", "A passenger asks again: when? Please answer."), false)
        }

        // बाहर छूटे यात्री फ़ोन करते हैं जब बस चल पड़े
        if (pendingOutside > 0 && speed >= 5f && ticks % 40L == 0L) {
            pendingOutside--
            score -= 50; Sfx.play("bus_complaint", 0.7f)
            say(L.tr("बाहर छूटे यात्री का फ़ोन: रुको, कहाँ हो? बस रिवर्स करके लाइए.", "A passenger left outside calls: Wait, where are you? Reverse and pick them up."), false)
            if (pendingOutside == 0) headOfficeComplaint(L.tr("यात्री बाहर छूटे", "passengers left outside"))
        }

        // रिवर्स: रुकी हुई बस धीरे पीछे जाती है, बीप के साथ
        if (reversing > 0) {
            reversing--
            km = (km - 0.4f).coerceAtLeast(0f)
            if (ticks % 2L == 0L) Sfx.play("turn_warning_tone", 0.3f)
            if (reversing == 0) {
                say(L.tr("रिवर्स रोका.", "Reverse stopped."), false)
                if (pendingOutside > 0) { pendingOutside = 0; say(L.tr("बाहर के यात्री बस में आ गए.", "The passengers outside got back on."), false) }
            }
            return
        }

        // गति: गैस से बढ़ती है, बिना दबाए धीरे-धीरे कम होती है
        val target = throttle * 1.2f
        speed += ((target - speed) * 0.08f).coerceIn(-12f, 6f)
        speed = speed.coerceIn(0f, 120f)
        if (braking) {
            throttle = 0
            speed = (speed - 8f).coerceAtLeast(0f)
            if (speed < 5f) { speed = 0f; braking = false; say(L.tr("बस रुक गई.", "The bus has stopped."), false) }
        }
        val sf = (speed / 120f).coerceIn(0f, 1f)
        if (busLoop != 0) Sfx.tune(busLoop, 0.12f + 0.6f * sf, 0.6f + 1.0f * sf)

        // दूरी और डीज़ल
        val stepKm = speed / 3600f * DT * SCALE
        km += stepKm
        fuel -= stepKm * 0.08f; fuelUsed += stepKm * 0.08f
        if (fuel <= 0f) {
            fuel = 0f
            speed = 0f
            throttle = 0
            say(L.tr("डीज़ल ख़त्म! बस रुक गई और सफ़र ख़त्म हुआ. दोबारा खेलने के लिए सफ़र शुरू करें दबाइए.", "Out of diesel! The bus has stopped and the trip is over. Press Start the trip to play again."))
            finished = true
            return
        }

        // बहुत तेज़ ब्रेक: यात्रियों का मूड गिरता है
        if (hardBrakeThisTick && speed > 0f) {
            passengers.forEach { it.mood = (it.mood - 2).coerceAtLeast(0) }
        }
        hardBrakeThisTick = false

        // रुकावटें: जब बस उनके पास पहुँचे
        if (policeHoldTicks > 0) {
            policeHoldTicks--; speed = 0f; throttle = 0; stopShortTold = true
            if (policeHoldTicks == 0) say(L.tr("अब आगे बढ़ सकते हैं. गैस बढ़ाएँ.", "You can move now. Press accelerate."), false)
        }
        checkPolice()
        warnObstacles()
        checkObstacles()
        spawnObstacles()
        checkStop()
        doorTick()
        ambience()
        if (finished) return

        // यात्रियों का मूड धीरे-धीरे बदलता है
        // मोड़: दाएँ के लिए 6 सेकंड, बाएँ के लिए 7 सेकंड में सही लेन दबाएँ
        if (ticks % 48L == 0L && Random.nextInt(0, 3) == 0) {
            val pick = listOf("traffic_car_approach", "traffic_car_pass", "traffic_horn_short", "traffic_horn_double", "traffic_signal_beep")[Random.nextInt(5)]
            Sfx.play(pick, 0.5f)
        }
        if (turnDir == 0 && atStop < 0 && km >= nextTurnKm && nextTurnKm < stops.last().km - 80f && stopCountdownFor < 0 &&
            (nextStop >= stops.size || stops[nextStop].km - km > 60f) &&
            obstacles.none { isHalt(it.kind) && it.km - km < 80f }) {
            turnDir = if (Random.nextBoolean()) 1 else -1
            turnDeadlineTicks = if (turnDir == 1) 40 else 44
            say(if (turnDir == 1) L.tr("दाएँ मोड़ आ रहा है. 10 सेकंड में दाईं लेन दबाएँ.", "Right turn ahead. Press the right lane within 10 seconds.")
                else L.tr("बाएँ मोड़ आ रहा है. 11 सेकंड में बाईं लेन दबाएँ.", "Left turn ahead. Press the left lane within 11 seconds."))
            Sfx.play("turn_warning_tone", 0.8f); Sfx.play("traffic_indicator", 0.6f)
            nextTurnKm += 220f + Random.nextInt(0, 120)
        }
        if (turnDir != 0) {
            turnDeadlineTicks--
            if (turnDeadlineTicks <= 0) {
                turnDir = 0
                Sfx.play("accident_crash", 1f)
                speed = 0f; throttle = 0; policeHoldTicks = 16; accidents++
                passengers.forEach { p -> p.mood = (p.mood - 20).coerceAtLeast(0) }
                say(L.tr("मोड़ छूट गया! दुर्घटना हुई. बस रुक गई. आगे बढ़ने के लिए गैस दबाइए.", "You missed the turn! Accident. The bus has stopped. Press the accelerator to continue."))
            }
        }
        if (ticks % 40L == 0L) passengers.forEach { it.mood = (it.mood - 1).coerceAtLeast(0) }
        // जिनका मूड ख़त्म, वे बीच में उतर जाते हैं और शिकायत करते हैं
        val angry = passengers.filter { it.mood <= 0 }
        if (angry.isNotEmpty()) {
            passengers.removeAll(angry)
            score -= 50 * angry.size; Sfx.play("bus_complaint", 0.7f)
            say(L.tr("${angry.size} यात्री नाराज़ होकर बीच में उतर गए. ${50 * angry.size} रुपये कटे.", "${angry.size} passenger(s) got angry and left. ${50 * angry.size} rupees deducted."), false)
        }
    }

    private fun isHalt(kind: String) = kind == "police" || kind == "toll"

    /** पुलिस चेकपोस्ट और टोल नाका: पहले से सूचना, पास में पूरी तरह रुकें. */
    private fun checkPolice() {
        val ob = obstacles.firstOrNull { isHalt(it.kind) } ?: return
        if (policeWarnKm != ob.km) { policeWarnKm = ob.km; policeCue = 0; policeShortTold = false }
        val toll = ob.kind == "toll"
        val name = if (toll) L.tr("टोल नाका", "Toll booth") else L.tr("पुलिस चेकपोस्ट", "Police checkpoint")
        val d = ob.km - km
        val stopped = speed < 5f
        if (stopped && d <= POLICE_ZONE_KM) {
            obstacles.remove(ob)
            speed = 0f; throttle = 0; policeHoldTicks = 12
            if (toll) { score -= 50; Sfx.play("bus_coin", 0.8f) } else { score += 20; Sfx.play("bus_police_whistle", 0.5f) }
            say(if (toll) L.tr("टोल के 50 रुपये दिए. 3 सेकंड रुकिए.", "You paid the 50 rupee toll. Wait 3 seconds.")
                else L.tr("पुलिस जाँच पूरी, 20 अंक मिले. 3 सेकंड रुकिए.", "Police check complete, 20 points. Wait 3 seconds."))
            return
        }
        if (d <= 0f) {
            obstacles.remove(ob)
            score -= 100
            Sfx.play("bus_police_whistle", 0.8f); buzz()
            say(L.tr("आप $name पर नहीं रुके. 100 रुपये जुर्माना.", "You did not stop at the $name. You were fined 100 rupees."))
            return
        }
        if (policeCue < CUES_KM.size && d <= CUES_KM[policeCue]) {
            var k = policeCue
            while (k + 1 < CUES_KM.size && d <= CUES_KM[k + 1]) k++
            policeCue = k + 1
            val dist = CUES_KM[k].toInt()
            say(if (dist > 20) L.tr("$name $dist किलोमीटर आगे. रुकने की तैयारी करें.", "$name $dist kilometres ahead. Get ready to stop.")
                else L.tr("$name पास है. अभी ब्रेक लगाइए.", "$name is close. Brake now."))
        }
        approachBeep(d)
        if (speed >= 5f) policeShortTold = false
        if (stopped && throttle == 0 && policeHoldTicks == 0 && d <= CUES_KM[0] && !policeShortTold) {
            policeShortTold = true
            say(L.tr("$name से पहले रुक गए हैं. थोड़ा आगे बढ़ाइए.", "You stopped short of the $name. Move forward a little."), false)
        }
    }

    /** सड़क का माहौल: ट्रैफ़िक, बारिश और यात्रियों की बातें. */
    private fun ambience() {
        if (rainTicks > 0) {
            rainTicks--
            if (rainTicks % 12 == 0) Sfx.play("bus_rain", 0.35f)
            if (speed > 80f && rainTicks % 40 == 0) {
                passengers.forEach { it.mood = (it.mood - 3).coerceAtLeast(0) }
                say(L.tr("बारिश में बहुत तेज़ है. धीमे चलिए.", "Too fast in the rain. Slow down."), false)
            }
            if (rainTicks == 0) say(L.tr("बारिश रुक गई.", "The rain has stopped."), false)
        } else if (ticks >= nextRainTick && speed > 10f) {
            rainTicks = 160; nextRainTick = ticks + 600 + Random.nextInt(300)
            say(L.tr("बारिश शुरू हो गई. 80 से कम गति रखें.", "It has started raining. Keep below 80."), false)
        }
        if (speed <= 10f) return
        if (ticks >= nextTrafficTick) {
            nextTrafficTick = ticks + 40 + Random.nextInt(50)
            val s = listOf("traffic_car_pass", "traffic_horn_short", "traffic_car_approach", "traffic_horn_double").random()
            val left = Random.nextBoolean()
            Sfx.playLR(s, if (left) 0.8f else 0.15f, if (left) 0.15f else 0.8f, 1f)
        }
        if (ticks >= nextChatTick && turnDir == 0 && stopCountdownFor < 0 && passengers.isNotEmpty() && !quietMode) {
            nextChatTick = ticks + 120 + Random.nextInt(120)
            if (!arrivalAsked && Random.nextInt(0, 3) == 0) {
                arrivalAsked = true; arrivalAskTick = ticks
                say(L.tr("यात्री: अगला स्टॉप कब आएगा? जवाब दीजिए.", "Passenger: when is the next stop? Please answer."), false)
                return
            }
            say(listOf(
                L.tr("यात्री: भैया, चाय कहाँ मिलेगी?", "Passenger: where can we get tea?"),
                L.tr("यात्री: गाड़ी बढ़िया चला रहे हो.", "Passenger: you drive nicely."),
                L.tr("यात्री: अगला स्टॉप कब आएगा?", "Passenger: when is the next stop?"),
                L.tr("यात्री: गाना लगा दो ज़रा.", "Passenger: play some music, please.")
            ).random(), false)
        }
    }
    /** अगला स्टॉप: दूरी की सूचनाएँ, फिर 10 सेकंड का countdown. */
    private fun checkStop() {
        if (finished || nextStop >= stops.size) return
        val idx = nextStop
        val stop = stops[idx]
        val d = stop.km - km
        val stopped = speed < 5f
        if (stopped && d <= STOP_ZONE_KM) { arriveAt(idx); return }
        if (d > 0f) {
            if (stopCue < CUES_KM.size && d <= CUES_KM[stopCue]) {
                var k = stopCue
                while (k + 1 < CUES_KM.size && d <= CUES_KM[k + 1]) k++
                stopCue = k + 1
                val dist = CUES_KM[k].toInt()
                val msg = if (dist > 20) L.tr("${stop.hi} स्टॉप $dist किलोमीटर आगे. यहाँ रुकना है.", "${stop.en} stop is $dist kilometres ahead. You must stop there.")
                    else L.tr("${stop.hi} स्टॉप पास है. ब्रेक लगाना शुरू कीजिए.", "${stop.en} stop is close. Start braking.")
                if (k == 0) pa(msg, idx) else say(msg)
            }
            approachBeep(d)
        if (speed >= 5f) stopShortTold = false
        if (stopped && throttle == 0 && policeHoldTicks == 0 && !stopShortTold &&
            obstacles.none { isHalt(it.kind) && it.km - km <= CUES_KM[0] }) {
            stopShortTold = true
            val left = kotlin.math.ceil(d).toInt()
            say(L.tr("आप पहले ही रुक गए हैं. ${stop.hi} स्टॉप अभी $left किलोमीटर आगे है. गैस बढ़ाइए.", "You stopped early. ${stop.en} stop is still $left kilometres ahead. Press accelerate."), false)
        }
            return
        }
        km = stop.km   // countdown के दौरान बस स्टॉप से आगे नहीं निकलती
        if (stopCountdownFor != idx) {
            stopCountdownFor = idx
            stopCountdownTicks = 52   // 3 सेकंड निर्देश के लिए, फिर 10 सेकंड गिनती
            Sfx.play("bus_brake_signal", 0.7f)
            say(L.tr("${stop.hi} स्टॉप आ गया. 10 सेकंड में पूरी तरह रोकें.", "${stop.en} stop. Stop completely within 10 seconds."))
            return
        }
        stopCountdownTicks--
        if (stopCountdownTicks <= 0) missStop(idx)
        else if (stopCountdownTicks <= 40 && stopCountdownTicks % 4 == 0) say((stopCountdownTicks / 4).toString())
    }

    private fun approachBeep(d: Float) {
        if (d > 40f) return
        val gap = if (d > 20f) 8L else 4L
        if (ticks - lastBeepTick >= gap) {
            lastBeepTick = ticks
            Sfx.playRate("ding", 0.5f, 1.8f - d / 50f)
        }
    }

    private fun resetStopCues() {
        stopCue = 0; stopShortTold = true; stopCountdownFor = -1; stopCountdownTicks = 0
    }

    private fun missStop(idx: Int) {
        Sfx.play("bus_passenger_complaint", 1f)
        resetStopCues()
        nextStop = idx + 1
        val stop = stops[idx]
        if (idx == stops.size - 1) {
            finishTrip(L.tr("आप ${stop.hi} पर नहीं रुके.", "You did not stop at ${stop.en}."))
            return
        }
        val stuck = passengers.filter { it.toStop == idx }
        stuck.forEach { it.toStop = idx + 1; it.mood = (it.mood - 15).coerceAtLeast(0) }
        val next = stops[idx + 1]
        say(L.tr("आप ${stop.hi} पर नहीं रुके. ${stuck.size} यात्री उतर नहीं पाए और नाराज़ हैं. अगला स्टॉप ${next.hi}.", "You did not stop at ${stop.en}. ${stuck.size} passengers could not get off and are upset. Next stop ${next.en}."))
    }

    private fun spawnObstacles() {
        while (km + 300f >= nextObstacleKm && nextObstacleKm < stops.last().km - 50f) {
            var kind = listOf("pothole", "breaker", "cattle", "police", "toll")[Random.nextInt(5)]
            if ((kind == "police" || kind == "toll") && stops.any { abs(it.km - nextObstacleKm) < 90f }) kind = "breaker"
            obstacles.add(Obstacle(nextObstacleKm, Random.nextInt(0, 3), kind))
            nextObstacleKm += 60f + Random.nextInt(0, 80)
        }
    }

    /** रुकावट तक पहुँचने पर: लेन और गति से तय होता है कि क्या हुआ. */
    private fun checkObstacles() {
        val it = obstacles.iterator()
        while (it.hasNext()) {
            val ob = it.next()
            if (isHalt(ob.kind) || km < ob.km) continue
            it.remove()
            val sameLane = ob.lane == lane
            when (ob.kind) {
                "pothole" -> if (sameLane && speed > 40f) {
                    passengers.forEach { p -> p.mood = (p.mood - 6).coerceAtLeast(0) }
                    Sfx.play("bus_pothole", 0.9f)
                    say(L.tr("गड्ढा! तेज़ झटका लगा, यात्री परेशान हुए.", "Pothole! A hard jolt, passengers are upset."))
                } else {
                    say(L.tr("गड्ढा बच गए.", "Missed the pothole."), false)
                }
                "breaker" -> if (sameLane && speed > 30f) {
                    passengers.forEach { p -> p.mood = (p.mood - 8).coerceAtLeast(0) }
                    Sfx.play("bus_breaker", 0.7f); Sfx.play("speed_breaker_bump", 0.8f)
                    say(L.tr("स्पीड ब्रेकर पर ज़ोर का झटका. धीमे चलाइए.", "A big jolt at the speed breaker. Slow down next time."))
                } else {
                    say(L.tr("स्पीड ब्रेकर पार हुआ.", "Crossed the speed breaker."), false)
                }
                "cattle" -> if (sameLane && speed > 20f) {
                    score -= 200; accidents++
                    Sfx.play("bus_cow", 1f)
                    say(L.tr("सड़क पर गाय! टक्कर हुई, बस रुक गई. 200 रुपये का नुकसान.", "A cow on the road! You hit it and the bus has stopped. 200 rupees lost."))
                    policeHoldTicks = 12
                    throttle = 0
                    speed = 0f
                } else {
                    say(L.tr("सड़क पर गाय दिखी और आप बच गए.", "A cow was on the road and you avoided it."), false)
                }
                "police", "toll" -> Unit // checkPolice() में संभाला जाता है
            }
        }
    }

    private fun arriveAt(idx: Int) {
        val stop = stops[idx]
        resetStopCues()
        speed = 0f; throttle = 0; braking = false
        Sfx.play("bus_stop_chime", 0.8f)
        atStop = idx; doorOpen = false; doorWait = 0; bangs = 0; boardingTicks = 0; leaveWarned = false
        nextStop = idx + 1
        say(L.tr("${stop.hi} स्टॉप. दरवाज़ा खोलें दबाइए.", "${stop.en} stop. Press Open door."))
    }

    private fun buzz() {
        try { (getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator)?.vibrate(400) } catch (e: Exception) { android.util.Log.e("Bus", "vibrate failed", e) }
    }

    private fun openDoor() {
        if (!started || finished) { say(L.tr("पहले सफ़र शुरू करें.", "Start the trip first.")); return }
        if (speed >= 5f) { say(L.tr("पहले बस रोकिए.", "Stop the bus first.")); return }
        val idx = atStop
        if (idx < 0) { say(L.tr("दरवाज़ा बस स्टॉप पर ही खुलेगा.", "The door opens only at a bus stop.")); return }
        if (doorOpen) { say(L.tr("दरवाज़ा पहले से खुला है.", "The door is already open.")); return }
        doorOpen = true; Sfx.play("bus_door_open", 1f); buzz()
        var praise = ""
        if (bangs == 0 && doorWait <= 20) {
            quickStreak++
            val extra = 10 * minOf(quickStreak, 5)
            score += extra
            praise = L.tr("फुर्ती का बोनस $extra, लगातार $quickStreak. ", "Quick door bonus $extra, streak $quickStreak. ")
        } else quickStreak = 0
        var paid = 0
        val leaving = passengers.filter { it.toStop == idx }
        for (p in leaving) {
            val pay = if (p.mood >= 50) p.fare else p.fare / 2
            paid += pay
            if (p.mood >= 80) paid += 20
            moodSum += p.mood; moodCount++
        }
        passengers.removeAll(leaving)
        score += paid; if (paid > 0) Sfx.play("bus_coin", 0.7f)
        val stop = stops[idx]
        if (idx == stops.size - 1) {
            finishTrip(L.tr("${stop.hi} पहुँच गए! ${leaving.size} यात्री उतरे.", "You reached ${stop.en}! ${leaving.size} passengers got off."))
            return
        }
        val boarded = boardPassengers(idx)
        boardingTicks = 12; doorWait = 0; bangs = 0
        say(praise + L.tr(
            "${leaving.size} यात्री उतरे, $boarded चढ़ रहे हैं, ${paid} रुपये मिले. बस में ${passengers.size} यात्री.",
            "${leaving.size} got off, $boarded boarding, ${paid} rupees earned. ${passengers.size} on board."
        ))
    }

    private fun closeDoor() {
        if (!doorOpen) { say(L.tr("दरवाज़ा पहले से बंद है.", "The door is already closed.")); return }
        if (boardingTicks > 0) { say(L.tr("रुकिए, यात्री चढ़ रहे हैं.", "Wait, passengers are boarding.")); return }
        doorOpen = false; atStop = -1; leaveWarned = false
        if (Random.nextInt(0, 3) == 0) {
            pendingOutside = 2   // कुछ यात्री दरवाज़े के बाहर रह सकते हैं
            // कभी-कभी दरवाज़ा बंद होते समय सीढ़ी से गिर जाते हैं: head office शिकायत
            if (Random.nextInt(0, 2) == 0) headOfficeComplaint(L.tr("दरवाज़ा बंद होते समय यात्री सीढ़ी से गिरे", "a passenger fell from the steps as the door closed"))
        }
        Sfx.play("bus_door_close", 1f); buzz()
        say(L.tr("दरवाज़ा बंद. अब गैस बढ़ाएँ.", "Door closed. Now accelerate."))
    }

    private fun doorTick() {
        if (boardingTicks > 0) {
            if (--boardingTicks == 0) say(L.tr("सब चढ़ गए. दरवाज़ा बंद करें.", "Everyone is on board. Close the door."), false)
            return
        }
        if (atStop < 0) return
        if (doorOpen && speed >= 5f) {
            if (!leaveWarned) {
                leaveWarned = true; score -= 50; buzz()
                say(L.tr("दरवाज़ा खुला है! तुरंत बंद करें. 50 अंक कटे.", "The door is open! Close it now. 50 points lost."))
            }
            return
        }
        doorWait++
        if (!doorOpen) {
            if (bangs < 3 && doorWait == 16 + bangs * 24) {
                bangs++
                Sfx.play("bus_box_drop", 1f); buzz()
                passengers.forEach { it.mood = (it.mood - 3).coerceAtLeast(0) }
                say(L.tr("बाहर यात्री दरवाज़ा पीट रहे हैं! दरवाज़ा खोलिए.", "Passengers are banging on the door! Open the door."))
            }
        } else if (bangs < 3 && doorWait >= 40 + bangs * 40) {
            bangs++
            Sfx.play("bus_passenger_complaint", 1f)
            passengers.forEach { it.mood = (it.mood - 2).coerceAtLeast(0) }
            say(L.tr("यात्री: बहुत देर हो गई, दरवाज़ा बंद करके चलिए.", "Passengers: we are waiting, close the door and drive."))
        }
    }

    private fun finishTrip(lead: String) {
        finished = true; atStop = -1; doorOpen = false
        val seconds = (ticks - startTick) / 4
        val onTime = seconds <= (stops.last().km / 2f + stops.size * 30).toLong()
        val sat = if (moodCount > 0) moodSum / moodCount else 70
        // माइलेज बोनस: कितने किलोमीटर प्रति लीटर चले
        val mileageBonus = (km / maxOf(fuelUsed, 1f) * 10f).toInt()
        val bonus = (if (onTime) 200 else 0) + sat * 2 + (if (accidents == 0) 200 else 0) + mileageBonus
        score += bonus
        val stars = 1 + (if (onTime) 1 else 0) + (if (sat >= 70 && accidents == 0) 1 else 0)
        val prefs = getSharedPreferences("bus", MODE_PRIVATE)
        var record = ""
        if (score > prefs.getInt("best$routeIdx", 0)) {
            prefs.edit().putInt("best$routeIdx", score).apply()
            record = L.tr(" नया रिकॉर्ड!", " New record!")
        }
        val timeText = if (onTime) L.tr("समय पर पहुँचे", "on time") else L.tr("देर से पहुँचे", "late")
        say(lead + " " + L.tr(
            "सफ़र पूरा. $timeText, यात्री संतुष्टि $sat प्रतिशत, दुर्घटनाएँ $accidents. बोनस $bonus. कुल कमाई $score. $stars सितारे.",
            "Trip over. You were $timeText, passenger satisfaction $sat percent, accidents $accidents. Bonus $bonus. Total $score. $stars stars."
        ) + record)
    }
    private fun readStatus() {
        val doorInfo = if (doorOpen) L.tr("दरवाज़ा खुला है. ", "The door is open. ") else if (atStop >= 0) L.tr("दरवाज़ा खोलना बाकी है. ", "Open the door. ") else ""
        val turnInfo = if (turnDir != 0) L.tr("मोड़ आ रहा है. ${turnDeadlineTicks / 4} सेकंड बाकी.", "Turn ahead. ${turnDeadlineTicks / 4} seconds left.") + " " else ""
        val stopInfo = if (stopCountdownFor >= 0 && stopCountdownTicks > 0) L.tr("स्टॉप पर अभी रुकना है. ", "Stop the bus now. ") else ""
        val next = stops.getOrNull(nextStop)
        val where = if (next == null) "" else L.tr("अगला स्टॉप ${next.hi}, ${(next.km - km).toInt().coerceAtLeast(0)} किलोमीटर. ", "Next stop ${next.en}, ${(next.km - km).toInt().coerceAtLeast(0)} kilometres. ")
        say(L.tr(
            turnInfo + stopInfo + doorInfo + where + "गति ${speed.toInt()} किलोमीटर प्रति घंटा. डीज़ल ${fuel.toInt()} लीटर. लेन ${lane + 1}. यात्री ${passengers.size}. कमाई $score रुपये.",
            turnInfo + stopInfo + doorInfo + where + "Speed ${speed.toInt()} kilometres per hour. Diesel ${fuel.toInt()} litres. Lane ${lane + 1}. Passengers ${passengers.size}. Earnings $score rupees."
        ))
    }

    private fun readPassengers() {
        if (passengers.isEmpty()) {
            say(L.tr("बस में कोई यात्री नहीं है.", "There are no passengers on board."))
            return
        }
        val list = passengers.joinToString(". ") { p ->
            L.tr("${p.name}, मूड ${p.mood}, मंज़िल ${L.tr(stops[p.toStop].hi, stops[p.toStop].en)}", "${p.name}, mood ${p.mood}, going to ${stops[p.toStop].en}")
        }
        say(list)
    }

    companion object {
        private const val TICK_MS = 250L
        private const val DT = 0.25f
        private const val SCALE = 120f
        private const val STOP_ZONE_KM = 25f
        private const val POLICE_ZONE_KM = 25f
        private val CUES_KM = floatArrayOf(80f, 40f, 20f)
    }
}
