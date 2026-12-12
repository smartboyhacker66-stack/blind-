package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.random.Random

/**
 * "रत्न मेल" (Ratna Mel): 6x6 रत्नों का मैच-3 खेल, मौलिक डिज़ाइन. हर रत्न का अपना नाम, अक्षर और सुर है.
 * एक रत्न चुनिए, फिर उसके पास वाला रत्न चुनिए, दोनों अदल-बदल हो जाएँगे. तीन या ज़्यादा एक जैसे जुड़ें तो फूटते हैं.
 */
class MatchActivity : AppCompatActivity() {
    private val N = 6
    private val names get() = listOf(L.tr("लाल", "Red"), L.tr("नीला", "Blue"), L.tr("हरा", "Green"), L.tr("पीला", "Yellow"), L.tr("बैंगनी", "Purple"))
    private val letters = listOf("L", "N", "H", "P", "B")
    private val pitch = listOf(0.8f, 0.9f, 1.0f, 1.2f, 1.45f)
    private val colors = listOf(0xFFD32F2F.toInt(), 0xFF1976D2.toInt(), 0xFF388E3C.toInt(), 0xFFFBC02D.toInt(), 0xFF7B1FA2.toInt())
    private var g = Array(N) { IntArray(N) }
    private val btn = Array(N) { arrayOfNulls<Button>(N) }
    private var sel: Pair<Int, Int>? = null
    private var score = 0
    private var moves = 20
    private val target = 600
    private var over = false
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this); TtsRouter.init(this)
        val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 12); root.setPadding(pad, pad, pad, pad)
        Ui.text(this, root, L.tr("रत्न मेल", "Ratna Mel"), 24f, true)
        status = Ui.text(this, root, "", 17f)
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val grid = GridLayout(this); grid.rowCount = N; grid.columnCount = N
        for (r in 0 until N) for (c in 0 until N) {
            val b = Button(this); b.minWidth = 0; b.minimumWidth = 0; b.minHeight = Ui.dp(this, 52); b.setPadding(0, 0, 0, 0)
            b.setOnClickListener { tap(r, c) }
            val lp = GridLayout.LayoutParams(GridLayout.spec(r, 1f), GridLayout.spec(c, 1f)); lp.width = 0; lp.setMargins(2, 2, 2, 2)
            grid.addView(b, lp); btn[r][c] = b
        }
        root.addView(grid)
        Ui.button(this, root, L.tr("इशारा: एक अच्छी चाल बताओ", "Hint: suggest a good move")) { hint() }
        Ui.button(this, root, L.tr("बोर्ड पढ़कर सुनाओ", "Read the board")) { readBoard() }
        Ui.button(this, root, L.tr("नया खेल", "New game")) { newGame() }
        Ui.button(this, root, L.tr("वापस", "Back")) { finish() }
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        newGame()
    }

    private fun newGame() {
        do { for (r in 0 until N) for (c in 0 until N) g[r][c] = Random.nextInt(5) } while (findMatches().isNotEmpty() || !hasMove())
        score = 0; moves = 20; sel = null; over = false
        refresh()
        say(L.tr("नया खेल. 20 चालों में $target अंक बनाइए. छह पंक्तियाँ और छह स्तंभ हैं. रत्न: लाल, नीला, हरा, पीला, बैंगनी. किसी रत्न पर टैप करके चुनिए, फिर पास वाले रत्न पर टैप कीजिए.", "New game. Score $target points in 20 moves. The board has six rows and six columns. Gems: red, blue, green, yellow, purple. Tap a gem to select it, then tap a neighbouring gem."))
    }

    private fun say(s: String) { TtsRouter.speak("game", s, true) }

    private fun refresh() {
        for (r in 0 until N) for (c in 0 until N) {
            val b = btn[r][c]!!; val k = g[r][c]
            b.text = letters[k]; b.setBackgroundColor(if (sel == Pair(r, c)) 0xFF000000.toInt() else colors[k]); b.setTextColor(if (k == 3) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            b.contentDescription = L.tr("पंक्ति ${r + 1}, स्तंभ ${c + 1}, ${names[k]}", "Row ${r + 1}, column ${c + 1}, ${names[k]}") + if (sel == Pair(r, c)) L.tr(", चुना हुआ", ", selected") else ""
        }
        status.text = L.tr("अंक $score में से लक्ष्य $target, बची चालें $moves", "Score $score of target $target, moves left $moves")
    }

    private fun tap(r: Int, c: Int) {
        if (over) { say(L.tr("खेल ख़त्म हो चुका है. नया खेल दबाइए.", "The game is over. Press New game.")); return }
        val s = sel
        if (s == null) { sel = Pair(r, c); Synth.play("gem", 0f, 0.6f, pitch[g[r][c]]); refresh(); say(L.tr("${names[g[r][c]]} चुना", "${names[g[r][c]]} selected")); return }
        if (s == Pair(r, c)) { sel = null; refresh(); say(L.tr("चुनाव हटा", "Selection cleared")); return }
        if (Math.abs(s.first - r) + Math.abs(s.second - c) != 1) { sel = Pair(r, c); Synth.play("gem", 0f, 0.6f, pitch[g[r][c]]); refresh(); say(L.tr("पास का रत्न चुनिए. नया चुनाव: ${names[g[r][c]]}", "Pick a neighbour. New selection: ${names[g[r][c]]}")); return }
        swap(s.first, s.second, r, c)
        if (findMatches().isEmpty()) {
            swap(s.first, s.second, r, c); sel = null; Synth.play("thud", 0f, 0.8f); refresh(); say(L.tr("इस अदल-बदल से कोई मेल नहीं बनता. चाल नहीं गई.", "That swap makes no match. Move not used.")); return
        }
        sel = null; moves--
        var combo = 0; var gained = 0
        while (true) {
            val m = findMatches(); if (m.isEmpty()) break
            combo++
            val kinds = m.map { g[it.first][it.second] }.toSet()
            gained += m.size * 10 * combo
            kinds.forEachIndexed { i, k -> Synth.play("gem", 0f, 0.8f, pitch[k] * (1f + 0.1f * combo)) }
            for (p in m) g[p.first][p.second] = -1
            drop()
        }
        score += gained
        if (!hasMove()) { reshuffle() }
        refresh()
        val tail = when {
            score >= target -> { over = true; Synth.play("ding", 0f, 1f); L.tr(" बधाई! लक्ष्य पूरा हुआ. अंतिम अंक $score.", " Congratulations! Target reached. Final score $score.") }
            moves <= 0 -> { over = true; Synth.play("crash", 0f, 0.6f); L.tr(" चालें ख़त्म. अंतिम अंक $score.", " Out of moves. Final score $score.") }
            else -> L.tr(" कुल $score अंक, बची चालें $moves.", " Total $score points, $moves moves left.")
        }
        say(L.tr("$gained अंक मिले" + (if (combo > 1) ", $combo बार लगातार फूटे." else "."), "You scored $gained" + (if (combo > 1) ", $combo chain reactions." else ".")) + tail)
    }

    private fun swap(r1: Int, c1: Int, r2: Int, c2: Int) { val t = g[r1][c1]; g[r1][c1] = g[r2][c2]; g[r2][c2] = t }

    private fun findMatches(): Set<Pair<Int, Int>> {
        val out = HashSet<Pair<Int, Int>>()
        for (r in 0 until N) { var c = 0; while (c < N) { var e = c; while (e + 1 < N && g[r][e + 1] == g[r][c] && g[r][c] >= 0) e++; if (e - c >= 2) for (x in c..e) out.add(Pair(r, x)); c = e + 1 } }
        for (c in 0 until N) { var r = 0; while (r < N) { var e = r; while (e + 1 < N && g[e + 1][c] == g[r][c] && g[r][c] >= 0) e++; if (e - r >= 2) for (x in r..e) out.add(Pair(x, c)); r = e + 1 } }
        return out
    }

    private fun drop() {
        for (c in 0 until N) {
            val col = (N - 1 downTo 0).map { g[it][c] }.filter { it >= 0 }.toMutableList()
            while (col.size < N) col.add(Random.nextInt(5))
            for (i in 0 until N) g[N - 1 - i][c] = col[i]
        }
    }

    private fun goodMove(): Array<Int>? {
        for (r in 0 until N) for (c in 0 until N) {
            if (c + 1 < N) { swap(r, c, r, c + 1); val ok = findMatches().isNotEmpty(); swap(r, c, r, c + 1); if (ok) return arrayOf(r, c, r, c + 1) }
            if (r + 1 < N) { swap(r, c, r + 1, c); val ok = findMatches().isNotEmpty(); swap(r, c, r + 1, c); if (ok) return arrayOf(r, c, r + 1, c) }
        }
        return null
    }
    private fun hasMove() = goodMove() != null

    private fun reshuffle() {
        do { for (r in 0 until N) for (c in 0 until N) g[r][c] = Random.nextInt(5) } while (findMatches().isNotEmpty() || !hasMove())
    }

    private fun hint() {
        val m = goodMove() ?: return
        say(L.tr("पंक्ति ${m[0] + 1} स्तंभ ${m[1] + 1} का ${names[g[m[0]][m[1]]]} और पंक्ति ${m[2] + 1} स्तंभ ${m[3] + 1} का ${names[g[m[2]][m[3]]]} अदल-बदल कीजिए.", "Swap the ${names[g[m[0]][m[1]]]} at row ${m[0] + 1} column ${m[1] + 1} with the ${names[g[m[2]][m[3]]]} at row ${m[2] + 1} column ${m[3] + 1}."))
    }

    private fun readBoard() {
        val sb = StringBuilder()
        for (r in 0 until N) { sb.append(L.tr("पंक्ति ${r + 1}: ", "Row ${r + 1}: ")); sb.append((0 until N).joinToString(", ") { names[g[r][it]] }); sb.append(". ") }
        say(sb.toString())
    }
}
