package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/** मैच/लॉबी का टेक्स्ट चैट. स्पैम रोक: Golden Pass वालों के लिए 10 सेकंड, मुफ़्त खिलाड़ियों के लिए 60 सेकंड. चैट का ऑडिट लॉग सर्वर पर रखा जाता है. */
class ChatActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private var room = "lobby"
    private var since = 0L
    private var waitUntil = 0L
    private var gap = 60000L
    private var sending = false
    private lateinit var log: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var box: EditText
    private lateinit var sendBtn: Button
    private lateinit var info: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this); TtsRouter.init(this)
        room = (intent.getStringExtra("room") ?: "lobby").replace(Regex("[^A-Za-z0-9_-]"), "").take(40).ifEmpty { "lobby" }
        val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 14); root.setPadding(pad, pad, pad, pad)
        Ui.text(this, root, L.tr("चैट: $room", "Chat: $room"), 22f, true)
        info = Ui.text(this, root, L.tr("चैट जुड़ रही है…", "Connecting to chat…"), 16f)
        info.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        log = LinearLayout(this); log.orientation = LinearLayout.VERTICAL
        scroll = ScrollView(this); scroll.addView(log)
        scroll.isFocusable = true
        scroll.contentDescription = L.tr("संदेशों की सूची", "Message list")
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        box = EditText(this)
        box.hint = L.tr("संदेश लिखिए (200 अक्षर तक)", "Type a message (up to 200 characters)")
        box.contentDescription = box.hint
        box.filters = arrayOf(InputFilter.LengthFilter(200))
        root.addView(box)
        sendBtn = Ui.button(this, root, L.tr("भेजें", "Send")) { send() }
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }
        setContentView(root)
        if (Net.token == null) { info.text = L.tr("चैट के लिए पहले ऑनलाइन लॉगिन कीजिए.", "Sign in online first to use chat."); sendBtn.isEnabled = false; return }
        handler.post(poll)
    }

    private val poll = object : Runnable {
        override fun run() {
            if (destroyed) return
            Net.bg({ Net.call("GET", "/api/chat/poll?room=$room&since=$since", null, 15000) }, { r ->
                if (!destroyed && r.ok && r.json != null) {
                    gap = r.json.optLong("gapMs", 60000)
                    waitUntil = System.currentTimeMillis() + r.json.optLong("waitMs", 0)
                    val arr = r.json.optJSONArray("messages")
                    if (arr != null) for (i in 0 until arr.length()) {
                        val m = arr.getJSONObject(i)
                        since = maxOf(since, m.optLong("id"))
                        add(m.optString("name"), m.optString("text"), m.optBoolean("mine"))
                    }
                    refreshInfo(r.json.optBoolean("golden"))
                }
                if (!destroyed) handler.postDelayed(this, 2500)
            })
        }
    }

    private fun refreshInfo(golden: Boolean) {
        val left = ((waitUntil - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
        val rule = if (golden) L.tr("Golden Pass: हर 10 सेकंड में एक संदेश.", "Golden Pass: one message every 10 seconds.") else L.tr("मुफ़्त खाता: हर 60 सेकंड में एक संदेश. Golden Pass से 10 सेकंड हो जाता है.", "Free account: one message every 60 seconds. Golden Pass makes it 10.")
        info.text = rule + (if (left > 0) " " + L.tr("अगला संदेश $left सेकंड बाद.", "Next message in $left seconds.") else " " + L.tr("आप संदेश भेज सकते हैं.", "You can send now."))
    }

    private fun add(name: String, text: String, mine: Boolean) {
        val who = if (mine) L.tr("आप", "You") else name
        val tv = TextView(this); tv.text = "$who: $text"; tv.textSize = 17f; tv.setPadding(0, 8, 0, 8); tv.isFocusable = true
        log.addView(tv)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        if (!mine) Ui.say(this, tv, "$who: $text", false)
    }

    private fun send() {
        if (sending) return
        val t = box.text.toString().trim()
        if (t.isEmpty()) { Ui.say(this, box, L.tr("पहले संदेश लिखिए.", "Type a message first.")); return }
        val left = ((waitUntil - System.currentTimeMillis()) / 1000)
        if (left > 0) { Ui.say(this, info, L.tr("स्पैम रोक: $left सेकंड और रुकिए.", "Anti-spam: wait $left more seconds.")); return }
        sending = true
        Net.bg({ Net.call("POST", "/api/chat/send", JSONObject().put("room", room).put("text", t), 15000) }, { r ->
            sending = false
            if (destroyed) return@bg
            if (r.ok) { box.setText(""); waitUntil = System.currentTimeMillis() + (r.json?.optLong("gapMs", gap) ?: gap); Synth.play("click"); handler.removeCallbacks(poll); handler.post(poll) }
            else {
                val msg = when (r.error) {
                    "cooldown" -> { val w = (r.json?.optLong("waitMs", 0) ?: 0); waitUntil = System.currentTimeMillis() + w; L.tr("स्पैम रोक: ${w / 1000 + 1} सेकंड और रुकिए.", "Anti-spam: wait ${w / 1000 + 1} more seconds.") }
                    "duplicate" -> L.tr("यही संदेश अभी भेजा जा चुका है.", "You just sent this same message.")
                    "banned" -> L.tr("आपका खाता बंद है, चैट नहीं कर सकते.", "Your account is banned, you cannot chat.")
                    else -> L.tr("संदेश नहीं गया, फिर कोशिश कीजिए.", "Message not sent. Try again.")
                }
                Ui.say(this, info, msg)
            }
        })
    }

    override fun onDestroy() { destroyed = true; handler.removeCallbacksAndMessages(null); super.onDestroy() }
}
