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

    class Info(val latest: Int, val minOnline: Int, val url: String, val version: String = "", val readyAt: String = "")

    fun currentCode(act: Activity): Int = try {
        act.packageManager.getPackageInfo(act.packageName, 0).versionCode
    } catch (e: Exception) {
        0
    }

    private fun fetch(): Info? {
        val j: JSONObject = Net.call("GET", "/api/ping", null, 15000).json ?: return null
        val url = j.optString("apkUrl", "").ifBlank { RELEASES_URL }
        return Info(j.optInt("latestCode", 0), j.optInt("minOnlineCode", 0), url, j.optString("updateVersion", ""), j.optString("updateReadyAt", ""))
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
        val extra = if (info.version.isNotBlank() || info.readyAt.isNotBlank()) "\n" + "Version: " + info.version + "\n" + "Update ready: " + info.readyAt + " (IST)" else ""
        TtsRouter.speak("announce", ("$title. $body" + extra).replace("\n", ". "))
        AlertDialog.Builder(act)
            .setTitle(title)
            .setMessage(body + extra)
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
                    val label = (if (pub > installed) "New version" else "This is not a new version") + " · " + rel.optString("tag_name") + " · " + published.substring(0, 10)
                    notesCache[apkUrl] = if (rel.isNull("body")) "" else rel.optString("body"); out.add(Triple(label, apkUrl, apkName))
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

    private val notesCache = HashMap<String, String>()

    private fun showVersionDialog(act: Activity, list: List<Triple<String, String, String>>) {
        if (list.isEmpty()) {
            say(act, "No version with an APK was found.")
            return
        }
        AlertDialog.Builder(act)
            .setTitle("All versions")
            .setItems(list.map { it.first }.toTypedArray()) { _, i -> showVersionDetail(act, list[i].first, list[i].second, list[i].third) }
            .setNegativeButton("Close", null)
            .show()
    }

    /** एक version की जानकारी, Download बटन, और उसी जगह progress; download पूरा होने पर Install बटन. */
    private fun showVersionDetail(act: Activity, label: String, url: String, file: String) {
        val notes = notesCache[url].orEmpty().trim()
        val pad = (16 * act.resources.displayMetrics.density).toInt()
        val box = android.widget.LinearLayout(act)
        box.orientation = android.widget.LinearLayout.VERTICAL
        box.setPadding(pad, pad, pad, pad)
        val info = android.widget.TextView(act)
        info.textSize = 16f
        info.text = label + "\nFile: " + file + (if (notes.isNotEmpty()) "\n\nWhat's new:\n" + notes.take(2000) else "")
        val progress = android.widget.TextView(act)
        progress.textSize = 16f
        progress.text = "Not downloaded yet"
        box.addView(info)
        box.addView(progress)
        val dlg = AlertDialog.Builder(act)
            .setTitle("Update")
            .setView(box)
            .setPositiveButton("Download", null)
            .setNegativeButton("Close", null)
            .create()
        dlg.show()
        val btn = dlg.getButton(AlertDialog.BUTTON_POSITIVE)
        btn.setOnClickListener {
            btn.isEnabled = false
            startDownload(act, url, file, progress, btn)
        }
    }

    private fun startDownload(act: Activity, url: String, file: String, progress: android.widget.TextView, btn: android.widget.Button) {
        val dm = act.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
        val req = android.app.DownloadManager.Request(Uri.parse(url))
            .setTitle(file)
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(act, android.os.Environment.DIRECTORY_DOWNLOADS, file)
        val id = dm.enqueue(req)
        val h = Handler(Looper.getMainLooper())
        val started = android.os.SystemClock.elapsedRealtime()
        val poll = object : Runnable {
            override fun run() {
                val c = dm.query(android.app.DownloadManager.Query().setFilterById(id))
                if (c == null || !c.moveToFirst()) {
                    c?.close()
                    if (android.os.SystemClock.elapsedRealtime() - started > 90000L) {
                        progress.text = "Download did not start. Check your internet and press Download again."
                        btn.isEnabled = true
                        return
                    }
                    h.postDelayed(this, 500)
                    return
                }
                val status = c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS))
                val got = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val reason = c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_REASON))
                c.close()
                when (status) {
                    android.app.DownloadManager.STATUS_SUCCESSFUL -> {
                        progress.text = "Download complete"
                        btn.text = "Install"
                        btn.isEnabled = true
                        btn.setOnClickListener { installFrom(act, dm.getUriForDownloadedFile(id)) }
                        return
                    }
                    android.app.DownloadManager.STATUS_FAILED -> {
                        progress.text = "Download failed (code $reason). Press Download to try again."
                        btn.isEnabled = true
                        return
                    }
                    android.app.DownloadManager.STATUS_PAUSED -> {
                        progress.text = "Download paused (code $reason). Waiting for internet..."
                    }
                    android.app.DownloadManager.STATUS_PENDING -> {
                        progress.text = "Starting download..."
                    }
                    else -> {
                        if (total > 0) {
                            val pct = (got * 100 / total).toInt()
                            progress.text = "Downloading: $pct%  (" + (got / 1048576) + " MB of " + (total / 1048576) + " MB)"
                        } else {
                            progress.text = "Downloading: " + (got / 1024) + " KB so far..."
                        }
                    }
                }
                if (got == 0L && android.os.SystemClock.elapsedRealtime() - started > 90000L) {
                    progress.text = "No data received (code $reason). Check your internet and press Download again."
                    btn.isEnabled = true
                    return
                }
                h.postDelayed(this, 500)
            }
        }
        h.post(poll)
    }

    private fun installFrom(act: Activity, uri: Uri?) {
        if (uri == null) return
        val install = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        act.startActivity(install)
    }
    private fun say(act: Activity, text: String) {
        TtsRouter.speak("announce", text)
        AlertDialog.Builder(act)
            .setMessage(text)
            .setPositiveButton(L.tr("ठीक है", "OK"), null)
            .show()
    }
}