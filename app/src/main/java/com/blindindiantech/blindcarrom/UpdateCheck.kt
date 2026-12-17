package com.blindindiantech.blindcarrom

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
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
        showVersions(act)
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

    // सभी versions की सूची: GitHub Releases से लेकर, बिना किसी link खोले.
    fun showVersions(act: Activity) {
        Thread {
            val list = try {
                val conn = java.net.URL("https://api.github.com/repos/smartboyhacker66-stack/blind-/releases?per_page=15").openConnection() as java.net.HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                val txt = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = org.json.JSONArray(txt)
                val installed = act.packageManager.getPackageInfo(act.packageName, 0).lastUpdateTime
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
                fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
                val out = ArrayList<Triple<String, String, String>>()
                for (i in 0 until arr.length()) {
                    val rel = arr.getJSONObject(i)
                    val assets = rel.getJSONArray("assets")
                    var apkUrl = ""
                    var apkName = ""
                    for (k in 0 until assets.length()) {
                        val a = assets.getJSONObject(k)
                        if (a.getString("name").endsWith(".apk")) {
                            apkUrl = a.getString("browser_download_url")
                            apkName = a.getString("name")
                        }
                    }
                    if (apkUrl.isEmpty()) continue
                    val published = rel.getString("published_at")
                    val pub = fmt.parse(published.substring(0, 19))?.time ?: 0L
                    val label = (if (pub > installed) "New version" else "This is not a new version") + " · " + rel.optString("name") + " · " + published.substring(0, 10)
                    out.add(Triple(label, apkUrl, apkName))
                }
                out
            } catch (e: Exception) {
                null
            }
            main.post {
                if (list == null) say(act, L.tr("Version सूची नहीं मिली. इंटरनेट जाँचें.", "Could not load the version list. Check your internet."))
                else showVersionDialog(act, list)
            }
        }.start()
    }

    private fun showVersionDialog(act: Activity, list: List<Triple<String, String, String>>) {
        if (list.isEmpty()) {
            say(act, L.tr("कोई APK वाला version नहीं मिला.", "No version with an APK was found."))
            return
        }
        AlertDialog.Builder(act)
            .setTitle(L.tr("सभी versions", "All versions"))
            .setItems(list.map { it.first }.toTypedArray()) { _, i -> downloadApk(act, list[i].second, list[i].third) }
            .setNegativeButton(L.tr("बंद करें", "Close"), null)
            .show()
    }

    /** APK डाउनलोड करता है. पूरा होते ही इंस्टॉल का प्रॉम्प्ट खुलता है. */
    private fun downloadApk(act: Activity, url: String, file: String) {
        val dm = act.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
        val req = android.app.DownloadManager.Request(Uri.parse(url))
            .setTitle(file)
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(act, android.os.Environment.DIRECTORY_DOWNLOADS, file)
        val id = dm.enqueue(req)
        say(act, L.tr("डाउनलोड शुरू हुआ. पूरा होते ही इंस्टॉल का प्रॉम्प्ट आएगा.", "Download started. The install prompt will appear when it finishes."))
        val rcv = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.getLongExtra(android.app.DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != id) return
                try { act.unregisterReceiver(this) } catch (e: Exception) { }
                val uri = dm.getUriForDownloadedFile(id) ?: return
                val install = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                c.startActivity(install)
            }
        }
        val filter = android.content.IntentFilter(android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (android.os.Build.VERSION.SDK_INT >= 33) act.registerReceiver(rcv, filter, Context.RECEIVER_EXPORTED)
        else act.registerReceiver(rcv, filter)
    }
    private fun say(act: Activity, text: String) {
        TtsRouter.speak("announce", text)
        AlertDialog.Builder(act)
            .setMessage(text)
            .setPositiveButton(L.tr("ठीक है", "OK"), null)
            .show()
    }
}