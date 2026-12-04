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
                }
                loaded = true
                Wallet.pull(this) { if (!destroyed) render() }
            }
        })
    }

    private fun render() {
        root.removeAllViews()
        val head = text(L.tr("वर्कशॉप", "Workshop"), 24f, true)
        head.postDelayed({ head.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        text(L.tr("आपके पास ${Wallet.local(this)} गेम रुपये हैं.", "You have ${Wallet.local(this)} game rupees."))
        if (Net.token == null) { text(L.tr("वर्कशॉप के लिए पहले लॉगिन कीजिए.", "Sign in first to use the workshop.")); btn(L.tr("वापस", "Back"), "back") { finish() }; return }
        if (!loaded) text(L.tr("जानकारी आ रही है...", "Loading..."))
        else {
            val dk = damaged.keys()
            var any = false
            while (dk.hasNext()) {
                val vid = dk.next()
                val arr = damaged.optJSONArray(vid) ?: continue
                if (arr.length() == 0) continue
                any = true
                val names = (0 until arr.length()).joinToString(", ") { label(arr.getString(it)) }
                text(L.tr("बिगड़ी गाड़ी: $vid. ज़रूरी पुर्ज़े: $names.", "Damaged vehicle: $vid. Parts needed: $names."))
                btn(L.tr("$vid की मरम्मत कराएँ", "Repair $vid")) { repair(vid) }
            }
            if (!any) text(L.tr("कोई गाड़ी बिगड़ी नहीं है. सब ROAD_READY है.", "No vehicle is damaged. Everything is ROAD_READY."))
            text(L.tr("पुर्ज़े ख़रीदें", "Buy parts"), 20f, true)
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

    private fun buyPart(id: String) {
        if (busy) return
        busy = true
        Sfx.play("cash_register", 0.8f)
        Net.bg({ Net.call("POST", "/api/parts/buy", JSONObject().put("part", id)) }, { r ->
            busy = false
            if (!destroyed) {
                if (r.ok) speak(L.tr("${label(id)} ख़रीदा. इनवॉइस ${r.json?.optString("invoice") ?: ""}.", "${label(id)} bought. Invoice ${r.json?.optString("invoice") ?: ""}."))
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
