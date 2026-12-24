package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

// Shows the player's own items: balance, gems, patches, punctures, golden time and owned items.
class InventoryActivity : AppCompatActivity() {
    private lateinit var pad: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 48, 48, 48) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(pad) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(Button(this).apply { text = L.tr("सामान वापस लाएँ", "Restore my items"); setOnClickListener { restoreItems() } })
        root.addView(Button(this).apply { text = L.tr("वापस", "Back"); setOnClickListener { finish() } })
        setContentView(root)
        showMessage(L.tr("लोड हो रहा है...", "Loading..."))
        load()
    }

    private fun restoreItems() {
        showMessage(L.tr("सामान जाँचा जा रहा है...", "Checking your items..."))
        Net.bg({ Net.call("POST", "/api/inventory/restore", JSONObject()) }, { r ->
            if (!isDestroyed) {
                if (r.code == -1) showMessage(L.tr("इंटरनेट नहीं है.", "No connection."))
                else if (!r.ok) showMessage(L.tr("सामान वापस नहीं आ पाया. फिर कोशिश करें.", "Could not restore. Try again."))
                else {
                    val n = r.json?.optJSONArray("restored")?.length() ?: 0
                    android.widget.Toast.makeText(this, if (n > 0) L.tr("$n चीज़ें वापस जुड़ गईं.", "$n items restored.") else L.tr("कोई चीज़ खोई नहीं मिली.", "No missing items found."), android.widget.Toast.LENGTH_LONG).show()
                    load()
                }
            }
        })
    }

    private fun showMessage(text: String) {
        pad.removeAllViews()
        line(L.tr("मेरा सामान", "My Inventory"), 26f)
        line(text, 18f)
    }

    private fun line(text: String, size: Float = 18f) {
        pad.addView(TextView(this).apply { this.text = text; textSize = size; gravity = Gravity.START; setPadding(0, 16, 0, 16) })
    }

    private fun label(id: String): String {
        if (id == "vip_super_bike") return "VIP Super Bike"
        if (id.startsWith("veh_")) return L.tr("गाड़ी: ", "Vehicle: ") + id.removePrefix("veh_").replace('_', ' ')
        return id.replace('_', ' ')
    }

    private fun load() {
        Net.bg({ Net.call("GET", "/api/me") }) { r ->
            if (r.code == -1) {
                showMessage(L.tr("इंटरनेट नहीं है.", "No connection."))
            } else if (!r.ok) {
                showMessage(L.tr("सामान नहीं मिला. फिर कोशिश करें.", "Could not load inventory. Try again."))
            } else {
                val j = r.json ?: JSONObject()
                pad.removeAllViews()
                line(L.tr("मेरा सामान", "My Inventory"), 26f)
                line(L.tr("गेम रुपये: ", "Game rupees: ") + j.optLong("balance", 0L))
                line("Gems: " + j.optInt("gems", 0))
                line(L.tr("दुर्घटना पैच: ", "Accident patches: ") + j.optInt("patches", 0))
                line(L.tr("पावर पैच: ", "Power patches: ") + j.optInt("powerPatches", 0))
                line(L.tr("पंक्चर: ", "Punctures: ") + j.optInt("punctures", 0))
                if (j.optBoolean("golden", false)) line(L.tr("गोल्डन टाइम चालू है.", "Golden time is active."))
                line(L.tr("खरीदी गई चीज़ें:", "Owned items:"), 22f)
                val owned = j.optJSONArray("owned")
                if (owned == null || owned.length() == 0) {
                    line(L.tr("अभी कुछ नहीं है.", "Nothing yet."))
                } else {
                    for (i in 0 until owned.length()) line("• " + label(owned.optString(i)))
                }
            }
        }
    }
}