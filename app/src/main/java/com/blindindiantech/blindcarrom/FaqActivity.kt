package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat

/** सहायता: सवाल-जवाब (FAQ), इस संस्करण में नया क्या है, और अपना ट्रेन रूट बनाने का तरीका. स्क्रीन रीडर के लिए शीर्षक अलग से चिह्नित हैं. */
class FaqActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = (20 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)
        fun heading(s: String, size: Float): TextView {
            val tv = TextView(this)
            tv.text = s
            tv.textSize = size
            tv.setTypeface(null, android.graphics.Typeface.BOLD)
            tv.isFocusable = true
            tv.setPadding(0, 24, 0, 8)
            ViewCompat.setAccessibilityHeading(tv, true)
            root.addView(tv)
            return tv
        }
        fun body(s: String) {
            val tv = TextView(this)
            tv.text = s
            tv.textSize = 17f
            tv.isFocusable = true
            tv.setPadding(0, 4, 0, 4)
            root.addView(tv)
        }
        val first = heading(L.tr("सहायता और FAQ", "Help and FAQ"), 24f)
        first.postDelayed({ first.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)

        heading(L.tr("अक्सर पूछे जाने वाले सवाल", "Frequently asked questions"), 21f)
        body(L.tr("सवाल: Blind Hub क्या है? जवाब: नेत्रहीन और कम दृष्टि वाले खिलाड़ियों के लिए आवाज़ से चलने वाले खेलों का ऐप, Blind Indian Tech Support की ओर से.", "Question: What is Blind Hub? Answer: An app of audio games for blind and low vision players, from Blind Indian Tech Support."))
        body(L.tr("सवाल: साइन-इन कैसे करें? जवाब: यूज़रनेम और पासवर्ड से. नया खाता बनाते समय अपना Telegram यूज़रनेम भी लिखिए.", "Question: How do I sign in? Answer: With your username and password. When you create an account, also enter your Telegram username."))
        body(L.tr("सवाल: यूज़रनेम कितनी बार बदल सकते हैं? जवाब: हर 10 दिन में एक बार.", "Question: How often can I change my username? Answer: Once every 10 days."))
        body(L.tr("सवाल: नाम सत्यापन क्या है? जवाब: दुकान में 300 गेम रुपये देकर आपका नाम हमेशा के लिए आपके नाम पर बंद हो जाता है. वही नाम लेकर आने वाला नया खिलाड़ी Anonymous कहलाता है.", "Question: What is name verification? Answer: For 300 game rupees in the shop your name is permanently locked to you. A new player arriving with the same name is called Anonymous."))
        body(L.tr("सवाल: Gems क्या हैं? जवाब: 500 गेम रुपये में 100 Gems मिलते हैं. इनसे दुर्घटना पैच ख़रीदे जाते हैं और BITS पेमेंट का कर भरा जाता है.", "Question: What are Gems? Answer: 100 Gems cost 500 game rupees. They buy Accident Patches and pay the BITS Payment tax."))
        body(L.tr("सवाल: पंचर पैच क्या है? जवाब: 40 गेम रुपये में दुकान से मिलता है. रेस में किसी की बाइक पर लगाओ तो वह 15 सेकंड बहुत धीमी चलती है. Golden Pass इससे नहीं बचाता.", "Question: What is the Puncture Patch? Answer: It costs 40 game rupees in the shop. Use it on a bike in a race and it crawls for 15 seconds. Golden Pass does NOT protect against it."))
        body(L.tr("सवाल: Golden Pass क्या है? जवाब: 1 माह 30 गेम रुपये, 5 माह 150 गेम रुपये. इससे दुर्घटना पैच आप पर नहीं चलता.", "Question: What is the Golden Pass? Answer: 1 month costs 30 game rupees and 5 months cost 150. It makes you immune to Accident Patches."))
        body(L.tr("सवाल: BITS पेमेंट कैसे चलता है? जवाब: सेटिंग में 8 अंकों का PIN बनाइए, आपको 4 अंकों की पेमेंट आईडी मिलेगी. 100 गेम रुपये से ऊपर के लेन-देन पर 50 Gems कर लगता है.", "Question: How does BITS Payment work? Answer: Create an 8 digit PIN and you get a 4 digit Payment ID. Transfers above 100 game rupees cost a 50 Gems tax."))
        body(L.tr("सवाल: मदद कहाँ मिलेगी? जवाब: bits.headquarter505@gmail.com पर लिखिए.", "Question: Where can I get help? Answer: Write to bits.headquarter505@gmail.com."))

        heading(L.tr("इस संस्करण में नया (6.1)", "What is new in this version (6.1)"), 21f)
        body(L.tr("1. यूज़रनेम और पासवर्ड से साइन-इन. पासवर्ड भूलने पर कोड आपके Telegram पर आता है.", "1. Sign in with username and password. If you forget the password, a code arrives on your Telegram."))
        body(L.tr("2. दुकान में नाम सत्यापन, Gems पैक, Golden Pass और दुर्घटना पैच.", "2. Name verification, Gems packs, Golden Pass and Accident Patch in the shop."))
        body(L.tr("3. BITS पेमेंट: दोस्तों को गेम रुपये भेजना.", "3. BITS Payment: send game rupees to friends."))
        body(L.tr("4. रेस में 20,000 मीटर तक की दूरी, ईंधन ख़त्म होने की चेतावनी, टक्कर, थप्पड़ और वर्कशॉप.", "4. Races up to 20,000 metres, out of fuel warnings, collisions, slap and the workshop."))
        body(L.tr("5. नए खेल: गो-कार्टिंग और एक्सेसिबल क्राफ़्ट. होटल चलाओ.", "5. New games: Go-Karting and Accessible Craft. Run the Hotel."))
        body(L.tr("6. खाता निलंबन या प्रतिबंध की सूचना आपके खाते में दिखती है.", "6. Account suspension or ban notices show in your account."))

        heading(L.tr("अपना ट्रेन रूट कैसे बनाएँ", "How to create your own train route"), 21f)
        body(L.tr("1. फ़ोन के किसी भी नोटपैड में एक सादा टेक्स्ट फ़ाइल बनाइए और उसे .txt नाम से सेव कीजिए.", "1. In any notepad app on your phone create a plain text file and save it with a .txt name."))
        body(L.tr("2. पहली पंक्तियों में रूट की जानकारी, फिर हर पंक्ति में एक स्टेशन और उसकी शुरू से दूरी किलोमीटर में, कॉमा से अलग करके. दूरी कभी घटनी नहीं चाहिए.", "2. Put the route details first, then one station per line with its distance in kilometres from the start, separated by a comma. The distance must never decrease."))
        body(L.tr("3. ट्रेन गेम खोलिए, रूट की सूची में \"मेरा रूट जोड़ें\" दबाइए और अपनी फ़ाइल चुनिए.", "3. Open the train game, press Add my route in the route list and choose your file."))
        body(L.tr("4. रूट सूची में दिखेगा. फ़ाइल सही न हो तो ऐप बताएगा.", "4. The route appears in the list. If the file is not valid the app will tell you."))
        body("ROUTE: Mumbai to Pune\nFROM: Mumbai CSMT\nTO: Pune Junction\nSTATIONS: 3\nMumbai CSMT, 0\nLonavala, 96\nPune Junction, 192\nTRAINS: 12127 Indrayani Express")

        val back = Button(this)
        back.text = L.tr("वापस", "Back")
        back.minimumHeight = (60 * resources.displayMetrics.density).toInt()
        back.setOnClickListener { finish() }
        root.addView(back)
        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
    }
}
