package com.blindindiantech.blindcarrom

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject

/** खाता बनते समय सिर्फ़ एक बार मोटा (शहर-स्तर) लोकेशन लेकर सर्वर को भेजना, फिर बताना कि अनुमति सुरक्षित रूप से बंद की जा सकती है. */
object Origin {
    private const val PREF = "blindcarrom"
    private const val ASKED = "origin_asked_once"

    fun alreadyAsked(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(ASKED, false)
    fun markAsked(c: Context) { c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(ASKED, true).apply() }
    fun hasPermission(c: Context) = c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** अनुमति मिलने के बाद: लोकेशन लेकर भेजें, फिर "अनुमति बंद कर सकते हैं" वाला संदेश दिखाएँ, फिर next. */
    fun afterGranted(a: Activity, next: () -> Unit) {
        fetch(a) { loc ->
            if (loc != null) {
                Net.bg({ Net.call("POST", "/api/origin", JSONObject().put("lat", loc.latitude).put("lon", loc.longitude), 30000) }, { _ -> inform(a, next) })
            } else inform(a, next)
        }
    }

    fun inform(a: Activity, next: () -> Unit) {
        val msg = L.tr("आपकी जगह सिर्फ़ एक बार, मोटे तौर पर (शहर के स्तर पर) दर्ज हुई है और अब दोबारा नहीं ली जाएगी. आप फ़ोन की सेटिंग्स में ऐप के लिए लोकेशन की अनुमति सुरक्षित रूप से बंद कर सकते हैं. खेल उसके बिना पूरा चलता है.",
            "Your location was recorded once, only roughly (city level), and will never be taken again. You can safely turn off the Location permission for this app in your phone settings. The game works fully without it.")
        TtsRouter.speak("game", msg, true)
        AlertDialog.Builder(a).setTitle(L.tr("लोकेशन की अनुमति बंद कर सकते हैं", "You can turn off Location permission")).setMessage(msg)
            .setPositiveButton(L.tr("सेटिंग्स खोलें", "Open settings")) { _, _ ->
                try { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.packageName))) } catch (e: Exception) { }
                next()
            }
            .setNegativeButton(L.tr("ठीक है", "OK")) { _, _ -> next() }
            .setOnCancelListener { next() }
            .show()
    }

    private fun fetch(a: Activity, cb: (Location?) -> Unit) {
        try {
            val lm = a.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            var best: Location? = null
            for (p in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)) {
                try { val l = lm.getLastKnownLocation(p); if (l != null && (best == null || l.time > best!!.time)) best = l } catch (e: SecurityException) { } catch (e: Exception) { }
            }
            if (best != null) { cb(best); return }
            var done = false
            val h = Handler(Looper.getMainLooper())
            val listener = object : LocationListener {
                override fun onLocationChanged(l: Location) { if (!done) { done = true; lm.removeUpdates(this); cb(l) } }
                @Deprecated("old") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) { }
                override fun onProviderEnabled(p: String) { }
                override fun onProviderDisabled(p: String) { }
            }
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
            h.postDelayed({ if (!done) { done = true; try { lm.removeUpdates(listener) } catch (e: Exception) { }; cb(null) } }, 8000)
        } catch (e: Exception) { cb(null) }
    }
}
