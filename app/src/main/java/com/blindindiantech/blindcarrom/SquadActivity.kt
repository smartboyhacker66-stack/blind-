package com.blindindiantech.blindcarrom

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.Button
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
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { lastTouch = System.currentTimeMillis(); onFire() }
        return true
    }
    override fun performClick(): Boolean {
        if (System.currentTimeMillis() - lastTouch > 400) onFire()
        return super.performClick()
    }
}

/** 2v2 रणनीतिक शूटिंग (ऑफ़लाइन, बॉट के साथ). 60 सेकंड की तैयारी, दीवारें, माइन, मेडकिट, आवाज़ सुनकर ढूँढते बॉट. */
class SquadActivity : AppCompatActivity() {
    private class Ent(val name: String, val team: Int, val isPlayer: Boolean) {
        var x = 0; var y = 0; var hp = 100; var maxHp = 100; var alive = true
        var mag = 8; var spare = 24; var nades = 1; var mines = 1
        var aimDx = 0; var aimDy = 1
        var cool = 0; var react = 0; var plan = 0
        var wx = -1; var wy = -1                 // घूमने का ठिकाना
        var nx = -1; var ny = -1; var nAge = 99  // आख़िरी सुनी आवाज़ की जगह
        var seenAnnounced = false
    }
    private class Fuse(var t: Int, val x: Int, val y: Int, val radius: Float, val dmg: Int, val owner: Ent)
    private class Mine(val x: Int, val y: Int, val team: Int, val owner: Ent)
    private class Item(val x: Int, val y: Int, val kind: String)
    private class Gem(val x: Int, val y: Int, val n: Int)

    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private lateinit var root: LinearLayout
    private var status: TextView? = null
    private val rnd = Random(System.nanoTime())
    private val SIZE = 28
    private val MAG = 8

    private val ents = ArrayList<Ent>()
    private val fuses = ArrayList<Fuse>()
    private val mines = ArrayList<Mine>()
    private val items = ArrayList<Item>()
    private val gems = ArrayList<Gem>()
    private val walls = HashSet<Int>()
    private lateinit var me: Ent
    private var weapon = "gun"
    private var bombs = 1
    private var phase = "menu"           // menu, spin, prep, fight, loot, over
    private var tier = 1
    private var ticks = 0
    private var prepLeft = 0
    private var collected = 0
    private var lastSoulCall = 0L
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
        val st = live(p, L.tr("स्तर $tier. कुल रत्न $gemsTotal. आप और एक साथी बनाम दो दुश्मन. शुरू में आपको तैयारी के लिए साठ सेकंड मिलते हैं.", "Tier $tier. Total gems $gemsTotal. You and a partner against two enemies. You get sixty seconds to prepare first."))
        Ui.text(this, p, L.tr("हेडफ़ोन लगाइए. आवाज़ जिस कान से आए, वह उसी तरफ़ है. दीवारों के पीछे की आवाज़ दबी हुई सुनाई देती है. दुश्मन आपको ढूँढते घूमते हैं, इसलिए छुपिए, घात लगाइए, माइन बिछाइए. नीचे दाएँ लाल कोने को छूते ही हथियार चलता है.", "Wear headphones. A sound comes from where it happens, and is muffled behind walls. Enemies roam and hunt you, so hide, ambush and lay mines. Touching the red bottom right corner fires your weapon."))
        Ui.button(this, p, L.tr("मैच शुरू करें (बॉट के साथ, ऑफ़लाइन)", "Start match (offline with bots)")) { startMatch() }
        Ui.button(this, p, L.tr("वापस", "Back")) { finish() }
        say(st.text.toString())
    }

    // ---------- मैदान और टीमें ----------
    private fun wall(x: Int, y: Int) = x !in 0 until SIZE || y !in 0 until SIZE || walls.contains(y * SIZE + x)

    private fun buildArena() {
        walls.clear(); items.clear(); mines.clear(); fuses.clear(); gems.clear()
        var k = 0
        while (k < 22) {
            val horiz = rnd.nextBoolean(); val len = 2 + rnd.nextInt(3)
            val sx = 2 + rnd.nextInt(SIZE - 6); val sy = 6 + rnd.nextInt(SIZE - 12)
            for (i in 0 until len) { val cx = if (horiz) sx + i else sx; val cy = if (horiz) sy else sy + i; if (cx in 1 until SIZE - 1 && cy in 5 until SIZE - 5) walls.add(cy * SIZE + cx) }
            k++
        }
        repeat(3) { placeItem("med") }; repeat(3) { placeItem("ammo") }; repeat(2) { placeItem("nade") }
    }

    private fun freeCell(minY: Int, maxY: Int): Pair<Int, Int> {
        for (tries in 0 until 200) { val x = 1 + rnd.nextInt(SIZE - 2); val y = minY + rnd.nextInt(maxY - minY + 1)
            if (!wall(x, y) && ents.none { it.x == x && it.y == y } && items.none { it.x == x && it.y == y }) return Pair(x, y) }
        return Pair(SIZE / 2, SIZE / 2)
    }
    private fun placeItem(kind: String) { val c = freeCell(4, SIZE - 5); items.add(Item(c.first, c.second, kind)) }

    private fun startMatch() {
        phase = "spin"
        val p = scroll()
        Ui.text(this, p, L.tr("टीमें चुनी जा रही हैं", "Choosing teams"), 24f, true)
        val t = live(p, L.tr("स्पिनर घूम रहा है…", "The spinner is spinning…"))
        say(t.text.toString())
        Synth.play("spinner", 0f, 1f)
        ents.clear()
        val names = botNames.shuffled(rnd).take(3)
        val order = ArrayList<Pair<String, Boolean>>()
        order.add(Pair(L.tr("आप", "You"), true)); for (n in names) order.add(Pair(n, false))
        order.shuffle(rnd)
        for ((i, e) in order.withIndex()) ents.add(Ent(e.first, if (i < 2) 0 else 1, e.second))
        me = ents.first { it.isPlayer }
        val myTeam = me.team
        val partner = ents.first { it.team == myTeam && !it.isPlayer }
        val foes = ents.filter { it.team != myTeam }
        buildArena()
        val foeHp = 100 + tier * 20
        for (e in ents) { e.maxHp = if (e.team == myTeam) 100 else foeHp; e.hp = e.maxHp; e.alive = true; e.mag = MAG; e.spare = 24; e.nades = 1; e.mines = 1; e.cool = 0; e.react = 0; e.wx = -1; e.nAge = 99; e.plan = rnd.nextInt(3) }
        me.spare = 32; me.nades = 2; me.mines = 2; bombs = 1; weapon = "gun"
        partner.plan = 0
        for ((i, e) in ents.filter { it.team == myTeam }.withIndex()) { e.x = 9 + i * 8 + rnd.nextInt(3); e.y = 1; e.aimDy = 1 }
        for ((i, e) in foes.withIndex()) { e.x = 8 + i * 10 + rnd.nextInt(3); e.y = SIZE - 2; e.aimDy = -1 }
        for (e in ents) walls.remove(e.y * SIZE + e.x)
        later(3200) {
            val msg = L.tr("आपकी टीम: आप और ${partner.name}. दुश्मन: ${foes[0].name} और ${foes[1].name}. तैयारी के साठ सेकंड शुरू!", "Your team: you and ${partner.name}. Enemies: ${foes[0].name} and ${foes[1].name}. Sixty seconds of preparation start now!")
            say(msg); Synth.play("ding")
            later(4500) { buildPlay(); startPrep() }
        }
    }

    // ---------- खेल की स्क्रीन ----------
    private fun buildPlay() {
        root.removeAllViews()
        val inner = LinearLayout(this); inner.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 10); inner.setPadding(pad, pad, pad, pad)
        val sv = ScrollView(this); sv.addView(inner)
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        live(inner, "")
        row(inner, L.tr("ऊपर निशाना", "Aim up") to { aim(0, 1) }, null)
        row(inner, L.tr("बाएँ निशाना", "Aim left") to { aim(-1, 0) }, L.tr("दाएँ निशाना", "Aim right") to { aim(1, 0) })
        row(inner, L.tr("नीचे निशाना", "Aim down") to { aim(0, -1) }, L.tr("आगे बढ़ें", "Step forward") to { step() })
        row(inner, L.tr("हथियार चुनें", "Inventory") to { inventory() }, L.tr("आसपास की जाँच", "Scan around") to { scan() })
        row(inner, L.tr("दुश्मन कहाँ हैं", "Where are enemies") to { callouts() }, L.tr("मेरी हालत", "My status") to { say(myStatus()) })
        row(inner, L.tr("साथी की रणनीति", "Partner strategy") to { strategy() }, L.tr("अभी लड़ाई शुरू करें", "Start the fight now") to { skipPrep() })
        row(inner, L.tr("मैच छोड़ें", "Quit match") to { menu() }, null)
        val bar = LinearLayout(this); bar.orientation = LinearLayout.HORIZONTAL
        bar.addView(View(this), LinearLayout.LayoutParams(0, Ui.dp(this, 150), 1f))
        val fz = FireZone(this) { fire() }
        fz.setBackgroundColor(0xFFB71C1C.toInt())
        fz.contentDescription = L.tr("फ़ायर. नीचे दाएँ कोने का टच-ज़ोन. छूते ही चुना हुआ हथियार चलता है.", "Fire. Touch zone in the bottom right corner. Touching it uses your selected weapon at once.")
        fz.isFocusable = true
        fz.setOnClickListener { }
        bar.addView(fz, LinearLayout.LayoutParams(0, Ui.dp(this, 150), 1f))
        root.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun row(p: LinearLayout, a: Pair<String, () -> Unit>, b: Pair<String, () -> Unit>?) {
        val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL
        fun mk(x: Pair<String, () -> Unit>) { val bt = Button(this); bt.text = x.first; bt.contentDescription = x.first; bt.minimumHeight = Ui.dp(this, 60); bt.setOnClickListener { x.second() }
            r.addView(bt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also { it.setMargins(4, 4, 4, 4) }) }
        mk(a); if (b != null) mk(b)
        p.addView(r)
    }

    private fun startPrep() {
        phase = "prep"; prepLeft = 240; ticks = 0
        status?.text = L.tr("तैयारी: साठ सेकंड. अपनी जगह तय कीजिए, माइन बिछाइए, मेडकिट और गोलियाँ ढूँढिए, साथी की रणनीति चुनिए. दुश्मन भी तैयारी कर रहे हैं, उनकी आवाज़ें सुनिए.", "Preparation: sixty seconds. Take position, lay mines, find medkits and ammo, choose your partner's strategy. The enemy is preparing too, so listen to them.")
        say(status?.text.toString())
        handler.postDelayed(loop, 250)
    }

    private fun skipPrep() { if (phase == "prep") prepLeft = 0 else say(L.tr("तैयारी का समय बीत चुका है.", "Preparation time is over.")) }

    private fun startFight() {
        phase = "fight"
        for (e in ents) { e.cool = 3 }
        Synth.play("horn", 0f, 1f)
        say(L.tr("लड़ाई शुरू! दुश्मन आपको ढूँढ रहे हैं. आवाज़ें सुनिए.", "Fight! The enemies are hunting for you. Listen carefully."))
    }

    // ---------- 3D आवाज़ ----------
    private fun listener(): Ent? = if (me.alive) me else ents.firstOrNull { it.team == me.team && it.alive }

    private fun blocked(x1: Int, y1: Int, x2: Int, y2: Int): Boolean {
        val n = maxOf(abs(x2 - x1), abs(y2 - y1)); if (n < 2) return false
        for (i in 1 until n) { val cx = x1 + (x2 - x1) * i / n; val cy = y1 + (y2 - y1) * i / n; if (walls.contains(cy * SIZE + cx)) return true }
        return false
    }

    private fun snd(name: String, x: Int, y: Int, v: Float = 1f) {
        val l = listener()
        val lx = l?.x ?: SIZE / 2; val ly = l?.y ?: SIZE / 2
        val dx = (x - lx).toFloat(); val dy = (y - ly).toFloat()
        val d = hypot(dx, dy)
        val pan = if (d < 0.5f) 0f else (dx / (d + 2f)).coerceIn(-1f, 1f)
        val muf = blocked(lx, ly, x, y)
        val jitter = 0.94f + rnd.nextFloat() * 0.12f
        Synth.play(name, pan, (v / (1f + 0.16f * d) * (if (muf) 0.45f else 1f)).coerceIn(0.04f, 1f), jitter * (if (dy < 0) 0.88f else 1f) * (if (muf) 0.85f else 1f))
    }

    /** आवाज़ करने पर दूसरी टीम के बॉट उसे सुनकर उसी तरफ़ जाँचने आते हैं. */
    private fun noise(x: Int, y: Int, radius: Int, team: Int) {
        for (b in ents) if (b.alive && !b.isPlayer && b.team != team && abs(b.x - x) + abs(b.y - y) <= radius) { b.nx = x; b.ny = y; b.nAge = 0 }
    }

    private fun dirWord(dx: Int, dy: Int): String =
        if (abs(dx) > abs(dy)) (if (dx < 0) L.tr("बाएँ", "Left") else L.tr("दाएँ", "Right")) else (if (dy > 0) L.tr("आगे", "Front") else L.tr("पीछे", "Behind"))
    private fun aimWord(e: Ent) = dirWord(e.aimDx * 10, e.aimDy * 10)

    private fun wallDist(e: Ent, dx: Int, dy: Int, max: Int): Int { for (k in 1..max) if (wall(e.x + dx * k, e.y + dy * k)) return k; return -1 }

    // ---------- घोषणाएँ ----------
    private fun callouts() {
        val l = listener() ?: return
        val foes = ents.filter { it.team != me.team && it.alive }
        if (foes.isEmpty()) return
        if (!me.alive) {
            val s = L.tr("साथी के लिए: ", "For your partner: ") + foes.joinToString(". ") { e -> val dx = e.x - l.x; val dy = e.y - l.y
                L.tr("दुश्मन ${dirWord(dx, dy)}, ${abs(dx) + abs(dy)} क़दम", "Enemy at ${dirWord(dx, dy)}, ${abs(dx) + abs(dy)} steps") }
            say(s); return
        }
        val near = foes.filter { abs(it.x - l.x) + abs(it.y - l.y) <= 12 }.sortedBy { abs(it.x - l.x) + abs(it.y - l.y) }
        if (near.isEmpty()) { say(L.tr("आसपास किसी दुश्मन की आहट नहीं. आगे बढ़कर सुनिए.", "No enemy sound nearby. Move and listen.")); return }
        say(near.joinToString(". ") { e -> val dx = e.x - l.x; val dy = e.y - l.y
            L.tr("आहट ${dirWord(dx, dy)}, लगभग ${(abs(dx) + abs(dy)) / 2 * 2} क़दम", "Sound at ${dirWord(dx, dy)}, about ${(abs(dx) + abs(dy)) / 2 * 2} steps") })
    }

    private fun scan() {
        if (phase != "prep" && phase != "fight" && phase != "loot") return
        val l = listener() ?: return
        val w = listOf(Pair(0, 1), Pair(-1, 0), Pair(1, 0), Pair(0, -1)).mapNotNull { d -> val k = wallDist(l, d.first, d.second, 8); if (k > 0) dirWord(d.first * 10, d.second * 10) + " $k" else null }
        val it2 = items.minByOrNull { abs(it.x - l.x) + abs(it.y - l.y) }
        val ws = if (w.isEmpty()) L.tr("आसपास दीवार नहीं.", "No walls nearby.") else L.tr("दीवारें: ", "Walls: ") + w.joinToString(", ") + L.tr(" क़दम.", " steps.")
        val its = if (it2 == null) "" else { val dx = it2.x - l.x; val dy = it2.y - l.y; val nm = when (it2.kind) { "med" -> L.tr("मेडकिट", "medkit"); "ammo" -> L.tr("गोलियाँ", "ammo"); else -> L.tr("ग्रेनेड", "grenade") }
            L.tr(" सबसे पास $nm ${dirWord(dx, dy)}, ${abs(dx) + abs(dy)} क़दम.", " Nearest $nm at ${dirWord(dx, dy)}, ${abs(dx) + abs(dy)} steps.") }
        say(ws + its)
    }

    private fun myStatus(): String {
        if (!me.alive) return L.tr("आप आत्मा हैं. साथी का मार्गदर्शन कीजिए.", "You are a soul guiding your partner.")
        val w = when (weapon) { "gun" -> L.tr("बंदूक, मैगज़ीन ${me.mag}, बाक़ी ${me.spare}", "Gun, ${me.mag} loaded, ${me.spare} spare"); "knife" -> L.tr("चाकू", "Knife")
            "grenade" -> L.tr("ग्रेनेड ${me.nades}", "Grenade ${me.nades}"); "mine" -> L.tr("माइन ${me.mines}", "Mine ${me.mines}"); else -> L.tr("बम $bombs", "Bomb $bombs") }
        return L.tr("जान ${me.hp}. हथियार: $w. निशाना ${aimWord(me)}. जगह ${me.x}, ${me.y}.", "Health ${me.hp}. Weapon: $w. Aiming ${aimWord(me)}. Position ${me.x}, ${me.y}.")
    }

    // ---------- खिलाड़ी की क्रियाएँ ----------
    private fun active() = phase == "prep" || phase == "fight" || phase == "loot"

    private fun aim(dx: Int, dy: Int) {
        if (!active()) return
        if (!me.alive) { say(L.tr("आत्मा निशाना नहीं लगा सकती. दुश्मन की जगह पूछिए.", "A soul cannot aim. Ask where the enemies are.")); return }
        me.aimDx = dx; me.aimDy = dy
        Synth.play("click", dx * 0.8f, 0.7f)
        val wd = wallDist(me, dx, dy, 8)
        val ws = if (wd == 1) L.tr(" ठीक सामने दीवार.", " Wall right ahead.") else if (wd > 1) L.tr(" दीवार $wd क़दम.", " Wall $wd steps.") else ""
        val t = if (phase == "fight") target(me, 30) else null
        if (t != null) { Synth.play("ping", dx * 0.6f, 0.9f); say(L.tr("${aimWord(me)} निशाना. दुश्मन निशाने पर, ${t.second} क़दम.$ws", "Aiming ${aimWord(me)}. Enemy in your sights, ${t.second} steps.$ws")) }
        else say(L.tr("${aimWord(me)} निशाना.$ws", "Aiming ${aimWord(me)}.$ws"))
    }

    private fun step() {
        if (!active()) return
        if (!me.alive) { say(L.tr("आत्मा चल नहीं सकती.", "A soul cannot move.")); return }
        if (!tryMove(me)) { Synth.play("thud", me.aimDx * 0.5f, 0.8f); say(if (phase == "prep" && me.y + me.aimDy > SIZE / 2 - 2) L.tr("तैयारी में बीच की रेखा पार नहीं कर सकते.", "You cannot cross the midline during preparation.") else L.tr("रास्ता बंद है.", "Blocked.")); return }
        snd("step", me.x, me.y, 0.55f)
        noise(me.x, me.y, 5, me.team)
        pickup(me)
        if (phase == "loot") checkLoot() else if (me.hp > 0) say(L.tr("${me.x}, ${me.y}", "Position ${me.x}, ${me.y}"))
    }

    private fun tryMove(e: Ent): Boolean {
        val nx = e.x + e.aimDx; val ny = e.y + e.aimDy
        if (wall(nx, ny)) return false
        if (ents.any { it !== e && it.alive && it.x == nx && it.y == ny }) return false
        if (phase == "prep") { if (e.team == me.team && ny > SIZE / 2 - 2) return false; if (e.team != me.team && ny < SIZE / 2 + 1) return false }
        e.x = nx; e.y = ny
        // माइन पर क़दम
        val m = mines.firstOrNull { it.team != e.team && abs(it.x - e.x) <= 1 && abs(it.y - e.y) <= 1 }
        if (m != null) { mines.remove(m); explodeAt(m.x, m.y, 2f, 70, m.owner, "boom") }
        return true
    }

    private fun pickup(e: Ent) {
        val it2 = items.firstOrNull { it.x == e.x && it.y == e.y } ?: return
        items.remove(it2)
        if (!e.isPlayer) return
        when (it2.kind) {
            "med" -> { me.hp = minOf(100, me.hp + 40); Synth.play("heal"); say(L.tr("मेडकिट मिला. जान ${me.hp}.", "Medkit found. Health ${me.hp}.")) }
            "ammo" -> { me.spare += 12; Synth.play("pickup"); say(L.tr("गोलियाँ मिलीं. बाक़ी ${me.spare}.", "Ammo found. ${me.spare} spare.")) }
            else -> { me.nades += 1; Synth.play("pickup"); say(L.tr("ग्रेनेड मिला. ${me.nades} हैं.", "Grenade found. You have ${me.nades}.")) }
        }
    }

    private fun strategy() {
        if (phase != "prep") { say(L.tr("रणनीति सिर्फ़ तैयारी के समय बदलती है.", "Strategy can only be changed during preparation.")); return }
        val partner = ents.firstOrNull { it.team == me.team && !it.isPlayer } ?: return
        val opts = arrayOf(L.tr("आक्रामक: दुश्मन को ढूँढकर हमला", "Aggressive: hunt the enemy"), L.tr("रक्षात्मक: आपके पास रहकर पहरा", "Defensive: stay near you and guard"), L.tr("किनारे से घेरना: बगल से घात", "Flank: attack from the side"))
        say(L.tr("${partner.name} के लिए रणनीति चुनिए.", "Choose a strategy for ${partner.name}."))
        AlertDialog.Builder(this).setTitle(L.tr("साथी की रणनीति", "Partner strategy")).setItems(opts) { _, i ->
            partner.plan = i; Synth.play("click"); say(L.tr("${partner.name}: समझ गया. ${opts[i]}.", "${partner.name}: Understood. ${opts[i]}."))
        }.setNegativeButton(L.tr("बंद करें", "Close"), null).show()
    }

    private fun inventory() {
        if (!active()) return
        if (!me.alive) { say(L.tr("आत्मा के पास कोई हथियार नहीं.", "A soul has no weapons.")); return }
        val sel = { w: String -> if (weapon == w) L.tr(", चुना हुआ", ", selected") else "" }
        val list = arrayOf(
            L.tr("बंदूक: मैगज़ीन ${me.mag}", "Gun: ${me.mag} loaded") + sel("gun"),
            L.tr("चाकू", "Knife") + sel("knife"),
            L.tr("गोलियाँ: ${me.spare} बाक़ी, भरने के लिए चुनिए", "Bullets: ${me.spare} spare, choose to reload"),
            L.tr("ग्रेनेड: ${me.nades}", "Grenades: ${me.nades}") + sel("grenade"),
            L.tr("बम: $bombs", "Bombs: $bombs") + sel("bomb"),
            L.tr("माइन: ${me.mines}, छुपकर बिछती है", "Mines: ${me.mines}, hidden trap") + sel("mine")
        )
        say(L.tr("हथियारों की सूची.", "Weapon inventory."))
        AlertDialog.Builder(this).setTitle(L.tr("हथियार चुनिए", "Choose a weapon")).setItems(list) { _, i ->
            when (i) {
                0 -> { weapon = "gun"; Synth.play("click"); say(L.tr("बंदूक चुनी.", "Gun selected.")) }
                1 -> { weapon = "knife"; Synth.play("swish", 0f, 0.6f); say(L.tr("चाकू चुना.", "Knife selected.")) }
                2 -> reload(me)
                3 -> { weapon = "grenade"; Synth.play("pin"); say(L.tr("ग्रेनेड चुना. ${me.nades} बचे.", "Grenade selected. ${me.nades} left.")) }
                4 -> { weapon = "bomb"; Synth.play("click"); say(L.tr("बम चुना. फ़ायर दबाने पर यहीं लगेगा, चार सेकंड में फटेगा.", "Bomb selected. Fire plants it here and it blows in four seconds.")) }
                else -> { weapon = "mine"; Synth.play("mine"); say(L.tr("माइन चुनी. फ़ायर दबाने पर यहीं छुप जाएगी. दुश्मन पास आए तो फटेगी.", "Mine selected. Fire hides it here. It blows when an enemy comes close.")) }
            }
        }.setNegativeButton(L.tr("बंद करें", "Close"), null).show()
    }

    private fun reload(e: Ent) {
        if (e.spare <= 0) { if (e.isPlayer) { Synth.play("empty"); say(L.tr("गोलियाँ ख़त्म.", "No spare bullets.")) }; return }
        val need = MAG - e.mag
        if (need <= 0) { if (e.isPlayer) say(L.tr("मैगज़ीन भरी है.", "Magazine is full.")); return }
        val take = minOf(need, e.spare)
        e.mag += take; e.spare -= take
        snd("reload", e.x, e.y); noise(e.x, e.y, 5, e.team)
        if (e.isPlayer) { weapon = "gun"; say(L.tr("बंदूक भरी. मैगज़ीन ${e.mag}, बाक़ी ${e.spare}.", "Reloaded. ${e.mag} loaded, ${e.spare} spare.")) }
    }

    private fun fire() {
        if (phase == "loot") { say(L.tr("लड़ाई ख़त्म. रत्न बटोरिए.", "Fight over. Go loot the gems.")); return }
        if (phase != "fight" && phase != "prep") return
        if (!me.alive) { Synth.play("soul", 0f, 0.6f); say(L.tr("आत्मा हमला नहीं कर सकती. साथी को दुश्मन की जगह बताइए.", "A soul cannot attack. Guide your partner with callouts.")); callouts(); return }
        if (phase == "prep" && weapon != "mine") { Synth.play("empty"); say(L.tr("तैयारी में सिर्फ़ माइन बिछ सकती है. माइन चुनिए, या लड़ाई शुरू होने का इंतज़ार कीजिए.", "During preparation you can only lay mines. Choose the mine, or wait for the fight.")); return }
        attack(me, weapon)
    }

    // ---------- हमला ----------
    private fun scanLine(e: Ent, dx: Int, dy: Int, range: Int): Pair<Ent, Int>? {
        for (k in 1..range) {
            val cx = e.x + dx * k; val cy = e.y + dy * k
            if (wall(cx, cy)) return null
            for (t in ents) {
                if (!t.alive || t.team == e.team) continue
                if (t.x == cx && t.y == cy) return Pair(t, k)
                val lx = if (dx != 0) cx else cx + 1; val ly = if (dx != 0) cy + 1 else cy
                val lx2 = if (dx != 0) cx else cx - 1; val ly2 = if (dx != 0) cy - 1 else cy
                if ((t.x == lx && t.y == ly && !wall(lx, ly)) || (t.x == lx2 && t.y == ly2 && !wall(lx2, ly2))) return Pair(t, k)
            }
        }
        return null
    }
    private fun target(e: Ent, range: Int) = scanLine(e, e.aimDx, e.aimDy, range)

    private fun attack(e: Ent, w: String, acc: Float = 1f, dmgBase: Int = 25) {
        when (w) {
            "gun" -> {
                if (e.mag <= 0) { snd("empty", e.x, e.y); if (e.isPlayer) say(L.tr("मैगज़ीन ख़ाली! गोलियाँ चुनकर भरिए.", "Empty! Choose bullets to reload.")); return }
                e.mag--
                snd("gun", e.x, e.y); noise(e.x, e.y, 16, e.team)
                val t = target(e, 16)
                if (t != null && rnd.nextFloat() <= acc) damage(t.first, dmgBase, e)
                else if (e.isPlayer) later(300) { say(L.tr("निशाना चूका.", "Missed."), false) }
            }
            "knife" -> {
                snd("swish", e.x, e.y); noise(e.x, e.y, 4, e.team)
                val t = target(e, 1)
                if (t != null && rnd.nextFloat() <= acc) { later(110) { snd("slice", t.first.x, t.first.y); snd("splash", t.first.x, t.first.y, 0.9f) }; damage(t.first, 45, e) }
                else if (e.isPlayer) say(L.tr("चाकू हवा में चला. दुश्मन पास नहीं.", "The knife hit air. No enemy in reach."), false)
            }
            "grenade" -> {
                if (e.nades <= 0) { if (e.isPlayer) say(L.tr("ग्रेनेड ख़त्म.", "No grenades left.")); return }
                e.nades--
                var gx = e.x; var gy = e.y
                for (k in 1..6) { val cx = e.x + e.aimDx * k; val cy = e.y + e.aimDy * k; if (wall(cx, cy)) break; gx = cx; gy = cy }
                fuses.add(Fuse(12, gx, gy, 3f, 55, e))
                snd("pin", e.x, e.y); noise(e.x, e.y, 6, e.team)
                if (e.isPlayer) say(L.tr("ग्रेनेड फेंका. टिक-टिक सुनिए.", "Grenade thrown. Listen to the ticking."))
            }
            "mine" -> {
                if (e.mines <= 0) { if (e.isPlayer) say(L.tr("माइन ख़त्म.", "No mines left.")); return }
                e.mines--
                mines.add(Mine(e.x, e.y, e.team, e))
                snd("mine", e.x, e.y, 0.6f); noise(e.x, e.y, 3, e.team)
                if (e.isPlayer) say(L.tr("माइन छुपा दी. यहाँ से हट जाइए, पास आने पर आपकी भी फट सकती है.", "Mine hidden. Step away; it can hurt you too if you stand close."))
            }
            else -> {
                if (bombs <= 0) { say(L.tr("बम ख़त्म.", "No bombs left.")); return }
                bombs--
                fuses.add(Fuse(16, e.x, e.y, 4f, 80, e))
                snd("click", e.x, e.y); noise(e.x, e.y, 6, e.team)
                say(L.tr("बम लगा दिया. चार सेकंड में फटेगा. भागिए!", "Bomb planted. Four seconds. Run!"))
            }
        }
    }

    private fun damage(t: Ent, d: Int, by: Ent?) {
        if (!t.alive) return
        t.hp -= d
        if (t.hp <= 0) { kill(t) } else {
            later(180) { snd("groan", t.x, t.y, 0.8f) }
            if (t === me) say(L.tr("आपको चोट लगी! जान ${t.hp}.", "You are hit! Health ${t.hp}."))
            else if (by != null && by === me) say(L.tr("दुश्मन को लगी.", "Enemy hit."), false)
        }
    }

    private fun kill(t: Ent) {
        t.alive = false
        later(150) { snd("groan", t.x, t.y, 1f) }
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

    private fun explodeAt(x: Int, y: Int, radius: Float, dmg: Int, owner: Ent?, snd: String) {
        snd(snd, x, y, 1f); noise(x, y, 20, owner?.team ?: -1)
        for (t in ents.toList()) {
            if (!t.alive) continue
            val d = hypot((t.x - x).toFloat(), (t.y - y).toFloat())
            if (d <= radius) damage(t, (dmg * (1f - d / radius * 0.5f)).toInt(), owner)
        }
        if (phase == "fight") say(L.tr("धमाका!", "Explosion!"), false)
    }

    // ---------- रत्न बटोरना ----------
    private fun gemCall() {
        if (gems.isEmpty()) return
        val g = gems.minByOrNull { abs(it.x - me.x) + abs(it.y - me.y) } ?: return
        val dx = g.x - me.x; val dy = g.y - me.y
        say(L.tr("रत्न ${dirWord(dx, dy)}, ${abs(dx) + abs(dy)} क़दम. उस दिशा में निशाना कीजिए, फिर आगे बढ़िए.", "Gems at ${dirWord(dx, dy)}, ${abs(dx) + abs(dy)} steps. Aim that way, then step."))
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

    // ---------- घड़ी: तैयारी, लड़ाई, बॉट ----------
    private val loop = object : Runnable {
        override fun run() {
            if (destroyed || !active()) return
            ticks++
            if (phase == "prep") {
                prepLeft--
                val sec = (prepLeft + 3) / 4
                if (prepLeft % 4 == 0) {
                    if (sec == 45 || sec == 30 || sec == 20 || sec == 10) say(L.tr("$sec सेकंड बाक़ी.", "$sec seconds left."), false)
                    if (sec in 1..5) { Synth.play("beep", 0f, 0.8f); say("$sec", false) }
                }
                if (ticks % 4 == 0) for (b in ents.filter { it.alive && !it.isPlayer }) botPrep(b)
                if (prepLeft <= 0) startFight()
            } else {
                val iter = fuses.iterator()
                val boom = ArrayList<Fuse>()
                while (iter.hasNext()) { val f = iter.next(); f.t--; if (f.t % 3 == 0 && f.t > 0) snd("tick", f.x, f.y, 0.9f); if (f.t <= 0) { boom.add(f); iter.remove() } }
                for (f in boom) explodeAt(f.x, f.y, f.radius, f.dmg, f.owner, "boom")
                if (phase == "fight") {
                    if (ticks % 4 == 0) for ((i, b) in ents.filter { it.alive && !it.isPlayer }.withIndex()) { if ((ticks / 4 + i) % 1 == 0) botFight(b) }
                    val now = System.currentTimeMillis()
                    if (!me.alive && now - lastSoulCall > 6000) { lastSoulCall = now; callouts() }
                } else if (phase == "loot") {
                    val now = System.currentTimeMillis()
                    if (now - lastGemPing > 1300 && gems.isNotEmpty()) { lastGemPing = now; val g = gems.minByOrNull { abs(it.x - me.x) + abs(it.y - me.y) }!!; snd("gem", g.x, g.y, 0.8f) }
                }
            }
            if (active()) handler.postDelayed(this, 250)
        }
    }

    // ---------- बॉट ----------
    private fun myHalf(b: Ent): IntRange = if (b.team == me.team) 1..(SIZE / 2 - 2) else (SIZE / 2 + 1)..(SIZE - 2)

    private fun moveToward(b: Ent, gx: Int, gy: Int): Boolean {
        val dx = gx - b.x; val dy = gy - b.y
        if (dx == 0 && dy == 0) return false
        val opts = ArrayList<Pair<Int, Int>>()
        val px = if (dx > 0) 1 else -1; val py = if (dy > 0) 1 else -1
        if (abs(dx) >= abs(dy)) { if (dx != 0) opts.add(Pair(px, 0)); if (dy != 0) opts.add(Pair(0, py)) } else { if (dy != 0) opts.add(Pair(0, py)); if (dx != 0) opts.add(Pair(px, 0)) }
        opts.add(if (rnd.nextBoolean()) Pair(0, 1) else Pair(1, 0)); opts.add(if (rnd.nextBoolean()) Pair(0, -1) else Pair(-1, 0))
        for (o in opts) { b.aimDx = o.first; b.aimDy = o.second; if (tryMove(b)) { snd("step", b.x, b.y, if (b.team == me.team) 0.45f else 0.7f); noise(b.x, b.y, 5, b.team); return true } }
        return false
    }

    private fun botPrep(b: Ent) {
        val r = rnd.nextInt(10)
        val half = myHalf(b)
        if (r < 6) {
            if (b.wx < 0 || (b.x == b.wx && b.y == b.wy) || rnd.nextInt(6) == 0) { val c = freeCell(half.first, half.last); b.wx = c.first; b.wy = c.second }
            moveToward(b, b.wx, b.wy)
        } else if (r == 6 && b.mines > 0 && b.x in 2..SIZE - 3) {
            b.mines--; mines.add(Mine(b.x, b.y, b.team, b)); snd("mine", b.x, b.y, 0.6f)
            if (b.team == me.team) say(L.tr("${b.name} ने माइन बिछाई, आपके ${dirWord(b.x - me.x, b.y - me.y)}.", "${b.name} laid a mine, to your ${dirWord(b.x - me.x, b.y - me.y)}."), false)
        } else if (r == 7) { snd("pin", b.x, b.y, 0.7f) }
        else if (r == 8) { snd("reload", b.x, b.y, 0.7f) }
        else { snd("click", b.x, b.y, 0.6f) }
        pickup(b)
    }

    private fun botFight(b: Ent) {
        if (b.cool > 0) b.cool--
        b.nAge++
        val foes = ents.filter { it.team != b.team && it.alive }
        if (foes.isEmpty()) return
        // दिखे तो हमला
        var seen: Pair<Ent, Int>? = null; var sdx = 0; var sdy = 0
        for (d in listOf(Pair(0, 1), Pair(0, -1), Pair(1, 0), Pair(-1, 0))) { val s = scanLine(b, d.first, d.second, 10); if (s != null && (seen == null || s.second < seen.second)) { seen = s; sdx = d.first; sdy = d.second } }
        if (seen != null) {
            b.aimDx = sdx; b.aimDy = sdy
            if (!b.seenAnnounced) {
                b.seenAnnounced = true; b.react = 1
                if (b.team == me.team && me.alive) say(L.tr("${b.name}: दुश्मन दिखा, ${dirWord(seen.first.x - me.x, seen.first.y - me.y)}, आपसे ${abs(seen.first.x - me.x) + abs(seen.first.y - me.y)} क़दम!", "${b.name}: Enemy spotted ${dirWord(seen.first.x - me.x, seen.first.y - me.y)}, ${abs(seen.first.x - me.x) + abs(seen.first.y - me.y)} steps from you!"), false)
            }
            if (b.react > 0) { b.react--; return }
            if (seen.second <= 1) { attack(b, "knife", 0.8f); return }
            if (b.mag <= 0) { reload(b); return }
            if (seen.second in 4..8 && b.nades > 0 && rnd.nextInt(6) == 0) { attack(b, "grenade"); return }
            if (b.cool <= 0) {
                val guided = b.team == me.team && !me.alive
                val acc = (0.28f + 0.04f * tier + (if (guided) 0.2f else 0f)).coerceAtMost(0.7f)
                attack(b, "gun", acc, (12 + tier).coerceAtMost(22)); b.cool = 2
            }
            return
        }
        b.seenAnnounced = false
        // आवाज़ सुनी हो तो जाँचने जाओ
        if (b.nAge <= 10 && b.nx >= 0) { if (!moveToward(b, b.nx, b.ny)) b.nAge = 99; if (b.x == b.nx && b.y == b.ny) b.nAge = 99; return }
        // वरना रणनीति के हिसाब से घूमो
        val tgt = foes.minByOrNull { abs(it.x - b.x) + abs(it.y - b.y) }!!
        val partnerOfMine = b.team == me.team
        if (b.wx < 0 || (b.x == b.wx && b.y == b.wy) || rnd.nextInt(10) == 0) {
            when (b.plan) {
                1 -> { val c = if (partnerOfMine && me.alive) Pair((me.x + rnd.nextInt(7) - 3).coerceIn(1, SIZE - 2), (me.y + rnd.nextInt(7) - 3).coerceIn(1, SIZE - 2)) else { val h = myHalf(b); freeCell(h.first, h.last) }; b.wx = c.first; b.wy = c.second }
                2 -> { val sideX = if (b.x < SIZE / 2) 2 else SIZE - 3; val c = if (abs(b.x - sideX) > 3) Pair(sideX, b.y) else Pair(sideX, tgt.y.coerceIn(1, SIZE - 2)); b.wx = c.first; b.wy = c.second }
                else -> { val c = freeCell(maxOf(1, tgt.y - 6), minOf(SIZE - 2, tgt.y + 6)); b.wx = c.first; b.wy = c.second }
            }
        }
        if (rnd.nextInt(4) != 0) moveToward(b, b.wx, b.wy)   // बीच-बीच में रुककर सुनते हैं
        pickup(b)
    }

    override fun onPause() { handler.removeCallbacksAndMessages(null); if (active()) { phase = "menu"; menu() }; super.onPause() }
    override fun onDestroy() { destroyed = true; handler.removeCallbacksAndMessages(null); super.onDestroy() }
}
