package com.blindindiantech.blindcarrom

import android.app.Activity
import android.app.AlertDialog

/**
 * अपडेट के बाद, सिर्फ़ इसी version में क्या बदला है, यह एक बार अपने आप दिखता है.
 * नया version आए तो नीचे उसी version की बातें जोड़ें.
 */
object WhatsNew {
    private const val PREFS = "whats_new"
    private const val KEY_SEEN = "seen_code"
    // पहले से इंस्टॉल ऐप (यह सुविधा आने से पहले वाला version) इसे "देखा हुआ" मानता है
    private const val BASE_CODE = 243

    private val notes: Map<Int, List<Pair<String, String>>> = mapOf(
        244 to listOf(
            "एक्सीडेंट पैच अब सिर्फ़ सामने वाले की बाइक तोड़ता है. VIP बाइक पर उल्टा असर हटा दिया गया है." to
                "The accident patch now breaks only the target's bike. The reverse effect on VIP bikes is removed.",
            "बस में यात्री तभी चढ़ेंगे जब बस स्टॉप पर पूरी तरह रुकेगी. स्टॉप छूट भी सकता है." to
                "Passengers board only when the bus fully stops at the stop. You can miss a stop.",
            "पुलिस चेकपोस्ट से पहले चेतावनी आएगी. वहाँ रुककर ही आगे बढ़ें." to
                "You get a warning before the police checkpoint. Stop there before moving on.",
            "बस का हॉर्न, इंजन चालू होने और दरवाज़े की आवाज़ तेज़ की गई है." to
                "The bus horn, engine start and door sounds are louder.",
            "अपडेट की सूचना अब सही तरीके से दिखेगी." to
                "The update notice now shows correctly."
        )
    )

    /** ऐप खुलने पर: अगर इस version की बातें अभी तक नहीं दिखाई गईं, तो दिखाएँ. */
    fun maybeShow(act: Activity) {
        val prefs = act.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
        val now = UpdateCheck.currentCode(act)
        val seen = prefs.getInt(KEY_SEEN, BASE_CODE)
        if (seen >= now) return
        prefs.edit().putInt(KEY_SEEN, now).apply()
        val list = notes[now] ?: return
        if (act.isFinishing) return
        val body = list.joinToString("\n\n") { L.tr(it.first, it.second) }
        AlertDialog.Builder(act)
            .setTitle(L.tr("नया क्या है (" + BuildConfig.VERSION_NAME + ")", "What's new (" + BuildConfig.VERSION_NAME + ")"))
            .setMessage(body)
            .setPositiveButton(L.tr("ठीक है", "OK"), null)
            .show()
    }
}