package com.blindindiantech.blindcarrom

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.util.Locale

/** ऑनलाइन रेस: बाइक और कार, 2 या 3 खिलाड़ी, खुली लॉबी. गति का हिसाब सर्वर पर होता है. */
class RaceActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private class Veh(val id: String, val hi: String, val en: String, val traitHi: String, val traitEn: String)

    private val vehicles = listOf(
        Veh("bike_nimble", "निम्बल बाइक (मुफ़्त)", "Nimble bike (free)", "मोड़ पर टिकाऊ, धीमी पकड़, स्पीड-ब्रेकर पर रफ़्तार घटती है", "steady in curves, slow pickup, slows on speed breakers"),
        Veh("bike_sprint", "स्प्रिंट बाइक", "Sprint bike", "तेज़ पकड़, हल्की", "quick pickup, light"),
        Veh("bike_cruiser", "क्रूज़र बाइक", "Cruiser bike", "ऊँची रफ़्तार, धीमी पकड़", "high top speed, slow pickup"),
        Veh("car_sedan", "सेडान कार", "Sedan car", "संतुलित", "balanced"),
        Veh("car_sport", "स्पोर्ट कार", "Sport car", "सबसे तेज़ कार, तेज़ मोड़ पर फिसलती", "fastest car, slides on sharp curves"),
        Veh("car_heavy", "भारी कार", "Heavy car", "धीमी, पर मोड़ और ब्रेक में मज़बूत", "slower, strong in curves and braking"),
        Veh("vip_super_bike", "VIP सुपर बाइक", "VIP super bike", "सबसे तेज़, सिर्फ़ भारी ईंधन से", "fastest, runs on heavy fuel only"),
        Veh("car_petrol", "VIP कार (400 km/h)", "VIP car (400 km/h)", "सबसे तेज़ कार, कभी पंचर नहीं होती", "fastest car, cannot be punctured")
    )
    private val lengths = listOf(500, 1000, 1500, 3000, 5000, 10000, 20000)

    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private lateinit var content: LinearLayout
    private val prefs by lazy { getSharedPreferences("blindcarrom", Context.MODE_PRIVATE) }
    private var screen = "menu"
    private var polling = false
    private var failCount = 0
    private var lastSeq = 0
    private var gas = false
    private var brake = false
    private var engine = 0
    private var engineVeh = ""
    private var statusView: TextView? = null
    private var gasBtn: Button? = null
    private var brakeBtn: Button? = null
    private var lastGap = 0L
    private var lastCount = 99
    private var finished = false
    private val told = HashSet<String>()
    private var curves: List<Int> = listOf(300, 600, 900, 1200)
    private var waitInfo: TextView? = null
    private var startBtn: Button? = null
    private var roomCode = ""
    private var slapBox: LinearLayout? = null
    private var lastNames = ""
    private var lastEvac = 99
    private var lowTold = false
    private var lastOthers: List<String> = emptyList()

    private fun allowedVehicles(): List<Veh> {
        val owned = (prefs.getString("owned_items", "") ?: "").split(",")
        return vehicles.filter { it.id == "bike_nimble" || ("veh_" + it.id) in owned || (it.id == "vip_super_bike" && "vip_super_bike" in owned) }
    }
    private fun vehIndex(): Int = vehicles.indexOfFirst { it.id == prefs.getString("race_vehicle", "bike_nimble") }.let { if (it < 0) 0 else it }
    private fun veh(): Veh = vehicles[vehIndex()].let { if (it in allowedVehicles()) it else vehicles[0] }
    private fun maxP(): Int = prefs.getInt("race_max", 2).coerceIn(2, 4)
    private fun lenM(): Int = prefs.getInt("race_len", 1500).let { if (it in lengths) it else 1500 }
    private fun vehName(id: String): String = vehicles.firstOrNull { it.id == id }?.let { L.tr(it.hi, it.en) } ?: id

    private fun syncOwnedItems() {
        if (Net.token == null) return
        Net.bg({ Net.call("GET", "/api/me") }, { r ->
            if (!destroyed && r.ok && r.json != null) {
                val ow = r.json.optJSONArray("owned")
                val items = ArrayList<String>()
                if (ow != null) for (i in 0 until ow.length()) items.add(ow.getString(i))
                prefs.edit().putString("owned_items", items.joinToString(",")).apply()
            }
        })
    }
    override fun onResume() { super.onResume(); visible = true; syncOwnedItems() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        syncOwnedItems()
        Sfx.init(this)
        Net.init(this)
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(20), dp(20), dp(20), dp(20))
        val sv = ScrollView(this)
        sv.addView(content)
        setContentView(sv)
        val engPick = prefs.getString("race_tts_engine", "") ?: ""; tts = if (engPick.isEmpty()) TextToSpeech(this, this) else TextToSpeech(this, this, engPick)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                Fx.press(this@RaceActivity, "back")
                if (screen == "menu") leaveAndClose() else if (screen == "lobby" || screen == "vehicles") screenMenu() else leaveAndClose()
            }
        })
        screenMenu()
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            val r = tts?.setLanguage(if (L.isHindi()) Locale("hi", "IN") else Locale.ENGLISH)
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts?.setLanguage(Locale.ENGLISH)
            ttsReady = true
        }
    }

    private fun ttsEngines(): List<Pair<String, String>> {
        val pm = packageManager
        val intent = android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        return pm.queryIntentServices(intent, 0).map { ri -> Pair(ri.serviceInfo.packageName, ri.loadLabel(pm).toString()) }.distinctBy { it.first }
    }

    private fun recreateTts() {
        try { tts?.shutdown() } catch (e: Exception) { }
        ttsReady = false
        val eng = prefs.getString("race_tts_engine", "") ?: ""
        tts = if (eng.isEmpty()) TextToSpeech(this, this) else TextToSpeech(this, this, eng)
    }

    /** पहली बार रेस खोलने पर: कमेंट्री के लिए TTS चुनें, या बंद रखें. */
    private fun askCommentaryOnce() {
        if (prefs.getBoolean("race_commentary_asked", false)) return
        val engines = ttsEngines()
        val labels = (engines.map { it.second } + listOf(L.tr("कमेंट्री बंद रखें", "Keep commentary off"))).toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle(L.tr("रेस की कमेंट्री के लिए TTS चुनें", "Choose a TTS for race commentary"))
            .setCancelable(false)
            .setItems(labels) { _, i ->
                prefs.edit().putBoolean("race_commentary_asked", true).apply()
                if (i < engines.size) {
                    prefs.edit().putString("race_tts_engine", engines[i].first).putBoolean("race_commentary", true).apply()
                    recreateTts()
                } else {
                    prefs.edit().putBoolean("race_commentary", false).apply()
                }
            }
            .show()
    }
private fun say(text: String, flush: Boolean = true) {
        if (!ttsReady || !prefs.getBoolean("race_commentary", false)) return
        tts?.speak(text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "race")
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun clear() {
        content.removeAllViews()
        handler.removeCallbacksAndMessages(null)
        stopEngine()
    }

    private fun title(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 24f
        tv.isFocusable = true
        tv.setPadding(0, 0, 0, dp(12))
        content.addView(tv)
        tv.postDelayed({ tv.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        return tv
    }

    private fun info(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 18f
        tv.isFocusable = true
        tv.setPadding(0, 0, 0, dp(12))
        content.addView(tv)
        return tv
    }

    private fun button(text: String, key: String = "start", onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.minimumHeight = dp(64)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(8)
        b.layoutParams = lp
        b.setOnClickListener { Fx.press(this, key); onClick() }
        content.addView(b)
        return b
    }

    private fun leaveAndClose() {
        if (Net.token != null) Net.bg({ Net.call("POST", "/api/race/leave", JSONObject()) }, { })
        finish()
    }

    private fun errText(r: Net.Result): String = when {
        r.code == 403 && r.error == "consent_needed" -> L.tr("पहले अभिभावक की सहमति भेजिए: ऑनलाइन मल्टीप्लेयर में.", "Send the parent consent first, in Online multiplayer.")
        r.code == 401 -> L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")
        r.code == -1 -> L.tr("सर्वर से बात नहीं हो पाई. इंटरनेट जाँचिए.", "Could not reach the server. Check your internet.")
        r.error == "vehicle_damaged" -> L.tr("यह गाड़ी बिगड़ी है. वर्कशॉप में मरम्मत कराइए.", "This vehicle is damaged. Repair it in the workshop.")
        r.error == "full" -> L.tr("यह कमरा भर चुका है.", "That room is full.")
        r.error == "not_found" -> L.tr("यह कमरा नहीं मिला या रेस शुरू हो चुकी है.", "That room was not found or the race has started.")
        r.error == "approval_needed" -> "Your account is waiting for admin approval. Please try again after it is approved."
        r.error == "suspended" -> "Your account is suspended. The time left is shown on the start screen."
        r.error == "banned" -> "Your account is banned. To appeal, email Bits.headquarter505@gmail.com."
        r.error == "unauthorized" -> "Your sign-in has expired. Please sign in again."
        else -> L.tr("कुछ गड़बड़ हुई. दोबारा कोशिश कीजिए.", "Something went wrong. Please try again.")
    }

    // ---------- मेन्यू ----------
    /** All vehicles in one list: tap an owned one to select it. */
    private fun screenVehicles() {
        screen = "vehicles"
        clear()
        info(L.tr("\u0917\u093e\u0921\u093c\u0940 \u091a\u0941\u0928\u093f\u090f.", "Choose your vehicle."))
        val mine = allowedVehicles()
        for (v in vehicles) {
            val name = L.tr(v.hi, v.en)
            val trait = L.tr(v.traitHi, v.traitEn)
            val mark = when {
                v !in mine -> L.tr(", \u0916\u093c\u0930\u0940\u0926\u0928\u0940 \u0939\u094b\u0917\u0940", ", not owned")
                v == veh() -> L.tr(", \u091a\u0941\u0928\u0940 \u0939\u0941\u0908", ", selected")
                else -> ""
            }
            button("$name, $trait$mark") {
                if (v !in mine) {
                    say(L.tr("$name \u0926\u0941\u0915\u093e\u0928 \u0938\u0947 \u0916\u093c\u0930\u0940\u0926\u093f\u090f.", "Buy $name in the shop."))
                } else {
                    prefs.edit().putString("race_vehicle", v.id).apply()
                    Sfx.play(previewSound(v.id), 0.6f)
                    screenMenu()
                }
            }
        }
        button(L.tr("\u0935\u093e\u092a\u0938", "Back"), "back") { screenMenu() }
    }

    private fun screenMenu() {
        askCommentaryOnce()
        screen = "menu"
        clear()
        title(L.tr("ऑनलाइन रेस", "Online race"))
        if (Net.token == null) {
            info(L.tr("रेस के लिए पहले लॉगिन कीजिए: मुख्य मेनू में ऑनलाइन मल्टीप्लेयर खोलकर लॉगिन करें, फिर यहाँ आइए.", "Sign in first: open Online multiplayer from the main menu, sign in, then come back here."))
            button(L.tr("वापस", "Back"), "back") { finish() }
            return
        }
        val pj = getSharedPreferences("blindcarrom", Context.MODE_PRIVATE)
        val pv = pj.getString("pending_join", "") ?: ""
        if (pv.startsWith("race:")) {
            pj.edit().remove("pending_join").apply()
            doJoin(pv.substring(5))
            return
        }
        info(L.tr(
            "दो या तीन खिलाड़ियों की रेस. अपनी गाड़ी चुनिए, गैस से तेज़ भागिए, मोड़ से पहले गति कम कीजिए, वरना फिसलेंगे. बूस्ट हर 12 सेकंड में एक बार. जो पहले पहुँचे वह जीतता है.",
            "A race for two or three players. Pick your vehicle, use the gas to speed up, slow down before curves or you will skid. Boost once every 12 seconds. First to the finish wins."
        ))
        button(L.tr("गाड़ी: ${vehName(veh().id)}, ${L.tr(veh().traitHi, veh().traitEn)}. बदलने के लिए दबाएँ", "Vehicle: ${vehName(veh().id)}, ${veh().traitEn}. Press to change"), "fx") { screenVehicles() }
        button(L.tr("खिलाड़ी: ${maxP()}. बदलने के लिए दबाएँ", "Players: ${maxP()}. Press to change"), "fx") {
            prefs.edit().putInt("race_max", if (maxP() >= 4) 2 else maxP() + 1).apply()
            screenMenu()
        }
        button(L.tr("दूरी: ${lenM()} मीटर. बदलने के लिए दबाएँ", "Distance: ${lenM()} metres. Press to change"), "fx") {
            val labels = lengths.map { if (it >= 1000) "${it / 1000} \u0915\u093f\u092e\u0940" else "$it \u092e\u0940\u091f\u0930" }.toTypedArray()
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(L.tr("\u0926\u0942\u0930\u0940 \u091a\u0941\u0928\u093f\u090f", "Choose distance"))
                .setItems(labels) { _, i ->
                    prefs.edit().putInt("race_len", lengths[i]).apply()
                    screenMenu()
                }
                .setNegativeButton(L.tr("\u0930\u0926\u094d\u0926", "Cancel"), null)
                .show()
            screenMenu()
        }
        button(L.tr("खुला कमरा बनाएँ", "Create an open room")) {
            val b = JSONObject().put("vehicle", veh().id).put("max", maxP()).put("length", lenM())
            Net.bg({ Net.call("POST", "/api/race/create", b) }, { r ->
                if (!destroyed) {
                    if (r.ok && r.json != null) screenWaiting(r.json.optString("code"))
                    else say(errText(r), false)
                }
            })
        }
        button(L.tr("खुली लॉबी: सारे खुले कमरे देखें", "Open lobby: see all open rooms")) { screenLobby() }
        val code = EditText(this)
        code.hint = L.tr("कोड से जुड़ें: कमरे का कोड, छह अंक", "Join with a code: six digit room code")
        code.inputType = InputType.TYPE_CLASS_NUMBER
        code.filters = arrayOf(android.text.InputFilter.LengthFilter(6))
        content.addView(code)
        button(L.tr("कोड से जुड़ें", "Join with the code")) {
            val c = code.text.toString().trim()
            if (c.length != 6) { say(L.tr("छह अंकों का कोड डालिए.", "Enter the six digit code."), false); return@button }
            doJoin(c)
        }
        button(L.tr("वापस", "Back"), "back") { leaveAndClose() }
    }

    private fun doJoin(c: String) {
        Net.bg({ Net.call("POST", "/api/race/join", JSONObject().put("code", c).put("vehicle", veh().id)) }, { r ->
            if (!destroyed) {
                if (r.ok) screenWaiting(c) else say(errText(r), false)
            }
        })
    }

    // ---------- खुली लॉबी ----------
    private fun screenLobby() {
        screen = "lobby"
        clear()
        title(L.tr("खुली लॉबी", "Open lobby"))
        val status = info(L.tr("कमरे ढूँढ रहा हूँ...", "Looking for rooms..."))
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        content.addView(list)
        button(L.tr("ताज़ा करें", "Refresh"), "info") { screenLobby() }
        button(L.tr("वापस", "Back"), "back") { screenMenu() }
        Net.bg({ Net.call("GET", "/api/race/lobby") }, { r ->
            if (destroyed || screen != "lobby") return@bg
            if (!r.ok || r.json == null) { status.text = errText(r); return@bg }
            val arr = r.json.optJSONArray("rooms")
            val n = arr?.length() ?: 0
            status.text = if (n == 0) L.tr("अभी कोई खुला कमरा नहीं है. आप एक कमरा बना सकते हैं.", "No open room right now. You can create one.")
            else L.tr("$n खुले कमरे. जिसमें जुड़ना हो उसे दबाइए.", "$n open rooms. Press the one you want to join.")
            for (i in 0 until n) {
                val o = arr!!.getJSONObject(i)
                val code = o.optString("code")
                val b = Button(this)
                b.text = L.tr(
                    "${o.optString("host")} की रेस, ${vehName(o.optString("vehicle"))}, ${o.optInt("players")} में से ${o.optInt("max")}, ${o.optInt("length")} मीटर",
                    "${o.optString("host")}'s race, ${vehName(o.optString("vehicle"))}, ${o.optInt("players")} of ${o.optInt("max")}, ${o.optInt("length")} metres"
                )
                b.minimumHeight = dp(64)
                b.setOnClickListener { Fx.press(this, "start"); doJoin(code) }
                list.addView(b)
            }
        })
        handler.postDelayed({ if (!destroyed && screen == "lobby") screenLobby() }, 8000)
    }

    // ---------- इंतज़ार ----------
    private fun screenWaiting(code: String) {
        screen = "wait"
        roomCode = code
        clear()
        title(L.tr("दोस्तों का इंतज़ार", "Waiting for players"))
        lastSeq = 0; lastNames = ""
        waitInfo = info(L.tr("कमरे का कोड: ${code.toCharArray().joinToString(" ")}. कमरा खुली लॉबी में सबको दिख रहा है.", "Room code: ${code.toCharArray().joinToString(" ")}. The room is visible to everyone in the open lobby."))
        startBtn = button(L.tr("अभी शुरू करें (कम से कम दो खिलाड़ी)", "Start now (at least two players)"), "start") {
            Net.bg({ Net.call("POST", "/api/race/start", JSONObject()) }, { r -> if (!destroyed && !r.ok) say(L.tr("अभी शुरू नहीं हो सकता. दूसरे खिलाड़ी का इंतज़ार कीजिए.", "Cannot start yet. Wait for a second player."), false) })
        }
        startBtn?.isEnabled = false
        slapBox = LinearLayout(this)
        slapBox?.orientation = LinearLayout.VERTICAL
        content.addView(slapBox)
        button(L.tr("कोड शेयर करें", "Share the code"), "fx") {
            val i = Intent(Intent.ACTION_SEND)
            i.type = "text/plain"
            i.putExtra(Intent.EXTRA_TEXT, L.tr("Blind Hub रेस में आइए: https://blind-indian-tech-support.web.app/join.html?game=race&code=$code कमरे का कोड: $code", "Join me in the Blind Hub race: https://blind-indian-tech-support.web.app/join.html?game=race&code=$code Room code: $code"))
            startActivity(Intent.createChooser(i, null))
        }
        button(L.tr("कमरा छोड़ें", "Leave the room"), "exit") { leaveAndClose() }
        pollLoop()
    }

    // ---------- रेस ----------
    private fun screenRace() {
        screen = "race"
        clear()
        gas = false; brake = false; finished = false; lastCount = 99; lastEvac = 99; lowTold = false; told.clear()
        title(L.tr("रेस", "Race"))
        statusView = info(L.tr("रेस शुरू होने वाली है.", "The race is about to start."))
        button(L.tr("स्थिति सुनें", "Read status")) { say(statusView?.text?.toString() ?: "", true) }
        gasBtn = button(L.tr("गैस चालू करें", "Gas on"), "power_up") { gas = !gas; gasBtn?.text = if (gas) L.tr("गैस बंद करें", "Gas off") else L.tr("गैस चालू करें", "Gas on"); sendInput(false) }
        brakeBtn = button(L.tr("ब्रेक लगाएँ", "Apply brake"), "fine") { brake = !brake; brakeBtn?.text = if (brake) L.tr("ब्रेक छोड़ें", "Release brake") else L.tr("ब्रेक लगाएँ", "Apply brake"); sendInput(false) }
        button(L.tr("बूस्ट", "Boost"), "shoot") { sendInput(true) }
        button(L.tr("दुर्घटना पैच इस्तेमाल करें", "Use Accident Patch"), "shoot") { pickPatchTarget() }
        button(L.tr("पंचर पैच इस्तेमाल करें", "Use Puncture Patch"), "shoot") { pickPunctureTarget() }
        button(L.tr("पावर पैच इस्तेमाल करें", "Use Power Patch"), "shoot") { pickPowerPatchTarget() }
        button(L.tr("लोकेशन पैच लगाएँ", "Use Location Patch"), "shoot") { pickLocationPatch() }
        button(L.tr("\u0907\u0902\u091C\u0928 \u092C\u094D\u0932\u093E\u0938\u094D\u091F\u0930 \u0907\u0938\u094D\u0924\u0947\u092E\u093E\u0932 \u0915\u0930\u0947\u0902", "Use Engine Blaster"), "shoot") { pickLocationPatch(true) }
        button(L.tr("स्थिति सुनें", "Hear status"), "info") { say(statusView?.text?.toString() ?: "", true) }
        button(L.tr("रेस छोड़ें", "Leave the race"), "exit") { leaveAndClose() }
        pollLoop()
    }

    private fun pickPatchTarget() {
        if (lastOthers.isEmpty()) { say(L.tr("अभी कोई दूसरा खिलाड़ी रेस में नहीं है.", "No other player is in the race right now."), false); return }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(L.tr("किस पर पैच लगाएँ?", "Whom to target?"))
            .setItems(lastOthers.toTypedArray()) { _, i ->
                val nm = lastOthers[i]
                Net.bg({ Net.call("POST", "/api/race/patch", JSONObject().put("target", nm)) }, { r ->
                    if (!destroyed) say(when {
                        r.ok -> L.tr("पैच लग गया. कुछ ही पल में दोनों बाइकें टकराएँगी.", "Patch applied. Both bikes will collide in a moment.")
                        r.error == "immune" -> L.tr("$nm के पास Golden Pass है, उस पर पैच नहीं चलता.", "$nm has a Golden Pass and is immune.")
                        r.error == "no_patch" -> L.tr("आपके पास दुर्घटना पैच नहीं है. दुकान से ख़रीदिए.", "You have no Accident Patch. Buy one in the shop.")
                        else -> L.tr("पैच नहीं लग पाया.", "The patch could not be applied.")
                    }, false)
                })
            }
            .setNegativeButton(L.tr("रद्द", "Cancel"), null)
            .show()
    }

    private fun pickLocationPatch(blaster: Boolean = false) {
        if (lastOthers.isEmpty()) { say(L.tr("अभी कोई दूसरा खिलाड़ी रेस में नहीं है.", "No other player is in the race right now."), false); return }
        val len = lenM()
        val spots = arrayOf<CharSequence>(L.tr("फ़िनिश लाइन से 5 मीटर पहले", "5 m before the finish"), L.tr("रेस के बीच में", "Middle of the race"), L.tr("शुरू से 500 मीटर", "500 m from the start"))
        val posFor = intArrayOf(len - 5, len / 2, 500)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(L.tr("किसकी बाइक पर लोकेशन पैच?", "Whose bike gets the location patch?"))
            .setItems(lastOthers.toTypedArray()) { _, i ->
                val nm = lastOthers[i]
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(L.tr("कहाँ?", "Where?"))
                    .setItems(spots) { _, k ->
                        Net.bg({ Net.call("POST", "/api/race/locpatch", JSONObject().put("target", nm).put("at", posFor[k]).put("item", if (blaster) "blaster" else "patch")) }, { r ->
                            if (!destroyed) say(when {
                                r.ok -> L.tr("लोकेशन पैच लग गया.", "Location patch placed.")
                                r.error == "no_location_patch" -> L.tr("आपके पास लोकेशन पैच नहीं है.", "You have no location patch.")
                                else -> L.tr("लोकेशन पैच नहीं लगा.", "Could not place the location patch.")
                            }, false)
                        })
                    }
                    .setNegativeButton(L.tr("रद्द", "Cancel"), null)
                    .show()
            }
            .setNegativeButton(L.tr("रद्द", "Cancel"), null)
            .show()
    }

    private fun pickPowerPatchTarget() {
        if (lastOthers.isEmpty()) { say(L.tr("अभी कोई दूसरा खिलाड़ी रेस में नहीं है.", "No other player is in the race right now."), false); return }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(L.tr("किसकी बाइक पर पावर पैच लगाएँ?", "Whose bike gets the Power Patch?"))
            .setItems(lastOthers.toTypedArray()) { _, i ->
                val nm = lastOthers[i]
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(L.tr("कौन सा पैच?", "Which patch?"))
                    .setItems(arrayOf<CharSequence>(L.tr("पंचर पैच (बार-बार पंचर)", "Puncture (repeats)"), L.tr("दुर्घटना पैच (हर part टूटेगा)", "Accident (every part breaks)"))) { _, k ->
                        val mode = if (k == 0) "puncture" else "accident"
                        Net.bg({ Net.call("POST", "/api/race/powerpatch", JSONObject().put("target", nm).put("mode", mode)) }, { r ->
                            if (!destroyed) say(when {
                                r.ok -> L.tr("पावर पैच लग गया! $nm पर असर चलेगा.", "Power patch applied on $nm.")
                                r.error == "no_power_patch" -> L.tr("आपके पास पावर पैच नहीं है. दुकान से 1000 गेम रुपये में खरीदें.", "You have no power patch. Buy one in the shop for 1000 game rupees.")
                                else -> L.tr("पावर पैच नहीं लगा.", "The power patch could not be applied.")
                            }, false)
                        })
                    }
                    .setNegativeButton(L.tr("रद्द", "Cancel"), null)
                    .show()
            }
            .setNegativeButton(L.tr("रद्द", "Cancel"), null)
            .show()
    }

    private fun pickPunctureTarget() {
        if (lastOthers.isEmpty()) { say(L.tr("अभी कोई दूसरा खिलाड़ी रेस में नहीं है.", "No other player is in the race right now."), false); return }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(L.tr("किसकी बाइक पंचर करें?", "Whose bike to puncture?"))
            .setItems(lastOthers.toTypedArray()) { _, i ->
                val nm = lastOthers[i]
                Net.bg({ Net.call("POST", "/api/race/puncture", JSONObject().put("target", nm)) }, { r ->
                    if (!destroyed) say(when {
                        r.ok -> L.tr("पंचर लग गया! $nm की बाइक कुछ देर धीमी चलेगी. Golden Pass इससे नहीं बचाता.", "Puncture! $nm's bike will crawl for a while. Golden Pass does not protect against this.")
                        r.error == "already_punctured" -> L.tr("$nm की बाइक पहले से पंचर है.", "$nm's bike is already punctured.")
                        r.error == "no_puncture" -> L.tr("आपके पास पंचर पैच नहीं है. दुकान से 40 गेम रुपये में ख़रीदिए.", "You have no Puncture Patch. Buy one in the shop for 40 game rupees.")
                        else -> L.tr("पंचर नहीं लग पाया.", "The puncture could not be applied.")
                    }, false)
                })
            }
            .setNegativeButton(L.tr("रद्द", "Cancel"), null)
            .show()
    }

    private fun refreshSlap(names: List<String>) {
        val key = names.joinToString("|")
        if (key == lastNames) return
        lastNames = key
        val box = slapBox ?: return
        box.removeAllViews()
        for (nm in names) {
            if (nm == Net.myName) continue
            val b = Button(this)
            b.text = L.tr("थप्पड़ मारें: $nm", "Slap $nm")
            b.minimumHeight = dp(64)
            b.setOnClickListener {
                Fx.press(this, "start")
                Net.bg({ Net.call("POST", "/api/race/slap", JSONObject().put("target", nm)) }, { r ->
                    if (!destroyed && !r.ok) say(if (r.error == "too_fast") L.tr("थोड़ा रुककर फिर मारिए.", "Wait a moment before slapping again.") else errText(r), false)
                })
            }
            box.addView(b)
        }
    }

    @Suppress("DEPRECATION")
    private fun buzz() {
        try { (getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator)?.vibrate(400) } catch (e: Exception) { /* कंपन उपलब्ध नहीं */ }
    }

    private fun handleSlaps(j: JSONObject) {
        val ev = j.optJSONArray("events") ?: return
        for (i in 0 until ev.length()) {
            val e = ev.getJSONObject(i)
            val n = e.optInt("n")
            if (n <= lastSeq) continue
            if (e.optString("type") != "slap") { lastSeq = n; continue }
            lastSeq = n
            fx("slap_sound", 1f)
            val who = e.optString("name")
            if (e.optBoolean("toYou")) { buzz(); say(L.tr("$who ने आपको थप्पड़ मारा!", "$who slapped you!"), false) }
            else say(L.tr("$who ने ${e.optString("toName")} को थप्पड़ मारा!", "$who slapped ${e.optString("toName")}!"), false)
        }
    }

    // bikes: engine and effects are generated in code (Synth); cars keep the recorded loops
    private var bikeAudio: DriveAudio? = null
    private var visible = true

    private fun startEngineFor(vehId: String) {
        val bike = vehId.contains("bike")
        if (bike && !visible) return
        if (vehId == engineVeh && (engine != 0 || bikeAudio != null)) return
        stopEngine()
        engineVeh = vehId
        engine = if (bike) Sfx.playLoopRate(bikeLoop(vehId), 0f, 0.6f)
        else Sfx.playLoopRate("eng_$vehId", 0f, 0.6f)
    }

    private fun stopEngine() {
        bikeAudio?.stop()
        bikeAudio = null
        Sfx.stop(engine)
        engine = 0
        engineVeh = ""
    }

    /** Engine loop for each bike (new generated bike sounds). */
    private fun bikeLoop(vehId: String): String = when (vehId) {
        "bike_sprint" -> "bike_sprint"
        "bike_cruiser", "vip_super_bike" -> "bike_rev"
        else -> "bike_idle"
    }

    /** Selection preview sound for each vehicle. */
    private fun previewSound(vehId: String): String = when (vehId) {
        "bike_nimble" -> "bike_idle"
        "bike_sprint" -> "bike_sprint"
        "bike_cruiser" -> "bike_rev"
        "vip_super_bike" -> "bike_blast"
        else -> "eng_$vehId"
    }

    /** Cars keep their recorded sounds. Bikes use the new bike sounds; other events use synth fallbacks. */
    private fun fx(name: String, vol: Float = 1f) {
        if (!veh().id.contains("bike")) { Sfx.play(name, vol); return }
        if (name.startsWith("bike_")) { Sfx.play(name, vol); return }
        val b = when (name) {
            "train_brake_clunk", "engine_sputter" -> "bike_brake"
            "train_horn" -> "bike_horn"
            "train_penalty" -> "bike_puncture"
            "heavy_bike_crash" -> "bike_crash"
            "win" -> "bike_finish"
            else -> null
        }
        if (b != null) { Sfx.play(b, vol); return }
        Synth.play(if (name == "train_approach") "tick" else if (name == "slap_sound") "thud" else "ding", 0f, vol)
    }

    private fun bikeFx(recorded: String, synth: String) {
        fx(recorded, 1f)
    }

    override fun onPause() {
        visible = false
        if (engineVeh.contains("bike")) stopEngine()
        super.onPause()
    }

    private fun sendInput(boost: Boolean) {
        val b = JSONObject().put("gas", gas).put("brake", brake).put("boost", boost)
        Net.bg({ Net.call("POST", "/api/race/input", b) }, { })
    }

    private fun pollLoop() {
        if (destroyed || (screen != "wait" && screen != "race")) return
        if (!polling) {
            polling = true
            Net.bg({ Net.call("GET", "/api/race/state") }, { r ->
                polling = false
                if (!destroyed) handleState(r)
            })
        }
        handler.postDelayed({ pollLoop() }, if (screen == "race") 600L else 1000L)
    }

    private fun handleState(r: Net.Result) {
        val j = r.json
        if (r.code == 404 || r.error == "not_found") {
            if (screen != "menu") { say(L.tr("रेस का कमरा बंद हो चुका है.", "The race room has closed."), true); screenMenu() }
            return
        }
        if (!r.ok || j == null) {
            failCount++
            if (failCount == 6) say(L.tr("कनेक्शन में दिक़्क़त है.", "Connection problem."), false)
            return
        }
        failCount = 0
        val status = j.optString("status")
        if (screen == "wait") {
            if (status != "waiting") { screenRace(); return }
            val pl = j.optInt("players")
            val mx = j.optInt("max")
            waitInfo?.text = L.tr("कमरे का कोड: ${roomCode.toCharArray().joinToString(" ")}. खिलाड़ी: $pl में से $mx. कमरा खुली लॉबी में सबको दिख रहा है.", "Room code: ${roomCode.toCharArray().joinToString(" ")}. Players: $pl of $mx. The room is visible to everyone in the open lobby.")
            startBtn?.isEnabled = j.optBoolean("host") && pl >= 2
            val nmArr = j.optJSONArray("names")
            if (nmArr != null) refreshSlap((0 until nmArr.length()).map { nmArr.getString(it) })
            handleSlaps(j)
            return
        }
        if (screen != "race") return
        val cArr = j.optJSONArray("curves")
        if (cArr != null) curves = (0 until cArr.length()).map { cArr.getInt(it) }
        val you = j.getJSONObject("you")
        val others = j.optJSONArray("others")
        lastOthers = if (others == null) emptyList() else (0 until others.length()).map { others.getJSONObject(it).optString("name") }
        val pos = you.optDouble("pos")
        val kmh = you.optInt("kmh")
        val myVeh = you.optString("vehicle")
        if (myVeh.isNotEmpty()) startEngineFor(myVeh)
        if (engine != 0) Sfx.tune(engine, 0.1f + 0.5f * (kmh / 170f), 0.6f + 1.4f * (kmh / 170f))
        bikeAudio?.let {
            val k = (kmh / 170f).toFloat().coerceIn(0f, 1f)
            it.speed = k
            it.rpm = 0.12f + 0.85f * k
            it.load = if (k > 0f) 0.6f else 0f
        }

        if (status == "countdown") {
            val sec = (j.optLong("countdown") / 1000L).toInt() + 1
            statusView?.text = L.tr("गिनती: $sec", "Countdown: $sec")
            if (sec < lastCount && sec <= 5) { lastCount = sec; say("$sec", true); fx("train_approach", 0.7f) }
            return
        }
        if (lastCount != 0 && status == "racing") { lastCount = 0; say(L.tr("चलो!", "Go!"), true); fx("train_horn", 0.7f) }

        // घटनाएँ: फिसलना, बूस्ट, फ़िनिश
        val ev = j.optJSONArray("events")
        if (ev != null) for (i in 0 until ev.length()) {
            val e = ev.getJSONObject(i)
            val n = e.optInt("n")
            if (n <= lastSeq) continue
            lastSeq = n
            val mine = e.optString("who") == "you"
            val who = e.optString("name")
            when (e.optString("type")) {
                "skid" -> { fx("train_brake_clunk", 0.8f); say(if (mine) L.tr("आप मोड़ पर फिसल गए! गति आधी रह गई.", "You skidded on the curve! Your speed was halved.") else L.tr("$who मोड़ पर फिसल गया!", "$who skidded on the curve!"), false) }
                "boost" -> { fx(if (veh().id.contains("bike")) "bike_boost" else "train_horn", 0.5f); say(if (mine) L.tr("बूस्ट चालू!", "Boost on!") else L.tr("$who ने बूस्ट लिया!", "$who used boost!"), false) }
                "finish" -> say(if (mine) L.tr("आप पहले फ़िनिश पर पहुँचे!", "You reached the finish first!") else L.tr("$who पहले पहुँच गया.", "$who reached the finish first."), false)
                "left" -> if (!mine) say(L.tr("$who रेस छोड़कर चला गया.", "$who left the race."), false)
                "slap" -> { fx("slap_sound", 1f); if (e.optBoolean("toYou")) { buzz(); say(L.tr("$who ने आपको थप्पड़ मारा!", "$who slapped you!"), false) } else say(L.tr("$who ने ${e.optString("toName")} को थप्पड़ मारा!", "$who slapped ${e.optString("toName")}!"), false) }
                "patch_used" -> if (e.optBoolean("toYou")) say(L.tr("चेतावनी! $who ने आप पर दुर्घटना पैच लगाया है.", "Warning! $who used an Accident Patch on you."), true) else if (!mine) say(L.tr("$who ने ${e.optString("toName")} पर दुर्घटना पैच लगाया.", "$who used an Accident Patch on ${e.optString("toName")}."), false)
                "puncture" -> { if (veh().id.contains("bike")) fx("train_penalty", 1f) else Synth.play("pin", 0f, 1f); if (e.optBoolean("toYou")) { buzz(); say(L.tr("चेतावनी! $who ने आपकी बाइक पंचर कर दी. गति बहुत घट गई.", "Warning! $who punctured your bike. Your speed has dropped a lot."), true) } else if (!mine) say(L.tr("$who ने ${e.optString("toName")} की बाइक पंचर की.", "$who punctured ${e.optString("toName")}'s bike."), false) }
                "accident" -> { bikeFx("heavy_bike_crash", "crash"); say(if (mine) L.tr("टक्कर! आपकी बाइक गिर गई. वर्कशॉप में मरम्मत कराइए.", "Crash! Your bike went down. Repair it at the workshop.") else L.tr("$who की बाइक टकराकर गिर गई.", "$who's bike crashed."), true) }
                "bump" -> if (mine) { fx("train_brake_clunk", 0.5f); say(L.tr("स्पीड ब्रेकर!", "Speed breaker!"), false) }
                "fuel_low" -> if (mine) say(L.tr("ईंधन कम है.", "Fuel is low."), false)
                "fuel_empty" -> if (mine) { bikeFx("engine_sputter", "khatpat"); say(L.tr("चेतावनी! ईंधन ख़त्म. टक्कर से बचने के लिए पंद्रह सेकंड में रेस से बाहर निकलिए!", "Warning! Out of fuel. Exit the race within fifteen seconds to avoid a collision!"), true) } else say(L.tr("$who का ईंधन ख़त्म हो गया.", "$who ran out of fuel."), false)
                "crash" -> { bikeFx("heavy_bike_crash", "crash"); val pt = e.optJSONArray("parts"); val ps = if (pt == null) "" else (0 until pt.length()).joinToString(", ") { pt.getString(it) }
                    say(if (mine) L.tr("टक्कर! बिगड़े पुर्ज़े: $ps. वर्कशॉप में मरम्मत कराइए.", "Collision! Destroyed parts: $ps. Repair at the workshop.") else L.tr("$who की गाड़ी टकरा गई.", "$who's vehicle crashed."), true) }
            }
        }

        // मोड़ की चेतावनी
        for ((idx, c) in curves.withIndex()) {
            val d = c - pos
            if (d in 0.0..150.0 && told.add("c${idx}a")) say(L.tr("आगे मोड़, डेढ़ सौ मीटर. गति कम कीजिए.", "Curve ahead, 150 metres. Slow down."), true)
            if (d in 0.0..60.0 && told.add("c${idx}b")) { fx("train_penalty", 0.8f); say(L.tr("मोड़! ब्रेक!", "Curve! Brake!"), true) }
        }

        // स्थान और आगे-पीछे, हर 7 सेकंड में
        val now = System.currentTimeMillis()
        val total = 1 + (others?.length() ?: 0)
        var lead = 0.0
        var hasOther = false
        if (others != null) for (i in 0 until others.length()) {
            val p = others.getJSONObject(i).optDouble("pos")
            if (!hasOther || p > lead) { lead = p; hasOther = true }
        }
        val gap = if (hasOther) pos - lead else 0.0
        val line = L.tr(
            "दूरी ${pos.toInt()} मीटर, गति $kmh किलोमीटर प्रति घंटा. आप $total में से ${j.optInt("rank")} स्थान पर हैं. " + (if (!hasOther) "" else if (gap >= 0) "आप सबसे आगे ${gap.toInt()} मीटर की बढ़त पर हैं." else "आगे वाले से ${(-gap).toInt()} मीटर पीछे हैं.") + " बूस्ट " + (if (you.optBoolean("boostReady")) "तैयार." else "तैयार नहीं."),
            "Distance ${pos.toInt()} metres, speed $kmh km per hour. You are number ${j.optInt("rank")} of $total. " + (if (!hasOther) "" else if (gap >= 0) "You lead by ${gap.toInt()} metres." else "You trail the leader by ${(-gap).toInt()} metres.") + " Boost " + (if (you.optBoolean("boostReady")) "ready." else "not ready.")
        )
        val fuelTxt = L.tr(" ईंधन ${you.optDouble("fuel")} लीटर.", " Fuel ${you.optDouble("fuel")} litres.")
        statusView?.text = line + fuelTxt
        if (status == "racing" && now - lastGap > 7000) { lastGap = now; say(line + fuelTxt, false) }
        val evac = you.optInt("evacLeft")
        if (you.optBoolean("stalled") && !you.optBoolean("crashed") && evac in 1..14 && evac != lastEvac) {
            lastEvac = evac
            fx("train_approach", 0.7f)
            if (evac == 10 || evac == 5) say(L.tr("$evac सेकंड बाक़ी. रेस से बाहर निकलिए!", "$evac seconds left. Exit the race!"), true)
        }

        if (status == "done" && !finished) {
            finished = true
            handler.removeCallbacksAndMessages(null)
            stopEngine()
            val won = j.optString("winner") == "you"
            fx(if (won) "win" else "train_penalty", 0.9f)
            val res = j.optJSONArray("results")
            val sb = StringBuilder()
            if (res != null) for (i in 0 until res.length()) {
                val o = res.getJSONObject(i)
                val tm = if (o.optBoolean("finished")) L.tr("${o.optDouble("time")} सेकंड", "${o.optDouble("time")} seconds") else L.tr("पूरी नहीं की", "did not finish")
                val place = listOf(L.tr("पहला", "1st"), L.tr("दूसरा", "2nd"), L.tr("तीसरा", "3rd"), L.tr("चौथा", "4th")).getOrElse(i) { "${i + 1}" }
                val w = o.optInt("streak")
                val row = if (w >= 2) L.tr(", लगातार $w जीत", ", $w wins in a row") else ""
                sb.append("$place: ${o.optString("name")}, $tm$row\n")
            }
            val bonus = j.optInt("bonus")
            if (bonus > 0) sb.append(L.tr("लगातार जीत का बोनस $bonus रुपये.\n", "Winning streak bonus: $bonus rupees.\n"))
            val txt = (if (won) L.tr("बधाई हो, आप जीत गए!", "Congratulations, you won!") else L.tr("इस बार ${j.optString("winnerName")} जीता. अगली बार!", "${j.optString("winnerName")} won this time. Better luck next time!")) + "\n" + sb.toString()
            say(txt.replace("\n", ". "), true)
            content.removeAllViews()
            title(L.tr("रेस ख़त्म", "Race over"))
            info(txt)
            button(L.tr("मेन्यू पर वापस", "Back to the menu"), "back") { leaveAndClose() }
        }
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        stopEngine()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
