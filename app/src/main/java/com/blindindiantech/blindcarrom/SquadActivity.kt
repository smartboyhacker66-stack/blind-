package com.blindindiantech.blindcarrom

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/** कोने वाला टच-ज़ोन: छूते ही तुरंत फ़ायर. */
class FireZone(ctx: Context, private val onFire: () -> Unit) : View(ctx) {
    private var lastTouch = 0L
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { lastTouch = System.currentTimeMillis(); onFire(); return true }
        return true
    }
    override fun performClick(): Boolean {
        if (System.currentTimeMillis() - lastTouch > 400) onFire()
        return super.performClick()
    }
}

/** 2v2 रणनीतिक शूटिंग और लड़ाई (ऑफ़लाइन, बॉट के साथ). चार खिलाड़ी, दो जोड़ियाँ, 3D स्टीरियो आवाज़ें. */
class SquadActivity : AppCompatActivity() {
    private class Ent(val name: String, val team: Int, val isPlayer: Boolean) {
        var x = 0; var y = 0; var hp = 100; var alive = true
        var mag = 6; var spare = 18; var nades = 1
        var aimDx = 0; var aimDy = 1
        var cool = 0
    }
    private class Fuse(var t: Int, val x: Int, val y: Int, val radius: Float, val dmg: Int, val bomb: Boolean, val owner: Ent)
    private class Gem(val x: Int, val y: Int, val n: Int)

    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private lateinit var root: LinearLayout
    private var status: TextView? = null
    private val rnd = Random(System.nanoTime())
    private val SIZE = 20

    private val ents = ArrayList<Ent>()
    private val fuses = ArrayList<Fuse>()
    private val gems = ArrayList<Gem>()
    private lateinit var me: Ent
    private var weapon = "gun"
    private var bombs = 1
    private var phase = "menu"           // menu, spin, fight, loot, over
    private var tier = 1
    private var ticks = 0
    private var collected = 0
    private var lastCall = 0L
    private var lastGemPing = 0L
    private val botNames = listOf("Ravi", "Asha", "Kabir", "Meera", "Zoya", "Dev", "Isha", "Arjun")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this); TtsRouter.init(this)
        tier = getSharedPreferences("blindcarrom", Context.MODE_PRIVATE).getInt("squad_tier", 1)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        setContentView(root)
        menu()
    }

    private fun say(s: String, flush: Boolean = true) = Ui.say(this, status ?: root, s, flush)
    private fun later(ms: Long, f: () -> Unit) { handler.postDelayed({ if (!destroyed) f() }, ms) }
    private fun prefs() = getSharedPreferences("blindcarrom", Context.MODE_PRIVATE)

    private fun scroll(): LinearLayout {
        root.removeAllViews()
        val inner = LinearLayout(this); inner.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 16); inner.setPadding(pad, pad, pad, pad)
        val sv = ScrollView(this); sv.addView(inner)
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return inner
    }

    private fun live(parent: LinearLayout, s: String): TextView {
        val t = Ui.text(this, parent, s, 18f)
        t.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        status = t
        return t
    }

    // ---------- मेन्यू ----------
    private fun menu() {
        phase = "menu"; handler.removeCallbacksAndMessages(null)
        val p = scroll()
        Ui.text(this, p, L.tr("2v2 शूटिंग और लड़ाई", "2v2 shooting and fighting"), 24f, true)
        val gemsTotal = prefs().getInt("squad_gems", 0)
        val st = live(p, L.tr("स्तर $tier. कुल रत्न $gemsTotal. चार खिलाड़ी, दो जोड़ियाँ. आप और एक साथी बनाम दो दुश्मन.", "Tier $tier. Total gems $gemsTotal. Four fighters in two pairs: you and a partner against two enemies."))
        Ui.text(this, p, L.tr("हेडफ़ोन लगाइए. आवाज़ जिस कान से आए, दुश्मन उसी तरफ़ है. बाएँ, दाएँ, ऊपर, नीचे बटन से निशाना बदलिए. नीचे दाएँ कोने को छूते ही फ़ायर होता है.", "Wear headphones. Sound from an ear means the enemy is on that side. Use Left, Right, Up and Down to aim. Touching the bottom right corner fires at once."))
        Ui.button(this, p, L.tr("मैच शुरू करें (बॉट के साथ, ऑफ़लाइन)", "Start match (offline with bots)")) { startMatch() }
        Ui.button(this, p, L.tr("वापस", "Back")) { finish() }
        say(st.text.toString())
    }

    // ---------- मैच ----------
    private fun startMatch() {
        phase = "spin"
        val p = scroll()
        Ui.text(this, p, L.tr("टीमें चुनी जा रही हैं", "Choosing teams"), 24f, true)
        val t = live(p, L.tr("स्पिनर घूम रहा है…", "The spinner is spinning…"))
        say(t.text.toString())
        Synth.play("spinner", 0f, 1f)
        ents.clear(); fuses.clear(); gems.clear(); collected = 0
        val names = botNames.shuffled(rnd).take(3)
        val all = ArrayList<Ent>()
        all.add(Ent(L.tr("आप", "You"), -1, true))
        for (n in names) all.add(Ent(n, -1, false))
        all.shuffle(rnd)
        for ((i, e) in all.withIndex()) { val ne = Ent(e.name, if (i < 2) 0 else 1, e.isPlayer); ents.add(ne) }
        me = ents.first { it.isPlayer }
        val myTeam = me.team
        val partner = ents.first { it.team == myTeam && !it.isPlayer }
        val foes = ents.filter { it.team != myTeam }
        val hpFoe = 80 + tier * 20
        for (e in ents) { e.hp = if (e.team == myTeam) 100 else hpFoe; e.alive = true; e.mag = 6; e.spare = 18; e.nades = 1 }
        me.spare = 24; me.nades = 2; bombs = 1; weapon = "gun"
        for ((i, e) in ents.filter { it.team == myTeam }.withIndex()) { e.x = 7 + i * 6 + rnd.nextInt(2); e.y = 1; e.aimDy = 1 }
        for ((i, e) in foes.withIndex()) { e.x = 6 + i * 7 + rnd.nextInt(3); e.y = SIZE - 2; e.aimDy = -1 }
        later(3200) {
            val msg = L.tr("आपकी टीम: आप और ${partner.name}. दुश्मन: ${foes[0].name} और ${foes[1].name}. मैच शुरू!", "Your team: you and ${partner.name}. Enemies: ${foes[0].name} and ${foes[1].name}. Fight!")
            say(msg); Synth.play("ding")
            later(3500) { buildFight() }
        }
    }

    private fun buildFight() {
        phase = "fight"
        root.removeAllViews()
        val inner = LinearLayout(this); inner.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 10); inner.setPadding(pad, pad, pad, pad)
        val sv = ScrollView(this); sv.addView(inner)
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        live(inner, L.tr("लड़ाई शुरू. निशाना ऊपर की ओर.", "Fight on. Aiming up."))
        row(inner, (L.tr("ऊपर निशाना", "Aim up") to { aim(0, 1) }), null)
        row(inner, (L.tr("बाएँ निशाना", "Aim left") to { aim(-1, 0) }), (L.tr("दाएँ निशाना", "Aim right") to { aim(1, 0) }))
        row(inner, (L.tr("नीचे निशाना", "Aim down") to { aim(0, -1) }), (L.tr("आगे बढ़ें", "Step forward") to { step() }))
        row(inner, (L.tr("हथियार चुनें", "Inventory") to { inventory() }), (L.tr("दुश्मन कहाँ हैं", "Where are enemies") to { callouts(true) }))
        row(inner, (L.tr("मेरी हालत", "My status") to { say(myStatus()) }), (L.tr("मैच छोड़ें", "Quit match") to { menu() }))
        val bar = LinearLayout(this); bar.orientation = LinearLayout.HORIZONTAL
        val sp = View(this)
        bar.addView(sp, LinearLayout.LayoutParams(0, Ui.dp(this, 150), 1f))
        val fz = FireZone(this) { fire() }
        fz.setBackgroundColor(0xFFB71C1C.toInt())
        fz.contentDescription = L.tr("फ़ायर. नीचे दाएँ कोने का टच-ज़ोन. छूते ही हथियार चलता है.", "Fire. Touch zone in the bottom right corner. Touching it fires your weapon at once.")
        fz.isFocusable = true
        fz.setOnClickListener { }
        bar.addView(fz, LinearLayout.LayoutParams(0, Ui.dp(this, 150), 1f))
        root.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        ticks = 0
        handler.postDelayed(loop, 250)
        callouts(false)
    }

    private fun row(p: LinearLayout, a: Pair<String, () -> Unit>, b: Pair<String, () -> Unit>?) {
        val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL
        val lp = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also { it.setMargins(4, 4, 4, 4) } }
        val b1 = android.widget.Button(this); b1.text = a.first; b1.contentDescription = a.first; b1.minimumHeight = Ui.dp(this, 64); b1.setOnClickListener { a.second() }
        r.addView(b1, lp())
        if (b != null) { val b2 = android.widget.Button(this); b2.text = b.first; b2.contentDescription = b.first; b2.minimumHeight = Ui.dp(this, 64); b2.setOnClickListener { b.second() }; r.addView(b2, lp()) }
        p.addView(r)
    }

    // ---------- 3D आवाज़ और घोषणाएँ ----------
    private fun listener(): Ent? = if (me.alive) me else ents.firstOrNull { it.team == me.team && it.alive }

    private fun snd(name: String, x: Int, y: Int, v: Float = 1f) {
        val l = listener()
        val lx = l?.x ?: SIZE / 2; val ly = l?.y ?: SIZE / 2
        val dx = (x - lx).toFloat(); val dy = (y - ly).toFloat()
        val d = hypot(dx, dy)
        val pan = if (d < 0.5f) 0f else (dx / (d + 2f)).coerceIn(-1f, 1f)
        Synth.play(name, pan, (v / (1f + 0.18f * d)).coerceIn(0.05f, 1f), if (dy < 0) 0.85f else 1f)
    }

    private fun dirWord(dx: Int, dy: Int): String =
        if (abs(dx) > abs(dy)) (if (dx < 0) L.tr("बाएँ", "Left") else L.tr("दाएँ", "Right")) else (if (dy > 0) L.tr("आगे", "Front") else L.tr("पीछे", "Behind"))

    private fun callouts(all: Boolean) {
        val l = listener() ?: return
        val foes = ents.filter { it.team != me.team && it.alive }
        if (foes.isEmpty()) return
        val sorted = foes.sortedBy { hypot((it.x - l.x).toFloat(), (it.y - l.y).toFloat()) }
        val list = if (all) sorted else sorted.take(1)
        val who = if (me.alive) "" else L.tr("साथी के लिए: ", "For your partner: ")
        val s = who + list.joinToString(". ") { e ->
            val dx = e.x - l.x; val dy = e.y - l.y
            L.tr("दुश्मन ${dirWord(dx, dy)}, ${(abs(dx) + abs(dy))} क़दम", "Enemy at ${dirWord(dx, dy)}, ${abs(dx) + abs(dy)} steps")
        }
        say(s, !all)
    }

    private fun myStatus(): String {
        if (!me.alive) return L.tr("आप आत्मा हैं. साथी का मार्गदर्शन कीजिए.", "You are a soul guiding your partner.")
        val w = when (weapon) { "gun" -> L.tr("बंदूक, मैगज़ीन ${me.mag}, बाक़ी ${me.spare}", "Gun, ${me.mag} loaded, ${me.spare} spare"); "knife" -> L.tr("चाकू", "Knife"); "grenade" -> L.tr("ग्रेनेड ${me.nades}", "Grenade ${me.nades}"); else -> L.tr("बम $bombs", "Bomb $bombs") }
        return L.tr("जान ${me.hp}. हथियार: $w. निशाना ${aimWord(me)}.", "Health ${me.hp}. Weapon: $w. Aiming ${aimWord(me)}.")
    }

    private fun aimWord(e: Ent) = dirWord(e.aimDx * 10, e.aimDy * 10)

    // ---------- खिलाड़ी की क्रियाएँ ----------
    private fun aim(dx: Int, dy: Int) {
        if (phase != "fight" && phase != "loot") return
        if (!me.alive) { say(L.tr("आत्मा निशाना नहीं लगा सकती. दुश्मन की जगह बताइए.", "A soul cannot aim. Use the scout button.")); return }
        me.aimDx = dx; me.aimDy = dy
        val t = target(me, 30)
        Synth.play("click", dx * 0.8f, 0.7f)
        if (t != null) { Synth.play("ping", dx * 0.6f, 0.9f); say(L.tr("${aimWord(me)} निशाना. दुश्मन निशाने पर, ${t.second} क़दम.", "Aiming ${aimWord(me)}. Enemy in your sights, ${t.second} steps."), true) }
        else say(L.tr("${aimWord(me)} निशाना.", "Aiming ${aimWord(me)}."), true)
    }

    private fun step() {
        if (phase != "fight" && phase != "loot") return
        if (!me.alive) { say(L.tr("आत्मा चल नहीं सकती.", "A soul cannot move.")); return }
        if (!tryMove(me)) { Synth.play("click", 0f, 0.4f); say(L.tr("रास्ता बंद है.", "Blocked.")); return }
        snd("step", me.x, me.y, 0.6f)
        if (phase == "loot") checkLoot()
        else say(L.tr("${me.x}, ${me.y}", "Position ${me.x}, ${me.y}"), true)
    }

    private fun tryMove(e: Ent): Boolean {
        val nx = e.x + e.aimDx; val ny = e.y + e.aimDy
        if (nx !in 0 until SIZE || ny !in 0 until SIZE) return false
        if (ents.any { it !== e && it.alive && it.x == nx && it.y == ny }) return false
        e.x = nx; e.y = ny
        return true
    }

    private fun inventory() {
        if (phase != "fight" && phase != "loot") return
        if (!me.alive) { say(L.tr("आत्मा के पास कोई हथियार नहीं.", "A soul has no weapons.")); return }
        val sel = { w: String -> if (weapon == w) L.tr(", चुना हुआ", ", selected") else "" }
        val items = arrayOf(
            L.tr("बंदूक: मैगज़ीन ${me.mag}", "Gun: ${me.mag} loaded") + sel("gun"),
            L.tr("चाकू", "Knife") + sel("knife"),
            L.tr("गोलियाँ: ${me.spare} बाक़ी, भरने के लिए चुनिए", "Bullets: ${me.spare} spare, choose to reload"),
            L.tr("ग्रेनेड: ${me.nades}", "Grenades: ${me.nades}") + sel("grenade"),
            L.tr("बम: $bombs", "Bombs: $bombs") + sel("bomb")
        )
        say(L.tr("हथियारों की सूची.", "Weapon inventory."))
        AlertDialog.Builder(this).setTitle(L.tr("हथियार चुनिए", "Choose a weapon")).setItems(items) { _, i ->
            when (i) {
                0 -> { weapon = "gun"; Synth.play("click"); say(L.tr("बंदूक चुनी.", "Gun selected.")) }
                1 -> { weapon = "knife"; Synth.play("swish", 0f, 0.6f); say(L.tr("चाकू चुना.", "Knife selected.")) }
                2 -> reload(me)
                3 -> { weapon = "grenade"; Synth.play("click"); say(L.tr("ग्रेनेड चुना. ${me.nades} बचे.", "Grenade selected. ${me.nades} left.")) }
                else -> { weapon = "bomb"; Synth.play("click"); say(L.tr("बम चुना. फ़ायर दबाने पर यहीं लग जाएगा, फिर भागिए!", "Bomb selected. Fire plants it here, then run!")) }
            }
        }.setNegativeButton(L.tr("बंद करें", "Close"), null).show()
    }

    private fun reload(e: Ent) {
        if (e.spare <= 0) { if (e.isPlayer) { Synth.play("empty"); say(L.tr("गोलियाँ ख़त्म.", "No spare bullets.")) }; return }
        val need = 6 - e.mag
        if (need <= 0) { if (e.isPlayer) say(L.tr("मैगज़ीन भरी है.", "Magazine is full.")); return }
        val take = minOf(need, e.spare)
        e.mag += take; e.spare -= take
        snd("reload", e.x, e.y)
        if (e.isPlayer) { weapon = "gun"; say(L.tr("बंदूक भरी. मैगज़ीन ${e.mag}, बाक़ी ${e.spare}.", "Reloaded. ${e.mag} loaded, ${e.spare} spare.")) }
    }

    private fun fire() {
        if (phase == "loot") { say(L.tr("लड़ाई ख़त्म. रत्न बटोरिए.", "Fight over. Go loot the gems.")); return }
        if (phase != "fight") return
        if (!me.alive) { Synth.play("soul", 0f, 0.6f); say(L.tr("आत्मा हमला नहीं कर सकती. साथी को दुश्मन की जगह बताइए.", "A soul cannot attack. Guide your partner with callouts.")); callouts(true); return }
        attack(me, weapon)
    }

    // ---------- हमला ----------
    private fun target(e: Ent, range: Int): Pair<Ent, Int>? {
        var best: Ent? = null; var bd = 999
        for (t in ents) {
            if (!t.alive || t.team == e.team) continue
            val rx = t.x - e.x; val ry = t.y - e.y
            val along = rx * e.aimDx + ry * e.aimDy
            val perp = if (e.aimDx != 0) abs(ry) else abs(rx)
            if (along in 1..range && perp <= 1 && along < bd) { bd = along; best = t }
        }
        return best?.let { Pair(it, bd) }
    }

    private fun attack(e: Ent, w: String, acc: Float = 1f) {
        when (w) {
            "gun" -> {
                if (e.mag <= 0) { snd("empty", e.x, e.y); if (e.isPlayer) say(L.tr("मैगज़ीन ख़ाली! गोलियाँ चुनकर भरिए.", "Empty! Choose bullets to reload.")); return }
                e.mag--
                snd("gun", e.x, e.y)
                val t = target(e, 14)
                if (t != null && rnd.nextFloat() <= acc) { damage(t.first, 34, e, "gun") }
                else if (e.isPlayer) later(250) { say(L.tr("निशाना चूका.", "Missed."), false) }
            }
            "knife" -> {
                snd("swish", e.x, e.y)
                val t = target(e, 1)
                if (t != null && rnd.nextFloat() <= acc) { later(120) { snd("slice", t.first.x, t.first.y); snd("splash", t.first.x, t.first.y, 0.9f) }; damage(t.first, 50, e, "knife") }
                else if (e.isPlayer) say(L.tr("चाकू हवा में चला. दुश्मन पास नहीं.", "The knife hit air. No enemy in reach."), false)
            }
            "grenade" -> {
                if (e.nades <= 0) { if (e.isPlayer) say(L.tr("ग्रेनेड ख़त्म.", "No grenades left.")); return }
                e.nades--
                val gx = (e.x + e.aimDx * 6).coerceIn(0, SIZE - 1); val gy = (e.y + e.aimDy * 6).coerceIn(0, SIZE - 1)
                fuses.add(Fuse(12, gx, gy, 3f, 60, false, e))
                snd("click", e.x, e.y)
                if (e.isPlayer) say(L.tr("ग्रेनेड फेंका. छह क़दम आगे. टिक-टिक सुनिए.", "Grenade thrown six steps ahead. Listen to the ticking."))
            }
            else -> {
                if (bombs <= 0) { say(L.tr("बम ख़त्म.", "No bombs left.")); return }
                bombs--
                fuses.add(Fuse(16, e.x, e.y, 4f, 90, true, e))
                snd("click", e.x, e.y)
                say(L.tr("बम लगा दिया. चार सेकंड में फटेगा. भागिए!", "Bomb planted. Four seconds. Run!"))
            }
        }
    }

    private fun damage(t: Ent, d: Int, by: Ent?, how: String) {
        if (!t.alive) return
        t.hp -= d
        if (t.hp <= 0) { kill(t, by) } else {
            later(200) { snd("groan", t.x, t.y, 0.8f) }
            if (t === me) say(L.tr("आपको चोट लगी! जान ${t.hp}.", "You are hit! Health ${t.hp}."), true)
            else if (by != null && by === me) say(L.tr("दुश्मन को लगी.", "Enemy hit."), false)
        }
    }

    private fun kill(t: Ent, by: Ent?) {
        t.alive = false
        later(200) { snd("groan", t.x, t.y, 1f) }
        if (t.team != me.team) {
            gems.add(Gem(t.x, t.y, 3 + tier * 2))
            say(L.tr("${t.name} गिर गया! रत्न गिरे.", "${t.name} is down! Gems dropped."), false)
        } else if (t === me) {
            Synth.play("soul", 0f, 0.8f)
            val p = ents.firstOrNull { it.team == me.team && it.alive }
            if (p != null) say(L.tr("आप मारे गए. अब आप आत्मा हैं. ${p.name} के लिए दुश्मन की जगह बताइए.", "You died. You are now a soul. Scout and call out enemy positions for ${p.name}."))
        } else say(L.tr("साथी ${t.name} गिर गया!", "Your partner ${t.name} is down!"), false)
        checkEnd()
    }

    private fun checkEnd() {
        if (phase != "fight") return
        val foesAlive = ents.any { it.team != me.team && it.alive }
        val mineAlive = ents.any { it.team == me.team && it.alive }
        if (!foesAlive) {
            if (me.alive) {
                phase = "loot"
                later(1200) { say(L.tr("जीत! दुश्मन ख़त्म. अब गिरे हुए रत्न बटोरिए. आवाज़ की दिशा में आगे बढ़ें.", "Victory! Enemies down. Now loot the dropped gems. Follow the sound.")); gemCall() }
            } else { collected = gems.sumOf { it.n } / 2; gems.clear(); endMatch(true, true) }
        } else if (!mineAlive) endMatch(false, false)
    }

    // ---------- रत्न बटोरना ----------
    private fun gemCall() {
        if (gems.isEmpty()) return
        val g = gems.minByOrNull { abs(it.x - me.x) + abs(it.y - me.y) } ?: return
        val dx = g.x - me.x; val dy = g.y - me.y
        say(L.tr("रत्न ${dirWord(dx, dy)}, ${abs(dx) + abs(dy)} क़दम. आगे बढ़ने से पहले उस दिशा में निशाना कीजिए.", "Gems at ${dirWord(dx, dy)}, ${abs(dx) + abs(dy)} steps. Aim that way, then step."), true)
    }

    private fun checkLoot() {
        val g = gems.firstOrNull { it.x == me.x && it.y == me.y }
        if (g != null) { gems.remove(g); collected += g.n; Synth.play("gem", 0f, 1f); say(L.tr("${g.n} रत्न मिले!", "Picked up ${g.n} gems!")) }
        if (gems.isEmpty()) endMatch(true, false) else gemCall()
    }

    // ---------- अंत ----------
    private fun endMatch(won: Boolean, assisted: Boolean) {
        phase = "over"; handler.removeCallbacksAndMessages(null)
        val p = scroll()
        if (won) {
            val reward = collected * 50
            prefs().edit().putInt("squad_tier", tier + 1).putInt("squad_gems", prefs().getInt("squad_gems", 0) + collected).apply()
            Wallet.apply(this, "reward", reward)
            tier++
            Synth.play("ding")
            val m = L.tr("जीत! $collected रत्न" + (if (assisted) " (साथी ने बटोरे)" else "") + ", ₹$reward मिले. अगला स्तर $tier.", "Victory! $collected gems" + (if (assisted) " (your partner looted them)" else "") + ", ₹$reward earned. Next tier $tier.")
            Ui.text(this, p, L.tr("जीत", "Victory"), 24f, true); live(p, m); say(m)
            Ui.button(this, p, L.tr("अगला स्तर खेलिए", "Play the next tier")) { startMatch() }
        } else {
            Synth.play("groan", 0f, 1f)
            val m = L.tr("हार. आपकी जोड़ी गिर गई. स्तर $tier दोबारा खेलिए.", "Defeat. Your pair has fallen. Try tier $tier again.")
            Ui.text(this, p, L.tr("हार", "Defeat"), 24f, true); live(p, m); say(m)
            Ui.button(this, p, L.tr("दोबारा खेलिए", "Play again")) { startMatch() }
        }
        Ui.button(this, p, L.tr("मेन्यू", "Menu")) { menu() }
    }

    // ---------- बॉट और घड़ी ----------
    private val loop = object : Runnable {
        override fun run() {
            if (destroyed || (phase != "fight" && phase != "loot")) return
            ticks++
            val now = System.currentTimeMillis()
            // फ़्यूज़: ग्रेनेड और बम
            val iter = fuses.iterator()
            val boom = ArrayList<Fuse>()
            while (iter.hasNext()) { val f = iter.next(); f.t--; if (f.t % 3 == 0 && f.t > 0) snd("tick", f.x, f.y, 0.9f); if (f.t <= 0) { boom.add(f); iter.remove() } }
            for (f in boom) explode(f)
            if (phase == "fight") {
                if (ticks % 2 == 0) for (b in ents.filter { it.alive && !it.isPlayer }) botAct(b)
                if (now - lastCall > 6000) { lastCall = now; callouts(false) }
            } else if (phase == "loot" && now - lastGemPing > 1300 && gems.isNotEmpty()) {
                lastGemPing = now
                val g = gems.minByOrNull { abs(it.x - me.x) + abs(it.y - me.y) }!!
                snd("gem", g.x, g.y, 0.8f)
            }
            if (phase == "fight" || phase == "loot") handler.postDelayed(this, 250)
        }
    }

    private fun explode(f: Fuse) {
        snd("boom", f.x, f.y, 1f)
        for (t in ents.toList()) {
            if (!t.alive) continue
            val d = hypot((t.x - f.x).toFloat(), (t.y - f.y).toFloat())
            if (d <= f.radius) damage(t, (f.dmg * (1f - d / f.radius * 0.5f)).toInt(), f.owner, "blast")
        }
        if (phase == "fight") say(L.tr("धमाका!", "Explosion!"), false)
    }

    private fun botAct(b: Ent) {
        val foes = ents.filter { it.team != b.team && it.alive }
        if (foes.isEmpty()) return
        val tgt = foes.minByOrNull { abs(it.x - b.x) + abs(it.y - b.y) }!!
        val dx = tgt.x - b.x; val dy = tgt.y - b.y
        val guided = b.team == me.team && !me.alive
        val acc = (0.30f + 0.06f * tier + (if (guided) 0.2f else 0f)).coerceAtMost(0.85f)
        // पास हो तो चाकू
        if (abs(dx) + abs(dy) <= 1) {
            b.aimDx = dx.coerceIn(-1, 1); b.aimDy = if (dx == 0) dy.coerceIn(-1, 1) else 0
            attack(b, "knife", 0.9f); return
        }
        // सीध में और पहुँच में हो तो गोली
        if (abs(dx) <= 1 || abs(dy) <= 1) {
            if (abs(dx) <= 1 && abs(dy) > 0) { b.aimDx = 0; b.aimDy = if (dy > 0) 1 else -1 } else { b.aimDy = 0; b.aimDx = if (dx > 0) 1 else -1 }
            if (b.mag <= 0) { reload(b); return }
            val dist = if (b.aimDx != 0) abs(dx) else abs(dy)
            if (dist in 4..8 && b.nades > 0 && rnd.nextInt(8) == 0) { attack(b, "grenade"); return }
            if (dist <= 14) { attack(b, "gun", acc); return }
        }
        // चलना: पहले सीध में आने की कोशिश, वरना पास जाना
        if (rnd.nextInt(3) == 0 || (abs(dx) > 1 && abs(dy) > 1)) {
            val moveX = if (abs(dx) > 1 && abs(dy) > 1) abs(dx) < abs(dy) else abs(dx) >= abs(dy)
            if (moveX) { b.aimDx = if (dx > 0) 1 else -1; b.aimDy = 0 } else { b.aimDx = 0; b.aimDy = if (dy > 0) 1 else -1 }
            if (tryMove(b)) snd("step", b.x, b.y, if (b.team == me.team) 0.5f else 0.9f)
        }
    }

    override fun onPause() { handler.removeCallbacksAndMessages(null); if (phase == "fight" || phase == "loot") { phase = "menu"; menu() }; super.onPause() }
    override fun onDestroy() { destroyed = true; handler.removeCallbacksAndMessages(null); super.onDestroy() }
}
