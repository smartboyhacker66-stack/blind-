package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

/**
 * "The World of Glory": आवाज़-प्रधान सर्वाइवल खेल.
 * - ऑफ़लाइन: खेल का तर्क WorldLogic.kt में, फ़ोन पर ही चलता है.
 * - ऑनलाइन (2-3 खिलाड़ी): खेल की स्थिति सर्वर पर है (server/world.js). यहाँ सिर्फ़ कार्रवाई भेजी जाती है
 *   और हर कुछ सौ मिलीसेकंड में स्थिति व घटनाएँ ली जाती हैं.
 */
class WorldOfGloryActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false

    // ऑफ़लाइन
    private var game: WorldGame? = null
    private var running = false

    // ऑनलाइन
    private var online = false
    private var inGame = false
    private var roomCode = ""
    private var lastSeq = 0L
    private var snap: JSONObject? = null
    private var overShown = false

    private var hardMap = false
    private var pickerOpen = false     // लॉबी से सामान लेने की सूची खुली है
    private val buttons = ArrayList<Button>()
    // हर खेल-बटन और उसका समूह: समूह तय करता है कि कब दिखे (लॉबी, ज़मीन पर, उड़ते समय...)
    private val gameBtns = ArrayList<Pair<Button, String>>()
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var playersView: TextView? = null
    private var startBtn: Button? = null
    private var voiceBtn: Button? = null
    private val voice by lazy { VoiceChat(this) { msg -> toast(msg) } }

    private val tickLoop = object : Runnable {
        override fun run() {
            val g = game ?: return
            if (!running || online) return
            announce(g.tick(TICK))
            refresh()
            if (g.over) {
                running = false
                onOver(g)
            } else {
                handler.postDelayed(this, TICK)
            }
        }
    }

    private val pollLoop = object : Runnable {
        override fun run() {
            if (destroyed || !online || roomCode.isEmpty()) return
            pollOnce()
            handler.postDelayed(this, if (inGame) 400L else 800L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this)
        TtsRouter.init(this)
        val scroll = ScrollView(this)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 12)
        root.setPadding(pad, pad, pad, pad)
        scroll.addView(root)
        setContentView(scroll)
        showSetup()
        // न्योते से आए हैं तो सीधे उसी कमरे की लॉबी में
        intent?.getStringExtra("room_code")?.takeIf { it.isNotEmpty() }?.let { enterLobby(it, false) }
    }

    override fun onPause() {
        Invites.stop()
        super.onPause()
        running = false
        handler.removeCallbacksAndMessages(null)
    }

    override fun onResume() {
        super.onResume()
        Invites.start(this)
        if (online && roomCode.isNotEmpty()) startPolling()
        val g = game
        if (!online && g != null && !g.over) {
            running = true
            handler.postDelayed(tickLoop, TICK)
        }
    }

    override fun onDestroy() {
        destroyed = true
        voice.stop()
        Invites.stop()
        handler.removeCallbacksAndMessages(null)
        running = false
        super.onDestroy()
    }

    // ---------- पहली स्क्रीन ----------
    private fun showSetup() {
        running = false
        online = false
        inGame = false
        handler.removeCallbacksAndMessages(null)
        root.removeAllViews()
        buttons.clear()
        Ui.text(this, root, "The World of Glory", 26f, true)
        Ui.text(this, root, L.tr(
            "हेडफ़ोन लगाइए. खेल से पहले 30 सेकंड की लॉबी है: वहाँ से सामान लीजिए. फिर आप नक़्शे पर चलते हैं. आपके बैग में चार मैगज़ीन पैकेट हैं और एक गन है. दुश्मनों से बचिए, रेस्ट रूम में आराम कीजिए, और अगर विमान मिले तो उड़ जाइए.",
            "Wear headphones. There is a 30 second lobby before the match: take your items there. Then you move on the map. Your bag has four magazine packets and a gun. Avoid enemies, rest in the rest rooms, and if you have a plane, fly over the map."), 17f)
        Ui.text(this, root, L.tr("अकेले खेलें", "Play alone"), 20f, true)
        Ui.button(this, root, L.tr("The Fellows of United States: आसान, सीखने का नक़्शा", "The Fellows of United States: easy, training map")) { startGame(false) }
        Ui.button(this, root, L.tr("The Kings of Mumbai: कठिन, लगातार हमले", "The Kings of Mumbai: hard, endless attacks")) { startGame(true) }
        Ui.text(this, root, L.tr("ऑनलाइन (2 या 3 खिलाड़ी)", "Online (2 or 3 players)"), 20f, true)
        Ui.button(this, root, L.tr("नया ऑनलाइन कमरा: आसान नक़्शा", "New online room: easy map")) { createRoom(false) }
        Ui.button(this, root, L.tr("नया ऑनलाइन कमरा: कठिन नक़्शा", "New online room: hard map")) { createRoom(true) }
        val code = EditText(this)
        code.hint = L.tr("कमरे का छह अंकों का कोड", "Room code, six digits")
        code.inputType = InputType.TYPE_CLASS_NUMBER
        code.filters = arrayOf(android.text.InputFilter.LengthFilter(6))
        code.maxLines = 1
        root.addView(code)
        Ui.button(this, root, L.tr("कोड से कमरे में जुड़ें", "Join a room with code")) {
            val c = code.text.toString().trim()
            if (c.length != 6) toast(L.tr("छह अंकों का कोड डालिए.", "Enter the six digit code."))
            else joinRoom(c)
        }
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }
    }

    // ---------- ऑनलाइन: कमरा और लॉबी ----------
    private fun createRoom(hard: Boolean) {
        Net.bg({ Net.call("POST", "/api/world/create", JSONObject().put("hard", hard)) }, { r ->
            if (!destroyed) {
                if (r.ok && r.json != null) enterLobby(r.json.optString("code"), hard)
                else toast(roomError(r.error))
            }
        })
    }

    private fun joinRoom(code: String) {
        Net.bg({ Net.call("POST", "/api/world/join", JSONObject().put("code", code)) }, { r ->
            if (!destroyed) {
                if (r.ok && r.json != null) enterLobby(r.json.optString("code"), false)
                else toast(roomError(r.error))
            }
        })
    }

    private fun enterLobby(code: String, hard: Boolean) {
        roomCode = code
        online = true
        inGame = false
        overShown = false
        lastSeq = 0L
        snap = null
        hardMap = hard
        showLobby()
        startPolling()
    }

    private fun showLobby() {
        root.removeAllViews()
        buttons.clear()
        Ui.text(this, root, L.tr("ऑनलाइन कमरा", "Online room"), 24f, true)
        val spoken = roomCode.toCharArray().joinToString(" ")
        Ui.text(this, root, L.tr("कमरे का कोड: $spoken. दोस्तों को यही कोड दीजिए. 2 या 3 खिलाड़ी चाहिए.",
            "Room code: $spoken. Give this code to your friends. You need 2 or 3 players."), 17f)
        playersView = Ui.text(this, root, "", 17f)
        playersView?.isFocusable = true
        startBtn = Ui.button(this, root, L.tr("खेल शुरू करें (केवल मेज़बान)", "Start the game (host only)")) {
            Net.bg({ Net.call("POST", "/api/world/start", JSONObject()) }, { r ->
                if (!destroyed && !r.ok) toast(startError(r.error))
                pollOnce()
            })
        }
        // वॉइस चैट: बटन सिर्फ़ Golden Pass वालों को दिखता है
        voiceBtn = Ui.button(this, root, L.tr("वॉइस चैट शुरू करो (सामने वाले से पूछा जाएगा)", "Start voice chat in this room (the other player will be asked)")) {
            voice.invite()
        }
        voiceBtn?.visibility = android.view.View.GONE
        Ui.button(this, root, L.tr("किसी को कमरे में बुलाओ (username)", "Invite someone to this room (username)")) { Invites.inviteDialog(this) }
        Ui.button(this, root, L.tr("कमरा छोड़ें", "Leave the room")) { leaveRoom() }
        updateLobby()
    }

    private fun updateLobby() {
        val s = snap ?: return
        val players = s.optJSONArray("players") ?: JSONArray()
        val names = ArrayList<String>()
        for (i in 0 until players.length()) names.add(players.getJSONObject(i).optString("name"))
        val hostId = s.optString("hostId")
        val iAmHost = hostId == Net.myId
        playersView?.text = L.tr("खिलाड़ी (${names.size}/3): ${names.joinToString(", ")}", "Players (${names.size}/3): ${names.joinToString(", ")}")
        startBtn?.visibility = if (iAmHost) android.view.View.VISIBLE else android.view.View.GONE
        voiceBtn?.visibility = if (voice.golden) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun leaveRoom() {
        val code = roomCode
        voice.stop()
        online = false
        inGame = false
        roomCode = ""
        handler.removeCallbacks(pollLoop)
        if (code.isNotEmpty()) Net.bg({ Net.call("POST", "/api/world/leave", JSONObject()) }, { })
        showSetup()
    }

    private fun startPolling() {
        if (online) voice.start()
        handler.removeCallbacks(pollLoop)
        handler.post(pollLoop)
    }

    private fun pollOnce() {
        if (!online || roomCode.isEmpty()) return
        val since = lastSeq
        Net.bg({ Net.call("GET", "/api/world/state?since=$since", null, 10000) }, { r ->
            if (!destroyed) {
                if (r.ok && r.json != null) applyOnline(r.json)
                else if (r.error == "not_in_room") {
                    toast(L.tr("कमरा बंद हो गया है.", "The room has closed."))
                    leaveRoom()
                }
            }
        })
    }

    private fun applyOnline(j: JSONObject) {
        snap = j
        val list = ArrayList<WEvent>()
        val evs = j.optJSONArray("events")
        if (evs != null) {
            for (i in 0 until evs.length()) {
                val e = evs.getJSONObject(i)
                val sound = e.optString("sound", "")
                list.add(WEvent(e.optString("en"), e.optString("hi"), if (sound.isEmpty()) null else sound, e.optDouble("pan", 0.0).toFloat()))
            }
        }
        lastSeq = maxOf(lastSeq, j.optLong("seq", 0L))
        announce(list)
        if (!inGame && !overShown && j.optBoolean("started")) enterOnlineGame()
        if (!inGame) updateLobby()
        if (inGame) refreshOnline()
        if (inGame && !overShown && j.optBoolean("over")) {
            overShown = true
            onOverOnline(j)
        }
    }

    private fun enterOnlineGame() {
        inGame = true
        overShown = false
        hardMap = snap?.optBoolean("hard") ?: hardMap
        buildGameScreen()
        setButtonsEnabled(true)
        refreshOnline()
    }

    private fun roomError(e: String): String = when (e) {
        "not_found" -> L.tr("ऐसा कमरा नहीं मिला. कोड जाँचिए.", "No such room. Check the code.")
        "room_full" -> L.tr("कमरा भरा है (3 खिलाड़ी).", "The room is full (3 players).")
        "already_started" -> L.tr("इस कमरे का खेल शुरू हो चुका है.", "The game in this room has already started.")
        else -> L.tr("कमरा नहीं बन या जुड़ पाया. फिर कोशिश कीजिए.", "Could not create or join the room. Try again.")
    }

    private fun startError(e: String): String = when (e) {
        "need_players" -> L.tr("कम से कम 2 खिलाड़ी चाहिए.", "At least 2 players are needed.")
        "not_host" -> L.tr("केवल मेज़बान खेल शुरू कर सकता है.", "Only the host can start.")
        else -> L.tr("खेल शुरू नहीं हो पाया.", "The game could not start.")
    }

    private fun onOverOnline(j: JSONObject) {
        setButtonsEnabled(false)
        val winnerId = j.optString("winnerId")
        val players = j.optJSONArray("players") ?: JSONArray()
        var winnerName = ""
        for (i in 0 until players.length()) {
            val p = players.getJSONObject(i)
            if (p.optString("id") == winnerId) winnerName = p.optString("name")
        }
        val king = j.optBoolean("king")
        val result = when {
            winnerId.isEmpty() -> L.tr("कोई नहीं बचा. खेल ख़त्म.", "Nobody survived. Game over.")
            winnerId == Net.myId && king -> L.tr("आप मुंबई के राजा बने! आप जीत गए.", "You became the King of Mumbai! You win.")
            winnerId == Net.myId -> L.tr("आप जीत गए!", "You win!")
            else -> L.tr("$winnerName जीता. आप हार गए.", "$winnerName won. You lost.")
        }
        status.text = result
        TtsRouter.speak("game", result)
        Ui.button(this, root, L.tr("मुख्य पन्ना", "Start screen")) { leaveRoom() }
    }

    // ---------- खेल की स्क्रीन (ऑफ़लाइन और ऑनलाइन दोनों) ----------
    private fun buildGameScreen() {
        root.removeAllViews()
        buttons.clear()
        gameBtns.clear()
        pickerOpen = false
        status = Ui.text(this, root, "", 17f)
        status.isFocusable = true
        fun act(label: String, desc: String, name: String, group: String, hold: Boolean = false, args: JSONObject? = null, local: (WorldGame) -> List<WEvent>) {
            val b = if (hold) Ui.holdButton(this, root, label, desc) { perform(name, args, local) }
            else Ui.button(this, root, label, desc) { perform(name, args, local) }
            buttons.add(b)
            gameBtns.add(Pair(b, group))
        }
        // लॉबी में सामान लेना
        val take = Ui.button(this, root, L.tr("लॉबी से सामान लो", "Take item from the lobby"), L.tr("लॉबी से एक चीज़ चुनिए", "Choose an item from the lobby")) { showLobbyPicker() }
        buttons.add(take); gameBtns.add(Pair(take, "lobby"))
        act(L.tr("विमान उड़ाओ", "Deploy plane"), L.tr("बैग का विमान उड़ाइए. वह अपने-आप आगे चलेगा", "Deploy the plane from your bag. It flies forward on its own"), "deploy_plane", "deploy") { it.deployPlane() }
        act(L.tr("आगे बढ़ो", "Move forward"), L.tr("आगे बढ़ो", "Move forward"), "forward", "ground", hold = true) { it.forward() }
        act(L.tr("पीछे हटो", "Move backward"), L.tr("पीछे हटो", "Move backward"), "backward", "ground", hold = true) { it.backward() }
        act(L.tr("बाएँ मुड़ो", "Turn left"), L.tr("बाएँ लेन में जाओ", "Move to left lane"), "turnLeft", "combat") { it.turnLeft() }
        act(L.tr("दाएँ मुड़ो", "Turn right"), L.tr("दाएँ लेन में जाओ", "Move to right lane"), "turnRight", "combat") { it.turnRight() }
        act(L.tr("फ़ायर करो", "Fire"), L.tr("गोली चलाओ", "Fire the gun"), "fire", "combat") { it.fire() }
        act(L.tr("मैगज़ीन पैकेट फाड़ो", "Rip magazine packet"), L.tr("पैकेट फाड़ो", "Open the packet"), "ripPacket", "always") { it.ripPacket() }
        act(L.tr("मैगज़ीन लोड करो", "Load magazine"), L.tr("गन में मैगज़ीन लोड करो", "Load the magazine into the gun"), "loadMag", "always") { it.loadMag() }
        act(L.tr("बैग की चेन बंद करो", "Zip bag"), L.tr("बैग बंद और लॉक करो", "Zip and lock the bag"), "zip", "always") { it.zip() }
        act(L.tr("बाइक चलाओ / रोको", "Ride or stop bike"), L.tr("बाइक चालू या बंद करो", "Start or stop the bike"), "ride", "ground") { it.ride() }
        act(L.tr("ग्रेनेड फेंको", "Throw grenade"), L.tr("ग्रेनेड फेंको", "Throw a grenade"), "grenade", "combat") { it.grenade() }
        act(L.tr("ग्रेनाइट बम फेंको", "Throw granite bomb"), L.tr("38 पैकेट का ग्रेनाइट बम. धमाके के दायरे में विमान भी गिरता है", "38 packet granite bomb. A blast also brings down a plane in its range"), "granite", "combat") { it.granite() }
        act(L.tr("चाकू चलाओ", "Use knife"), L.tr("पास के दुश्मन पर चाकू", "Knife a close enemy"), "knife", "combat") { it.knife() }
        act(L.tr("मेडकिट लगाओ", "Use medkit"), L.tr("सेहत के लिए मेडकिट", "Use a medkit for health"), "medkit", "combat") { it.medkit() }
        act(L.tr("दोहराओ घोषणा", "Repeat Announcement"), L.tr("आख़िरी घोषणा फिर से सुनिए", "Hear the last announcement again"), "repeat", "fly") { it.repeatAnnouncement() }
        act(L.tr("विमान कहाँ है", "Where is Plane"), L.tr("विमान की दूरी, ज़ोन और दिशा", "Plane distance, zone and direction"), "where_plane", "fly") { it.wherePlane() }
        act(L.tr("उतरो", "Land"), L.tr("विमान से उतरिए, जहाँ विमान है वहीं", "Land from the plane, where it is now"), "land", "fly") { it.land() }
        val friendsBtn = Ui.button(this, root, L.tr("दोस्त", "Friends"), L.tr("दोस्त चुनिए या उनके साथ कार्रवाई कीजिए", "Choose a friend or act with a friend")) { showFriends() }
        buttons.add(friendsBtn); gameBtns.add(Pair(friendsBtn, "always"))
        if (online) {
            val tgt = Ui.button(this, root, L.tr("दूसरे खिलाड़ी को निशाना बनाओ", "Target another player"), L.tr("दूसरे खिलाड़ी को चुनिए", "Choose another player")) { showTargets() }
            buttons.add(tgt); gameBtns.add(Pair(tgt, "combat"))
            Ui.button(this, root, L.tr("खेल छोड़कर कमरे से बाहर", "Leave the game")) { leaveRoom() }
        } else {
            Ui.button(this, root, L.tr("खेल छोड़कर मुख्य पन्ना", "Quit to the start screen")) { showSetup() }
        }
        refresh()
    }

    /** कौन-सा बटन अभी दिखे: लॉबी, ज़मीन, उड़ान और विमान की मौजूदगी के हिसाब से. */
    private fun updateButtons(lobby: Boolean, flying: Boolean, owned: Boolean) {
        for ((b, grp) in gameBtns) {
            val show = when (grp) {
                "lobby" -> lobby
                "deploy" -> owned && !flying
                "ground" -> !lobby && !flying
                "fly" -> flying
                "combat" -> !lobby
                else -> true
            }
            b.visibility = if (show) android.view.View.VISIBLE else android.view.View.GONE
        }
    }

    private fun itemLabel(i: WItem): String = when (i) {
        WItem.GRENADE -> L.tr("ग्रेनेड", "grenade")
        WItem.KNIFE -> L.tr("चाकू", "knife")
        WItem.MEDKIT -> L.tr("मेडकिट", "medkit")
        WItem.MAGAZINE -> L.tr("मैगज़ीन पैकेट", "magazine packet")
        WItem.GRANITE -> L.tr("ग्रेनाइट बम", "granite bomb")
        WItem.AEROPLANE -> L.tr("विमान", "plane")
    }

    /** लॉबी से चीज़ चुनने की सूची: हर चीज़ पर एक-एक लेने का बटन. */
    private fun showLobbyPicker() {
        root.removeAllViews()
        buttons.clear()
        gameBtns.clear()
        pickerOpen = true
        status = Ui.text(this, root, "", 17f)
        status.isFocusable = true
        Ui.text(this, root, L.tr("लॉबी से सामान लीजिए. जो पहले लेगा, उसी को मिलेगा.", "Take items from the lobby. First come, first served."), 17f)
        for (item in LOBBY_ITEMS) {
            val label = itemLabel(item)
            Ui.button(this, root, L.tr("$label लो, एक", "Take one $label"), L.tr("एक $label लीजिए", "Take one $label")) {
                val args = JSONObject().put("item", item.name).put("count", 1)
                perform("lobby_take", args) { it.lobbyTake(item, 1) }
            }
        }
        Ui.button(this, root, L.tr("वापस खेल पर", "Back to the game")) { buildGameScreen() }
        refresh()
    }

    /** दोस्त: ऑनलाइन में साथी खिलाड़ी; ऑफ़लाइन में कोई नहीं. */
    private fun showFriends() {
        root.removeAllViews()
        buttons.clear()
        gameBtns.clear()
        pickerOpen = false
        Ui.text(this, root, L.tr("दोस्त", "Friends"), 22f, true)
        val s = snap
        val players = s?.optJSONArray("players")
        var any = false
        if (online && players != null) {
            for (i in 0 until players.length()) {
                val p = players.getJSONObject(i)
                if (p.optString("id") == Net.myId || !p.optBoolean("alive")) continue
                any = true
                val pid = p.optString("id")
                val pname = p.optString("name")
                Ui.text(this, root, pname, 18f, true)
                Ui.button(this, root, L.tr("$pname को दोस्त चुनो", "Choose $pname as friend")) { sendOnline("target_friend", JSONObject().put("target", pid)) }
                for ((kind, lbl) in listOf(
                    Pair("slap", L.tr("थप्पड़ मारो", "Slap")),
                    Pair("kick", L.tr("लात मारो", "Kick")),
                    Pair("high_five", L.tr("हाई-फ़ाइव", "High five")),
                    Pair("hug", L.tr("गले मिलो", "Hug")))) {
                    Ui.button(this, root, "$lbl: $pname", "$lbl $pname") { sendOnline("friend_action", JSONObject().put("target", pid).put("action", kind)) }
                }
            }
        }
        if (!any) Ui.text(this, root, L.tr("यहाँ कोई दोस्त नहीं है.", "No friends here."), 18f)
        Ui.button(this, root, L.tr("वापस खेल पर", "Back to the game")) { buildGameScreen() }
    }

    private fun showTargets() {
        val s = snap ?: return
        val players = s.optJSONArray("players") ?: return
        root.removeAllViews()
        buttons.clear()
        gameBtns.clear()
        Ui.text(this, root, L.tr("किसे निशाना बनाएँ?", "Who should you target?"), 22f, true)
        for (i in 0 until players.length()) {
            val p = players.getJSONObject(i)
            if (p.optString("id") == Net.myId || !p.optBoolean("alive")) continue
            val pid = p.optString("id")
            val pname = p.optString("name")
            Ui.button(this, root, L.tr("$pname को निशाना बनाओ", "Target $pname")) {
                Net.bg({ Net.call("POST", "/api/world/act", JSONObject().put("action", "target").put("arg", pid)) }, { _ ->
                    if (!destroyed) pollOnce()
                })
                buildGameScreen()
            }
        }
        Ui.button(this, root, L.tr("वापस खेल पर", "Back to the game")) { buildGameScreen() }
    }

    /** ऑनलाइन कार्रवाई सर्वर को भेजना (args = कार्रवाई का arg). */
    private fun sendOnline(name: String, args: JSONObject?) {
        if (!inGame) return
        Fx.press(this, "start")
        val body = JSONObject().put("action", name)
        if (args != null) body.put("arg", args)
        Net.bg({ Net.call("POST", "/api/world/act", body) }, { r ->
            if (!destroyed) {
                if (!r.ok && r.error.isNotEmpty() && r.error != "eliminated") toast(L.tr("अभी यह नहीं हो सकता.", "Not possible right now."))
                pollOnce()
            }
        })
    }

    private fun perform(name: String, args: JSONObject? = null, local: (WorldGame) -> List<WEvent>) {
        if (online) {
            sendOnline(name, args)
            return
        }
        val g = game ?: return
        if (g.over) return
        Fx.press(this, "start")
        announce(local(g))
        refresh()
        if (g.over) { running = false; onOver(g) }
    }

    private fun setButtonsEnabled(on: Boolean) {
        for (b in buttons) b.isEnabled = on
    }

    private fun announce(events: List<WEvent>) {
        events.forEachIndexed { i, e ->
            e.sound?.let { Synth.play(it, e.pan) }
            // क़दम और गोली की हर बार बोलने से आवाज़ें आपस में टकराएँगी, इसलिए वो सिर्फ़ ध्वनि से बताई जाती हैं
            if (e.en == "Step" || e.en == "Bike moving" || e.en == "Shot fired") return@forEachIndexed
            TtsRouter.speak("game", L.tr(e.hi, e.en), i == 0)
        }
    }

    private fun lobbySecondsText(ms: Long): String = L.tr("${(ms + 999) / 1000} सेकंड", "${(ms + 999) / 1000} seconds")

    private fun refresh() {
        val g = game ?: return
        val lane = when (g.lane) { -1 -> L.tr("बाएँ", "left"); 1 -> L.tr("दाएँ", "right"); else -> L.tr("बीच", "center") }
        val bag = L.tr(
            "ग्रेनेड ${g.count(WItem.GRENADE)}, चाकू ${g.count(WItem.KNIFE)}, मेडकिट ${g.count(WItem.MEDKIT)}, मैगज़ीन पैकेट ${g.count(WItem.MAGAZINE)}, विमान ${g.count(WItem.AEROPLANE)}",
            "grenades ${g.count(WItem.GRENADE)}, knives ${g.count(WItem.KNIFE)}, medkits ${g.count(WItem.MEDKIT)}, magazine packets ${g.count(WItem.MAGAZINE)}, planes ${g.count(WItem.AEROPLANE)}")
        val stock = LOBBY_ITEMS.joinToString(", ") { "${itemLabel(it)} ${g.stock[it] ?: 0}" }
        val lobbyPart = if (g.lobbyActive) L.tr("लॉबी: ${lobbySecondsText(g.lobbyLeftMs)} बाक़ी, स्टॉक: $stock | ", "Lobby: ${lobbySecondsText(g.lobbyLeftMs)} left, stock: $stock | ") else ""
        val planePart = if (g.flying) {
            val z = zoneNames(g.pos)
            L.tr("विमान में, ${z.hi} | ", "in the plane, ${z.en} | ")
        } else ""
        status.text = lobbyPart + planePart + L.tr(
            "नक़्शा: ${if (hardMap) "कठिन" else "आसान"} | सेहत ${g.hp} | दूरी ${g.pos} / ${WorldGame.GOAL} मीटर | लेन $lane | गन में ${g.mag} गोलियाँ | बैग: $bag",
            "Map: ${if (hardMap) "hard" else "easy"} | health ${g.hp} | distance ${g.pos} of ${WorldGame.GOAL} m | lane $lane | gun ${g.mag} rounds | bag: $bag")
        updateButtons(g.lobbyActive, g.flying, g.count(WItem.AEROPLANE) > 0)
        // लॉबी ख़त्म हुई और सूची खुली है, तो खेल की स्क्रीन पर लौटें
        if (pickerOpen && !g.lobbyActive) buildGameScreen()
    }

    private val onlineItemKeys = listOf("GRENADE", "KNIFE", "MEDKIT", "MAGAZINE", "GRANITE")
    private val onlineItemWords = mapOf(
        "GRENADE" to Pair("ग्रेनेड", "grenade"), "KNIFE" to Pair("चाकू", "knife"), "MEDKIT" to Pair("मेडकिट", "medkit"),
        "MAGAZINE" to Pair("मैगज़ीन पैकेट", "magazine packet"), "GRANITE" to Pair("ग्रेनाइट बम", "granite bomb"),
    )

    private fun refreshOnline() {
        val s = snap ?: return
        val me = s.optJSONObject("you") ?: return
        val bag = me.optJSONObject("bag") ?: JSONObject()
        val lane = when (me.optInt("lane")) { -1 -> L.tr("बाएँ", "left"); 1 -> L.tr("दाएँ", "right"); else -> L.tr("बीच", "center") }
        val others = ArrayList<String>()
        val players = s.optJSONArray("players") ?: JSONArray()
        for (i in 0 until players.length()) {
            val p = players.getJSONObject(i)
            if (p.optString("id") == Net.myId) continue
            others.add("${p.optString("name")} (${if (p.optBoolean("alive")) L.tr("सेहत ${p.optInt("hp")}", "health ${p.optInt("hp")}") else L.tr("बाहर", "out")})")
        }
        val bagText = L.tr(
            "ग्रेनेड ${bag.optInt("GRENADE")}, चाकू ${bag.optInt("KNIFE")}, मेडकिट ${bag.optInt("MEDKIT")}, मैगज़ीन पैकेट ${bag.optInt("MAGAZINE")}, विमान ${bag.optInt("AEROPLANE")}",
            "grenades ${bag.optInt("GRENADE")}, knives ${bag.optInt("KNIFE")}, medkits ${bag.optInt("MEDKIT")}, magazine packets ${bag.optInt("MAGAZINE")}, planes ${bag.optInt("AEROPLANE")}")
        val lobby = s.optJSONObject("lobby")
        val lobbyActive = lobby?.optBoolean("active") == true
        val lobbyPart = if (lobbyActive) {
            val st = lobby?.optJSONObject("stock") ?: JSONObject()
            val stock = onlineItemKeys.joinToString(", ") { k -> "${onlineItemWords[k]?.let { L.tr(it.first, it.second) } ?: k} ${st.optInt(k)}" }
            L.tr("लॉबी: ${lobbySecondsText(lobby?.optLong("endsInMs") ?: 0L)} बाक़ी, स्टॉक: $stock | ", "Lobby: ${lobbySecondsText(lobby?.optLong("endsInMs") ?: 0L)} left, stock: $stock | ")
        } else ""
        val plane = me.optJSONObject("plane")
        val planePart = if (plane != null && plane.optBoolean("flying")) L.tr("विमान में, ${plane.optString("zone_hi")} | ", "in the plane, ${plane.optString("zone_en")} | ") else ""
        status.text = lobbyPart + planePart + L.tr(
            "ऑनलाइन, नक़्शा: ${if (hardMap) "कठिन" else "आसान"} | सेहत ${me.optInt("hp")} | दूरी ${me.optInt("pos")} / ${s.optInt("goal", WorldGame.GOAL)} मीटर | लेन $lane | गन में ${me.optInt("mag")} गोलियाँ | बैग: $bagText | दूसरे: ${others.joinToString("; ")}",
            "Online, map: ${if (hardMap) "hard" else "easy"} | health ${me.optInt("hp")} | distance ${me.optInt("pos")} of ${s.optInt("goal", WorldGame.GOAL)} m | lane $lane | gun ${me.optInt("mag")} rounds | bag: $bagText | others: ${others.joinToString("; ")}")
        updateButtons(lobbyActive, plane?.optBoolean("flying") == true, bag.optInt("AEROPLANE") > 0)
        if (pickerOpen && !lobbyActive) buildGameScreen()
    }

    // ---------- ऑफ़लाइन खेल ----------
    private fun startGame(hard: Boolean) {
        online = false
        hardMap = hard
        game = WorldGame(hard)
        buildGameScreen()
        TtsRouter.speak("game", L.tr("विमान उतर गया. लॉबी में 30 सेकंड हैं: सामान लीजिए. फिर खेल शुरू होगा.", "The plane has landed. You have 30 seconds in the lobby to take items. Then the match starts."))
        Synth.play("spinner", 0f, 0.9f)
        running = true
        handler.postDelayed(tickLoop, TICK)
        refresh()
    }

    private fun onOver(g: WorldGame) {
        setButtonsEnabled(false)
        val result = when {
            g.won && g.king -> L.tr("आप मुंबई के राजा हैं! आप जीत गए.", "You are the King of Mumbai! You win.")
            g.won -> L.tr("आप आख़िर तक पहुँच गए. आप जीत गए!", "You reached the end. You win!")
            else -> L.tr("खेल ख़त्म. आप हार गए.", "Game over. You lost.")
        }
        status.text = result
        TtsRouter.speak("game", result)
        Ui.button(this, root, L.tr("फिर से खेलें", "Play again")) { startGame(hardMap) }
        Ui.button(this, root, L.tr("मुख्य पन्ना", "Start screen")) { showSetup() }
    }

    // ---------- कीबोर्ड: तीर और Space ----------
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (!inGame && game == null) return super.onKeyDown(keyCode, event)
        val pick: Pair<String, (WorldGame) -> List<WEvent>>? = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> Pair("forward", { g: WorldGame -> g.forward() })
            KeyEvent.KEYCODE_DPAD_DOWN -> Pair("backward", { g: WorldGame -> g.backward() })
            KeyEvent.KEYCODE_DPAD_LEFT -> Pair("turnLeft", { g: WorldGame -> g.turnLeft() })
            KeyEvent.KEYCODE_DPAD_RIGHT -> Pair("turnRight", { g: WorldGame -> g.turnRight() })
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_F -> Pair("fire", { g: WorldGame -> g.fire() })
            else -> null
        }
        if (pick == null) return super.onKeyDown(keyCode, event)
        if (online && !inGame) return super.onKeyDown(keyCode, event)
        perform(pick.first, null, pick.second)
        return true
    }

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()

    companion object {
        const val TICK = 100L
    }
}
