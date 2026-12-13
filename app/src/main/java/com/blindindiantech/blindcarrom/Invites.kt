package com.blindindiantech.blindcarrom

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.EditText
import org.json.JSONObject

/** कमरे का न्योता: जब कोई दूसरा खिलाड़ी आपको कमरे में बुलाए तो बड़ा पॉप-अप, वाइब्रेशन और आवाज़. */
object Invites {
    private val main = Handler(Looper.getMainLooper())
    private val shown = HashSet<String>()
    private var running = false
    private var owner: Activity? = null
    private var dialog: AlertDialog? = null

    fun start(act: Activity) {
        owner = act
        if (running) return
        running = true
        poll()
    }

    fun stop() {
        running = false
        owner = null
        dialog?.dismiss()
        dialog = null
    }

    private fun poll() {
        if (!running) return
        if (Net.token != null) {
            Net.bg({ Net.call("GET", "/api/world/invites", null, 8000) }, { r ->
                if (running && r.ok && r.json != null) {
                    val arr = r.json!!.optJSONArray("invites")
                    if (arr != null && arr.length() > 0 && dialog == null) {
                        val iv = arr.getJSONObject(0)
                        val id = iv.optString("id")
                        if (!shown.contains(id)) { shown.add(id); show(iv) }
                    }
                }
                if (running) main.postDelayed({ poll() }, 3000L)
            })
        } else {
            main.postDelayed({ poll() }, 3000L)
        }
    }

    private fun show(iv: JSONObject) {
        val act = owner ?: return
        val from = iv.optString("from")
        val id = iv.optString("id")
        val code = iv.optString("code")
        vibrate(act)
        TtsRouter.speak("announce", L.tr("$from ने आपको कमरे में बुलाया है. स्वीकार करें या मना करें.", "$from has invited you to a room. Accept or decline."), true)
        dialog = AlertDialog.Builder(act)
            .setTitle(L.tr("कमरे का न्योता", "Room invitation"))
            .setMessage(L.tr("$from ने आपको \"The World of Glory\" के कमरे में बुलाया है. मैच अभी शुरू होगा.", "$from invited you to a room in The World of Glory. The match will start now."))
            .setCancelable(false)
            .setPositiveButton(L.tr("स्वीकार करें", "Accept")) { _, _ -> accept(act, id, code) }
            .setNegativeButton(L.tr("मना करें", "Decline")) { _, _ ->
                Net.bg({ Net.call("POST", "/api/world/invite/decline", JSONObject().put("id", id)) }, { })
            }
            .setOnDismissListener { dialog = null }
            .show()
    }

    private fun accept(act: Activity, id: String, code: String) {
        Net.bg({ Net.call("POST", "/api/world/invite/accept", JSONObject().put("id", id)) }, { r ->
            if (r.ok) {
                val i = Intent(act, WorldOfGloryActivity::class.java)
                i.putExtra("room_code", code)
                act.startActivity(i)
            } else {
                TtsRouter.speak("announce", L.tr("कमरा अब उपलब्ध नहीं है.", "The room is no longer available."), true)
            }
        })
    }

    private fun vibrate(ctx: Context) {
        val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        val pattern = longArrayOf(0, 500, 250, 500, 250, 700)
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        else @Suppress("DEPRECATION") v.vibrate(pattern, -1)
    }

    /** होस्ट: किसी का username डालकर बुलाना. */
    fun inviteDialog(act: Activity) {
        val input = EditText(act)
        input.hint = L.tr("दूसरे खिलाड़ी का username", "The other player's username")
        input.contentDescription = L.tr("दूसरे खिलाड़ी का username", "The other player's username")
        AlertDialog.Builder(act)
            .setTitle(L.tr("कमरे में बुलाओ", "Invite to this room"))
            .setView(input)
            .setPositiveButton(L.tr("भेजो", "Send")) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                Net.bg({ Net.call("POST", "/api/world/invite", JSONObject().put("username", name)) }, { r ->
                    val msg = if (r.ok) L.tr("न्योता भेजा गया.", "Invitation sent.") else inviteError(r.error)
                    TtsRouter.speak("announce", msg, true)
                })
            }
            .setNegativeButton(L.tr("रद्द", "Cancel"), null)
            .show()
    }

    private fun inviteError(e: String?): String = when (e) {
        "user_not_found" -> L.tr("ऐसा username नहीं मिला.", "No such username.")
        "not_in_app" -> L.tr("वह खिलाड़ी अभी ऐप में नहीं है.", "That player is not in the app right now.")
        "already_in_room" -> L.tr("वह खिलाड़ी पहले से किसी कमरे में है.", "That player is already in a room.")
        "invite_pending" -> L.tr("उस खिलाड़ी को पहले से न्योता गया है.", "That player already has a pending invite.")
        "room_full" -> L.tr("कमरा भरा है.", "The room is full.")
        "already_started" -> L.tr("खेल शुरू हो चुका है.", "The game has already started.")
        "self" -> L.tr("अपने आप को नहीं बुला सकते.", "You cannot invite yourself.")
        else -> L.tr("न्योता नहीं भेजा जा सका.", "Could not send the invitation.")
    }
}
