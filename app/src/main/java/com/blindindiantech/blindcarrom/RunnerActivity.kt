package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.random.Random

/**
 * "गली दौड़" (Gali Daud): तीन लेन की अनंत दौड़, पूरी तरह आवाज़ से खेली जाती है. मौलिक नाम और डिज़ाइन.
 * आवाज़ की दिशा = लेन. हॉर्न = गाड़ी आ रही है, लेन बदलिए. ठक की आवाज़ = बाधा, कूदिए. सरसराहट = नीची रुकावट, झुकिए. घंटी = सिक्का.
 */
class RunnerActivity : AppCompatActivity() {
    private class Obj(val kind: Int, val lane: Int, var eta: Double, var warned: Boolean = false) // kind 0 गाड़ी,1 बाधा(कूदो),2 नीची(झुको),3 सिक्का
    private val handler = Handler(Looper.getMainLooper())
    private val objs = ArrayList<Obj>()
    private var running = false
    private var lane = 1
    private var jumpUntil = 0.0
    private var slideUntil = 0.0
    private var t = 0.0
    private var nextSpawn = 1.5
    private var lives = 3
    private var coins = 0
    private var dist = 0.0
    private var lastStep = 0.0
    private lateinit var status: TextView
    private lateinit var area: LinearLayout
    private var destroyed = false
    private val dt = 0.05

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this); TtsRouter.init(this)
        val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 12); root.setPadding(pad, pad, pad, pad)
        Ui.text(this, root, L.tr("गली दौड़", "Gali Daud"), 24f, true)
        Ui.text(this, root, L.tr(
            "हेडफ़ोन लगाइए. आवाज़ जिस तरफ़ से आए, ख़तरा उसी लेन में है. हॉर्न: लेन बदलिए. ठक: कूदिए. सरसराहट: झुकिए. घंटी: सिक्का, उसी लेन में जाइए. तीन जान हैं.",
            "Wear headphones. The sound direction is the lane. Horn: switch lane. Thud: jump. Swish: slide. Bell: coin, move into that lane. You have three lives."), 16f)
        status = Ui.text(this, root, "", 18f)
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_NONE
        Ui.button(this, root, L.tr("खेल शुरू करें", "Start game")) { start() }
        val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL
        fun b(s: String, f: () -> Unit) { val x = Ui.button(this, LinearLayout(this), s) { f() }; (x.parent as? LinearLayout)?.removeView(x); row.addView(x, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
        b(L.tr("बाएँ", "Left")) { move(-1) }
        b(L.tr("कूदो", "Jump")) { jump() }
        b(L.tr("झुको", "Slide")) { slide() }
        b(L.tr("दाएँ", "Right")) { move(1) }
        root.addView(row)
        Ui.text(this, root, L.tr("बिना TalkBack के आप स्क्रीन पर स्वाइप भी कर सकते हैं: बाएँ, दाएँ, ऊपर कूद, नीचे झुकना.", "Without TalkBack you can also swipe: left, right, up to jump, down to slide."), 14f)
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }
        area = root
        setContentView(root)
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vx) > abs(vy)) move(if (vx > 0) 1 else -1) else if (vy < 0) jump() else slide()
                return true
            }
        })
        if (!Ui.touchExploration(this)) root.setOnTouchListener { _, e -> gd.onTouchEvent(e); false }
    }

    private fun pan() = (lane - 1).toFloat()

    private fun start() {
        objs.clear(); lane = 1; t = 0.0; nextSpawn = 1.5; lives = 3; coins = 0; dist = 0.0; jumpUntil = 0.0; slideUntil = 0.0; lastStep = 0.0
        running = true
        Ui.say(this, status, L.tr("दौड़ शुरू! आप बीच की लेन में हैं.", "Run started! You are in the middle lane."))
        handler.removeCallbacksAndMessages(null); handler.post(tick)
    }

    private fun move(d: Int) {
        if (!running) return
        val n = (lane + d).coerceIn(0, 2)
        if (n == lane) { Synth.play("thud", pan(), 0.5f); return }
        lane = n; Synth.play("swish", pan(), 0.7f)
        Ui.say(this, status, listOf(L.tr("बाएँ", "Left"), L.tr("बीच", "Middle"), L.tr("दाएँ", "Right"))[lane], true)
    }
    private fun jump() { if (running && t >= slideUntil) { jumpUntil = t + 0.7; Synth.play("swish", pan(), 0.6f, 1.6f) } }
    private fun slide() { if (running && t >= jumpUntil) { slideUntil = t + 0.7; Synth.play("swish", pan(), 0.6f, 0.6f) } }

    private fun spawn() {
        val r = Random.nextInt(100)
        val kind = when { r < 30 -> 0; r < 55 -> 1; r < 75 -> 2; else -> 3 }
        objs.add(Obj(kind, Random.nextInt(3), 2.6))
        nextSpawn = t + maxOf(0.7, 1.6 - t / 90.0) + Random.nextDouble(0.0, 0.6)
    }

    private fun warn(o: Obj) {
        val p = (o.lane - 1).toFloat()
        when (o.kind) {
            0 -> Synth.play("horn", p, 0.9f)
            1 -> Synth.play("thud", p, 0.9f, 1.4f)
            2 -> Synth.play("swish", p, 0.9f, 0.7f)
            else -> Synth.play("ding", p, 0.8f)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running || destroyed) return
            t += dt; dist += dt * (8 + t / 15.0)
            if (t >= nextSpawn) spawn()
            if (t - lastStep > 0.35) { lastStep = t; Synth.play("step", pan(), 0.25f) }
            val it2 = objs.iterator()
            while (it2.hasNext()) {
                val o = it2.next()
                o.eta -= dt * (1.0 + t / 120.0)
                if (!o.warned) { o.warned = true; warn(o) }
                else if (o.eta < 1.0 && o.eta + dt >= 1.0 && o.kind != 3) warn(o)
                if (o.eta <= 0) {
                    it2.remove()
                    val here = o.lane == lane
                    when (o.kind) {
                        0 -> if (here) hit(L.tr("गाड़ी से टकराए.", "Hit a vehicle."))
                        1 -> if (here && t >= jumpUntil) hit(L.tr("बाधा से टकराए.", "Hit an obstacle."))
                        2 -> if (here && t >= slideUntil) hit(L.tr("नीची रुकावट से सिर लगा.", "Hit a low bar."))
                        else -> if (here) { coins++; Synth.play("gem", pan(), 0.9f); status.text = L.tr("सिक्के: $coins, जान: $lives", "Coins: $coins, lives: $lives") }
                    }
                    if (!running) return
                }
            }
            handler.postDelayed(this, (dt * 1000).toLong())
        }
    }

    private fun hit(why: String) {
        lives--
        Synth.play("crash", pan(), 1f)
        if (lives <= 0) {
            running = false
            val score = dist.toInt() + coins * 10
            val msg = L.tr("$why खेल ख़त्म. दूरी ${dist.toInt()} मीटर, सिक्के $coins, कुल अंक $score.", "$why Game over. Distance ${dist.toInt()} meters, coins $coins, total score $score.")
            status.text = msg
            Ui.say(this, status, msg)
        } else Ui.say(this, status, L.tr("$why जान बची: $lives.", "$why Lives left: $lives."))
    }

    override fun onPause() { running = false; handler.removeCallbacksAndMessages(null); super.onPause() }
    override fun onDestroy() { destroyed = true; running = false; handler.removeCallbacksAndMessages(null); super.onDestroy() }
}
