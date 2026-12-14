package com.blindindiantech.blindcarrom

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

class TutorialActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var index = 0
    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var chapters: List<Pair<String, String>>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tutorial)
        Sfx.init(this)
        chapters = buildChapters()
        title = findViewById(R.id.tutTitle)
        body = findViewById(R.id.tutBody)
        tts = TextToSpeech(this, this)

        findViewById<Button>(R.id.btnTutRead).setOnClickListener {
            Fx.press(this, "info")
            read()
        }
        findViewById<Button>(R.id.btnTutNext).setOnClickListener {
            Fx.press(this, "next_coin")
            if (index < chapters.size - 1) show(index + 1) else announce(L.tr("यह आख़िरी अध्याय है.", "This is the last chapter."))
        }
        findViewById<Button>(R.id.btnTutPrev).setOnClickListener {
            Fx.press(this, "back")
            if (index > 0) show(index - 1) else announce(L.tr("यह पहला अध्याय है.", "This is the first chapter."))
        }
        findViewById<Button>(R.id.btnTutDemo).setOnClickListener {
            Fx.press(this, "demo")
            tts?.stop()
            val i = Intent(this, GameActivity::class.java)
            i.putExtra("mode", "demo")
            i.putExtra("rules", "icf")
            startActivity(i)
        }
        findViewById<Button>(R.id.btnTutBack).setOnClickListener {
            Fx.press(this, "back")
            finish()
        }
        show(0)
    }

    private fun talkBackOn(): Boolean {
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        return am.isEnabled && am.isTouchExplorationEnabled
    }

    private fun announce(text: String) {
        if (talkBackOn()) title.announceForAccessibility(text) else if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tut")
        }
    }

    private fun show(i: Int) {
        index = i
        title.text = L.tr(
            "अध्याय ${i + 1} में से ${chapters.size}: ${chapters[i].first}",
            "Chapter ${i + 1} of ${chapters.size}: ${chapters[i].first}"
        )
        body.text = chapters[i].second
        if (talkBackOn()) {
            body.post { title.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
        } else {
            read()
        }
    }

    private fun read() {
        if (!ttsReady) return
        tts?.speak("${title.text}. ${body.text}", TextToSpeech.QUEUE_FLUSH, null, "tut")
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            val r = tts?.setLanguage(if (L.isHindi()) Locale("hi", "IN") else Locale.ENGLISH)
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale.ENGLISH)
            }
            ttsReady = true
            if (!talkBackOn()) read()
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun buildChapters(): List<Pair<String, String>> = if (L.isHindi()) listOf(
        "स्वागत" to "Blind Hub नेत्रहीन खिलाड़ियों के लिए खेलों का घर है, जो पूरी तरह आवाज़ से खेले जाते हैं. इसमें कैरम, वर्ल्ड ऑफ़ ग्लोरी, ट्रेन गेम, गो-कार्टिंग, सड़क की दौड़, रेस, ड्राइव, गली दौड़, रत्न मेल, क्राफ़्ट और होटल चलाने का खेल है. " +
            "कैरम में आप कंप्यूटर के साथ, एक ही फ़ोन पर किसी दोस्त के साथ, या ऑनलाइन खेल सकते हैं. " +
            "खेल हर चीज़ बोलकर बताता है. यह ऐप Blind Indian Tech Support की स्वयंसेवी पहल है. कैरम के बाद हर खेल का अपना अध्याय है.",
        "मुख्य मेनू" to "मुख्य मेनू में सबसे ऊपर आपका नाम और लेवल बोला जाता है. लॉगिन न हो तो लिखा आता है कि आप मेहमान हैं. " +
            "उसके नीचे और बटन है, जिसके अंदर ऑडियो ट्यूटोरियल, सेटिंग, सहायता और कॉपीराइट हैं. फिर सूचनाएँ बटन, जिस पर नई सूचनाओं की गिनती लिखी आती है. " +
            "इसके बाद खेलने के तीन बटन हैं: कंप्यूटर के साथ खेलें, लोकल मल्टीप्लेयर, जिसमें दो खिलाड़ी एक फ़ोन पर बारी-बारी खेलते हैं, और ऑनलाइन मल्टीप्लेयर. " +
            "आख़िर में नियम का बटन है, जो असली कैरम के पच्चीस अंक वाले मैच और सादे एक बोर्ड वाले खेल के बीच बदलता है. " +
            "हर नौ ऑनलाइन जीत पर आपका लेवल एक बढ़ जाता है.",
        "अपनी बारी कैसे खेलें" to "बारी में चार काम होते हैं. पहला, स्ट्राइकर को बाएँ या दाएँ बटन से सरकाइए. स्ट्राइकर की पंद्रह स्थितियाँ हैं, और स्थिति आठ बोर्ड का बीच है. " +
            "दूसरा, निशाना बाएँ या दाएँ घुमाइए. हर दबाव पाँच डिग्री का है. तीसरा, ताकत एक से दस के बीच चुनिए, जहाँ दस सबसे तेज़ है. चौथा, शॉट मारें बटन दबाइए. " +
            "विस्तार से सुनें बटन बताता है कि स्ट्राइकर कहाँ है, निशाना किधर है, ताकत कितनी है और सामने क्या है. स्कोर सुनें बटन स्कोर बताता है.",
        "निशाने की आवाज़ें" to "निशाना बदलते ही एक बीप सुनाई देती है, जो बताती है कि सामने क्या है. नीची धीमी बीप का मतलब है कि सामने कोई गोटी नहीं. " +
            "दो तेज़ ऊँची बीप का मतलब है कि गोटी बहुत पास है. हल्की सी एक बीप का मतलब है कि गोटी मध्यम दूरी पर है. पूरी आवाज़ की एक बीप का मतलब है कि गोटी दूर है. " +
            "इसके बाद खेल बोलकर बताता है कि सामने सफ़ेद गोटी है, काली है या रानी, और क्या वह पॉकेट की सीध में है.",
        "निशाने की मदद" to "निशाना सीधा करें बटन निशाने को एक दबाव में सीधा कर देता है. स्ट्राइकर बीच में लाएँ बटन स्ट्राइकर को बीच में ले आता है. " +
            "बारीक मोड बदलें बटन से निशाना एक डिग्री के और स्ट्राइकर दस इकाई के कदम से चलता है, जिससे ठीक सीध बैठाना आसान होता है. फिर वही बटन दबाने पर बड़े कदम लौट आते हैं. " +
            "अगली गोटी पर निशाना बटन हर दबाव में निशाने को सामने की अगली गोटी की ओर घुमाता है, बाएँ से दाएँ.",
        "असली कैरम के नियम" to "एक खिलाड़ी सफ़ेद गोटियाँ खेलता है और दूसरा काली. बीच की लाल गोटी रानी है. " +
            "रानी डालने के बाद उसी बारी में या अगले शॉट में अपनी एक गोटी डालकर उसे कवर करना ज़रूरी है. कवर न हुआ तो रानी बीच में वापस आ जाती है. " +
            "अपनी गोटी डालने पर आपको दोबारा बारी मिलती है. विरोधी की गोटी डालने पर वह वहीं रहती है और बारी बदल जाती है. " +
            "स्ट्राइकर पॉकेट में गया तो फ़ाउल है: उस शॉट की गोटियाँ और दंड की आपकी एक गोटी बोर्ड पर वापस रखी जाती है. " +
            "रानी से पहले आख़िरी गोटी नहीं डाली जा सकती. जब किसी का रंग पूरा ख़त्म हो जाए, तो बोर्ड जीतने वाले को विरोधी की बची हर गोटी का एक अंक मिलता है, और रानी कवर की हो तो तीन अंक और. मैच पच्चीस अंक तक चलता है. सादे खेल में सिर्फ़ एक बोर्ड होता है.",
        "सिखाने वाला मोड" to "खेल की स्क्रीन पर सिखाने वाला मोड बटन इसे चालू या बंद करता है. चालू होने पर हर बारी की शुरुआत में कोच आपको सुझाव बोलता है: स्ट्राइकर कहाँ रखें, निशाना कितना और ताकत कितनी. " +
            "कोच का सुझाव सुनें बटन किसी भी समय सुझाव देता है. सुझाव लागू करें बटन उसे सीधे स्ट्राइकर, निशाने और ताकत में लगा देता है, फिर आपको बस शॉट मारना है.",
        "वर्ल्ड ऑफ़ ग्लोरी" to "यह शूटिंग खेल है. आप हवाई जहाज़ से मुंबई के नक़्शे पर उतरते हैं. आपके बैग में चार मैगज़ीन पैकेट और एक गन होती है. आगे बढ़ो बटन को दबाकर रखने पर आप लगातार चलते रहते हैं, छोड़ते ही रुक जाते हैं. बाएँ या दाएँ मुड़ने से आप लेन बदलते हैं. सड़क पर घर आते हैं. घर के पास आने पर बताया जाता है कि घर बाएँ है या दाएँ, कितनी दूर है, और आप उसके पास आ रहे हैं या दूर जा रहे हैं. घर के पास लूटो बटन से सामान लीजिए. दुश्मन आएँगे, उन पर फ़ायर करो बटन चलाइए. गोलियाँ मैगज़ीन लोड करने से भरती हैं. ग्रेनेड, चाकू, मेडकिट और ग्रेनाइट बम भी हैं. आसान नक़्शे पर तीन हज़ार मीटर पहुँचना जीत है, कठिन नक़्शे पर आठ हज़ार मीटर. ऑनलाइन दो या तीन खिलाड़ी एक ही नक़्शे पर खेल सकते हैं.",
        "ट्रेन गेम" to "आप मुंबई लोकल के मोटरमैन बनते हैं. पहले तय कीजिए: अपनी पसंद के स्टेशन चुनें, या ड्यूटी लें. स्टेशन चुनते समय पहला और आख़िरी स्टेशन चुनिए, फिर बताइए कि कितने स्टेशनों पर रुकना है. धीमी गाड़ी सारे स्टेशनों पर रुकती है, फ़ास्ट गाड़ी सिर्फ़ मुख्य स्टेशनों पर. स्टेशन दबाने से रुकना या न रुकना बदलता है. खेल हर स्टेशन और यात्रियों की प्रतिक्रिया बोलकर बताता है. गति 80 से ऊपर जाने पर कंट्रोल रूम की सूचनाएँ आती हैं, उन्हें ध्यान से सुनिए.",
        "गो-कार्टिंग" to "2000 मीटर की दौड़ में 4 मोड़ हैं, और सामने कंप्यूटर का कार्ट है. गैस और ब्रेक चालू-बंद करने वाले बटन हैं. मोड़ पर कार्ट को मोड़ की दिशा में घुमाए रखिए, वरना वह दीवार की ओर खिसकेगा. तेज़ गति पर ड्रिफ़्ट की आवाज़ आती है. दीवार से टकराने पर 'टक' की आवाज़ आती है और गति घटती है. स्थिति सुनें बटन ताज़ा हालत बताता है.",
        "सड़क की दौड़" to "हडल रोड पर गैराज से शुरू कीजिए. गाड़ी बदलने के लिए गाड़ी वाला बटन दबाइए. इंजन, टंकी और सस्पेंशन सिक्कों या रत्नों से सुधारे जाते हैं. दौड़ शुरू करें बटन से दौड़ शुरू होती है. दौड़ में नाक ऊपर या नीचे करने के बटन हैं, और स्थिति सुनें बटन से हालत पता चलती है. दौड़ के बाद गैराज में वापस आ सकते हैं.",
        "रेस" to "रेस में आप खुला कमरा बना सकते हैं, खुली लॉबी में कमरे देखकर जुड़ सकते हैं, या छह अंकों का कोड डालकर जुड़ सकते हैं. कम से कम दो खिलाड़ी हों तब अभी शुरू करें बटन दबाइए. दूरी, गाड़ी और खिलाड़ियों की संख्या पहले चुनी जाती है. दौड़ में गैस चालू या बंद करें, ब्रेक लगाएँ या छोड़ें, और बूस्ट बटन से तेज़ी आती है. कोड शेयर करें बटन से दोस्त को कमरे का लिंक भेजिए.",
        "ड्राइव" to "ड्राइव में आप गाड़ी खुली सड़क पर चलाते हैं, या गैराज या पेट्रोल पंप तक चलाकर ले जाते हैं. गैस चालू या बंद, ब्रेक लगाएँ या छोड़ें, बाएँ या दाएँ मोड़ें, और सीधा करें से स्टीयरिंग सीधा होता है. हॉर्न बजाने का बटन भी है. हालत बताइए बटन गाड़ी की हालत सुनाता है. रुकिए और बाहर आइए से आप गाड़ी से उतर जाते हैं.",
        "गली दौड़" to "गली दौड़ में आप तीन लेन में भागते हैं. बाएँ, बीच या दाएँ लेन में जाइए. गाड़ी या बाधा से बचने के लिए कूदो या झुको बटन दबाइए. बिना TalkBack के स्क्रीन पर स्वाइप भी चलता है: बाएँ, दाएँ, ऊपर कूद, नीचे झुकना. सिक्के इकट्ठा कीजिए. जान ख़त्म हो जाए तो खेल ख़त्म होता है, और दूरी व सिक्कों से अंक बनते हैं.",
        "रत्न मेल" to "छह पंक्ति और छह स्तंभ के बोर्ड पर लाल, नीले, हरे, पीले और बैंगनी रत्न हैं. एक रत्न दबाकर चुनिए, फिर पास वाले रत्न पर दबाइए. जुड़ने वाले रत्नों से अंक बनते हैं. 20 चालों में लक्ष्य अंक बनाना है. इशारा बटन अच्छी चाल बताता है, और बोर्ड पढ़कर सुनाओ बटन पूरा बोर्ड सुनाता है.",
        "क्राफ़्ट" to "12 गुणा 12 की दुनिया में आप एक खिलाड़ी हैं. चारों दिशाओं के बटन से चलिए, आसपास सुनें बटन से पता कीजिए कि क्या कहाँ है. सामने का ब्लॉक तोड़िए, लकड़ी से तख़्ते और कुदाल बनाइए, पत्थर तोड़िए. भूख हर 15 सेकंड में घटती है, बेरी खाकर बढ़ाइए. चार मिनट टिकना ही जीत है.",
        "होटल चलाना" to "दिन शुरू करें बटन से दिन शुरू होता है और अगले मेहमान आते हैं. दिन के अंत में आप कमरा बढ़ा सकते हैं, स्टाफ़ रख सकते हैं (अधिकतम तीन), होटल की मरम्मत करा सकते हैं, या किराया बढ़ाएँ या घटाएँ. नक़दी कम हो तो ख़रीद नहीं होती. साख ख़त्म हो जाए तो होटल बंद हो जाता है.",
        "गैराज, वर्कशॉप और दुकान" to "गैराज में गाड़ी में पेट्रोल एक-एक लीटर बढ़ा या घटा सकते हैं, या टंकी फ़ुल करा सकते हैं. बिगड़ी गाड़ी वर्कशॉप में मैकेनिक ठीक करता है. दुकान में गेम रुपयों से इंजन, गाड़ियाँ और ईंधन ख़रीदे जाते हैं. दुकान की ख़रीदारी के लिए ऑनलाइन मल्टीप्लेयर में लॉगिन कीजिए. हर ख़रीद की रसीद बोलकर सुनाई जाती है.",
        "सेटिंग और संपर्क" to "सेटिंग में आप आवाज़ और कंपन अलग-अलग चालू या बंद कर सकते हैं, और भाषा हिन्दी या अंग्रेज़ी चुन सकते हैं. " +
            "ऐप की भाषा आपके फ़ोन की भाषा से बेअसर रहती है. हर बटन की अपनी आवाज़ और अपना कंपन होता है. " +
            "डेमो मैच देखने के लिए नीचे का बटन दबाइए. शिकायत या सुझाव के लिए सहायता में दिए ईमेल पर लिखिए. धन्यवाद!",
"फ़्लाइट सिम्युलेटर" to "फ़्लाइट सिम्युलेटर में आप एक छोटा विमान उड़ाते हैं. पहले थ्रॉटल बढ़ाइए, गति सत्तर नॉट से ऊपर होने पर नाक ऊपर कीजिए. ऊँचाई उपकरण पढ़ने से पता चलती है. मिशन एक में एक हज़ार फ़ीट तक चढ़िए. मिशन दो में बीकन की आवाज़ की तरफ़ मुड़िए. मिशन तीन में रनवे पर लैंड कीजिए, बीप का स्वर बताता है कि आप ऊँचे हैं या नीचे. स्टॉल चेतावनी आए तो गति बढ़ाइए."
    ) else listOf(
        "Welcome" to "Blind Hub is a home for games made for blind players and played entirely by sound. It has carrom, The World of Glory, the Mumbai local train game, go-karting, the road run, the race, free drive, Gali Daud, Ratna Mel, Craft and running a hotel. " +
            "In carrom you can play against the computer, with a friend on the same phone, or online. " +
            "The game speaks everything. This app is a volunteer initiative by Blind Indian Tech Support. Carrom comes first, then one chapter for each other game.",
        "The main menu" to "At the top of the main menu you hear your name and level. If you are not signed in, it says you are a guest. " +
            "Below that is the More button, which holds the audio tutorial, settings, support and the copyright note. Then the Notifications button, which shows how many new notifications you have. " +
            "After that come the three play buttons: play against the computer, local multiplayer, where two players take turns on one phone, and online multiplayer. " +
            "Last is the rules button, which switches between real carrom, a match to twenty five points, and a simple one board game. " +
            "Every nine online wins raise your level by one.",
        "How to take your turn" to "A turn has four steps. First, slide the striker left or right. The striker has fifteen positions, and position eight is the centre of the board. " +
            "Second, turn your aim left or right. Each press is five degrees. Third, choose the power from one to ten, where ten is the strongest. Fourth, press the Shoot button. " +
            "The Hear details button tells you where the striker is, where you are aiming, the power, and what is ahead. The Hear score button tells you the score.",
        "The aiming sounds" to "Every time you change your aim you hear a beep that tells you what is ahead. A low soft beep means there is no coin ahead. " +
            "Two quick high beeps mean a coin is very close. A single soft beep means a coin at medium distance. A single full beep means a coin far away. " +
            "Then the game says whether the coin ahead is white, black or the queen, and whether it is in line with a pocket.",
        "Aiming help" to "The Aim straight button brings your aim straight in one press. The Bring striker to centre button puts the striker in the middle. " +
            "The Switch fine mode button makes the aim move one degree at a time and the striker ten units at a time, which makes exact aiming easier. Press it again to return to big steps. " +
            "The Aim at next coin button turns your aim towards the next coin ahead, from left to right, with each press.",
        "Real carrom rules" to "One player plays the white coins and the other plays black. The red coin in the middle is the queen. " +
            "After you pocket the queen, you must cover her by pocketing one of your own coins in the same turn or on the next shot. If you do not, the queen goes back to the centre. " +
            "When you pocket your own coin, you get another turn. If you pocket an opponent's coin, it stays down and the turn passes. " +
            "If the striker goes into a pocket, it is a foul: the coins from that shot and one of your own coins as a penalty are put back on the board. " +
            "The last coin of a colour cannot be pocketed before the queen. When someone clears their colour, the board winner gets one point for every coin the opponent still has on the board, plus three more if the queen was covered. A match goes to twenty five points. The simple game has just one board.",
        "Coach mode" to "On the game screen, the Coach mode button turns it on or off. When it is on, at the start of every turn the coach tells you a suggestion: where to put the striker, how much to aim, and how much power. " +
            "The Hear coach suggestion button gives a suggestion at any time. The Apply suggestion button sets it up for you directly, and then you only need to shoot.",
        "The World of Glory" to "This is a shooting game. You land from a plane onto a map of Mumbai. Your bag holds four magazine packets and a gun. Press and hold Move forward to keep walking, and let go to stop. Turn left or right to change lanes. Houses come up along the road. Near a house you hear which side it is on, how far it is, and whether you are getting closer or moving away. Use Loot house near a house to take items. Enemies will come, so use Fire to shoot. Loading a magazine refills your bullets. There are grenades, a knife, a medkit and a granite bomb. On the easy map, reach 3000 metres to win. On the hard map, reach 8000 metres. Online, two or three players can play on the same map.",
        "The train game" to "You are a motorman on a Mumbai local. First choose how to set up your journey: pick your own stations, or be assigned a duty. While choosing, pick the first and last stations, then say how many stations you will stop at. The slow train stops at every station, and the fast train stops only at the main stations. Press a station to switch between stopping and not stopping. The game speaks each station and the passengers' reactions. When your speed is above 80, you will hear control room messages, so listen to them carefully.",
        "Go-karting" to "A 2000 metre race with 4 curves against a computer kart. Gas and brake are toggle buttons. In a curve keep steering the same way as the curve, or the kart slides toward the wall. At speed you hear the tyres drift. A wall hit makes a tak sound and slows you down. Hear status tells you the current state.",
        "The road run" to "Start in the garage on Hadal Road. Press the vehicle button to change your vehicle. You upgrade the engine, the fuel tank and the suspension with coins or gems. Start the run begins the ride. During the run there are buttons to nose up and nose down, and Hear status tells you how you are doing. After the run you can go back to the garage.",
        "The race" to "In the race you can create an open room, look through the open lobby and join one, or join with a six digit code. Press Start now once at least two players are in the room. Distance, vehicle and number of players are chosen first. During the race you can turn gas on or off, apply or release the brake, and use Boost for a speed push. Share the code button sends your friend the room link.",
        "Free drive" to "In the drive game you drive the car on an open road, or drive it to the garage or the petrol pump. Gas on or off, apply or release the brake, steer left or right, and Straighten makes the steering straight. There is a horn button too. Tell me the status tells you the car's condition. Stop and exit gets you out of the car.",
        "Gali Daud" to "In Gali Daud you run through three lanes. Move to the left, middle or right lane. To avoid a vehicle or an obstacle, press Jump or Slide. Without TalkBack you can also swipe: left, right, up to jump, and down to slide. Collect coins. When your lives run out the game is over, and your score comes from distance and coins.",
        "Ratna Mel" to "On a board of six rows and six columns there are red, blue, green, yellow and purple gems. Tap one gem to select it, then tap a neighbouring gem. The gems that line up give you points. You must reach the target score in 20 moves. Hint suggests a good move, and Read the board reads out the whole board.",
        "Craft" to "You are a player in a 12 by 12 world. Move with the four direction buttons, and use Listen around to learn what is where. Mine the block in front, craft planks and a pickaxe from wood, and break stone. Hunger drops every 15 seconds, so eat berries to restore it. Surviving four minutes is the win.",
        "Running the hotel" to "Start the day begins a day, and the next guests arrive. At the end of the day you can add a room, hire staff (up to three), renovate the hotel, or raise or lower the price. If you do not have enough cash, the purchase does not happen. If your reputation runs out, the hotel closes.",
        "Garage, workshop and shop" to "In the garage you can add or remove one litre of petrol at a time, or fill the tank. A damaged vehicle is repaired by the mechanic at the workshop. In the shop you buy engines, vehicles and fuel with game rupees. To shop, sign in under Online multiplayer. Every purchase gives a receipt that is spoken aloud.",
        "Settings and contact" to "In Settings you can turn sound and vibration on or off separately, and choose English or Hindi. " +
            "The app language does not depend on your phone's language. Every button has its own sound and its own vibration. " +
            "Press the button below to watch a demo match. For complaints or suggestions, email the address in Support. Thank you!",
"Flight simulator" to "In the flight simulator you fly a small plane. Raise the throttle, and when speed is above seventy knots, raise the nose. Altitude is read with Read instruments. Mission one: climb to one thousand feet. Mission two: beacons ping; turn toward the sound. Mission three: land on the runway ahead. The beep tells you if you are too high or too low. A stall warning means add speed."
    )
}
