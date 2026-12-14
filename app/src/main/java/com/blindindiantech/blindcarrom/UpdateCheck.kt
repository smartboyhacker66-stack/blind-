package com.blindindiantech.blindcarrom

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

// अपडेट जाँच: सर्वर से नया version और online खेलने के लिए न्यूनतम version पूछता है.
object UpdateCheck {
    private val main = Handler(Looper.getMainLooper())
    private const val RELEASES_URL = "https://github.com/smartboyhacker66-stack/blind-/releases/latest"
    private var askedThisRun = false

    class Info(val latest: Int, val minOnline: Int, val url: String)

    fun currentCode(act: Activity): Int = try {
        act.packageManager.getPackageInfo(act.packageName, 0).versionCode
    } catch (e: Exception) {
        0
    }

    private fun fetch(): Info? {
        val j: JSONObject = Net.call("GET", "/api/ping", null, 15000).json ?: return null
        val url = j.optString("apkUrl", "").ifBlank { RELEASES_URL }
        return Info(j.optInt("latestCode", 0), j.optInt("minOnlineCode", 0), url)
    }

    // ऐप खुलते ही चुपचाप जाँचें; नया version हो तो एक बार बताएँ
    fun startupCheck(act: Activity) {
        if (askedThisRun) return
        Thread {
            val info = fetch() ?: return@Thread
            if (info.latest > currentCode(act)) {
                main.post {
                    if (!askedThisRun && !act.isFinishing) {
                        askedThisRun = true
                        showUpdate(act, info)
                    }
                }
            }
        }.start()
    }

    // सेटिंग्स का बटन: आवाज़ के साथ जाँच
    fun manualCheck(act: Activity) {
        Sfx.play("ui_start")
        Sfx.play("net_connected")
        TtsRouter.speak("announce", L.tr("अपडेट जाँचा जा रहा है", "Checking for updates"))
        Thread {
            val info = fetch()
            main.post {
                if (info == null) {
                    Sfx.play("ui_back")
                    say(act, L.tr("सर्वर से संपर्क नहीं हो पाया", "Could not reach the server"))
                } else if (info.latest > currentCode(act)) {
                    showUpdate(act, info)
                } else {
                    Sfx.play("win")
                    say(act, L.tr("आप नवीनतम version पर हैं", "You are up to date"))
                }
            }
        }.start()
    }

    // नया version: पहले दरवाज़ा बंद होने की आवाज़, फिर बड़े इंजन के घूमने की आवाज़
    private fun showUpdate(act: Activity, info: Info) {
        Sfx.play("train_door_close")
        val id = Sfx.playLoop("eng_heavy_loop", 0.6f)
        main.postDelayed({ Sfx.stop(id) }, 2500)
        val title = L.tr("नया अपडेट उपलब्ध है", "Update available")
        val body = L.tr(
            "नया version उपलब्ध है. डाउनलोड करने के लिए नीचे बटन दबाएँ.",
            "A new version is available. Press the button below to download it."
        )
        TtsRouter.speak("announce", "$title. $body")
        AlertDialog.Builder(act)
            .setTitle(title)
            .setMessage(body)
            .setPositiveButton(L.tr("डाउनलोड करें", "Download")) { _, _ ->
                act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.url)))
            }
            .setNegativeButton(L.tr("बाद में", "Later"), null)
            .show()
    }

    private fun say(act: Activity, text: String) {
        TtsRouter.speak("announce", text)
        AlertDialog.Builder(act)
            .setMessage(text)
            .setPositiveButton(L.tr("ठीक है", "OK"), null)
            .show()
    }
}