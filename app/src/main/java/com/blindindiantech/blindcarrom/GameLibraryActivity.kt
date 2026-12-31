package com.blindindiantech.blindcarrom

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity

/**
 * खेल लाइब्रेरी: सारे गेम एक सूची में. गेम से वापस आने पर यहीं लौटते हैं,
 * और यहाँ से "वापस मेन मेनू" से मेन मेनू पर.
 */
class GameLibraryActivity : AppCompatActivity() {

    private class Entry(val hi: String, val en: String, val target: Class<*>)

    private val entries = listOf(
        Entry("ट्रेन सिम्युलेटर", "Train simulator", TrainActivity::class.java),
        Entry("लक्ज़री बस: मुंबई से दिल्ली", "Luxury bus: Mumbai to Delhi", BusActivity::class.java),
        Entry("एम्बुलेंस रेस्क्यू", "Ambulance rescue", AmbulanceRescueActivity::class.java),
        Entry("ऑटो रिक्शा", "Auto rickshaw", AutoRickshawActivity::class.java),
        Entry("बॉर्डर पर पीछा", "Border pursuit", BorderPursuitActivity::class.java),
        Entry("मॉन्स्टर ट्रक", "Monster truck", MonsterTruckActivity::class.java),
        Entry("रात का काफ़िला", "Night convoy", NightConvoyActivity::class.java),
        Entry("ऑफ-रोड सफ़ारी", "Off-road safari", OffRoadSafariActivity::class.java),
        Entry("ऑयल टैंकर", "Oil tanker", OilTankerActivity::class.java),
        Entry("पुशबैक टग", "Pushback tug", PushbackTugActivity::class.java),
        Entry("स्कूल बस", "School bus", SchoolBusActivity::class.java),
        Entry("स्नोप्लो", "Snowplow", SnowplowActivity::class.java),
        Entry("टो ट्रक", "Tow truck", TowTruckActivity::class.java),
        Entry("3D ऑडियो सिटी टैक्सी", "3D audio city taxi", TaxiActivity::class.java),
        Entry("हदल रोड", "Hadal road", RoadActivity::class.java),
        Entry("ऑफ़लाइन ड्राइविंग", "Offline driving", DriveActivity::class.java),
        Entry("गली दौड़", "Gali daud", RunnerActivity::class.java),
        Entry("रत्न मेल", "Ratna mel", MatchActivity::class.java),
        Entry("रन द होटल", "Run the hotel", HotelActivity::class.java),
        Entry("ऑनलाइन बाइक रेस", "Online bike race", RaceActivity::class.java),
        Entry("गो-कार्टिंग", "Go-karting", KartActivity::class.java),
        Entry("सुलभ शिल्प", "Accessible craft", CraftActivity::class.java),
        Entry("द वर्ल्ड ऑफ़ ग्लोरी", "The world of glory", WorldOfGloryActivity::class.java),
        Entry("हाथ से क्रिकेट (ऑफ़लाइन)", "Hand cricket (offline)", CricketActivity::class.java),
        Entry("फ़्लाइट", "Flight", FlightActivity::class.java)
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)
        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        Ui.text(this, root, L.tr("खेल लाइब्रेरी", "Game library"), 24f, true)
        for (e in entries) {
            Ui.button(this, root, L.tr(e.hi, e.en)) { startActivity(Intent(this, e.target)) }
        }
        Ui.button(this, root, L.tr("वापस मेन मेनू", "Back to main menu")) { finish() }
    }
}
