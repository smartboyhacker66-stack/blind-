package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

/** टूर्नामेंट रूम: creator मैच सेट करता है, खिलाड़ी अपना slot लेते हैं, दर्शक देखते हैं. */
class TournamentActivity : AppCompatActivity() {
    private var tid = ""
    private var last: JSONObject? = null
    private lateinit var out: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Net.init(this)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(48, 48, 48, 48)

        root.addView(title(L.tr("टूर्नामेंट रूम", "Tournament room")))

        root.addView(title(L.tr("1. मैच सेट करें (creator)", "1. Set matches (creator)")))
        val matches = edit(L.tr("हर लाइन में एक मैच: नाम1, नाम2 (या 3 नाम)", "One match per line: name1, name2 (or 3 names)"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, 2000)
        root.addView(matches)
        val createBtn = button(L.tr("सेव करें", "Save"))
        root.addView(createBtn)

        root.addView(title(L.tr("2. टूर्नामेंट ID", "2. Tournament ID")))
        val idField = edit(L.tr("टूर्नामेंट ID", "Tournament ID"), InputType.TYPE_CLASS_TEXT, 20)
        root.addView(idField)
        val viewBtn = button(L.tr("देखें", "View"))
        root.addView(viewBtn)

        root.addView(title(L.tr("3. अपना slot लें (खिलाड़ी)", "3. Claim your slot (player)")))
        val nameField = edit(L.tr("आपका username", "Your username"), InputType.TYPE_CLASS_TEXT, 16)
        root.addView(nameField)
        val claimBtn = button(L.tr("slot लें", "Claim slot"))
        root.addView(claimBtn)

        root.addView(title(L.tr("4. मैच शुरू करें (creator)", "4. Start a match (creator)")))
        val matchNo = edit(L.tr("मैच नंबर", "Match number"), InputType.TYPE_CLASS_NUMBER, 3)
        root.addView(matchNo)
        val startBtn = button(L.tr("मैच शुरू करें", "Start match"))
        root.addView(startBtn)

        root.addView(title(L.tr("5. अगला राउंड / फ़ाइनल (creator)", "5. Next round / final (creator)")))
        val nextBtn = button(L.tr("अगला राउंड बनाएँ", "Make next round"))
        root.addView(nextBtn)
        val finishBtn = button(L.tr("टूर्नामेंट खत्म करें", "Finish tournament"))
        root.addView(finishBtn)

        out = TextView(this)
        out.textSize = 16f
        out.isFocusable = true
        root.addView(out)

        createBtn.setOnClickListener {
            val lines = matches.text.toString().split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) { toast(L.tr("कम से कम एक मैच लिखें.", "Write at least one match.")); return@setOnClickListener }
            val arr = JSONArray()
            for (l in lines) {
                val names = JSONArray()
                l.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { names.put(it) }
                arr.put(names)
            }
            call("/api/tournament/create", JSONObject().put("matches", arr)) { ok, code, err ->
                if (ok) {
                    tid = last?.optString("id", "") ?: ""
                    idField.setText(tid)
                    toast(L.tr("सेव हो गया. ID: $tid", "Saved. ID: $tid"))
                } else toast(msg(code, err))
            }
        }

        viewBtn.setOnClickListener {
            val id = idField.text.toString().trim()
            if (id.isEmpty()) { toast(L.tr("ID डालें.", "Enter the ID.")); return@setOnClickListener }
            call("/api/tournament/view", JSONObject().put("id", id)) { ok, code, err ->
                if (ok) show(last) else toast(msg(code, err))
            }
        }

        claimBtn.setOnClickListener {
            val id = idField.text.toString().trim()
            val n = nameField.text.toString().trim()
            if (id.isEmpty() || n.isEmpty()) { toast(L.tr("ID और username डालें.", "Enter ID and username.")); return@setOnClickListener }
            call("/api/tournament/claim", JSONObject().put("id", id).put("name", n)) { ok, code, err ->
                if (ok) toast(L.tr("आपका slot मिल गया.", "Your slot is claimed."))
                else toast(msg(code, err))
            }
        }

        startBtn.setOnClickListener {
            val id = idField.text.toString().trim()
            val m = matchNo.text.toString().trim().toIntOrNull()
            if (id.isEmpty() || m == null) { toast(L.tr("ID और मैच नंबर डालें.", "Enter ID and match number.")); return@setOnClickListener }
            call("/api/tournament/start", JSONObject().put("id", id).put("match", m)) { ok, code, err ->
                if (ok) out.text = L.tr("मैच शुरू. रूम कोड: ", "Match started. Room code: ") + (last?.optString("code", "") ?: "")
                else toast(msg(code, err))
            }
        }

        nextBtn.setOnClickListener {
            val id = idField.text.toString().trim()
            if (id.isEmpty()) { toast(L.tr("ID डालें.", "Enter the ID.")); return@setOnClickListener }
            call("/api/tournament/next", JSONObject().put("id", id)) { ok, code, err ->
                if (ok) toast(L.tr("अगला राउंड बन गया.", "Next round created."))
                else toast(msg(code, err))
            }
        }

        finishBtn.setOnClickListener {
            val id = idField.text.toString().trim()
            if (id.isEmpty()) { toast(L.tr("ID डालें.", "Enter the ID.")); return@setOnClickListener }
            call("/api/tournament/finish", JSONObject().put("id", id)) { ok, code, err ->
                if (ok) toast(L.tr("टूर्नामेंट खत्म.", "Tournament finished."))
                else toast(msg(code, err))
            }
        }

        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
    }

    private fun show(j: JSONObject?) {
        if (j == null) return
        val sb = StringBuilder()
        sb.append(L.tr("स्थिति: ", "Status: ")).append(j.optString("status")).append(" | ")
        sb.append(L.tr("राउंड: ", "Round: ")).append(j.optInt("round")).append(" | ")
        sb.append(L.tr("आपकी भूमिका: ", "Your role: ")).append(j.optString("role")).append("\n")
        val ms = j.optJSONArray("matches") ?: JSONArray()
        for (i in 0 until ms.length()) {
            val m = ms.getJSONObject(i)
            sb.append(L.tr("मैच ", "Match ")).append(m.optInt("no")).append(": ")
            sb.append(m.optJSONArray("players")?.let { a -> (0 until a.length()).joinToString(" vs ") { a.optString(it) } } ?: "")
            sb.append(" [").append(m.optString("status")).append("]")
            val r = m.optJSONArray("results")
            if (r != null && r.length() > 0) sb.append(L.tr(" नतीजा: ", " Result: ")).append((0 until r.length()).joinToString(", ") { r.optString(it) })
            sb.append("\n")
        }
        val c = j.optString("champion", "")
        if (c.isNotEmpty() && c != "null") sb.append(L.tr("विजेता: ", "Champion: ")).append(c)
        out.text = sb.toString()
    }

    private fun call(path: String, body: JSONObject, onDone: (Boolean, Int, String) -> Unit) {
        Net.bg({ Net.call("POST", path, body) }, { r -> last = r.json; onDone(r.ok, r.code, r.error) })
    }

    private fun msg(code: Int, err: String): String = when (err) {
        "not_creator" -> L.tr("सिर्फ़ creator यह कर सकता है.", "Only the creator can do this.")
        "slot_taken" -> L.tr("यह slot पहले से लिया जा चुका है.", "This slot is already taken.")
        "no_slot_for_name" -> L.tr("इस नाम का कोई slot नहीं है.", "No slot for this name.")
        "match_not_ready" -> L.tr("मैच के सारे खिलाड़ी अभी नहीं आए.", "Not all players have joined this match.")
        "round_not_done" -> L.tr("पहले सारे मैच खत्म होने दें.", "Finish all matches first.")
        "creator_has_open_tournament" -> L.tr("आपका एक टूर्नामेंट पहले से खुला है.", "You already have an open tournament.")
        "not_found" -> L.tr("टूर्नामेंट नहीं मिला.", "Tournament not found.")
        else -> if (code == 429) L.tr("बहुत बार कोशिश हो गई. थोड़ी देर बाद करें.", "Too many tries. Please wait.")
            else L.tr("कुछ गड़बड़ हुई: ", "Something went wrong: ") + err
    }

    private fun title(s: String): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = 18f
        t.isFocusable = true
        return t
    }

    private fun edit(hint: String, type: Int, max: Int): EditText {
        val e = EditText(this)
        e.hint = hint
        e.inputType = type
        e.filters = arrayOf(android.text.InputFilter.LengthFilter(max))
        return e
    }

    private fun button(s: String): Button {
        val b = Button(this)
        b.text = s
        return b
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}