package com.blindindiantech.blindcarrom

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var splash: View
    private lateinit var menu: View
    private lateinit var local: View
    private lateinit var support: View
    private lateinit var settings: View
    private lateinit var more: View
    private lateinit var notifsPanel: View
    private lateinit var panels: List<View>
    private var notifList: JSONArray? = null
    private var announced = false
    private val prefs get() = getSharedPreferences("blindcarrom", MODE_PRIVATE)
    private var current: View? = null
    private var icf = true
    private val handler = Handler(Looper.getMainLooper())
    private val toMenu = Runnable { showPanel(menu, R.id.titleMenu) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        Sfx.init(this)
        Net.init(this)
        val prefs = getSharedPreferences("blindcarrom", MODE_PRIVATE)
        if (Net.token != null) Net.bg({ Net.call("GET", "/api/me") }) { r ->
            val err = r.json?.optString("error") ?: ""
            val cachedUntil = prefs.getLong("suspended_until", 0L)
            val cachedReason = prefs.getString("suspended_reason", "") ?: ""
            if (r.code == -1) {
                // Offline: only the saved status can be used.
                if (cachedUntil > System.currentTimeMillis()) showSuspendScreen(cachedUntil, cachedReason)
                else if (prefs.getBoolean("banned_cached", false)) showBanScreen()
            } else if (r.code == 403 && err == "banned") {
                prefs.edit().putBoolean("banned_cached", true).remove("suspended_until").apply()
                showBanScreen()
            } else if (r.code == 403 && err == "suspended") {
                val until = r.json?.optLong("until") ?: 0L
                val reason = r.json?.optString("reason") ?: ""
                prefs.edit().putLong("suspended_until", until).putString("suspended_reason", reason).putBoolean("banned_cached", false).apply()
                showSuspendScreen(until, reason)
            } else if (r.ok) {
                prefs.edit().putBoolean("banned_cached", false).remove("suspended_until").apply()
                if (r.json?.optBoolean("developer") == true) showDevBadge(r.json?.optString("name") ?: "")
            }
        }
        findViewById<Button>(R.id.btnBus).text = L.tr("लक्ज़री बस: मुंबई से दिल्ली", "Luxury Bus: Mumbai to Delhi")
        findViewById<Button>(R.id.btnBus).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, BusActivity::class.java))
        }
        findViewById<Button>(R.id.btnFlight).text = L.tr("फ़्लाइट सिम्युलेटर", "Flight Simulator")
        findViewById<Button>(R.id.btnFlight).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, FlightActivity::class.java))
        }
        findViewById<Button>(R.id.btnCheckUpdate).text = L.tr("अपडेट जाँचें", "Check for updates")
        findViewById<Button>(R.id.btnCheckUpdate).setOnClickListener { UpdateCheck.manualCheck(this) }
        UpdateCheck.startupCheck(this)
        splash = findViewById(R.id.panelSplash)
        menu = findViewById(R.id.panelMenu)
        local = findViewById(R.id.panelLocal)
        support = findViewById(R.id.panelSupport)
        settings = findViewById(R.id.panelSettings)
        more = findViewById(R.id.panelMore)
        notifsPanel = findViewById(R.id.panelNotifs)
        panels = listOf(splash, menu, local, support, settings, more, notifsPanel)
        refreshIdentity()
        Net.refreshHome(this) { list ->
            if (!isDestroyed) {
                notifList = mergeInbox(list)
                updateNotifButton()
                refreshIdentity()
                if (current === notifsPanel) renderNotifs()
                announceNew()
            }
        }
        findViewById<Button>(R.id.btnAmbulance).setOnClickListener {
            startActivity(android.content.Intent(this, AmbulanceRescueActivity::class.java))
        }
        findViewById<Button>(R.id.btnAutoRickshaw).setOnClickListener {
            startActivity(android.content.Intent(this, AutoRickshawActivity::class.java))
        }
        findViewById<Button>(R.id.btnBorderPursuit).setOnClickListener {
            startActivity(android.content.Intent(this, BorderPursuitActivity::class.java))
        }
        findViewById<Button>(R.id.btnMonsterTruck).setOnClickListener {
            startActivity(android.content.Intent(this, MonsterTruckActivity::class.java))
        }
        findViewById<Button>(R.id.btnNightConvoy).setOnClickListener {
            startActivity(android.content.Intent(this, NightConvoyActivity::class.java))
        }
        findViewById<Button>(R.id.btnOffRoadSafari).setOnClickListener {
            startActivity(android.content.Intent(this, OffRoadSafariActivity::class.java))
        }
        findViewById<Button>(R.id.btnOilTanker).setOnClickListener {
            startActivity(android.content.Intent(this, OilTankerActivity::class.java))
        }
        findViewById<Button>(R.id.btnPushbackTug).setOnClickListener {
            startActivity(android.content.Intent(this, PushbackTugActivity::class.java))
        }
        findViewById<Button>(R.id.btnSchoolBus).setOnClickListener {
            startActivity(android.content.Intent(this, SchoolBusActivity::class.java))
        }
        findViewById<Button>(R.id.btnSnowplow).setOnClickListener {
            startActivity(android.content.Intent(this, SnowplowActivity::class.java))
        }
        findViewById<Button>(R.id.btnTowTruck).setOnClickListener {
            startActivity(android.content.Intent(this, TowTruckActivity::class.java))
        }
        findViewById<Button>(R.id.btnTaxi).setOnClickListener {
            startActivity(android.content.Intent(this, TaxiActivity::class.java))
        }
        findViewById<Button>(R.id.btnLibrary).setOnClickListener {
            startActivity(android.content.Intent(this, GameLibraryActivity::class.java))
        }
        findViewById<Button>(R.id.btnMore).setOnClickListener {
            Fx.press(this, "settings")
            showPanel(more, R.id.titleMore)
        }
        findViewById<Button>(R.id.btnBackMore).setOnClickListener {
            Fx.press(this, "back")
            showPanel(menu, R.id.titleMenu)
        }
        findViewById<Button>(R.id.btnNotifs).setOnClickListener {
            Fx.press(this, "info")
            showNotifs()
        }
        findViewById<Button>(R.id.btnBackNotifs).setOnClickListener {
            Fx.press(this, "back")
            showPanel(menu, R.id.titleMenu)
        }

        findViewById<Button>(R.id.btnSkip).setOnClickListener {
            Fx.press(this, "skip")
            handler.removeCallbacks(toMenu)
            showPanel(menu, R.id.titleMenu)
        }
        refreshSettings()
        findViewById<Button>(R.id.btnGoogle).setOnClickListener { Fx.press(this, "start"); googleLogin() }
        findViewById<Button>(R.id.btnCricket).setOnClickListener { Fx.press(this, "start"); startActivity(Intent(this, InventoryActivity::class.java)) }
        findViewById<Button>(R.id.btnCricket).text = L.tr("मेरा सामान", "My Inventory")
        findViewById<Button>(R.id.btnOnline).setOnClickListener {
            Fx.press(this, "local")
            val i = Intent(this, OnlineActivity::class.java)
            i.putExtra("rules", if (icf) "icf" else "simple")
            startActivity(i)
        }
        findViewById<Button>(R.id.btnRace).setOnClickListener {
            Fx.press(this, "ai")
            startActivity(Intent(this, RaceActivity::class.java))
        }
        TtsRouter.init(this)
        findViewById<Button>(R.id.btnTts).setOnClickListener {
            Fx.press(this, "settings")
            startActivity(Intent(this, TtsSettingsActivity::class.java))
        }
        findViewById<Button>(R.id.btnHotel).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, HotelActivity::class.java))
        }
        findViewById<Button>(R.id.btnWorkshop).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, WorkshopActivity::class.java))
        }
        findViewById<Button>(R.id.btnPay).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, PayActivity::class.java))
        }
        findViewById<Button>(R.id.btnFaq).setOnClickListener {
            Fx.press(this, "info")
            startActivity(Intent(this, FaqActivity::class.java))
        }
        findViewById<Button>(R.id.btnKart).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, KartActivity::class.java))
        }
        findViewById<Button>(R.id.btnCraft).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, CraftActivity::class.java))
        }
        findViewById<Button>(R.id.btnShop).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, ShopActivity::class.java))
        }
        findViewById<Button>(R.id.btnLinkEmail).setOnClickListener {
Fx.press(this, "start")
startActivity(Intent(this, LinkEmailActivity::class.java))
}
findViewById<Button>(R.id.btnDelAccount).setOnClickListener {
            Fx.press(this, "exit")
            startActivity(Intent(this, AccountActivity::class.java))
        }
        findViewById<Button>(R.id.btnPrivacy).setOnClickListener {
            Fx.press(this, "info")
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://blind-indian-tech-support.web.app/privacy")))
        }
        findViewById<Button>(R.id.btnTrain).setOnClickListener {
            Fx.press(this, "ai")
            startActivity(Intent(this, TrainActivity::class.java))
        }
        findViewById<Button>(R.id.btnDrive).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, DriveActivity::class.java))
        }
        findViewById<Button>(R.id.btnRunner).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, RunnerActivity::class.java))
        }
        findViewById<Button>(R.id.btnMatch).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, MatchActivity::class.java))
        }
        findViewById<Button>(R.id.btnChat).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, ChatActivity::class.java))
        }
        findViewById<Button>(R.id.btnSquad).setOnClickListener {
            Fx.press(this, "start")
            startActivity(Intent(this, WorldOfGloryActivity::class.java))
        }
        findViewById<Button>(R.id.btnRoad).setOnClickListener {
            Fx.press(this, "ai")
            startActivity(Intent(this, RoadActivity::class.java))
        }
        findViewById<Button>(R.id.btnTutorial).setOnClickListener {
            Fx.press(this, "tutorial")
            startActivity(Intent(this, TutorialActivity::class.java))
        }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            Fx.press(this, "settings")
            showPanel(settings, R.id.titleSettings)
        }
        findViewById<Button>(R.id.btnSound).setOnClickListener { v ->
            val on = Fx.toggleSound(this)
            if (on) Fx.press(this, "fx")
            refreshSettings()
            v.announceForAccessibility(soundText(on))
        }
        findViewById<Button>(R.id.btnVibe).setOnClickListener { v ->
            val on = Fx.toggleVibe(this)
            if (on) Fx.press(this, "fx")
            refreshSettings()
            v.announceForAccessibility(vibeText(on))
        }
        findViewById<Button>(R.id.btnLangEn).setOnClickListener { setLanguage("en") }
        findViewById<Button>(R.id.btnLangHi).setOnClickListener { setLanguage("hi") }
        findViewById<Button>(R.id.btnBackSettings).setOnClickListener {
            Fx.press(this, "back")
            showPanel(more, R.id.titleMore)
        }
        findViewById<Button>(R.id.btnAi).setOnClickListener {
            Fx.press(this, "ai")
            startGame("ai", "", "")
        }
        findViewById<Button>(R.id.btnRules).setOnClickListener { v ->
            Fx.press(this, "rules")
            icf = !icf
            val text = getString(if (icf) R.string.rules_icf else R.string.rules_simple)
            (v as Button).text = text
            v.announceForAccessibility(text)
        }
        findViewById<Button>(R.id.btnLocal).setOnClickListener {
            Fx.press(this, "local")
            showPanel(local, R.id.titleLocal)
        }
        findViewById<Button>(R.id.btnSupport).setOnClickListener {
            Fx.press(this, "support")
            showPanel(support, R.id.titleSupport)
        }
        findViewById<Button>(R.id.btnStartLocal).setOnClickListener {
            Fx.press(this, "start")
            val p1 = findViewById<EditText>(R.id.etP1).text.toString().trim()
            val p2 = findViewById<EditText>(R.id.etP2).text.toString().trim()
            startGame("local", p1, p2)
        }
        findViewById<Button>(R.id.btnBackLocal).setOnClickListener {
            Fx.press(this, "back")
            showPanel(menu, R.id.titleMenu)
        }
        findViewById<Button>(R.id.btnBackSupport).setOnClickListener {
            Fx.press(this, "back")
            showPanel(more, R.id.titleMore)
        }
        findViewById<TextView>(R.id.emailText).setOnClickListener {
            try {
                val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:bits.headquarter505@gmail.com"))
                startActivity(i)
            } catch (e: ActivityNotFoundException) {
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (current === settings || current === support) {
                    showPanel(more, R.id.titleMore)
                } else if (current === local || current === more || current === notifsPanel) {
                    showPanel(menu, R.id.titleMenu)
                } else {
                    finish()
                }
            }
        })

        val saved = savedInstanceState?.getString("panel")
        if (saved != null) {
            when (saved) {
                "settings" -> showPanel(settings, R.id.titleSettings)
                "local" -> showPanel(local, R.id.titleLocal)
                "support" -> showPanel(support, R.id.titleSupport)
                "more" -> showPanel(more, R.id.titleMore)
                "notifs" -> showNotifs()
                else -> showPanel(menu, R.id.titleMenu)
            }
        } else {
            showPanel(splash, R.id.titleSplash)
            // शुरुआती धुन
            // बड़ा दरवाज़ा खुलने की आवाज़ और मैग्नेट का खिंचाव
            handler.postDelayed({ Sfx.play("app_open_door") }, 300)
            handler.postDelayed(toMenu, 4600)
            val sp = getSharedPreferences("blindcarrom", android.content.Context.MODE_PRIVATE)
            if (!sp.getBoolean("welcome_done", false) && Net.token == null) {
                sp.edit().putBoolean("welcome_done", true).apply()
                handler.postDelayed({ if (!isFinishing) startActivity(Intent(this, OnlineActivity::class.java)) }, 4800)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(
            "panel",
            when {
                current === settings -> "settings"
                current === local -> "local"
                current === support -> "support"
                current === more -> "more"
                current === notifsPanel -> "notifs"
                current === splash -> "menu"
                else -> "menu"
            }
        )
    }

    private fun soundText(on: Boolean) =
        if (on) L.tr("आवाज़: चालू. बंद करने के लिए दबाएँ", "Sound: on. Press to turn off")
        else L.tr("आवाज़: बंद. चालू करने के लिए दबाएँ", "Sound: off. Press to turn on")

    private fun vibeText(on: Boolean) =
        if (on) L.tr("कंपन: चालू. बंद करने के लिए दबाएँ", "Vibration: on. Press to turn off")
        else L.tr("कंपन: बंद. चालू करने के लिए दबाएँ", "Vibration: off. Press to turn on")

    private fun refreshSettings() {
        findViewById<Button>(R.id.btnSound).text = soundText(Fx.soundOn)
        findViewById<Button>(R.id.btnVibe).text = vibeText(Fx.vibeOn)
        val hi = L.isHindi()
        findViewById<Button>(R.id.btnLangEn).text =
            if (!hi) "English, " + L.tr("चुनी हुई", "selected") else "English"
        findViewById<Button>(R.id.btnLangHi).text =
            if (hi) "हिन्दी, चुनी हुई" else "हिन्दी (Hindi)"
    }

    private fun setLanguage(code: String) {
        if (L.code() == code) {
            Fx.press(this, "fx")
            return
        }
        Fx.press(this, "fx")
        L.set(this, code)
        // भाषा बदलते ही स्क्रीन अपने आप दोबारा बनेगी
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(code))
    }

    private fun showPanel(panel: View, titleId: Int) {
        for (p in panels) p.visibility = View.GONE
        panel.visibility = View.VISIBLE
        current = panel
        val title = findViewById<TextView>(titleId)
        title.post {
            title.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        }
        if (panel === menu) {
            refreshIdentity()
            handler.postDelayed({ announceNew() }, 1500)
        }
    }

    /** एडमिन के निजी संदेश (inbox) को सबके लिए वाली सूचनाओं के साथ नई-से-पुरानी क्रम में मिलाना. */
    private fun mergeInbox(list: JSONArray?): JSONArray? {
        val mine = Net.inbox
        if (mine == null || mine.length() == 0) return list
        val all = ArrayList<org.json.JSONObject>()
        for (i in 0 until mine.length()) all.add(mine.getJSONObject(i))
        if (list != null) for (i in 0 until list.length()) all.add(list.getJSONObject(i))
        all.sortByDescending { it.optLong("at") }
        val out = JSONArray()
        for (o in all) out.put(o)
        return out
    }

    // ---------- पहचान की पंक्ति ----------
    private fun refreshIdentity() {
        val tv = findViewById<TextView>(R.id.tvIdentity)
        // Google sign-in is deprecated: button stays hidden.
        findViewById<Button>(R.id.btnGoogle).visibility = View.GONE
        // Inventory uses the menu slot that was cricket.
        findViewById<Button>(R.id.btnCricket).visibility = View.VISIBLE
        tv.text = if (Net.token != null && Net.myName.isNotEmpty())
            L.tr("${Net.myName}, लेवल ${Net.level}", "${Net.myName}, level ${Net.level}")
        else L.tr("मेहमान. ऑनलाइन खेलने के लिए लॉगिन कीजिए.", "Guest. Sign in to play online.")
    }

    private fun googleLogin() {
        GoogleSignIn.start(this) { idToken, err ->
            if (idToken.isEmpty()) {
                val msg = if (err.contains("Cancel")) "Google sign-in cancelled." else "Google sign-in error: " + err.take(220)
                android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show(); return@start
            }
            Net.bg({ Net.call("POST", "/api/google/login", JSONObject().put("idToken", idToken), 60000) }) { r ->
                val j = r.json
                when {
                    r.ok && j != null -> {
                        Net.saveSession(this, j.optString("id"), j.optString("name"), j.optString("token"), j.optInt("level", 1))
                        getSharedPreferences("blindcarrom", MODE_PRIVATE).edit().putBoolean("banned_cached", false).apply()
                        refreshIdentity()
                        android.widget.Toast.makeText(this, "Signed in.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    j?.optString("error") == "banned" -> showBanScreen()
                    j?.optString("error") == "google_not_linked" -> {
                        android.widget.Toast.makeText(this, "This Google account is not linked yet. Please sign up in Online Play first.", android.widget.Toast.LENGTH_LONG).show()
                        startActivity(Intent(this, OnlineActivity::class.java))
                    }
                    else -> android.widget.Toast.makeText(this, "Google sign-in failed. Please try again.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showSuspendScreen(until: Long, reason: String) {
        if (isFinishing) return
        val prefs = getSharedPreferences("blindcarrom", MODE_PRIVATE)
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle("Account suspended")
            .setCancelable(false)
            .setPositiveButton("OK") { _, _ -> finishAffinity() }
            .create()
        dlg.show()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                if (!dlg.isShowing) return
                val left = until - System.currentTimeMillis()
                if (left <= 0) {
                    prefs.edit().remove("suspended_until").apply()
                    dlg.dismiss()
                    recreate()
                    return
                }
                val d = left / 86400000L
                val h = (left / 3600000L) % 24
                val m = (left / 60000L) % 60
                val s = (left / 1000L) % 60
                dlg.setMessage("Time left: ${d}d ${h}h ${m}m ${s}s.\nReason: " + reason.ifEmpty { "Not given" } + "\nTo appeal, email Bits.headquarter505@gmail.com.")
                handler.postDelayed(this, 1000)
            }
        }
        handler.post(tick)
    }

    private fun showBanScreen() {
        if (isFinishing) return
        android.app.AlertDialog.Builder(this)
            .setTitle("Account blocked")
            .setMessage("You have been banned from Blind Hub. You cannot use the app until you are unblocked. To appeal, email Bits.headquarter505@gmail.com.")
            .setCancelable(false)
            .setPositiveButton("OK") { _, _ -> finishAffinity() }
            .show()
    }

    override fun onResume() {
        super.onResume()
        if (::menu.isInitialized) refreshIdentity()
        Invites.start(this)
    }

    override fun onPause() {
        Invites.stop()
        super.onPause()
    }

    // ---------- सूचनाएँ ----------
    private fun newCount(): Int {
        val l = notifList ?: return 0
        val seen = prefs.getLong("notif_seen", 0L)
        var n = 0
        for (i in 0 until l.length()) if (l.getJSONObject(i).optLong("at") > seen) n++
        return n
    }

    private fun updateNotifButton() {
        val n = newCount()
        findViewById<Button>(R.id.btnNotifs).text =
            if (n > 0) L.tr("सूचनाएँ, $n नई", "Notifications, $n new") else getString(R.string.btn_notifs)
    }

    private fun announceNew() {
        val n = newCount()
        if (n > 0 && !announced && current === menu) {
            announced = true
            findViewById<Button>(R.id.btnNotifs).announceForAccessibility(
                L.tr("आपकी $n नई सूचनाएँ हैं.", "You have $n new notifications.")
            )
        }
    }

    private fun timeAgo(at: Long): String {
        val mins = ((System.currentTimeMillis() - at) / 60000L).coerceAtLeast(0L)
        return when {
            mins < 1 -> L.tr("अभी", "just now")
            mins < 60 -> L.tr("$mins मिनट पहले", "$mins minutes ago")
            mins < 1440 -> L.tr("${mins / 60} घंटे पहले", "${mins / 60} hours ago")
            else -> L.tr("${mins / 1440} दिन पहले", "${mins / 1440} days ago")
        }
    }

    private fun addNotifText(parent: LinearLayout, text: String) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 18f
        tv.isFocusable = true
        tv.setPadding(0, 0, 0, (16 * resources.displayMetrics.density).toInt())
        parent.addView(tv)
    }

    private fun showNotifs() {
        showPanel(notifsPanel, R.id.titleNotifs)
        renderNotifs()
        if (notifList == null) {
            Net.refreshHome(this) { list ->
                if (!isDestroyed) {
                    notifList = mergeInbox(list)
                    updateNotifButton()
                    if (current === notifsPanel) renderNotifs()
                }
            }
        }
    }

    private fun renderNotifs() {
        val list = findViewById<LinearLayout>(R.id.notifList)
        list.removeAllViews()
        val l = notifList
        if (l == null) {
            addNotifText(list, L.tr("सूचनाएँ लाई जा रही हैं. इंटरनेट चालू रखिए, पहली बार कुछ देर लग सकती है.", "Loading notifications. Keep your internet on, the first time can take a while."))
            return
        }
        if (l.length() == 0) addNotifText(list, L.tr("अभी कोई सूचना नहीं है.", "There are no notifications."))
        var newest = prefs.getLong("notif_seen", 0L)
        for (i in 0 until l.length()) {
            val n = l.getJSONObject(i)
            val at = n.optLong("at")
            addNotifText(list, "${n.optString("text")}. ${timeAgo(at)}")
            if (at > newest) newest = at
        }
        // खोलते ही सब पढ़ी हुई गिनी जाती हैं
        prefs.edit().putLong("notif_seen", newest).apply()
        updateNotifButton()
    }

    private fun startGame(mode: String, p1: String, p2: String) {
        val i = Intent(this, GameActivity::class.java)
        i.putExtra("mode", mode)
        i.putExtra("p1", p1)
        i.putExtra("p2", p2)
        i.putExtra("rules", if (icf) "icf" else "simple")
        startActivity(i)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
    private fun showDevBadge(name: String) {
        val parent = findViewById<android.widget.Button>(R.id.btnBus).parent as? android.view.ViewGroup ?: return
        if (parent.findViewWithTag<android.view.View>("devbadge") != null) return
        val tv = android.widget.TextView(this)
        tv.tag = "devbadge"
        tv.text = if (name.isEmpty()) "Developer" else "$name, Developer"
        tv.textSize = 20f
        tv.setPadding(16, 16, 16, 16)
        parent.addView(tv, 0)
    }
}
