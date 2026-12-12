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
import kotlin.random.Random

/** एक्सेसिबल क्राफ़्ट: आवाज़ और बोलकर चलने वाली ब्लॉक दुनिया. पेड़ काटिए, पत्थर तोड़िए, बनाइए और भूख से बचते हुए 4 मिनट टिकिए. */
class CraftActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private lateinit var root: LinearLayout
    private var statusView: TextView? = null

    private val size = 12
    private val GRASS = 0
    private val TREE = 1
    private val STONE = 2
    private val BERRY = 3
    private val WATER = 4
    private val PLANK = 5
    private var grid = Array(size) { IntArray(size) }
    private var px = 6
    private var py = 6
    private var fx = 0
    private var fy = -1
    private var wood = 0
    private var stone = 0
    private var berries = 0
    private var planks = 0
    private var pickaxe = false
    private var hunger = 100
    private var timeLeft = 240
    private var running = false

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

    private fun text(s: String, sz: Float = 18f, bold: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = s
        tv.textSize = sz
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD)
        tv.isFocusable = true
        tv.setPadding(0, 8, 0, 8)
        root.addView(tv)
        return tv
    }

    private fun btn(s: String, key: String = "start", click: () -> Unit) {
        val b = Button(this)
        b.text = s
        b.contentDescription = s
        b.minimumHeight = (60 * resources.displayMetrics.density).toInt()
        b.setOnClickListener { Fx.press(this, key); click() }
        root.addView(b)
    }

    private fun name(c: Int): String = when (c) {
        TREE -> L.tr("पेड़", "tree")
        STONE -> L.tr("पत्थर", "stone")
        BERRY -> L.tr("बेरी की झाड़ी", "berry bush")
        WATER -> L.tr("पानी", "water")
        PLANK -> L.tr("लकड़ी का तख़्ता", "plank")
        else -> L.tr("घास", "grass")
    }

    private fun dirName(dx: Int, dy: Int): String =
        if (dy < 0) L.tr("उत्तर", "north") else if (dy > 0) L.tr("दक्षिण", "south") else if (dx > 0) L.tr("पूर्व", "east") else L.tr("पश्चिम", "west")

    private fun screenMenu() {
        running = false
        handler.removeCallbacksAndMessages(null)
        root.removeAllViews()
        val h = text(L.tr("एक्सेसिबल क्राफ़्ट", "Accessible Craft"), 24f, true)
        h.postDelayed({ h.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        text(L.tr("12 गुणा 12 की दुनिया में आप एक खिलाड़ी हैं. चारों दिशाओं के बटन से चलिए, आसपास सुनें बटन से पता कीजिए कि क्या कहाँ है. सामने के ब्लॉक को तोड़िए, लकड़ी से तख़्ते और कुदाल बनाइए, पत्थर तोड़िए. भूख हर 15 सेकंड में घटती है, बेरी खाकर बढ़ाइए. चार मिनट टिकना ही जीत है.", "You are a player in a 12 by 12 world. Move with the four direction buttons and use Listen around to learn what is where. Mine the block in front, craft planks and a pickaxe from wood, and break stone. Hunger drops every 15 seconds, eat berries to restore it. Surviving four minutes is the win."))
        btn(L.tr("नई दुनिया शुरू करें", "Start a new world")) { startWorld() }
        btn(L.tr("वापस", "Back"), "back") { finish() }
    }

    private fun startWorld() {
        val r = Random(System.currentTimeMillis())
        grid = Array(size) { IntArray(size) }
        for (y in 0 until size) for (x in 0 until size) {
            val v = r.nextInt(100)
            grid[y][x] = when {
                v < 14 -> TREE
                v < 24 -> STONE
                v < 30 -> BERRY
                v < 36 -> WATER
                else -> GRASS
            }
        }
        px = 6; py = 6
        for (dy in -1..1) for (dx in -1..1) grid[py + dy][px + dx] = GRASS
        fx = 0; fy = -1
        wood = 0; stone = 0; berries = 0; planks = 0; pickaxe = false; hunger = 100; timeLeft = 240; running = true
        screenWorld()
        say(L.tr("नई दुनिया. आप बीच में हैं, उत्तर की ओर देख रहे हैं. आसपास सुनने के लिए बटन दबाइए.", "New world. You are in the middle, facing north. Press Listen around to hear your surroundings."))
        handler.postDelayed({ tick() }, 1000)
    }

    private fun screenWorld() {
        root.removeAllViews()
        val h = text(L.tr("क्राफ़्ट की दुनिया", "Craft world"), 22f, true)
        h.postDelayed({ h.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        statusView = text(statusLine())
        btn(L.tr("उत्तर", "North")) { move(0, -1) }
        btn(L.tr("पश्चिम", "West")) { move(-1, 0) }
        btn(L.tr("पूर्व", "East")) { move(1, 0) }
        btn(L.tr("दक्षिण", "South")) { move(0, 1) }
        btn(L.tr("आसपास सुनें", "Listen around"), "info") { scan() }
        btn(L.tr("सामने का ब्लॉक तोड़ें या उठाएँ", "Mine the block in front"), "shoot") { mine() }
        btn(L.tr("सामने तख़्ता रखें", "Place a plank in front"), "fx") { place() }
        btn(L.tr("लकड़ी से 2 तख़्ते बनाएँ (1 लकड़ी)", "Craft 2 planks (1 wood)")) { craftPlanks() }
        btn(L.tr("कुदाल बनाएँ (2 तख़्ते, 2 लकड़ी)", "Craft a pickaxe (2 planks, 2 wood)")) { craftPickaxe() }
        btn(L.tr("बेरी खाएँ", "Eat a berry")) { eat() }
        btn(L.tr("स्थिति सुनें", "Hear status"), "info") { say(statusLine()) }
        btn(L.tr("खेल छोड़ें", "Leave the game"), "exit") { screenMenu() }
    }

    private fun statusLine(): String = L.tr(
        "जगह ${px + 1}, ${py + 1}, ${dirName(fx, fy)} की ओर मुँह. भूख $hunger. लकड़ी $wood, पत्थर $stone, बेरी $berries, तख़्ते $planks, कुदाल ${if (pickaxe) "है" else "नहीं"}. बचा समय $timeLeft सेकंड.",
        "Position ${px + 1}, ${py + 1}, facing ${dirName(fx, fy)}. Hunger $hunger. Wood $wood, stone $stone, berries $berries, planks $planks, pickaxe ${if (pickaxe) "yes" else "no"}. Time left $timeLeft seconds."
    )

    private fun cell(x: Int, y: Int): Int = if (x < 0 || y < 0 || x >= size || y >= size) -1 else grid[y][x]

    private fun solid(c: Int) = c == TREE || c == STONE || c == WATER || c == PLANK || c == BERRY

    private fun move(dx: Int, dy: Int) {
        if (!running) return
        fx = dx; fy = dy
        val c = cell(px + dx, py + dy)
        if (c == -1) { Sfx.play("wall_tak", 0.8f); say(L.tr("दुनिया का किनारा, ${dirName(dx, dy)} में आगे रास्ता नहीं.", "Edge of the world, no way ${dirName(dx, dy)}.")); return }
        if (solid(c)) { Sfx.play("wall_tak", 0.8f); say(L.tr("${dirName(dx, dy)} में ${name(c)} है, रास्ता बंद.", "${name(c)} to the ${dirName(dx, dy)}, blocked.")); return }
        px += dx; py += dy
        say(L.tr("${dirName(dx, dy)} की ओर गए. जगह ${px + 1}, ${py + 1}.", "Moved ${dirName(dx, dy)}. Position ${px + 1}, ${py + 1}."))
        statusView?.text = statusLine()
    }

    private fun scan() {
        if (!running) return
        val sb = StringBuilder()
        for ((dx, dy) in listOf(0 to -1, 1 to 0, 0 to 1, -1 to 0)) {
            val c = cell(px + dx, py + dy)
            sb.append(dirName(dx, dy)).append(": ").append(if (c == -1) L.tr("किनारा", "edge") else name(c)).append(". ")
        }
        for ((kind, label) in listOf(TREE to L.tr("पेड़", "tree"), STONE to L.tr("पत्थर", "stone"), BERRY to L.tr("बेरी की झाड़ी", "berry bush"))) {
            var best = 999
            var bx = 0
            var by = 0
            for (y in 0 until size) for (x in 0 until size) if (grid[y][x] == kind) {
                val d = abs(x - px) + abs(y - py)
                if (d < best) { best = d; bx = x - px; by = y - py }
            }
            if (best < 999) {
                val v = if (abs(by) >= abs(bx)) dirName(0, if (by < 0) -1 else 1) else dirName(if (bx > 0) 1 else -1, 0)
                sb.append(L.tr("सबसे पास $label: $best क़दम, $v की ओर. ", "Nearest $label: $best steps $v. "))
            }
        }
        say(sb.toString())
    }

    private fun mine() {
        if (!running) return
        val tx = px + fx
        val ty = py + fy
        val c = cell(tx, ty)
        when (c) {
            TREE -> { grid[ty][tx] = GRASS; wood += 2; Sfx.play("stone_mine", 0.9f); say(L.tr("पेड़ काटा. 2 लकड़ी मिली. कुल लकड़ी $wood.", "Chopped a tree. Got 2 wood. Total wood $wood.")) }
            STONE -> {
                if (pickaxe) { grid[ty][tx] = GRASS; stone += 1; Sfx.play("stone_mine", 1f); say(L.tr("पत्थर तोड़ा. कुल पत्थर $stone.", "Broke a stone. Total stone $stone.")) }
                else { Sfx.play("wall_tak", 0.8f); say(L.tr("पत्थर तोड़ने के लिए कुदाल चाहिए.", "You need a pickaxe to break stone.")) }
            }
            BERRY -> { grid[ty][tx] = GRASS; berries += 2; Sfx.play("wood_place", 0.8f); say(L.tr("बेरी तोड़ीं. कुल बेरी $berries.", "Picked berries. Total berries $berries.")) }
            PLANK -> { grid[ty][tx] = GRASS; planks += 1; Sfx.play("stone_mine", 0.8f); say(L.tr("तख़्ता उठा लिया. कुल तख़्ते $planks.", "Picked up the plank. Total planks $planks.")) }
            WATER -> say(L.tr("पानी को तोड़ा नहीं जा सकता.", "Water cannot be mined."))
            else -> say(L.tr("सामने तोड़ने को कुछ नहीं है.", "There is nothing to mine in front."))
        }
        statusView?.text = statusLine()
    }

    private fun place() {
        if (!running) return
        val tx = px + fx
        val ty = py + fy
        if (planks < 1) { say(L.tr("तख़्ता नहीं है. पहले लकड़ी से बनाइए.", "You have no plank. Craft some from wood first.")); return }
        if (cell(tx, ty) != GRASS) { say(L.tr("यहाँ तख़्ता नहीं रख सकते.", "You cannot place a plank here.")); return }
        grid[ty][tx] = PLANK
        planks -= 1
        Sfx.play("wood_place", 1f)
        say(L.tr("तख़्ता रखा. बचे तख़्ते $planks.", "Placed a plank. Planks left $planks."))
        statusView?.text = statusLine()
    }

    private fun craftPlanks() {
        if (!running) return
        if (wood < 1) { say(L.tr("लकड़ी नहीं है.", "You have no wood.")); return }
        wood -= 1
        planks += 2
        Sfx.play("wood_place", 0.9f)
        say(L.tr("2 तख़्ते बने. कुल तख़्ते $planks.", "Crafted 2 planks. Total planks $planks."))
        statusView?.text = statusLine()
    }

    private fun craftPickaxe() {
        if (!running) return
        if (pickaxe) { say(L.tr("कुदाल पहले से है.", "You already have a pickaxe.")); return }
        if (planks < 2 || wood < 2) { say(L.tr("कुदाल के लिए 2 तख़्ते और 2 लकड़ी चाहिए.", "A pickaxe needs 2 planks and 2 wood.")); return }
        planks -= 2
        wood -= 2
        pickaxe = true
        Sfx.play("brass_bell", 0.7f)
        say(L.tr("कुदाल बन गई! अब पत्थर तोड़ सकते हैं.", "Pickaxe crafted! You can break stone now."))
        statusView?.text = statusLine()
    }

    private fun eat() {
        if (!running) return
        if (berries < 1) { say(L.tr("बेरी नहीं है.", "You have no berries.")); return }
        berries -= 1
        hunger = minOf(100, hunger + 20)
        Sfx.play("wood_place", 0.6f)
        say(L.tr("बेरी खाई. भूख $hunger.", "Ate a berry. Hunger $hunger."))
        statusView?.text = statusLine()
    }

    private fun tick() {
        if (destroyed || !running) return
        timeLeft -= 1
        if (timeLeft % 15 == 0) {
            hunger -= 5
            if (hunger == 30) say(L.tr("भूख कम है, बेरी खाइए.", "Hunger is low, eat a berry."), false)
            if (hunger == 10) { Sfx.play("train_penalty", 0.8f); say(L.tr("चेतावनी! भूख बहुत कम है.", "Warning! Hunger is very low."), true) }
        }
        statusView?.text = statusLine()
        if (hunger <= 0) { finish(false); return }
        if (timeLeft <= 0) { finish(true); return }
        handler.postDelayed({ tick() }, 1000)
    }

    private fun finish(won: Boolean) {
        running = false
        handler.removeCallbacksAndMessages(null)
        Sfx.play(if (won) "win" else "train_penalty", 0.9f)
        val msg = if (won) L.tr("बधाई हो! आप चार मिनट टिके और जीत गए.", "Congratulations! You survived four minutes and won.") else L.tr("भूख से खेल ख़त्म. फिर कोशिश कीजिए!", "Game over from hunger. Try again!")
        say(msg, true)
        root.removeAllViews()
        val h = text(L.tr("खेल ख़त्म", "Game over"), 24f, true)
        h.postDelayed({ h.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        text(msg)
        btn(L.tr("नई दुनिया", "New world")) { startWorld() }
        btn(L.tr("वापस", "Back"), "back") { screenMenu() }
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
