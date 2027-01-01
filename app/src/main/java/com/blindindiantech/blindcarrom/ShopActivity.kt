package com.blindindiantech.blindcarrom

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/** दुकान: इंजन खरीदना, प्रोमो कोड, और सिक्के को गेम रुपये में बदलना. दुकान चालू या बंद करना एडमिन के हाथ में है. */
class ShopActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private lateinit var root: LinearLayout
    private var offerOn = false
    private var isDeveloper = false
    private val prefs by lazy { getSharedPreferences("blindcarrom", Context.MODE_PRIVATE) }

    private var shopOpen = false
    private var loaded = false
    private var prices: Map<String, Int> = emptyMap()
    private var convOn = false
    private var rate = 5
    private var busy = false
    private var routeList: List<org.json.JSONObject> = emptyList()

    private val catalog = listOf(
        Triple("engine_fast", Pair("तेज़ इंजन", "Fast engine"), Pair("जल्दी रफ़्तार पकड़ता है.", "Picks up speed faster.")),
        Triple("engine_heavy", Pair("भारी इंजन", "Heavy engine"), Pair("ब्रेक ज़्यादा असरदार, जल्दी रुकता है.", "Stronger brakes, stops sooner.")),
        Triple("engine_super", Pair("सुपर इंजन", "Super engine"), Pair("तेज़ पकड़ और ज़्यादा असरदार ब्रेक, दोनों.", "Faster pickup and stronger brakes, both."))
    )

    private val vehicleCatalog = listOf(
        Triple("veh_bike_cruiser", Pair("क्रूज़र बाइक", "Cruiser bike"), Pair("ऊँची रफ़्तार, धीमी पकड़. रेस में.", "High top speed, slow pickup. For races.")),
        Triple("veh_bike_sprint", Pair("स्प्रिंट बाइक", "Sprint bike"), Pair("तेज़ पकड़, हल्की. रेस में.", "Quick pickup, light. For races.")),
        Triple("veh_car_sedan", Pair("सेडान कार", "Sedan car"), Pair("संतुलित कार. रेस में.", "Balanced car. For races.")),
        Triple("veh_car_heavy", Pair("भारी कार", "Heavy car"), Pair("धीमी, पर मोड़ और ब्रेक में मज़बूत. रेस में.", "Slower, strong in curves and braking. For races.")),
        Triple("veh_car_sport", Pair("स्पोर्ट कार", "Sport car"), Pair("सबसे तेज़, पर मोड़ पर फिसलती. रेस में.", "Fastest, but slides in curves. For races.")),
        Triple("veh_car_petrol", Pair("VIP कार (400 km/h)", "VIP car (400 km/h)"), Pair("सबसे तेज़ कार, कभी पंचर नहीं. एक्सीलरेशन तुरंत.", "Fastest car, never punctured, instant pickup."))
    )
    private var monthTotal = 0
    private var lastInvoice = ""
    private var spendLines: List<String> = emptyList()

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

    private fun owned(): Set<String> = (prefs.getString("owned_items", "") ?: "").split(",").filter { it.isNotEmpty() }.toSet()
    private fun coins(): Int = prefs.getInt("road_coins", 0)

    private fun loadOffer() {
        if (Net.token != null) Net.bg({ Net.call("GET", "/api/shop/offer") }, { o ->
            if (!destroyed && o.ok && o.json != null) {
                offerOn = o.json.optBoolean("on")
                isDeveloper = o.json.optBoolean("developer")
                render()
            }
        })
    }

    private fun setOffer(on: Boolean) {
        Net.bg({ Net.call("POST", "/api/shop/offer", JSONObject().put("on", on)) }, { o ->
            if (!destroyed) {
                if (o.ok) { offerOn = on; render(); speak(if (on) L.tr("\u0911\u092b\u093c\u0930 \u091a\u093e\u0932\u0942.", "Offer is on.") else L.tr("\u0911\u092b\u093c\u0930 \u092c\u0902\u0926.", "Offer is off.")) }
                else speak(L.tr("\u0915\u0941\u091b \u0917\u0921\u093c\u092c\u0921\u093c \u0939\u0941\u0908.", "Something went wrong."))
            }
        })
    }

    private fun refresh() {
        loadOffer()
        if (Net.token != null) Net.bg({ Net.call("GET", "/api/spend") }, { sp ->
            if (!destroyed && sp.ok && sp.json != null) {
                monthTotal = sp.json.optInt("monthTotal")
                val arr = sp.json.optJSONArray("items")
                spendLines = if (arr == null) emptyList() else (0 until minOf(arr.length(), 8)).map { arr.getJSONObject(it).optString("item") + ": " + arr.getJSONObject(it).optInt("price") }
                render()
            }
        })
        Net.bg({ Pair(Net.call("GET", "/api/shop"), Net.call("GET", "/api/coins/rate")) }, { (a, b) ->
            if (!destroyed) {
                if (a.ok && a.json != null) {
                    shopOpen = a.json.optBoolean("open")
                    val p = a.json.optJSONObject("prices")
                    val m = HashMap<String, Int>()
                    if (p != null) for (k in p.keys()) m[k] = p.optInt(k)
                    prices = m
                    val ra = a.json.optJSONArray("routes")
                    routeList = if (ra == null) emptyList() else (0 until ra.length()).map { ra.getJSONObject(it) }
                    loaded = true
                }
                if (b.ok && b.json != null) { convOn = b.json.optBoolean("on"); rate = b.json.optInt("rate", 5) }
                if (Net.token != null) Wallet.pull(this) { if (!destroyed) render() } else render()
            }
        })
    }

    private fun add(v: android.view.View) = root.addView(v)

    private fun text(s: String, size: Float = 17f, bold: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = s
        tv.textSize = size
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD)
        tv.isFocusable = true
        tv.setPadding(0, 8, 0, 8)
        add(tv)
        return tv
    }

    private fun btn(s: String, key: String = "start", click: () -> Unit): Button {
        val b = Button(this)
        b.text = s
        b.minimumHeight = (60 * resources.displayMetrics.density).toInt()
        b.setOnClickListener { Fx.press(this, key); click() }
        add(b)
        return b
    }

    private fun syncOwned() {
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
    private fun render() {
        syncOwned()
        root.removeAllViews()
        if (offerOn) Ui.text(this, root, L.tr("\u0911\u092b\u093c\u0930 \u091a\u093e\u0932\u0942: \u0926\u0941\u0915\u093e\u0928 \u0915\u0940 \u0939\u0930 \u091a\u0940\u091c\u093c \u095b\u094d\u092f\u093e\u0926\u093e \u0938\u0947 \u095b\u094d\u092f\u093e\u0926\u093e 100 \u0930\u0941\u092a\u092f\u0947 \u092e\u0947\u0902, \u0938\u093e\u0925 \u092e\u0947\u0902 2 \u0930\u0941\u092a\u092f\u0947 \u0915\u0948\u0936\u092c\u0948\u0915.", "Offer on: every shop item costs at most 100 rupees, with 2 rupees cashback."), 20f, true)
        if (isDeveloper) btn(if (offerOn) L.tr("\u0911\u092b\u093c\u0930 \u092c\u0902\u0926 \u0915\u0930\u0947\u0902", "Turn offer off") else L.tr("\u0911\u092b\u093c\u0930 \u091a\u093e\u0932\u0942 \u0915\u0930\u0947\u0902", "Turn offer on")) { setOffer(!offerOn) }
        val head = text(L.tr("दुकान", "Shop"), 24f, true)
        head.postDelayed({ head.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        text(L.tr("आपके पास ${Wallet.local(this)} गेम रुपये हैं.", "You have ${Wallet.local(this)} game rupees."))
        if (Net.token == null) text(L.tr("खरीदारी के लिए पहले ऑनलाइन मल्टीप्लेयर में लॉगिन कीजिए.", "Sign in under Online multiplayer to shop."))
        if (lastInvoice.isNotEmpty()) text(L.tr("आख़िरी इनवॉइस नंबर: $lastInvoice", "Last invoice number: $lastInvoice"))
        if (Net.token != null) text(L.tr("इस महीने आपने $monthTotal गेम रुपये ख़र्च किए.", "This month you spent $monthTotal game rupees.") + (if (spendLines.isNotEmpty()) " " + spendLines.joinToString(", ") else ""))
        if (!loaded) text(L.tr("दुकान की जानकारी आ रही है...", "Loading the shop..."))
        else if (!shopOpen) text(L.tr("दुकान अभी बंद है. यह 12 दिसंबर 2026 को खुलेगी.", "The shop is closed for now. It opens on 12 December 2026."))
        else {
            text(L.tr("इंजन", "Engines"), 20f, true)
            val have = owned()
            for ((id, names, desc) in catalog) {
                val price = prices[id] ?: continue
                val name = L.tr(names.first, names.second)
                text("$name: " + L.tr(desc.first, desc.second))
                if (id in have) btn(L.tr("$name आपके पास है", "You own the $name"), "info") { speak(L.tr("यह इंजन आपके पास पहले से है.", "You already own this engine.")) }
                else btn(L.tr("$name खरीदें, $price गेम रुपये", "Buy the $name, $price game rupees"), "start") { buy(id, name) }
            }
        }
        if (shopOpen) {
            text(L.tr("VIP सुपर बाइक", "VIP super bike"), 20f, true)
            val vipOwned = owned().contains("vip_super_bike")
            if (vipOwned) {
                text(L.tr("आपके पास VIP सुपर बाइक है. भारी ईंधन सिर्फ़ इसी में भरा जाएगा.", "You own the VIP super bike. Heavy fuel goes only into this bike."))
                btn(L.tr("भारी ईंधन भरें: 10 लीटर", "Fill heavy fuel: 10 litres"), "start") { refuelHeavy() }
                btn(L.tr("भारी ईंधन ख़रीदें: 10 लीटर, 9000 गेम रुपये", "Buy heavy fuel: 10 litres, 9000 game rupees"), "start") { buyFuel("heavy", 10) }
            } else {
                text(L.tr("छिपी हुई VIP सुपर बाइक, 40 लीटर भारी ईंधन मुफ़्त के साथ.", "Hidden VIP super bike, comes with 40 litres of heavy fuel free."))
                btn(L.tr("VIP सुपर बाइक खरीदें, 50000 गेम रुपये", "Buy the VIP super bike, 50000 game rupees"), "start") { buyVip() }
            }
            btn(L.tr("साधारण ईंधन ख़रीदें: 10 लीटर, 500 गेम रुपये", "Buy standard fuel: 10 litres, 500 game rupees"), "start") { buyFuel("standard", 10) }
            text(L.tr("रेस की गाड़ियाँ", "Race vehicles"), 20f, true)
            val haveV = owned()
            for ((id, names, desc) in vehicleCatalog) {
                val price = prices[id] ?: continue
                val name = L.tr(names.first, names.second)
                text("$name: " + L.tr(desc.first, desc.second))
                if (id in haveV) btn(L.tr("$name आपके पास है", "You own the $name"), "info") { speak(L.tr("यह गाड़ी आपके पास पहले से है.", "You already own this vehicle.")) }
                else btn(L.tr("$name खरीदें, $price गेम रुपये", "Buy the $name, $price game rupees"), "start") { buy(id, name) }
            }
        }
        if (false && shopOpen && routeList.isNotEmpty()) {   // रूट बेचना बंद: उपयोगकर्ता अपना रूट ख़ुद जोड़ता है
            text(L.tr("कस्टम रूट", "Custom routes"), 20f, true)
            val have = owned()
            for (ro in routeList) {
                val rid = ro.optString("id")
                val rname = ro.optString("name")
                text(L.tr("$rname: ${ro.optString("from")} से ${ro.optString("to")}, ${ro.optInt("stationCount")} स्टेशन, ${ro.optInt("totalKm")} किमी", "$rname: ${ro.optString("from")} to ${ro.optString("to")}, ${ro.optInt("stationCount")} stations, ${ro.optInt("totalKm")} km"))
                if (rid in have) btn(L.tr("$rname आपके पास है", "You own $rname"), "info") { speak(L.tr("यह रूट आपके पास पहले से है.", "You already own this route.")) }
                else btn(L.tr("$rname खरीदें, ${ro.optInt("price")} गेम रुपये", "Buy $rname, ${ro.optInt("price")} game rupees"), "start") { buy(rid, rname) }
            }
        }
        if (shopOpen) {
            text(L.tr("पहचान और सुविधाएँ", "Identity and extras"), 20f, true)
            val pNv = prices["name_verify"] ?: 300
            btn(L.tr("नाम सत्यापित करें, $pNv गेम रुपये. नाम हमेशा के लिए सिर्फ़ आपका", "Verify my name, $pNv game rupees. The name becomes exclusively yours")) { simpleBuy("/api/name/verify", JSONObject(), L.tr("आपका नाम सत्यापित हो गया. अब यह नाम सिर्फ़ आपका है.", "Your name is verified. It is exclusively yours now.")) }
            val pGem = prices["gem_pack"] ?: 500
            btn(L.tr("100 Gems ख़रीदें, $pGem गेम रुपये", "Buy 100 Gems, $pGem game rupees")) { simpleBuy("/api/gems/buy", JSONObject().put("packs", 1), L.tr("100 Gems मिले.", "100 Gems added.")) }
            val pG1 = prices["golden_1"] ?: 30
            btn(L.tr("Golden Pass, 1 माह, $pG1 गेम रुपये. शरारती चीज़ों से सुरक्षा", "Golden Pass, 1 month, $pG1 game rupees. Protection from trolling items")) { simpleBuy("/api/golden/buy", JSONObject().put("months", 1), L.tr("Golden Pass चालू हुआ, एक माह के लिए.", "Golden Pass is active for one month.")) }
            val pG5 = prices["golden_5"] ?: 150
            btn(L.tr("Golden Pass, 5 माह, $pG5 गेम रुपये", "Golden Pass, 5 months, $pG5 game rupees")) { simpleBuy("/api/golden/buy", JSONObject().put("months", 5), L.tr("Golden Pass चालू हुआ, पाँच माह के लिए.", "Golden Pass is active for five months.")) }
            // गेम की चीज़ें (कीमतें सर्वर के WSHOP से मेल खाती हैं)
            btn(L.tr("ग्रेनाइट बम, 38 पैकेट, 500 गेम रुपये. सबसे महँगा, एक लाइन में फटता है, निशाना धमाके तक फँसा रहता है", "Granite bomb of 38 packets, 500 game rupees. Most expensive. Blasts in a line and the target stays trapped until it goes off"), "start") { simpleBuy("/api/shop/buy", JSONObject().put("item", "world_granite"), L.tr("ग्रेनाइट बम आपके खाते में जुड़ गया. अगले गेम में मिलेगा.", "Granite bomb added. You will get it in the next game.")) }
            btn(L.tr("ग्रेनेड, 50 गेम रुपये", "Grenade, 50 game rupees"), "start") { simpleBuy("/api/shop/buy", JSONObject().put("item", "world_grenade"), L.tr("ग्रेनेड आपके खाते में जुड़ गया. अगले गेम में मिलेगा.", "Grenade added. You will get it in the next game.")) }
            btn(L.tr("चाकू, 30 गेम रुपये", "Knife, 30 game rupees"), "start") { simpleBuy("/api/shop/buy", JSONObject().put("item", "world_knife"), L.tr("चाकू आपके खाते में जुड़ गया. अगले गेम में मिलेगा.", "Knife added. You will get it in the next game.")) }
            btn(L.tr("मेडकिट, 40 गेम रुपये", "Medkit, 40 game rupees"), "start") { simpleBuy("/api/shop/buy", JSONObject().put("item", "world_medkit"), L.tr("मेडकिट आपके खाते में जुड़ गया. अगले गेम में मिलेगा.", "Medkit added. You will get it in the next game.")) }
            btn(L.tr("मैगज़ीन पैकेट, 20 गेम रुपये", "Magazine packet, 20 game rupees"), "start") { simpleBuy("/api/shop/buy", JSONObject().put("item", "world_magazine"), L.tr("मैगज़ीन पैकेट आपके खाते में जुड़ गया. अगले गेम में मिलेगा.", "Magazine packet added. You will get it in the next game.")) }
            btn(L.tr("हवाई जहाज़, 3000 गेम रुपये. गेम में उड़कर आगे बढ़िए. ज़मीनी हमले इस पर असर नहीं करते, सिर्फ़ ग्रेनाइट बम इसे गिरा सकता है", "Aeroplane, 3000 game rupees. Fly over the map. Ground attacks cannot hurt it, only a granite blast can bring it down"), "start") { simpleBuy("/api/shop/buy", JSONObject().put("item", "world_aeroplane"), L.tr("हवाई जहाज़ आपके खाते में जुड़ गया. अगले गेम में मिलेगा.", "Aeroplane added. You will get it in the next game.")) }
            btn(L.tr("आइटम टेकर, 50 गेम रुपये और रफ़्तार जितने, अधिकतम 150. लॉबी में आपके लिए सामान लेता है", "Item taker, 50 game rupees plus its speed, at most 150. It collects items for you in the lobby"), "start") { takerDialog() }
            val pPu = prices["puncture_patch"] ?: 40
            btn("Combo Pack, 200 game rupees (race start par sabko takkar, aapki gaadi nahin)") { simpleBuy("/api/combo/buy", JSONObject(), "Combo Pack added. It arms automatically when you join a race.") }
            btn(L.tr("पंचर पैच, $pPu गेम रुपये (एक बार इस्तेमाल, Golden Pass भी नहीं बचाता)", "Puncture Patch, $pPu game rupees (single use, Golden Pass does not protect)")) { simpleBuy("/api/puncture/buy", JSONObject().put("qty", 1), L.tr("पंचर पैच मिल गया. रेस में दूसरे की बाइक पर इस्तेमाल कीजिए.", "Puncture Patch added. Use it on another bike in a race.")) }
                        val pPw = prices["power_patch"] ?: 1000
            btn(L.tr("पावर पैच, $pPw गेम रुपये (पूरी रेस में असर: पंचर या दुर्घटना)", "Power Patch, $pPw game rupees (lasts the whole race: puncture or accident)")) { simpleBuy("/api/power_patch/buy", JSONObject().put("qty", 1), L.tr("पावर पैच आपके खाते में जुड़ गया.", "Power patch added to your account.")) }
            val pPa = prices["patch_gems"] ?: 20
            btn(L.tr("दुर्घटना पैच, $pPa Gems (एक बार इस्तेमाल)", "Accident Patch, $pPa Gems (single use)")) { simpleBuy("/api/patch/buy", JSONObject().put("qty", 1), L.tr("दुर्घटना पैच मिल गया.", "Accident Patch added.")) }
        }
        text(L.tr("प्रोमो कोड", "Promo code"), 20f, true)
        val code = EditText(this)
        code.hint = L.tr("प्रोमो कोड यहाँ लिखिए", "Type the promo code here")
        code.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        code.filters = arrayOf(android.text.InputFilter.LengthFilter(20))
        add(code)
        btn(L.tr("कोड इस्तेमाल करें", "Use the code"), "start") { redeem(code.text.toString().trim()) }

        text(L.tr("बैंक: सिक्के से गेम रुपये", "Bank: coins to game rupees"), 20f, true)
        text(L.tr("आपके पास ${coins()} सिक्के हैं (पहाड़ी सफ़र से कमाए).", "You have ${coins()} coins (earned in the hill trail)."))
        if (!loaded) { /* जानकारी आने तक कुछ नहीं */ }
        else if (!convOn) text(L.tr("सिक्का बदलना अभी बंद है.", "Coin conversion is off for now."))
        else {
            text(L.tr("दर: 1 सिक्का = $rate गेम रुपये.", "Rate: 1 coin = $rate game rupees."))
            btn(L.tr("सिक्के गेम रुपये में बदलें", "Convert coins to game rupees"), "start") { convert() }
        }
        btn(L.tr("थोक खरीद (मात्रा लिखें)", "Bulk buy (type quantity)"), "start") { bulkBuyDialog() }
        btn(L.tr("लोकेशन पैच, 58 गेम रुपये (मैप पर जगह चुनें)", "Location Patch, 58 game rupees (pick a spot on the map)")) { simpleBuy("/api/location_patch/buy", JSONObject().put("qty", 1), L.tr("लोकेशन पैच जुड़ गया.", "Location patch added.")) }
        btn(L.tr("\u0907\u0902\u091c\u0928 \u092c\u094d\u0932\u093e\u0938\u094d\u091f\u0930, 85 \u0917\u0947\u092e \u0930\u0941\u092a\u092f\u0947 (\u0911\u0928\u0932\u093e\u0907\u0928 \u092c\u093e\u0907\u0915 \u0930\u0947\u0938)", "Engine Blaster, 85 game rupees (online bike race)")) { simpleBuy("/api/blaster/buy", JSONObject()) }
        btn(L.tr("\u092d\u093e\u0930\u0940 \u0938\u0941\u0930\u0915\u094d\u0937\u093e, 2000 \u0917\u0947\u092e \u0930\u0941\u092a\u092f\u0947 (\u092a\u0902\u091a\u0930, \u092a\u093e\u0935\u0930 \u0914\u0930 \u0932\u094b\u0915\u0947\u0936\u0928 \u092a\u0948\u091a)", "Heavy protection, 2000 game rupees (puncture, power and location patch)")) { simpleBuy("/api/protection/buy", JSONObject().put("tier", "heavy")) }
        btn(L.tr("\u092e\u0927\u094d\u092f\u092e \u0938\u0941\u0930\u0915\u094d\u0937\u093e, 1000 \u0917\u0947\u092e \u0930\u0941\u092a\u092f\u0947 (\u092a\u0902\u091a\u0930 \u0914\u0930 \u092a\u093e\u0935\u0930 \u092a\u0948\u091a)", "Medium protection, 1000 game rupees (puncture and power patch)")) { simpleBuy("/api/protection/buy", JSONObject().put("tier", "medium")) }
        btn(L.tr("\u0939\u0932\u094d\u0915\u0940 \u0938\u0941\u0930\u0915\u094d\u0937\u093e, 500 \u0917\u0947\u092e \u0930\u0941\u092a\u092f\u0947 (\u092a\u0902\u091a\u0930 \u092a\u0948\u091a)", "Light protection, 500 game rupees (puncture patch)")) { simpleBuy("/api/protection/buy", JSONObject().put("tier", "light")) }
        btn(L.tr("गिफ़्ट कोड बनाएँ (1 पावर पैच)", "Make gift code (1 power patch)"), "start") { makeGift() }
        btn(L.tr("गिफ़्ट कोड डालें", "Enter gift code"), "start") { redeemGiftDialog() }
        btn(L.tr("वापस", "Back"), "back") { finish() }
    }

    /** आइटम टेकर: हर लॉबी-चीज़ की मात्रा और रफ़्तार लिखवाकर, जाँचकर ख़रीदवाना. दाम = 50 + रफ़्तार. */
    private fun takerDialog() {
        val items = listOf(
            Pair("GRENADE", L.tr("ग्रेनेड", "Grenade")),
            Pair("KNIFE", L.tr("चाकू", "Knife")),
            Pair("MEDKIT", L.tr("मेडकिट", "Medkit")),
            Pair("MAGAZINE", L.tr("मैगज़ीन पैकेट", "Magazine packet")),
            Pair("GRANITE", L.tr("ग्रेनाइट बम", "Granite bomb")),
        )
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        box.setPadding(pad, pad, pad, 0)
        val qFields = LinkedHashMap<String, EditText>()
        for ((key, name) in items) {
            val label = TextView(this)
            label.text = L.tr("$name की मात्रा (0 से 999)", "$name quantity (0 to 999)")
            box.addView(label)
            val et = EditText(this)
            et.inputType = InputType.TYPE_CLASS_NUMBER
            et.setText("0")
            et.contentDescription = L.tr("$name की मात्रा", "$name quantity")
            box.addView(et)
            qFields[key] = et
        }
        val speedLabel = TextView(this)
        speedLabel.text = L.tr("रफ़्तार: हर सेकंड कितनी चीज़ें (1 से 100). दाम 50 + रफ़्तार.", "Speed: items per second (1 to 100). Price 50 plus speed.")
        box.addView(speedLabel)
        val speed = EditText(this)
        speed.inputType = InputType.TYPE_CLASS_NUMBER
        speed.setText("5")
        speed.contentDescription = L.tr("रफ़्तार, हर सेकंड कितनी चीज़ें", "Speed, items per second")
        box.addView(speed)
        val scroll = ScrollView(this)
        scroll.addView(box)
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle(L.tr("आइटम टेकर सेट कीजिए", "Set up the item taker"))
            .setView(scroll)
            .setPositiveButton(L.tr("ख़रीदो", "Buy"), null)
            .setNegativeButton(L.tr("रद्द", "Cancel"), null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val sp = speed.text.toString().trim().toIntOrNull()
                if (sp == null || sp < 1 || sp > 100) { speak(L.tr("रफ़्तार 1 से 100 के बीच लिखिए.", "Enter a speed from 1 to 100.")); speed.requestFocus(); return@setOnClickListener }
                val q = JSONObject()
                for ((key, et) in qFields) {
                    val v = et.text.toString().trim().toIntOrNull()
                    if (v == null || v < 0 || v > 999) { speak(L.tr("मात्रा 0 से 999 के बीच लिखिए.", "Enter a quantity from 0 to 999.")); et.requestFocus(); return@setOnClickListener }
                    q.put(key, v)
                }
                dlg.dismiss()
                simpleBuy("/api/shop/buy", JSONObject().put("item", "world_itemtaker").put("speed", sp).put("quantities", q),
                    L.tr("आइटम टेकर आपके खाते में जुड़ गया. अगले गेम की लॉबी में सामान लेगा.", "Item taker added. It will collect items in the lobby of your next game."))
            }
        }
        dlg.show()
    }

    private fun makeGift() {
        Net.bg({ Net.call("POST", "/api/gift/create", JSONObject().put("items", org.json.JSONArray().put(JSONObject().put("id", "power_patch").put("qty", 1)))) }, { r ->
            if (!destroyed) {
                if (r.ok) {
                    val c = r.json?.optString("code") ?: ""
                    androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(L.tr("गिफ़्ट कोड", "Gift code"))
                        .setMessage("Code: " + c + "\n" + L.tr("7 दिन तक, एक बार चलेगा. सिर्फ़ उसी को दें जिसे गिफ़्ट देना है.", "Valid 7 days, one use. Share only with the person you are gifting."))
                        .setPositiveButton("OK", null)
                        .show()
                    Wallet.pull(this) { if (!destroyed) render() }
                } else speak(if (r.code == 402) L.tr("गेम रुपये कम हैं.", "Not enough game rupees.") else L.tr("गिफ़्ट नहीं बन सका.", "Could not make the gift."))
            }
        })
    }

    private fun redeemGiftDialog() {
        val input = EditText(this)
        input.hint = L.tr("6 अंकों का कोड", "6 digit code")
        input.inputType = InputType.TYPE_CLASS_NUMBER
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(L.tr("गिफ़्ट कोड डालें", "Enter gift code"))
            .setView(input)
            .setPositiveButton(L.tr("लें", "Redeem")) { _, _ ->
                Net.bg({ Net.call("POST", "/api/gift/redeem", JSONObject().put("code", input.text.toString().trim())) }, { r ->
                    if (!destroyed) {
                        if (r.ok) { speak(L.tr("गिफ़्ट मिल गया! सामान आपके खाते में है.", "Gift received! Items are in your account.")); Wallet.pull(this) { if (!destroyed) render() } }
                        else speak(when (r.error) {
                            "not_found", "bad_code" -> L.tr("कोड गलत है.", "Wrong code.")
                            "expired_or_used" -> L.tr("कोड खत्म हो गया या इस्तेमाल हो चुका है.", "Code expired or already used.")
                            "own_gift" -> L.tr("अपना गिफ़्ट खुद नहीं ले सकते.", "You cannot redeem your own gift.")
                            else -> L.tr("गिफ़्ट नहीं मिल सका.", "Could not redeem.")
                        })
                    }
                })
            }
            .setNegativeButton(L.tr("रद्द", "Cancel"), null)
            .show()
    }

    private fun simpleBuy(path: String, body: JSONObject, okText: String = L.tr("\u0916\u0930\u0940\u0926 \u0939\u094b \u0917\u0908.", "Purchased.")) {
        if (Net.token == null) { speak(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); return }
        if (busy) return
        busy = true
        Net.bg({ Net.call("POST", path, body) }, { r ->
            busy = false
            if (!destroyed) {
                if (r.ok) {
                    lastInvoice = r.json?.optString("invoice") ?: ""
                    Sfx.play("cash_register", 0.9f)
                    receipt(okText + (if (lastInvoice.isNotEmpty()) " " + L.tr("इनवॉइस $lastInvoice.", "Invoice $lastInvoice.") else ""))
                    Wallet.pull(this) { if (!destroyed) render() }
                } else {
                    Sfx.play("train_penalty", 0.8f)
                    speak(when {
                        r.error == "need_gems" -> L.tr("Gems कम हैं.", "Not enough Gems.")
                        r.code == 402 -> L.tr("\u0917\u0947\u092e \u0930\u0941\u092a\u092f\u0947 \u0915\u092e \u0939\u0948\u0902.", "Not enough game rupees.") + ((r.json?.optInt("price") ?: 0).let { if (it > 0) L.tr(" \u0915\u0940\u092e\u0924 $it \u0930\u0941\u092a\u092f\u0947.", " The price is $it rupees.") else "" })
                        r.error == "already_verified" -> L.tr("आपका नाम पहले से सत्यापित है.", "Your name is already verified.")
                        r.error == "name_taken" -> L.tr("यह नाम किसी और का सत्यापित नाम है.", "This name is verified by someone else.")
                        r.error == "shop_closed" -> L.tr("दुकान अभी बंद है.", "The shop is closed right now.")
                        else -> L.tr("कुछ गड़बड़ हुई.", "Something went wrong.")
                    })
                }
            }
        })
    }

    private fun playEngineBlast() = Sfx.play("loud_engine_blast", 1f)

    private fun buyVip() {
        if (Net.token == null) { speak(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); return }
        Sfx.play("cash_register", 0.9f)
        Net.bg({ Net.call("POST", "/api/vip/buy", JSONObject()) }, { r ->
            if (!destroyed) {
                if (r.ok) { lastInvoice = r.json?.optString("invoice") ?: ""; val items = owned().toMutableSet(); items.add("vip_super_bike"); prefs.edit().putString("owned_items", items.joinToString(",")).apply(); receipt(L.tr("VIP सुपर बाइक आपकी हो गई. 40 लीटर भारी ईंधन मिला.", "The VIP super bike is yours. 40 litres of heavy fuel added.")); Wallet.pull(this) { if (!destroyed) render() } }
                else speak(if (r.code == 402) L.tr("गेम रुपये कम हैं.", "Not enough game rupees.") else L.tr("VIP अभी नहीं मिल सकती.", "VIP is not available right now."))
                render()
            }
        })
    }

    private fun buyFuel(kind: String, litres: Int) {
        if (Net.token == null) { speak(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); return }
        Sfx.play("fuel_pump", 0.9f)
        Net.bg({ Net.call("POST", "/api/fuel/buy", JSONObject().put("kind", kind).put("litres", litres)) }, { r ->
            if (!destroyed) {
                if (r.ok) { lastInvoice = r.json?.optString("invoice") ?: ""; receipt(L.tr("$litres लीटर ईंधन ख़रीदा गया.", "$litres litres of fuel bought.")); Wallet.pull(this) { if (!destroyed) render() } }
                else speak(if (r.error == "vip_required") L.tr("भारी ईंधन के लिए VIP बाइक चाहिए.", "Heavy fuel needs the VIP bike.") else L.tr("गेम रुपये कम हैं.", "Not enough game rupees."))
            }
        })
    }

    private fun refuelHeavy() {
        if (Net.token == null) { speak(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); return }
        Sfx.play("fuel_pump", 0.9f)
        Net.bg({ Net.call("POST", "/api/fuel/refuel", JSONObject().put("kind", "heavy").put("vehicle", "vip_super_bike").put("litres", 10)) }, { r ->
            if (!destroyed) { val msg = if (r.ok) L.tr("VIP बाइक में 10 लीटर भारी ईंधन डला.", "10 litres of heavy fuel added to the VIP bike.") else L.tr("ईंधन पर्याप्त नहीं.", "Not enough fuel."); if (r.ok) receipt(msg) else speak(msg) }
        })
    }

    private fun bulkLabel(k: String): String = when (k) {
        "puncture_patch" -> L.tr("पंचर पैच", "Puncture patch")
        "patch_gems" -> L.tr("दुर्घटना पैच", "Accident patch")
        "gem_pack" -> L.tr("जेम पैक", "Gem pack")
        else -> k
    }

    /** थोक खरीद: सामान चुनें, मात्रा लिखें, कुल देखें, फिर खरीदें. */
    private fun bulkBuyDialog() {
        if (Net.token == null) { speak(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); return }
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = android.widget.LinearLayout(this)
        box.orientation = android.widget.LinearLayout.VERTICAL
        box.setPadding(pad, pad, pad, pad)
        val names = prices.keys.filter { k -> listOf("veh_", "engine_", "golden_", "bike_", "car_").none { k.startsWith(it) } }
        val spin = android.widget.Spinner(this)
        spin.adapter = android.widget.ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names.map { bulkLabel(it) + " (" + prices[it] + ")" })
        val qty = android.widget.EditText(this)
        qty.hint = L.tr("मात्रा लिखें", "Type quantity")
        qty.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        val total = android.widget.TextView(this)
        total.textSize = 18f
        box.addView(spin)
        box.addView(qty)
        box.addView(total)
        val note = android.widget.TextView(this)
        note.textSize = 15f
        note.text = L.tr("हर 5 सामान पर 1 दुर्घटना पैच अपने-आप खरीदा जाएगा (जेम हों तो जेम से, नहीं तो गेम रुपये से).", "1 accident patch is bought automatically for every 5 items (paid in Gems, or game rupees if Gems are short).")
        box.addView(note)
        fun recalc() {
            val q = qty.text.toString().toLongOrNull() ?: 0L
            val unit = names.getOrNull(spin.selectedItemPosition)?.let { prices[it] } ?: 0
            total.text = L.tr("कुल: ", "Total: ") + (q * unit) + " " + L.tr("गेम रुपये", "game rupees")
        }
        spin.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) { recalc() }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        qty.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { recalc() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        recalc()
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle(L.tr("थोक खरीद", "Bulk buy"))
            .setView(box)
            .setPositiveButton(L.tr("खरीदो", "Buy"), null)
            .setNegativeButton(L.tr("बंद करें", "Close"), null)
            .create()
        dlg.show()
        dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (busy) return@setOnClickListener
            val item = names.getOrNull(spin.selectedItemPosition) ?: return@setOnClickListener
            val q = qty.text.toString().toLongOrNull() ?: 0L
            if (q < 1) { speak(L.tr("पहले मात्रा लिखिए.", "Please type a quantity first.")); return@setOnClickListener }
            busy = true
            Sfx.play("bus_packet_tear", 0.8f)
            speak(L.tr("पैकेट फाड़ा जा रहा है. भुगतान हो रहा है.", "Tearing the packet. Processing payment."))
            Net.bg({ Net.call("POST", "/api/shop/buy-qty", JSONObject().put("item", item).put("qty", q)) }, { r ->
                busy = false
                if (r.ok) {
                    window.decorView.postDelayed({ Sfx.play("bus_box_drop", 0.8f) }, 500)
                    window.decorView.postDelayed({ Sfx.play("bus_paper_tear", 0.7f) }, 1000)
                    receipt(L.tr(bulkLabel(item) + " " + q + " खरीद लिए गए. सामान आपके बैग में है.", "Bought " + q + " of " + bulkLabel(item) + ". Items are in your bag."))
                    dlg.dismiss()
                } else {
                    Sfx.play("train_penalty", 0.8f)
                    speak(if (r.code == 402) L.tr("गेम रुपये कम हैं.", "Not enough game rupees.") else L.tr("कुछ गड़बड़ हुई. भुगतान नहीं हुआ.", "Something went wrong. Payment failed."))
                }
                refresh()
            })
        }
    }
    private fun buy(item: String, name: String) {
        if (busy) return
        if (Net.token == null) { speak(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); return }
        busy = true
        Sfx.play("train_phone", 0.6f)
        speak(L.tr("भुगतान हो रहा है. कृपया रुकिए.", "Processing the payment. Please wait."))
        Net.bg({ Net.call("POST", "/api/shop/buy", JSONObject().put("item", item)) }, { r ->
            handler.postDelayed({
                busy = false
                if (destroyed) return@postDelayed
                if (r.ok) {
                    Sfx.play("cash_register", 0.9f)
                    lastInvoice = r.json?.optString("invoice") ?: ""
                    val items = owned().toMutableSet(); items.add(item)
                    prefs.edit().putString("owned_items", items.joinToString(",")).apply()
                    receipt(L.tr("भुगतान हो गया. $name अब आपका है. बचे ${r.json?.optInt("balance") ?: 0} गेम रुपये.", "Payment done. The $name is yours now. ${r.json?.optInt("balance") ?: 0} game rupees left."))
                    Wallet.pull(this) { if (!destroyed) render() }
                } else {
                    Sfx.play("train_penalty", 0.8f)
                    speak(
                        when {
                            r.code == 402 -> L.tr("गेम रुपये कम हैं. भुगतान नहीं हुआ.", "Not enough game rupees. Payment failed.")
                            r.error == "shop_closed" -> L.tr("दुकान अभी बंद है.", "The shop is closed right now.")
                            r.error == "already_owned" -> L.tr("यह आपके पास पहले से है.", "You already own this.")
                            else -> L.tr("कुछ गड़बड़ हुई. भुगतान नहीं हुआ.", "Something went wrong. Payment failed.")
                        }
                    )
                }
            }, 1500)
        })
    }

    private fun redeem(code: String) {
        if (busy) return
        if (code.isEmpty()) { speak(L.tr("पहले कोड लिखिए.", "Type a code first.")); return }
        if (Net.token == null) { speak(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); return }
        busy = true
        Net.bg({ Net.call("POST", "/api/promo/redeem", JSONObject().put("code", code)) }, { r ->
            busy = false
            if (!destroyed) {
                if (r.ok) {
                    Sfx.play("train_arrive", 0.9f)
                    receipt(L.tr("कोड सही है. ${r.json?.optInt("added") ?: 0} गेम रुपये जुड़ गए.", "Code accepted. ${r.json?.optInt("added") ?: 0} game rupees added."))
                    Wallet.pull(this) { if (!destroyed) render() }
                } else {
                    Sfx.play("train_penalty", 0.8f)
                    speak(if (r.error == "already_used") L.tr("आप यह कोड पहले इस्तेमाल कर चुके हैं.", "You have already used this code.") else L.tr("यह कोड सही नहीं है.", "This code is not valid."))
                }
            }
        })
    }

    private fun convert() {
        if (busy) return
        if (Net.token == null) { speak(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); return }
        val n = minOf(coins(), 1000)
        if (n < 1) { speak(L.tr("आपके पास बदलने के लिए सिक्के नहीं हैं.", "You have no coins to convert.")); return }
        busy = true
        Net.bg({ Net.call("POST", "/api/coins/convert", JSONObject().put("coins", n)) }, { r ->
            busy = false
            if (!destroyed) {
                if (r.ok) {
                    prefs.edit().putInt("road_coins", coins() - n).apply()
                    Sfx.play("coin_toss", 0.9f)
                    receipt(L.tr("$n सिक्के बदले. ${r.json?.optInt("added") ?: 0} गेम रुपये मिले.", "Converted $n coins. You got ${r.json?.optInt("added") ?: 0} game rupees."))
                    Wallet.pull(this) { if (!destroyed) render() }
                } else {
                    Sfx.play("train_penalty", 0.8f)
                    speak(if (r.error == "convert_off") L.tr("सिक्का बदलना अभी बंद है.", "Coin conversion is off right now.") else if (r.code == 429) L.tr("थोड़ी देर बाद कोशिश कीजिए.", "Try again in a little while.") else L.tr("कुछ गड़बड़ हुई.", "Something went wrong."))
                }
            }
        })
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
