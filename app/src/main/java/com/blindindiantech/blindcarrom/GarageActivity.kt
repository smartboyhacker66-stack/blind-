package com.blindindiantech.blindcarrom

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/** बाइक की हालत: पेट्रोल, बिगड़े पुर्ज़े और ट्यूनिंग. सब कुछ इसी फ़ोन में (ऑफ़लाइन) रहता है. */
object BikeState {
    private const val P = "blindcarrom"
    const val TANK_L = 15.0
    const val KM_PER_L = 500.0
    const val PRICE_L = 105
    val PARTS = listOf("engine", "tyres", "brakes", "body", "chain")
    val BASE = mapOf("engine" to 800, "tyres" to 300, "brakes" to 250, "body" to 400, "chain" to 150)
    fun name(p: String) = when (p) {
        "engine" -> L.tr("इंजन", "engine"); "tyres" -> L.tr("टायर", "tyres"); "brakes" -> L.tr("ब्रेक", "brakes")
        "body" -> L.tr("ढाँचा", "body"); else -> L.tr("चेन", "chain")
    }
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(P, Context.MODE_PRIVATE)
    fun fuel(c: Context): Double = sp(c).getFloat("bike_fuel", 2f).toDouble()
    fun setFuel(c: Context, v: Double) = sp(c).edit().putFloat("bike_fuel", v.coerceIn(0.0, TANK_L).toFloat()).apply()
    fun dmg(c: Context, part: String): Int = sp(c).getInt("bike_dmg_$part", 0)
    fun setDmg(c: Context, part: String, v: Int) = sp(c).edit().putInt("bike_dmg_$part", v.coerceIn(0, 100)).apply()
    fun speedLvl(c: Context): Int = sp(c).getInt("bike_speed_lvl", 0)
    fun setSpeedLvl(c: Context, v: Int) = sp(c).edit().putInt("bike_speed_lvl", v).apply()
    fun tuned(c: Context): Boolean = sp(c).getBoolean("bike_tuned", false)
    fun setTuned(c: Context, v: Boolean) = sp(c).edit().putBoolean("bike_tuned", v).apply()
    fun damagedParts(c: Context): List<String> = PARTS.filter { dmg(c, it) > 0 }
    fun maxKmh(c: Context): Float = (80f + 15f * speedLvl(c) + (if (tuned(c)) 10f else 0f)) * (1f - 0.35f * dmg(c, "engine") / 100f)
    fun rangeKm(c: Context): Int = (fuel(c) * KM_PER_L).toInt()
}

/** mode "garage": रास्ते के किनारे का गैराज (जाँच, हथौड़ा, रिंच, बिल, भुगतान). mode "petrol": पेट्रोल पंप. */
class GarageActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private lateinit var root: LinearLayout
    private var status: TextView? = null
    private var mode = "garage"
    private var wantSpeed = false
    private var wantTune = false
    private var litres = 1
    private var working = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this); TtsRouter.init(this)
        mode = intent.getStringExtra("mode") ?: "garage"
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 20)
        root.setPadding(pad, pad, pad, pad)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        if (mode == "petrol") petrolScreen() else garageIntro()
    }

    private fun say(s: String, flush: Boolean = true) = Ui.say(this, status ?: root, s, flush)
    private fun receipt(s: String) { say(s); Ui.receipt(this, s) }
    private fun later(ms: Long, f: () -> Unit) { handler.postDelayed({ if (!destroyed) f() }, ms) }
    private fun clear() { root.removeAllViews(); status = null }
    private fun live(s: String): TextView {
        val t = Ui.text(this, root, s, 18f)
        t.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        status = t
        return t
    }
    private fun wallet() = Wallet.local(this)

    // ---------- गैराज ----------
    private fun garageIntro() {
        clear()
        Ui.text(this, root, L.tr("रोडसाइड गैराज", "Roadside garage"), 24f, true)
        val bad = BikeState.damagedParts(this)
        val line = if (bad.isEmpty()) L.tr("मैकेनिक: बाइक में कोई ख़राबी नहीं मिली. चाहें तो ट्यूनिंग करवाइए.", "Mechanic: no damage found. You can still get tuning done.")
        else L.tr("मैकेनिक जाँच करेगा. बिगड़े पुर्ज़े: ", "The mechanic will inspect. Damaged parts: ") + bad.joinToString(", ") { BikeState.name(it) + " " + BikeState.dmg(this, it) + "%" }
        live(line)
        Ui.text(this, root, L.tr("बटन दबाकर चुनिए, ख़रीदना नहीं पड़ेगा. मैकेनिक बिल में जोड़ देगा.", "Choose what you want. Nothing is bought now; the mechanic adds it to the bill."))
        lateinit var bSpeed: Button
        lateinit var bTune: Button
        fun labels() {
            val sp = L.tr("स्पीड अपग्रेड", "Speed upgrade") + ": " + (if (wantSpeed) L.tr("चुना हुआ", "selected") else L.tr("नहीं चुना", "not selected"))
            val tu = L.tr("परफ़ॉर्मेंस ट्यूनिंग", "Performance tuning") + ": " + (if (wantTune) L.tr("चुना हुआ", "selected") else L.tr("नहीं चुना", "not selected"))
            bSpeed.text = sp; bSpeed.contentDescription = sp; bTune.text = tu; bTune.contentDescription = tu
        }
        bSpeed = Ui.button(this, root, "") { wantSpeed = !wantSpeed; Synth.play("click"); labels(); say(bSpeed.text.toString()) }
        bTune = Ui.button(this, root, "") { wantTune = !wantTune; Synth.play("click"); labels(); say(bTune.text.toString()) }
        labels()
        Ui.button(this, root, L.tr("काम शुरू कराइए", "Start the work")) { startWork() }
        Ui.button(this, root, L.tr("बाहर निकलिए", "Leave the garage")) { finish() }
        say(line)
    }

    private fun startWork() {
        if (working) return
        working = true
        clear()
        Ui.text(this, root, L.tr("मैकेनिक काम कर रहा है", "The mechanic is working"), 24f, true)
        val t = live(L.tr("जाँच हो रही है.", "Inspecting."))
        val bad = BikeState.damagedParts(this)
        var at = 0L
        fun step(ms: Long, msg: String, snd: String?) { val a = at; later(a) { t.text = msg; say(msg); if (snd != null) Synth.play(snd, 0f, 1f) }; at += ms }
        step(2500, L.tr("मैकेनिक बाइक की जाँच कर रहा है.", "The mechanic is inspecting the bike."), "wrench")
        for (p in bad) {
            val nm = BikeState.name(p)
            step(1800, L.tr("$nm खोलकर देख रहा है.", "Opening up the $nm."), "wrench")
            step(1200, L.tr("$nm पर हथौड़ा चल रहा है.", "Hammering the $nm."), "hammer")
            step(1000, L.tr("$nm पर हथौड़ा चल रहा है.", "Hammering the $nm."), "hammer")
            step(1400, L.tr("$nm कस रहा है.", "Tightening the $nm."), "drill")
            step(1000, L.tr("$nm की मरम्मत पूरी.", "$nm repaired."), "ding")
        }
        if (wantTune) { step(2200, L.tr("इंजन की परफ़ॉर्मेंस ट्यूनिंग हो रही है.", "Tuning engine performance."), "wrench"); step(1500, L.tr("ट्यूनिंग पूरी.", "Tuning done."), "drill") }
        if (wantSpeed) { step(2200, L.tr("स्पीड अपग्रेड लग रहा है.", "Fitting the speed upgrade."), "drill"); step(1500, L.tr("अपग्रेड पूरा.", "Upgrade fitted."), "ding") }
        later(at + 300) { invoice(bad) }
    }

    private fun invoice(bad: List<String>) {
        clear()
        Ui.text(this, root, L.tr("बिल", "Invoice"), 24f, true)
        val items = ArrayList<Pair<String, Int>>()
        for (p in bad) items.add(Pair(L.tr("मरम्मत: ", "Repair: ") + BikeState.name(p), (BikeState.BASE[p]!! * BikeState.dmg(this, p) / 100).coerceAtLeast(50)))
        if (wantTune) items.add(Pair(L.tr("परफ़ॉर्मेंस ट्यूनिंग", "Performance tuning"), 500))
        if (wantSpeed) items.add(Pair(L.tr("स्पीड अपग्रेड", "Speed upgrade"), 700 * (BikeState.speedLvl(this) + 1)))
        items.add(Pair(L.tr("मज़दूरी", "Labour"), 100))
        val total = items.sumOf { it.second }
        val box = live("")
        Synth.play("khatpat")
        val sb = StringBuilder()
        var at = 400L
        for ((i, item) in items.withIndex()) {
            val line = "${i + 1}. ${item.first}: ₹${item.second}"
            later(at) { sb.append(line).append('\n'); box.text = sb.toString().trim(); Synth.play("khatpat"); say(line, false) }
            at += 1100
        }
        later(at) { val s = L.tr("कुल: ₹$total", "Total: ₹$total"); sb.append(s); box.text = sb.toString(); Synth.play("khatpat"); say(s, false)
            Ui.button(this, root, L.tr("भुगतान करें: ₹$total", "Pay ₹$total")) { payDialog(items, total) }
            Ui.button(this, root, L.tr("बाहर निकलिए (भुगतान बाद में)", "Leave without paying")) { finish() }
        }
    }

    private fun payDialog(items: List<Pair<String, Int>>, total: Int) {
        val have = wallet()
        val msg = L.tr("₹$total का भुगतान करें? आपके पास ₹$have हैं.", "Pay ₹$total? You have ₹$have.")
        say(msg)
        AlertDialog.Builder(this).setTitle(L.tr("भुगतान", "Pay")).setMessage(msg)
            .setPositiveButton(L.tr("भुगतान करें", "Pay")) { _, _ ->
                if (have < total) { val s = L.tr("पैसे कम हैं. ₹${total - have} और चाहिए.", "Not enough money. You need ₹${total - have} more."); say(s); Synth.play("empty"); return@setPositiveButton }
                Wallet.apply(this, "fine", total)
                Sfx.play("cash_register", 1f)
                for (p in BikeState.PARTS) BikeState.setDmg(this, p, 0)
                if (wantTune) BikeState.setTuned(this, true)
                if (wantSpeed) BikeState.setSpeedLvl(this, BikeState.speedLvl(this) + 1)
                val s = L.tr("भुगतान हो गया. बाइक तैयार है. अब ज़्यादा से ज़्यादा ${BikeState.maxKmh(this).toInt()} किलोमीटर प्रति घंटा.", "Paid. Your bike is ready. Top speed is now ${BikeState.maxKmh(this).toInt()} kilometres per hour.")
                receipt(s); later(9000) { finish() }
            }
            .setNegativeButton(L.tr("अभी नहीं", "Not now")) { _, _ -> say(L.tr("भुगतान नहीं हुआ. बाइक वैसी ही है.", "Not paid. The bike stays as it is.")) }
            .show()
    }

    // ---------- पेट्रोल पंप ----------
    private fun petrolScreen() {
        clear()
        Ui.text(this, root, L.tr("पेट्रोल पंप", "Petrol pump"), 24f, true)
        val room = (BikeState.TANK_L - BikeState.fuel(this)).toInt()
        val info = live(L.tr("टंकी में ${"%.1f".format(BikeState.fuel(this))} लीटर है, यानी लगभग ${BikeState.rangeKm(this)} किलोमीटर. एक लीटर में ठीक पाँच सौ किलोमीटर. पेट्रोल ₹${BikeState.PRICE_L} प्रति लीटर.",
            "Tank has ${"%.1f".format(BikeState.fuel(this))} litres, about ${BikeState.rangeKm(this)} km. One litre gives exactly 500 km. Petrol is ₹${BikeState.PRICE_L} per litre."))
        if (room < 1) { say(L.tr("टंकी लगभग भरी है.", "The tank is nearly full.")); Ui.button(this, root, L.tr("बाहर निकलिए", "Leave")) { finish() }; return }
        litres = litres.coerceIn(1, room)
        val ask = "Sir, kitna petrol daalna hai?"
        Ui.text(this, root, "\"$ask\"", 20f, true)
        val amt = Ui.text(this, root, "", 28f, true)
        fun upd() { amt.text = L.tr("$litres लीटर = ₹${litres * BikeState.PRICE_L}", "$litres litres = ₹${litres * BikeState.PRICE_L}"); amt.contentDescription = amt.text }
        upd()
        Ui.button(this, root, L.tr("एक लीटर बढ़ाइए", "Add one litre")) { if (litres < room) litres++ ; Synth.play("click"); upd(); say(amt.text.toString()) }
        Ui.button(this, root, L.tr("एक लीटर घटाइए", "Remove one litre")) { if (litres > 1) litres--; Synth.play("click"); upd(); say(amt.text.toString()) }
        Ui.button(this, root, L.tr("टंकी फ़ुल कराइए", "Fill the tank")) { litres = room; Synth.play("click"); upd(); say(amt.text.toString()) }
        Ui.button(this, root, L.tr("पेट्रोल डलवाइए", "Pour the petrol")) { pour() }
        Ui.button(this, root, L.tr("बाहर निकलिए", "Leave")) { finish() }
        later(500) { say(ask + " " + info.text) }
    }

    private fun pour() {
        if (working) return
        val cost = litres * BikeState.PRICE_L
        val have = wallet()
        if (have < cost) { say(L.tr("पैसे कम हैं. ₹$cost चाहिए, आपके पास ₹$have हैं. कम लीटर चुनिए.", "Not enough money. It costs ₹$cost and you have ₹$have. Choose fewer litres.")); Synth.play("empty"); return }
        working = true
        say(L.tr("नोज़ल लगा दिया. पेट्रोल डल रहा है.", "Nozzle in. Pouring petrol."))
        Synth.play("click")
        val total = (litres * 900L).coerceAtMost(8000L)
        var t = 600L
        while (t < total) { later(t) { Synth.play("fuel", 0f, 0.9f) }; t += 900 }
        later(total + 800) {
            Synth.play("click"); Sfx.play("cash_register", 1f)
            BikeState.setFuel(this, BikeState.fuel(this) + litres)
            Wallet.apply(this, "fine", cost)
            val s = L.tr("$litres लीटर पेट्रोल डल गया. ₹$cost कट गए. अब ${BikeState.rangeKm(this)} किलोमीटर का पेट्रोल है.", "$litres litres poured. ₹$cost deducted. You now have fuel for ${BikeState.rangeKm(this)} km.")
            receipt(s)
            later(9000) { finish() }
        }
    }

    override fun onDestroy() { destroyed = true; handler.removeCallbacksAndMessages(null); super.onDestroy() }
}
