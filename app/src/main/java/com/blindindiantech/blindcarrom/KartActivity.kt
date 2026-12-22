package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** गो-कार्टिंग (AI के ख़िलाफ़): पूरी तरह आवाज़ से चलने वाली दौड़. 2000 मीटर का ट्रैक, 4 मोड़, दीवार से टकराना, ड्रिफ़्ट. */
class KartActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private lateinit var root: LinearLayout
    private var statusView: TextView? = null

    private val length = 2000f
    private val curveStarts = listOf(400f, 800f, 1200f, 1600f)
    private val curveDirs = listOf(1, -1, 1, -1)       // 1 = दाएँ मोड़, -1 = बाएँ मोड़
    private val curveLen = 120f
    private val dt = 0.1f

    private var phase = "menu"       // menu, count, run, done
    private var dist = 0f
    private var speed = 0f
    private var x = 0f               // -1 बायाँ किनारा, +1 दायाँ किनारा
    private var steer = 0
    private var gas = false
    private var brake = false
    private var aiDist = 0f
    private var t = 0f
    private var countLeft = 3
    private var engine = 0
    private val told = HashSet<String>()
    private var lastWall = 0L
    private var lastSide = 0L
    private var lastSqueal = 0L
    private var lastGap = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this)
        TtsRouter.init(this)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = (20 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)
        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
        screenMenu()
    }

    private fun say(s: String, flush: Boolean = true) = TtsRouter.speak("game", s, flush)

    private fun text(s: String, size: Float = 18f, bold: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = s
        tv.textSize = size
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD)
        tv.isFocusable = true
        tv.setPadding(0, 8, 0, 8)
        root.addView(tv)
        return tv
    }

    private fun btn(s: String, key: String = "start", click: () -> Unit): Button {
        val b = Button(this)
        b.text = s
        b.contentDescription = s
        b.minimumHeight = (64 * resources.displayMetrics.density).toInt()
        b.setOnClickListener { Fx.press(this, key); click() }
        root.addView(b)
        return b
    }

    private fun stopAll() {
        handler.removeCallbacksAndMessages(null)
        Sfx.stop(engine)
        engine = 0
    }

    private fun screenMenu() {
        phase = "menu"
        stopAll()
        root.removeAllViews()
        val h = text(L.tr("गो-कार्टिंग", "Go-Karting"), 24f, true)
        h.postDelayed({ h.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        text(L.tr("2000 मीटर की दौड़, 4 मोड़, कंप्यूटर के कार्ट के ख़िलाफ़. गैस और ब्रेक चालू-बंद करने वाले बटन हैं. मोड़ पर कार्ट को मोड़ की दिशा में घुमाए रखिए, वरना वह दीवार की ओर खिसकेगा. तेज़ गति पर मोड़ में ड्रिफ़्ट की चीख़ सुनाई देगी. दीवार लगते ही 'टक' की आवाज़ आती है और गति घटती है.", "A 2000 metre race with 4 curves against a computer kart. Gas and brake are toggle buttons. In a curve keep steering the same way as the curve or the kart slides toward the wall. At speed you hear the tyres drift. A wall hit makes a tak sound and slows you down."))
        btn(L.tr("दौड़ शुरू करें", "Start the race")) { startRace() }
        text(L.tr("ऑनलाइन गो-कार्टिंग इस संस्करण में नहीं है.", "Online go-karting is not in this version."))
        btn(L.tr("वापस", "Back"), "back") { finish() }
    }

    private fun startRace() {
        stopAll()
        dist = 0f; speed = 0f; x = 0f; steer = 0; gas = false; brake = false; aiDist = 0f; t = 0f; countLeft = 3
        told.clear(); lastWall = 0L; lastSide = 0L; lastSqueal = 0L; lastGap = 0L
        phase = "count"
        root.removeAllViews()
        statusView = text(L.tr("तैयार रहिए.", "Get ready."), 20f, true)
        btn(L.tr("बाएँ मुड़ें", "Steer left")) { steer = -1; say(L.tr("बाएँ", "Left")) }
        btn(L.tr("सीधा", "Straight")) { steer = 0; say(L.tr("सीधा", "Straight")) }
        btn(L.tr("दाएँ मुड़ें", "Steer right")) { steer = 1; say(L.tr("दाएँ", "Right")) }
        btn(L.tr("गैस चालू", "Gas on"), "power_up") { gas = !gas; brake = false; say(if (gas) L.tr("गैस चालू", "Gas on") else L.tr("गैस बंद", "Gas off")) }
        btn(L.tr("ब्रेक चालू", "Brake on"), "fine") { brake = !brake; if (brake) gas = false; say(if (brake) L.tr("ब्रेक चालू", "Brake on") else L.tr("ब्रेक बंद", "Brake off")) }
        btn(L.tr("स्थिति सुनें", "Hear status"), "info") { say(statusLine()) }
        btn(L.tr("दौड़ छोड़ें", "Leave the race"), "exit") { screenMenu() }
        say(L.tr("गिनती शुरू", "Countdown"))
        handler.postDelayed({ countTick() }, 800)
    }

    private fun countTick() {
        if (destroyed || phase != "count") return
        if (countLeft > 0) {
            say("$countLeft", true); Sfx.play("train_approach", 0.7f); countLeft--
            handler.postDelayed({ countTick() }, 1000)
        } else {
            say(L.tr("चलो!", "Go!"), true); Sfx.play("brass_bell", 0.8f)
            phase = "run"
            engine = Sfx.playLoopRate("eng_fast_loop", 0f, 0.6f)
            handler.postDelayed({ tick() }, 100)
        }
    }

    private fun curveAt(d: Float): Int {
        for (i in curveStarts.indices) if (d >= curveStarts[i] && d < curveStarts[i] + curveLen) return curveDirs[i]
        return 0
    }

    private fun statusLine(): String {
        val gap = (dist - aiDist).toInt()
        val lane = if (x < -0.5f) L.tr("बायीं ओर", "on the left") else if (x > 0.5f) L.tr("दायीं ओर", "on the right") else L.tr("बीच में", "in the middle")
        return L.tr("दूरी ${dist.toInt()} मीटर, गति ${(speed * 3.6f).toInt()} किलोमीटर प्रति घंटा, आप $lane हैं. " + (if (gap >= 0) "आप AI से $gap मीटर आगे हैं." else "आप AI से ${-gap} मीटर पीछे हैं."),
            "Distance ${dist.toInt()} metres, speed ${(speed * 3.6f).toInt()} km per hour, you are $lane. " + (if (gap >= 0) "You lead the AI by $gap metres." else "You trail the AI by ${-gap} metres."))
    }

    private fun tick() {
        if (destroyed || phase != "run") return
        t += dt
        val vmax = 30f
        val a = if (brake) -16f else if (gas) 9f * (1f - speed / vmax) + 0.3f else -2f
        speed = (speed + a * dt).coerceIn(0f, vmax)
        dist += speed * dt
        val cd = curveAt(dist)
        x += (steer - cd) * 0.6f * (speed / vmax) * dt
        val now = System.currentTimeMillis()
        if (abs(x) >= 1f) {
            x = if (x < 0f) -0.9f else 0.9f
            speed *= 0.6f
            Sfx.play("wall_tak", 1f)
            if (now - lastWall > 1500) { lastWall = now; say(L.tr("दीवार! गति घटी.", "Wall! Speed lost."), true) }
        } else if (abs(x) > 0.65f && now - lastSide > 2500) {
            lastSide = now
            say(if (x < 0f) L.tr("बायीं दीवार के पास", "Close to the left wall") else L.tr("दायीं दीवार के पास", "Close to the right wall"), false)
        }
        if (cd != 0 && steer == cd && speed > 22f) {
            speed *= 0.997f
            if (now - lastSqueal > 900) { lastSqueal = now; Sfx.play("tyre_squeal", 0.8f) }
        }
        for (i in curveStarts.indices) {
            val d = curveStarts[i] - dist
            val dirText = if (curveDirs[i] > 0) L.tr("दाएँ", "right") else L.tr("बाएँ", "left")
            if (d in 0f..150f && told.add("a$i")) say(L.tr("आगे $dirText मोड़, डेढ़ सौ मीटर. गति कम कीजिए.", "Curve ahead to the $dirText, 150 metres. Slow down."), true)
            if (d in 0f..40f && told.add("b$i")) { Sfx.play("train_penalty", 0.6f); say(L.tr("$dirText मुड़िए!", "Steer $dirText!"), true) }
        }
        aiDist += (21f + 4f * sin(t * 0.5f) + Random.nextFloat()) * dt
        if (engine != 0) Sfx.tune(engine, 0.1f + 0.5f * (speed / vmax), 0.6f + 1.4f * (speed / vmax))
        statusView?.text = statusLine()
        if (now - lastGap > 9000) { lastGap = now; say(statusLine(), false) }
        if (dist >= length) { finishRace(); return }
        handler.postDelayed({ tick() }, 100)
    }

    private fun finishRace() {
        phase = "done"
        stopAll()
        val win = dist >= aiDist
        Sfx.play(if (win) "win" else "train_penalty", 0.9f)
        val tm = ((t * 10).toInt() / 10f)
        val msg = if (win) L.tr("बधाई हो, आप AI से जीत गए! समय $tm सेकंड.", "Congratulations, you beat the AI! Time $tm seconds.") else L.tr("इस बार AI जीता. आपका समय $tm सेकंड. फिर कोशिश कीजिए!", "The AI won this time. Your time was $tm seconds. Try again!")
        say(msg, true)
        root.removeAllViews()
        val h = text(L.tr("दौड़ ख़त्म", "Race over"), 24f, true)
        h.postDelayed({ h.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        text(msg)
        btn(L.tr("फिर से खेलें", "Play again")) { startRace() }
        btn(L.tr("वापस", "Back"), "back") { screenMenu() }
    }

    override fun onPause() {
        super.onPause()
        stopAll()
    }

    override fun onDestroy() {
        destroyed = true
        stopAll()
        super.onDestroy()
    }
}
