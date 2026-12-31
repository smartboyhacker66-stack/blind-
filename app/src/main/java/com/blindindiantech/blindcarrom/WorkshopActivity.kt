package com.blindindiantech.blindcarrom

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/** वर्कशॉप: पुर्ज़े ख़रीदिए और बिगड़ी गाड़ी की मरम्मत कराइए. मरम्मत के बाद गाड़ी ROAD_READY हो जाती है. */
class WorkshopActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private lateinit var root: LinearLayout
    private var busy = false
    private var parts: JSONObject = JSONObject()
    private var mine: JSONObject = JSONObject()
    private var damaged: JSONObject = JSONObject()
    private var loaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this)
        Net.init(this)
        TtsRouter.init(this)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = (20 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)
        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
        render()
        refresh()
    }

    private fun speak(text: String) = TtsRouter.speak("announce", text, true)
    private fun receipt(text: String) { speak(text); Ui.receipt(this, text) }

    private fun text(s: String, size: Float = 17f, bold: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = s
        tv.textSize = size
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD)
        tv.isFocusable = true
        tv.setPadding(0, 8, 0, 8)
        root.addView(tv)
        return tv
    }

    private fun btn(s: String, key: String = "start", click: () -> Unit) {
        val b = Button(this)
        b.text = s
        b.minimumHeight = (60 * resources.displayMetrics.density).toInt()
        b.setOnClickListener { Fx.press(this, key); click() }
        root.addView(b)
    }

    private fun label(id: String): String = parts.optJSONObject(id)?.optString("label") ?: id

    private fun refresh() {
        if (Net.token == null) { loaded = true; render(); return }
        Net.bg({ Net.call("GET", "/api/parts") }, { r ->
            if (!destroyed) {
                if (r.ok && r.json != null) {
                    parts = r.json.optJSONObject("parts") ?: JSONObject()
                    mine = r.json.optJSONObject("mine") ?: JSONObject()
                    damaged = r.json.optJSONObject("damaged") ?: JSONObject()
                    fuel = r.json.optJSONObject("fuel") ?: JSONObject()
                }
                loaded = true
                Wallet.pull(this) { if (!destroyed) render() }
            }
        })
    }

    private val vehNames = listOf(
        "bike_nimble" to ("निम्बल बाइक" to "Nimble bike"), "bike_sprint" to ("स्प्रिंट बाइक" to "Sprint bike"),
        "bike_cruiser" to ("क्रूज़र बाइक" to "Cruiser bike"), "car_sedan" to ("सेडान कार" to "Sedan car"),
        "car_sport" to ("स्पोर्ट कार" to "Sport car"), "car_heavy" to ("भारी कार" to "Heavy car"),
        "car_petrol" to ("VIP कार" to "VIP car"), "vip_super_bike" to ("VIP सुपर बाइक" to "VIP super bike")
    )
    private var fuel: JSONObject = JSONObject()
    private val FUEL_PRICE_STD = 50
    private val FUEL_PRICE_HEAVY = 900
    private var litres = 1
    private var quoteItems = ArrayList<Pair<String, Int>>()

    private fun vname(id: String): String = vehNames.firstOrNull { it.first == id }?.second?.let { L.tr(it.first, it.second) } ?: id

    private fun ownedVehicles(): List<String> {
        val owned = (getSharedPreferences("blindcarrom", Context.MODE_PRIVATE).getString("owned_items", "") ?: "").split(",")
        return vehNames.map { it.first }.filter { it == "bike_nimble" || ("veh_$it") in owned || (it == "vip_super_bike" && "vip_super_bike" in owned) || damaged.has(it) }
    }

    private fun fuelOf(vid: String): Double = if (vid == "vip_super_bike") fuel.optDouble("heavy", 0.0) else fuel.optDouble("standard", 0.0)

    private fun render() {
        root.removeAllViews()
        val head = text(L.tr("वर्कशॉप", "Workshop"), 24f, true)
        head.postDelayed({ head.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        text(L.tr("आपके पास ${Wallet.local(this)} गेम रुपये हैं.", "You have ${Wallet.local(this)} game rupees."))
        if (Net.token == null) { text(L.tr("वर्कशॉप के लिए पहले लॉगिन कीजिए.", "Sign in first to use the workshop.")); btn(L.tr("वापस", "Back"), "back") { finish() }; return }
        if (!loaded) text(L.tr("जानकारी आ रही है...", "Loading..."))
        else {
            text(L.tr("कौन सी गाड़ी लेकर आए हैं? चुनिए.", "Which vehicle did you bring? Choose one."), 20f, true)
            for (vid in ownedVehicles()) {
                val arr = damaged.optJSONArray(vid)
                val bad = arr != null && arr.length() > 0
                val st = if (bad) L.tr("बिगड़ी हुई", "damaged") else L.tr("ठीक", "fine")
                val f = "%.1f".format(fuelOf(vid))
                btn(L.tr("${vname(vid)}: $st, पेट्रोल $f लीटर", "${vname(vid)}: $st, fuel $f litres")) { vehicleScreen(vid) }
            }
            text(L.tr("पुर्ज़े ख़ुद ख़रीदें (वैकल्पिक)", "Buy parts yourself (optional)"), 20f, true)
            val pk = parts.keys()
            while (pk.hasNext()) {
                val id = pk.next()
                val p = parts.optJSONObject(id) ?: continue
                val have = mine.optInt(id, 0)
                btn(L.tr("${p.optString("label")}, ${p.optInt("price")} गेम रुपये (आपके पास $have)", "${p.optString("label")}, ${p.optInt("price")} game rupees (you have $have)")) { buyPart(id) }
            }
        }
        btn(L.tr("वापस", "Back"), "back") { finish() }
    }

    // ---------- एक गाड़ी: मरम्मत और पेट्रोल ----------
    private fun vehicleScreen(vid: String) {
        root.removeAllViews()
        text(vname(vid), 24f, true)
        val arr = damaged.optJSONArray(vid)
        val bad = arr != null && arr.length() > 0
        val names = if (bad) (0 until arr!!.length()).joinToString(", ") { label(arr.getString(it)) } else ""
        val info = text(if (bad) L.tr("यह गाड़ी चलने लायक़ नहीं है. बिगड़े पुर्ज़े: $names.", "This vehicle cannot run. Damaged parts: $names.") else L.tr("यह गाड़ी ठीक है.", "This vehicle is fine."))
        info.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        text(L.tr("पेट्रोल: ${"%.1f".format(fuelOf(vid))} लीटर.", "Fuel: ${"%.1f".format(fuelOf(vid))} litres."))
        speak(info.text.toString())
        if (bad) btn(L.tr("मैकेनिक, गाड़ी ले जाओ, ठीक करके लाओ", "Mechanic, take the vehicle, repair it and bring it back")) { repairAuto(vid) }
        btn(L.tr("पेट्रोल भरवाइए", "Fill petrol")) { petrolScreen(vid) }
    btn(L.tr("बैटरी और चार्जिंग", "Battery and charging")) { batteryScreen(vid) }
        btn(L.tr("दूसरी गाड़ी चुनिए", "Choose another vehicle"), "back") { render() }
    }

    private fun repairAuto(vid: String) {
        if (busy) return
        busy = true
        Net.bg({ Net.call("POST", "/api/workshop/repair", JSONObject().put("vehicle", vid).put("quote", true)) }, { r ->
            if (destroyed) return@bg
            if (!r.ok || r.json == null) { busy = false; speak(if (r.error == "vip_required") L.tr("इस गाड़ी के पुर्ज़े सिर्फ़ VIP के लिए हैं.", "These parts are for VIP only.") else L.tr("कुछ गड़बड़ हुई.", "Something went wrong.")); return@bg }
            val arr = r.json.optJSONArray("items")
            val items = ArrayList<Pair<String, Int>>()
            if (arr != null) for (i in 0 until arr.length()) { val o = arr.getJSONObject(i); items.add(Pair(o.optString("label"), o.optInt("price"))) }
            val total = r.json.optInt("total")
            workSequence(vid, items, total)
        })
    }

    private fun workSequence(vid: String, items: List<Pair<String, Int>>, total: Int) {
        root.removeAllViews()
        text(L.tr("मैकेनिक काम कर रहा है", "The mechanic is working"), 24f, true)
        val st = text("")
        st.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        fun at(ms: Long, msg: String, snd: (() -> Unit)?) { handler.postDelayed({ if (!destroyed) { speak(msg); snd?.invoke() } }, ms) }
        later(0, L.tr("मैकेनिक: सर साहब, गाड़ी मैं ले जाता हूँ, बढ़िया ठीक करके लाता हूँ.", "Mechanic: Sir, I will take the vehicle and bring it back repaired."), { Sfx.play("engine_rev_success", 0.9f) })
        at(3500, L.tr("वर्कशॉप के अंदर गाड़ी की जाँच हो रही है.", "Inspecting the vehicle inside the workshop."), { Sfx.play("wrench_turning", 0.9f) })
        at(5600, L.tr("हथौड़ा चल रहा है.", "Hammering."), { Sfx.play("hammer_strike", 0.9f) })
        at(7200, L.tr("पुर्ज़े लग रहे हैं.", "Fitting the parts."), { Sfx.play("pneumatic_drill", 0.9f) })
        at(9200, L.tr("मैकेनिक गाड़ी चलाकर वापस ला रहा है.", "The mechanic is driving the vehicle back."), { Sfx.play("engine_rev_success", 0.9f) })
        handler.postDelayed({ if (!destroyed) invoiceScreen(vid, items, total) }, 12000)
    }

    private fun invoiceScreen(vid: String, items: List<Pair<String, Int>>, total: Int) {
        root.removeAllViews()
        text(L.tr("बिल", "Invoice"), 24f, true)
        val box = text("")
        box.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        Synth.play("khatpat")
        val sb = StringBuilder()
        var t = 500L
        for ((i, item) in items.withIndex()) {
            val line = "${i + 1}. ${item.first}: ₹${item.second}"
            handler.postDelayed({ if (!destroyed) { sb.append(line).append('\n'); box.text = sb.toString().trim(); Synth.play("khatpat"); speak(line) } }, t)
            t += 1100
        }
        handler.postDelayed({
            if (destroyed) return@postDelayed
            val s = L.tr("कुल: ₹$total", "Total: ₹$total")
            sb.append(s); box.text = sb.toString(); Synth.play("khatpat"); speak(s)
            btn(L.tr("भुगतान करें: ₹$total", "Pay ₹$total")) { payRepair(vid, total) }
            btn(L.tr("अभी नहीं", "Not now"), "back") { speak(L.tr("भुगतान नहीं हुआ. गाड़ी अभी बिगड़ी है.", "Not paid. The vehicle is still damaged.")); refresh() }
        }, t + 200)
    }

    private fun payRepair(vid: String, total: Int) {
        val have = Wallet.local(this)
        val msg = L.tr("₹$total का भुगतान करें? आपके पास ₹$have हैं.", "Pay ₹$total? You have ₹$have.")
        speak(msg)
        android.app.AlertDialog.Builder(this).setTitle(L.tr("भुगतान", "Pay")).setMessage(msg)
            .setPositiveButton(L.tr("भुगतान करें", "Pay")) { _, _ ->
                Net.bg({ Net.call("POST", "/api/workshop/repair", JSONObject().put("vehicle", vid).put("auto", true)) }, { r ->
                    if (destroyed) return@bg
                    if (r.ok) { Sfx.play("cash_register", 1f); receipt(L.tr("भुगतान हो गया. ${vname(vid)} तैयार है, ROAD_READY.", "Paid. ${vname(vid)} is ready, ROAD_READY.")); Wallet.pull(this) { }; refresh() }
                    else speak(if (r.code == 402) L.tr("गेम रुपये कम हैं.", "Not enough game rupees.") else L.tr("कुछ गड़बड़ हुई.", "Something went wrong."))
                })
            }
            .setNegativeButton(L.tr("अभी नहीं", "Not now")) { _, _ -> speak(L.tr("भुगतान नहीं हुआ.", "Not paid.")); refresh() }
            .show()
    }

    // ---------- पेट्रोल ----------
    private fun batteryScreen(vid: String) {
    root.removeAllViews()
    text(L.tr("बैटरी और चार्जिंग", "Battery and charging"), 24f, true)
    text(L.tr("अपनी बैटरी हो तो मुफ़्त चार्ज होगी. न हो तो मैकेनिक ₹100 की नई बैटरी लगाएगा और बिल देगा.", "If you own a battery it is charged free. If not, the mechanic fits a new ₹100 battery and bills you."))
    btn(L.tr("बैटरी चार्ज कीजिए", "Charge the battery")) { chargeBattery(vid) }
    btn(L.tr("₹100 की बैटरी खरीदिए (स्टॉक में रखने के लिए)", "Buy a ₹100 battery to keep in stock")) { buyBattery(vid) }
    btn(L.tr("₹3000 में बैटरी इंजन अपग्रेड (3000 km तक चलेगी)", "Battery engine upgrade for ₹3000 (runs 3000 km)")) { upgradeEngine(vid) }
    btn(L.tr("पीछे", "Back"), "back") { vehicleScreen(vid) }
}

private fun later(ms: Long, msg: String, snd: (() -> Unit)?) { handler.postDelayed({ if (!destroyed) { speak(msg); snd?.invoke() } }, ms) }

private fun chargeBattery(vid: String) {
    Net.bg({ Net.call("POST", "/api/battery/charge", JSONObject()) }, { r ->
        if (!destroyed) {
            if (r.ok) {
                val cost = r.json?.optInt("cost", 0) ?: 0
                later(0, L.tr("मैकेनिक: आइए, बैटरी चार्ज कर देता हूँ.", "Mechanic: Come on, I will charge the battery."), null)
                later(2500, L.tr("मैकेनिक: इंजन क्यों फाड़ रहा है? ज़रा ध्यान से चला!", "Mechanic: Why are you tearing up the engine? Drive carefully!"), { Sfx.play("thud", 0.9f) })
                later(5000, if (cost > 0) L.tr("नई बैटरी लगी. बिल ₹$cost. भुगतान हो गया.", "New battery fitted. Bill ₹$cost. Paid.") else L.tr("बैटरी चार्ज हो गई. कोई खर्च नहीं.", "Battery charged. No charge."), null)
            } else {
                speak(L.tr("चार्ज नहीं हुआ. पैसे कम हैं.", "Charging failed. Not enough money."))
            }
        }
    })
}

private fun buyBattery(vid: String) {
    Net.bg({ Net.call("POST", "/api/battery/buy", JSONObject()) }, { r ->
        if (!destroyed) receipt(if (r.ok) L.tr("बैटरी खरीद ली गई और स्टॉक में जुड़ गई.", "Battery bought and added to your stock.") else L.tr("बैटरी नहीं खरीदी जा सकी. पैसे कम हैं.", "Battery could not be bought. Not enough money."))
    })
}

private fun upgradeEngine(vid: String) {
    Net.bg({ Net.call("POST", "/api/battery/engine", JSONObject()) }, { r ->
        if (!destroyed) receipt(if (r.ok) L.tr("बैटरी इंजन लग गया. अब 3000 km तक चलेगी.", "Battery engine fitted. It now runs 3000 km.") else L.tr("अपग्रेड नहीं हो सका. पैसे कम हैं या पहले से लगा है.", "Upgrade failed. Not enough money, or it is already fitted."))
    })
}
private fun petrolScreen(vid: String) {
        root.removeAllViews()
        val heavy = vid == "vip_super_bike"
        val price = if (heavy) FUEL_PRICE_HEAVY else FUEL_PRICE_STD
        text(L.tr("पेट्रोल पंप: ${vname(vid)}", "Petrol pump: ${vname(vid)}"), 24f, true)
        text(L.tr(if (heavy) "यह VIP बाइक सिर्फ़ भारी ईंधन पीती है. ₹$price प्रति लीटर." else "₹$price प्रति लीटर.", if (heavy) "This VIP bike runs only on heavy fuel. ₹$price per litre." else "₹$price per litre."))
        val ask = "Sir, kitna petrol daalna hai?"
        text("\"$ask\"", 20f, true)
        val amt = text("", 28f, true)
        fun upd() { amt.text = L.tr("$litres लीटर = ₹${litres * price}", "$litres litres = ₹${litres * price}"); amt.contentDescription = amt.text }
        litres = litres.coerceIn(1, 200); upd()
        btn(L.tr("एक लीटर बढ़ाइए", "Add one litre")) { if (litres < 200) litres++;  upd(); speak(amt.text.toString()) }
        btn(L.tr("एक लीटर घटाइए", "Remove one litre")) { if (litres > 1) litres--;  upd(); speak(amt.text.toString()) }
        btn(L.tr("दस लीटर बढ़ाइए", "Add ten litres")) { litres = minOf(200, litres + 10);  upd(); speak(amt.text.toString()) }
        btn(L.tr("पेट्रोल डलवाइए", "Pour the petrol")) { pour(vid, price) }
        btn(L.tr("पीछे", "Back"), "back") { vehicleScreen(vid) }
        handler.postDelayed({ if (!destroyed) speak(ask) }, 400)
    }

    private fun pour(vid: String, price: Int) {
        if (busy) return
        val cost = litres * price
        if (Wallet.local(this) < cost) { speak(L.tr("पैसे कम हैं. ₹$cost चाहिए. कम लीटर चुनिए.", "Not enough money. It costs ₹$cost. Choose fewer litres.")); Synth.play("empty"); return }
        busy = true
        val kind = if (vid == "vip_super_bike") "heavy" else "standard"
        val n = litres
        Net.bg({ Net.call("POST", "/api/fuel/buy", JSONObject().put("kind", kind).put("litres", n)) }, { r ->
            if (destroyed) return@bg
            if (!r.ok) { busy = false; speak(if (r.code == 402) L.tr("गेम रुपये कम हैं.", "Not enough game rupees.") else L.tr("कुछ गड़बड़ हुई.", "Something went wrong.")); return@bg }
            speak(L.tr("नोज़ल लगा दिया. पेट्रोल डल रहा है.", "Nozzle in. Pouring petrol."))
            
            val total = (n * 900L).coerceAtMost(8000L)
            var t = 600L
            while (t < total) { handler.postDelayed({ if (!destroyed) Synth.play("fuel", 0f, 0.9f) }, t); t += 900 }
            handler.postDelayed({
                busy = false
                if (!destroyed) {  Sfx.play("cash_register", 1f); receipt(L.tr("$n लीटर डल गया. ₹$cost कट गए.", "$n litres poured. ₹$cost deducted.")); Wallet.pull(this) { }; refresh() }
            }, total + 800)
        })
    }

    private fun buyPart(id: String) {
        if (busy) return
        busy = true
        Sfx.play("cash_register", 0.8f)
        Net.bg({ Net.call("POST", "/api/parts/buy", JSONObject().put("part", id)) }, { r ->
            busy = false
            if (!destroyed) {
                if (r.ok) receipt(L.tr("${label(id)} ख़रीदा. इनवॉइस ${r.json?.optString("invoice") ?: ""}.", "${label(id)} bought. Invoice ${r.json?.optString("invoice") ?: ""}."))
                else speak(if (r.code == 402) L.tr("गेम रुपये कम हैं.", "Not enough game rupees.") else if (r.error == "vip_required") L.tr("यह पुर्ज़ा सिर्फ़ VIP के लिए है.", "This part is for VIP only.") else L.tr("कुछ गड़बड़ हुई.", "Something went wrong."))
                refresh()
            }
        })
    }

    private fun repair(vid: String) {
        if (busy) return
        busy = true
        Net.bg({ Net.call("POST", "/api/workshop/repair", JSONObject().put("vehicle", vid)) }, { r ->
            if (destroyed) return@bg
            if (!r.ok) {
                busy = false
                val missing = r.json?.optJSONArray("missing")
                val ms = if (missing == null) "" else (0 until missing.length()).joinToString(", ") { label(missing.getString(it)) }
                speak(if (r.error == "parts_missing") L.tr("पहले ये पुर्ज़े ख़रीदिए: $ms.", "Buy these parts first: $ms.") else if (r.code == 402) L.tr("गेम रुपये कम हैं.", "Not enough game rupees.") else L.tr("कुछ गड़बड़ हुई.", "Something went wrong."))
                return@bg
            }
            val inv = r.json?.optString("invoice") ?: ""
            // मरम्मत की आवाज़ों का क्रम: रिंच, हथौड़ा, ड्रिल, फिर इंजन चालू
            Sfx.play("wrench_turning", 0.9f)
            handler.postDelayed({ Sfx.play("hammer_strike", 0.9f) }, 1900)
            handler.postDelayed({ Sfx.play("pneumatic_drill", 0.9f) }, 3500)
            handler.postDelayed({ Sfx.play("engine_rev_success", 0.9f) }, 5200)
            handler.postDelayed({
                busy = false
                if (!destroyed) { speak(L.tr("मरम्मत पूरी. $vid अब ROAD_READY है. इनवॉइस $inv.", "Repair done. $vid is now ROAD_READY. Invoice $inv.")); refresh() }
            }, 8300)
        })
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
