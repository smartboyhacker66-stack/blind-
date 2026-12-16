package com.blindindiantech.blindcarrom

import kotlin.random.Random

/**
 * "The World of Glory" का खेल-तर्क. इसमें Android का कोई इस्तेमाल नहीं, इसलिए यह अकेले भी जाँचा जा सकता है.
 * हर कार्रवाई (आगे, फ़ायर, लॉबी से सामान लेना, विमान...) और हर tick घटनाओं की सूची लौटाता है. UI उन्हें बोलती है और आवाज़ बजाती है.
 * दोनों भाषाएँ (en, hi) घटना में पहले से हैं.
 *
 * यह ऑनलाइन इंजन (server/world.js) का अकेले खिलाड़ी वाला रूप है: वही constants, वही संदेश, वही नियम.
 * अंतर: ऑफ़लाइन में दोस्त (teammate) नहीं होते, इसलिए दोस्त वाली कार्रवाइयाँ और खिलाड़ी-से-खिलाड़ी का निशाना यहाँ नहीं है.
 */
class WEvent(val en: String, val hi: String, val sound: String? = null, val pan: Float = 0f)

/** बैग की चीज़ें. AEROPLANE सिर्फ़ बैग में मिलता है (लॉबी में नहीं). */
enum class WItem { GRENADE, KNIFE, MEDKIT, MAGAZINE, GRANITE, AEROPLANE }

/** लॉबी में मिलने वाली चीज़ें (इसी क्रम में Item Taker भी लेता है). */
val LOBBY_ITEMS = listOf(WItem.GRENADE, WItem.KNIFE, WItem.MEDKIT, WItem.MAGAZINE, WItem.GRANITE)

/** Item Taker की सेटिंग: speed आइटम प्रति सेकंड (1..100), quantities = हर लॉबी-चीज़ की मात्रा (0..999). */
class WTaker(val speed: Int, val quantities: Map<WItem, Int>)

/** लॉबी से ली गई घोषणा: "दोहराओ" उसे फिर सुनाता है. */
class WAnn(val en: String, val hi: String, val sound: String?, val pan: Float)

class WEnemy(val at: Int, val lane: Int) {
    var hp = 2
    var cooldown = 0
    var warned = false
}

class WMonster(var at: Int, var lane: Int, var hp: Int, val dmg: Int) {
    var cooldown = 0
    var moveTick = 0
}

/** ज़ोन का नाम दोनों भाषाओं में. */
class WZone(val en: String, val hi: String)

/** एकल नियम: उड़ता विमान ज़मीनी हमलों से सुरक्षित है. केवल ग्रेनाइट धमाका विमान गिरा सकता है. (server/world.js: planeImmune) */
fun planeImmune(flying: Boolean, source: String): Boolean = flying && source != "granite"

/** मैच की दूरी का ज़ोन: रेस्ट रूम "Rest Room", बाक़ी "Zone N (a-b m)" (N = ज़ोन का क्रम, 1 से). */
fun zoneNames(pos: Int): WZone {
    if (WorldGame.isRestPos(pos)) return WZone("Rest Room", "रेस्ट रूम")
    val i = pos / WorldGame.ZONE_LEN
    val a = i * WorldGame.ZONE_LEN
    val b = a + WorldGame.ZONE_LEN
    return WZone("Zone ${i + 1} ($a-$b m)", "ज़ोन ${i + 1} ($a-$b m)")
}

class WorldGame(val hard: Boolean, seed: Long = System.nanoTime(), planes: Int = 0, taker: WTaker? = null) {
    companion object {
        const val GOAL = 3000          // मीटर: यहाँ तक पहुँचना
        const val HARD_GOAL = 8000     // Kings of Mumbai: 8 km तक
        const val HARD_WAVE_STEP = 15  // Kings of Mumbai: हर 20 मीटर पर दुश्मन
        const val REST_EVERY = 1000    // हर इतने मीटर पर रेस्ट रूम (सुरक्षित क्षेत्र)
        const val REST_LEN = 500       // रेस्ट रूम की लंबाई
        const val ZONE_LEN = 500       // नक़्शा इतने-इतने मीटर के ज़ोन में बँटा है
        const val MAG = 8              // एक मैगज़ीन में गोलियाँ
        const val STEP = 10            // पैदल एक क़दम (मीटर)
        const val BIKE_STEP = 15       // बाइक पर एक दबाव
        const val FIRE_RANGE = 40      // गोली कितनी दूर तक
        const val GRANITE_RANGE = 30   // धमाके का दायरा (मीटर); विमान भी इसी दायरे में गिरता है
        const val MAX_HP = 100
        const val CRASH_CHANCE = 0.03  // बाइक चलाते समय हर क़दम पर दुर्घटना का मौक़ा
        const val GRANITE_MS = 3200L   // ग्रेनाइट की चेन की देर
        const val LOBBY_MS = 30000L    // मैच से पहले की लॉबी (मिलीसेकंड)
        const val LOBBY_TAKE_MAX = 10  // लॉबी में एक बार में इतनी ही चीज़ें
        const val PLANE_STEP = 50      // विमान हर tick (100 ms) में इतने मीटर आगे
        const val PLANE_POS_EVERY = 250 // हर इतने मीटर पर स्थिति की घोषणा
        const val PLANE_CRASH_DMG = 40 // ग्रेनाइट से विमान गिरने पर सेहत की चोट
        const val TAKER_BASE = 50      // Item Taker की बुनियादी कीमत (गेम रुपये)

        fun isRestPos(pos: Int): Boolean = pos >= REST_EVERY && (pos % REST_EVERY) < REST_LEN

        /** दुश्मन रेस्ट रूम में पैदा नहीं होता: वहाँ पड़े तो रेस्ट रूम के बाद का पहला मीटर. */
        fun nonRestSpawn(at: Int): Int = if (isRestPos(at)) (at / REST_EVERY) * REST_EVERY + REST_LEN else at
    }

    private val rnd = Random(seed)
    var pos = 0
    var lane = 0                       // -1 बाएँ लेन, 0 बीच, +1 दाएँ
    var hp = MAX_HP
    var timeMs = 0L
    var over = false
    var won = false
    var king = false
    var mag = 0                        // गन में अभी कितनी गोलियाँ
    var packet = 0                     // 0 = पैकेट बंद, 1 = फाड़ा जा चुका, अब लोड करना है
    var zipped = true
    var riding = false
    var bikeOwned = false
    var inRest = false
    val bag = HashMap<WItem, Int>()
    val enemies = ArrayList<WEnemy>()
    var monster: WMonster? = null

    // विमान
    var flying = false
    var planeShotDown = false
    private var lastZone = -1
    private var lastBucket = -1
    private var lastAnn: WAnn? = null

    // लॉबी
    var lobbyActive = true
    var lobbyLeftMs = LOBBY_MS
    val stock = HashMap<WItem, Int>(mapOf(WItem.GRENADE to 30, WItem.KNIFE to 10, WItem.MEDKIT to 20, WItem.MAGAZINE to 40, WItem.GRANITE to 5))

    // Item Taker (ऑनलाइन में खाते से आता है; ऑफ़लाइन में यह null रहता है)
    private val takerSpeed = taker?.speed ?: 0
    private val takerNeed = HashMap<WItem, Int>()
    private val takerGot = HashMap<WItem, Int>()
    private var takerCredit = 0
    private val hasTaker = taker != null

    private val goal = if (hard) HARD_GOAL else GOAL
    private var nextWave = 0           // पहली लहर मैच शुरू होते ही, पहले मीटर से
    private var waveNo = 0
    private var ticks = 0
    // ग्रेनाइट चेन: (धमाके का समय, फेंकने की जगह). आवाज़ ख़त्म होते ही धमाका.
    private val granitePending = ArrayList<Pair<Long, Int>>()

    init {
        bag[WItem.MAGAZINE] = 4        // खाली बैग मिलता है, पर चार मैगज़ीन पैकेट ज़रूर; गन पहले से हाथ में
        bag[WItem.AEROPLANE] = planes
        if (taker != null) for (i in LOBBY_ITEMS) {
            takerNeed[i] = (taker.quantities[i] ?: 0).coerceIn(0, 999)
            takerGot[i] = 0
        }
        val mStart = if (hard) goal + 80 else goal - 250
        monster = if (hard) WMonster(mStart, rnd.nextInt(-1, 2), 6, 15) else WMonster(mStart, rnd.nextInt(-1, 2), 3, 8)
    }

    fun count(i: WItem): Int = bag[i] ?: 0
    private fun addBag(i: WItem, n: Int) { bag[i] = count(i) + n }
    private fun ev(en: String, hi: String, sound: String? = null, pan: Float = 0f) = WEvent(en, hi, sound, pan)
    private fun side(s: Int) = if (s < 0) Pair("left", "बाएँ") else if (s > 0) Pair("right", "दाएँ") else Pair("center", "बीच")

    /** लेन के हिसाब से आवाज़ कहाँ से आएगी. */
    private fun panOf(l: Int): Float = l * 0.8f

    /** हर सौ मिलीसेकंड पर बुलाएँ. */
    fun tick(dtMs: Long): List<WEvent> {
        val out = ArrayList<WEvent>()
        if (over) return out
        timeMs += dtMs
        ticks++
        if (lobbyActive) { lobbyStep(dtMs, out); return out }   // लॉबी में कोई नहीं चलता
        resolveGranite(out)

        // विमान: अपने-आप आगे, हर tick PLANE_STEP मीटर
        if (flying) flyStep(out)

        // रेस्ट रूम की स्थिति और सेहत
        val nowRest = isRestPos(pos)
        if (!flying) {
            if (nowRest && !inRest) out.add(ev("Rest room. Calm music. You can heal here.", "रेस्ट रूम. शांत धुन बज रही है. यहाँ आप आराम से ठीक हो सकते हैं.", "heal"))
            if (!nowRest && inRest) out.add(ev("You left the rest room. Danger zone again.", "आप रेस्ट रूम से बाहर आ गए. अब ख़तरे का इलाक़ा है."))
        }
        inRest = nowRest
        if (inRest && hp < MAX_HP && ticks % 3 == 0) hp = minOf(MAX_HP, hp + 1)

        // दुश्मन: आगे की चेतावनी और हमला. विमान और रेस्ट रूम सुरक्षित.
        for (e in enemies) {
            if (e.hp <= 0) continue
            val d = e.at - pos
            if (!e.warned && d in 1..120) {
                e.warned = true
                val (sEn, sHi) = side(e.lane)
                out.add(ev("Enemy ahead, $sEn lane.", "आगे दुश्मन है, $sHi लेन में.", "ping", panOf(e.lane)))
            }
            if (e.cooldown > 0) e.cooldown--
            if (e.lane == lane && d in 0..8 && e.cooldown == 0 && !planeImmune(flying, "enemy") && !isRestPos(pos)) {
                hp -= 8
                e.cooldown = 10
                out.add(ev("Enemy hit you! Health $hp.", "दुश्मन ने वार किया! सेहत $hp.", "thud"))
            }
        }
        enemies.removeAll { it.hp <= 0 }

        // मॉन्स्टर: रडार की आवाज़, पीछा, लेन बदलना और हमला
        val m = monster
        if (m != null) {
            val dist = m.at - pos
            if (dist in 1..400 && ticks % 20 == 0) {
                if (dist < 150) out.add(ev("Monster close!", "दानव पास है!", "ping", panOf(m.lane)))
                else out.add(ev("Monster far.", "दानव दूर है.", "ping"))
            }
            if (dist in 9..400 && ticks % 2 == 0) m.at -= 1
            if (ticks % 40 == 0 && rnd.nextInt(3) == 0) m.lane = rnd.nextInt(-1, 2)
            if (m.cooldown > 0) m.cooldown--
            if (m.lane == lane && dist in 0..10 && m.cooldown == 0 && !planeImmune(flying, "monster") && !isRestPos(pos)) {
                hp -= m.dmg
                m.cooldown = 12
                out.add(ev("Monster attacked! Health $hp.", "दानव ने हमला किया! सेहत $hp.", "groan"))
            }
        }

        // लहरें: मैच की शुरुआत में ही, पहले मीटर से. हार्ड में ज़्यादा और पास-पास
        if (pos < goal && pos >= nextWave) {
            enemies.add(WEnemy(WorldGame.nonRestSpawn(pos + 60 + rnd.nextInt(150)), rnd.nextInt(-1, 2)))
            if (hard) enemies.add(WEnemy(WorldGame.nonRestSpawn(pos + 60 + rnd.nextInt(150)), rnd.nextInt(-1, 2)))
            enemies.add(WEnemy(WorldGame.nonRestSpawn(maxOf(0, pos - 60 - rnd.nextInt(150))), rnd.nextInt(-1, 2)))
            waveNo++
            if (hard && waveNo % 10 == 1) out.add(ev("Enemies are coming, keep moving!", "दुश्मन आ रहे हैं, चलते रहिए!", "horn"))
            nextWave = pos + if (hard) HARD_WAVE_STEP else 500
        }

        return finish(out)
    }

    // ----- लॉबी -----
    private fun lobbyStep(dt: Long, out: MutableList<WEvent>) {
        if (hasTaker) takerTick(dt)
        lobbyLeftMs -= dt
        if (lobbyLeftMs <= 0) endLobby(out)
    }

    /** Item Taker: speed आइटम प्रति सेकंड. credit में 1000 = एक आइटम. */
    private fun takerTick(dt: Long) {
        takerCredit += (takerSpeed * dt).toInt()
        while (takerCredit >= 1000) {
            val item = LOBBY_ITEMS.firstOrNull { (takerGot[it] ?: 0) < (takerNeed[it] ?: 0) && (stock[it] ?: 0) > 0 }
            if (item == null) { takerCredit = 0; break }
            takerCredit -= 1000
            takerGot[item] = (takerGot[item] ?: 0) + 1
            addBag(item, 1)
            stock[item] = (stock[item] ?: 0) - 1
        }
    }

    private fun endLobby(out: MutableList<WEvent>) {
        lobbyActive = false
        lobbyLeftMs = 0
        for (k in stock.keys.toList()) stock[k] = 0      // बचा सामान हटा दिया जाता है
        if (hasTaker) {
            val got = LOBBY_ITEMS.filter { (takerGot[it] ?: 0) > 0 }
            if (got.isNotEmpty()) {
                out.add(ev(
                    "Item taker collected: ${got.joinToString(", ") { "${takerGot[it]} ${nm(it).first}" }}.",
                    "आइटम टेकर ने लिया: ${got.joinToString(", ") { "${takerGot[it]} ${nm(it).second}" }}.",
                    "pickup"))
            }
        }
        out.add(ev("The lobby is closed. The match starts now. Good luck.", "लॉबी बंद. खेल अभी शुरू होता है. शुभकामनाएँ.", "horn"))
        if (flying) planeZoneAnn(out)
    }

    /** लॉबी से सामान लेना: पहले आओ, पहले पाओ. स्टॉक तुरंत घटता है. */
    fun lobbyTake(item: WItem, count: Int = 1): List<WEvent> {
        if (!lobbyActive) return listOf(ev("The lobby is closed.", "लॉबी बंद हो चुकी है.", "empty"))
        if (item !in LOBBY_ITEMS) return listOf(ev("Unknown lobby item.", "लॉबी में ऐसी चीज़ नहीं है.", "empty"))
        if (count < 1 || count > LOBBY_TAKE_MAX) return listOf(ev("You can take 1 to $LOBBY_TAKE_MAX at a time.", "एक बार में 1 से $LOBBY_TAKE_MAX तक ले सकते हैं.", "empty"))
        val have = stock[item] ?: 0
        if (have <= 0) return listOf(ev("Stock finished", "स्टॉक ख़त्म", "empty"))
        val n = minOf(count, have)
        stock[item] = have - n
        addBag(item, n)
        val out = arrayListOf(ev("Took $n ${nm(item).first}.", "$n ${nm(item).second} लिए.", "pickup"))
        if (n < count) out.add(ev("Stock finished", "स्टॉक ख़त्म", "empty"))
        return out
    }

    // ----- विमान -----
    fun deployPlane(): List<WEvent> {
        if (over) return emptyList()
        if (flying) return listOf(ev("You are already flying.", "आप पहले से उड़ रहे हैं.", "empty"))
        if (count(WItem.AEROPLANE) <= 0) return listOf(ev("No plane in your bag.", "बैग में कोई विमान नहीं है.", "empty"))
        addBag(WItem.AEROPLANE, -1)
        flying = true
        planeShotDown = false
        lastZone = -1
        if (lobbyActive) return listOf(ev("Plane is ready. It takes off when the match starts.", "विमान तैयार है. खेल शुरू होते ही उड़ान भरेगा.", "spinner"))
        val out = ArrayList<WEvent>()
        planeZoneAnn(out)
        return out
    }

    private fun flyStep(out: MutableList<WEvent>) {
        val prev = pos
        val np = minOf(goal, pos + WorldGame.PLANE_STEP)
        if (np == prev) return
        pos = np
        if (pos / ZONE_LEN != lastZone) planeZoneAnn(out)
        else if (pos / PLANE_POS_EVERY != lastBucket) planePosAnn(out)
        for (e in enemies) {
            if (e.hp > 0 && e.at > prev && e.at <= np) {
                val (lEn, lHi) = side(e.lane)
                planeAnn(out, "Enemy passed below you, $lEn lane.", "दुश्मन आपके नीचे से निकला, $lHi लेन में.", "ping", panOf(e.lane))
            }
        }
    }

    private fun planeZoneAnn(out: MutableList<WEvent>) {
        lastZone = pos / ZONE_LEN
        lastBucket = pos / PLANE_POS_EVERY
        val z = zoneNames(pos)
        val a = (pos / ZONE_LEN) * ZONE_LEN
        val b = a + ZONE_LEN
        val below = enemies.count { it.hp > 0 && it.at >= a && it.at < b }
        planeAnn(out, "Plane over ${z.en}. Direction forward. $below enemies below.", "विमान ${z.hi} के ऊपर. दिशा आगे. नीचे $below दुश्मन.", "ping", 0f)
    }

    private fun planePosAnn(out: MutableList<WEvent>) {
        lastBucket = pos / PLANE_POS_EVERY
        val z = zoneNames(pos)
        planeAnn(out, "Plane at $pos metres, ${z.en}. Direction forward.", "विमान $pos मीटर पर, ${z.hi}. दिशा आगे.", "tick", 0f)
    }

    /** घोषणा: सुनाई जाती है और "दोहराओ" के लिए याद रखी जाती है. */
    private fun planeAnn(out: MutableList<WEvent>, en: String, hi: String, sound: String?, pan: Float) {
        lastAnn = WAnn(en, hi, sound, pan)
        out.add(ev(en, hi, sound, pan))
    }

    fun repeatAnnouncement(): List<WEvent> {
        val la = lastAnn ?: return listOf(ev("Nothing to repeat yet.", "अभी दोहराने के लिए कुछ नहीं है.", "empty"))
        return listOf(ev(la.en, la.hi, la.sound, la.pan))
    }

    fun wherePlane(): List<WEvent> {
        if (!flying) return listOf(ev("You are not in the plane.", "आप विमान में नहीं हैं.", "empty"))
        val z = zoneNames(pos)
        return listOf(ev("Plane at $pos metres, ${z.en}. Direction forward.", "विमान $pos मीटर पर, ${z.hi}. दिशा आगे.", "tick"))
    }

    fun land(): List<WEvent> {
        if (over) return emptyList()
        if (!flying) return listOf(ev("You are not flying.", "आप विमान में नहीं हैं.", "empty"))
        flying = false
        inRest = isRestPos(pos)
        if (inRest) return listOf(ev("You landed in the Rest Room at $pos metres. You are safe here.", "आप $pos मीटर पर रेस्ट रूम में उतरे. यहाँ आप सुरक्षित हैं.", "spinner"))
        val z = zoneNames(pos)
        return listOf(ev("You landed in ${z.en}, at $pos metres. Danger zone.", "आप ${z.hi} में, $pos मीटर पर उतरे. ख़तरे का इलाक़ा है.", "spinner"))
    }

    /** ऑफ़लाइन में कोई दोस्त (teammate) नहीं होता. */
    fun friends(): List<String> = emptyList()

    // ----- लॉबी के बाद की कार्रवाइयाँ (लॉबी के दौरान ये नहीं चलतीं) -----
    private fun blockedInLobby(): Boolean = lobbyActive

    fun forward(): List<WEvent> {
        val out = ArrayList<WEvent>()
        if (over || blockedInLobby()) return out
        if (flying) return listOf(ev("The plane moves on its own. Land to walk.", "विमान अपने-आप चलता है. पैदल चलने के लिए उतरिए.", "empty"))
        if (riding && rnd.nextDouble() < CRASH_CHANCE) {
            hp -= 20
            riding = false
            out.add(ev("Bike crashed! Glass shattered. Health $hp.", "बाइक गिर गई! शीशा टूटा. सेहत $hp.", "crash"))
            return finish(out)
        }
        pos = minOf(goal, pos + if (riding) BIKE_STEP else STEP)
        out.add(if (riding) ev("Bike moving", "बाइक चल रही है", "fuel") else ev("Step", "क़दम", "step"))
        return out
    }

    fun backward(): List<WEvent> {
        if (over || blockedInLobby()) return emptyList()
        if (flying) return listOf(ev("The plane moves on its own. Land to walk.", "विमान अपने-आप चलता है. पैदल चलने के लिए उतरिए.", "empty"))
        riding = false
        pos = maxOf(0, pos - STEP)
        return arrayListOf(ev("Backward", "पीछे"))
    }

    fun turnLeft(): List<WEvent> = turn(-1)
    fun turnRight(): List<WEvent> = turn(1)
    private fun turn(d: Int): List<WEvent> {
        if (over || blockedInLobby()) return emptyList()
        val nl = (lane + d).coerceIn(-1, 1)
        if (nl == lane) return listOf(ev("Lane edge reached", "लेन की आख़िरी हद", "empty"))
        lane = nl
        val (en, hi) = side(lane)
        return listOf(ev("Lane $en", "$hi लेन", "swish", panOf(lane)))
    }

    fun ripPacket(): List<WEvent> {
        if (over) return emptyList()
        if (packet == 1) return listOf(ev("Already open. Load it now.", "पैकेट पहले से खुला है. अब लोड कीजिए."))
        if (count(WItem.MAGAZINE) <= 0) return listOf(ev("No magazine packet.", "कोई मैगज़ीन पैकेट नहीं है.", "empty"))
        addBag(WItem.MAGAZINE, -1)
        packet = 1
        return listOf(ev("Packet ripped open. Now load the magazine.", "पैकेट फाड़ा गया. अब मैगज़ीन लोड कीजिए.", "tick"))
    }

    fun loadMag(): List<WEvent> {
        if (over) return emptyList()
        if (packet != 1) return listOf(ev("Rip a packet first.", "पहले पैकेट फाड़िए.", "empty"))
        mag = MAG
        packet = 0
        return listOf(ev("Magazine loaded, $MAG rounds.", "मैगज़ीन लोड हुई, $MAG गोलियाँ.", "reload"))
    }

    fun fire(): List<WEvent> {
        val out = ArrayList<WEvent>()
        if (over || blockedInLobby()) return out
        if (mag <= 0) return listOf(ev("Click. No bullets. Load a magazine.", "क्लिक. गोली नहीं है. मैगज़ीन लोड कीजिए.", "empty"))
        mag--
        out.add(ev("Shot fired", "गोली चली", "gun"))

        // 1) सबसे पास का दुश्मन इसी लेन में
        val target = enemies.filter { it.hp > 0 && it.lane == lane && (it.at - pos) in 1..FIRE_RANGE }.minByOrNull { it.at - pos }
        if (target != null) {
            target.hp--
            if (target.hp <= 0) out.add(ev("Enemy down", "दुश्मन गिरा", "boom", panOf(lane)))
            else out.add(ev("Enemy hit", "दुश्मन को लगी", "groan", panOf(lane)))
            return out
        }

        // 2) मॉन्स्टर
        val m = monster
        if (m != null && m.lane == lane && (m.at - pos) in 1..FIRE_RANGE) {
            m.hp--
            if (m.hp <= 0) {
                monster = null
                out.add(ev("Monster down!", "दानव गिर गया!", "boom"))
            } else out.add(ev("Monster hit", "दानव को लगी", "groan"))
        }
        return out
    }

    fun grenade(): List<WEvent> {
        if (over || blockedInLobby()) return emptyList()
        if (count(WItem.GRENADE) <= 0) return listOf(ev("No grenade.", "कोई ग्रेनेड नहीं है.", "empty"))
        addBag(WItem.GRENADE, -1)
        var killed = 0
        for (e in enemies) if (e.hp > 0 && (e.at - pos) in 0..30) { e.hp = 0; killed++ }
        val m = monster
        if (m != null && (m.at - pos) in 0..30) {
            m.hp -= 3
            if (m.hp <= 0) monster = null
        }
        return listOf(ev("Grenade exploded. $killed enemies down.", "ग्रेनेड फटा. $killed दुश्मन गिरे.", "boom"))
    }

    fun granite(): List<WEvent> {
        if (over || blockedInLobby()) return emptyList()
        if (count(WItem.GRANITE) <= 0) return listOf(ev("No granite bomb.", "कोई ग्रेनाइट बम नहीं है.", "empty"))
        addBag(WItem.GRANITE, -1)
        granitePending.add(Pair(timeMs + GRANITE_MS, pos))
        return listOf(ev("Granite chain is lit. Stay clear!", "ग्रेनाइट चेन जल गई. दूर हटिए!", "granite_blast"))
    }

    private fun resolveGranite(out: MutableList<WEvent>) {
        if (granitePending.isEmpty()) return
        val due = granitePending.filter { it.first <= timeMs }
        if (due.isEmpty()) return
        granitePending.removeAll { it.first <= timeMs }
        for ((_, center) in due) {
            var killed = 0
            for (e in enemies) if (e.hp > 0 && Math.abs(e.at - center) <= GRANITE_RANGE) { e.hp = 0; killed++ }
            enemies.removeAll { it.hp <= 0 }
            val m = monster
            if (m != null && Math.abs(m.at - center) <= GRANITE_RANGE) { monster = null; killed++ }
            // उड़ता विमान धमाके के दायरे में हो तो गिरता है (अकेली चीज़ जो विमान को छू सकती है)
            if (flying && Math.abs(pos - center) <= GRANITE_RANGE) shootDown(out)
            out.add(ev("Granite blast. $killed down.", "ग्रेनाइट धमाका. $killed गिरे.", "boom"))
        }
    }

    private fun shootDown(out: MutableList<WEvent>) {
        flying = false
        planeShotDown = true
        hp -= PLANE_CRASH_DMG
        out.add(ev("Granite shot your plane down! You crash-landed. Health ${maxOf(0, hp)}.", "ग्रेनाइट ने विमान गिरा दिया! आप क्रैश-लैंड हुए. सेहत ${maxOf(0, hp)}.", "crash"))
    }

    fun knife(): List<WEvent> {
        if (over || blockedInLobby()) return emptyList()
        if (count(WItem.KNIFE) <= 0) return listOf(ev("No knife.", "कोई चाकू नहीं है.", "empty"))
        val e = enemies.firstOrNull { it.hp > 0 && it.lane == lane && (it.at - pos) in 0..5 }
        if (e == null) return listOf(ev("Nothing close enough for the knife.", "चाकू के लिए कोई पास नहीं है."))
        addBag(WItem.KNIFE, -1)
        e.hp = 0
        return listOf(ev("Knife used. Enemy down.", "चाकू चला. दुश्मन गिरा.", "slice"))
    }

    fun medkit(): List<WEvent> {
        if (over) return emptyList()
        if (count(WItem.MEDKIT) <= 0) return listOf(ev("No medkit.", "कोई मेडकिट नहीं है.", "empty"))
        if (hp >= MAX_HP) return listOf(ev("Health is full.", "सेहत पूरी है."))
        addBag(WItem.MEDKIT, -1)
        hp = minOf(MAX_HP, hp + 35)
        return listOf(ev("Medkit used. Health $hp.", "मेडकिट लगाई. सेहत $hp.", "heal"))
    }

    fun zip(): List<WEvent> {
        if (over) return emptyList()
        zipped = true
        return listOf(ev("Bag zipped and locked.", "बैग की चेन बंद और लॉक."))
    }

    fun ride(): List<WEvent> {
        if (over || blockedInLobby()) return emptyList()
        if (flying) return listOf(ev("You are flying. Land first.", "आप विमान में उड़ रहे हैं. पहले उतरिए.", "empty"))
        if (!bikeOwned) return listOf(ev("No bike yet.", "अभी बाइक नहीं है."))
        riding = !riding
        return if (riding) listOf(ev("Bike started", "बाइक स्टार्ट", "fuel")) else listOf(ev("Bike stopped", "बाइक रुकी"))
    }

    private fun finish(out: ArrayList<WEvent>): List<WEvent> {
        if (!over && hp <= 0) {
            hp = 0
            over = true
            won = false
            out.add(ev("You were defeated. Game over.", "आप हार गए. खेल ख़त्म.", "groan"))
        }
        if (!over && pos >= goal) {
            val beaten = (monster == null) && enemies.none { it.hp > 0 }
            if (!hard || beaten) {
                over = true
                won = true
                king = hard
                out.add(
                    if (hard) ev("You are the King of Mumbai! You win.", "आप मुंबई के राजा हैं! आप जीत गए.", "win")
                    else ev("You reached the end. You win!", "आप आख़िर तक पहुँच गए. आप जीत गए!", "win")
                )
            }
        }
        return out
    }

    /** नाम: अंग्रेज़ी और हिंदी (ऑनलाइन इंजन की ITEM_NAME जैसा). */
    private fun nm(i: WItem): Pair<String, String> = when (i) {
        WItem.GRENADE -> Pair("grenade", "ग्रेनेड")
        WItem.KNIFE -> Pair("knife", "चाकू")
        WItem.MEDKIT -> Pair("medkit", "मेडकिट")
        WItem.MAGAZINE -> Pair("magazine packet", "मैगज़ीन पैकेट")
        WItem.GRANITE -> Pair("granite bomb of 38 packets", "ग्रेनाइट बम, 38 पैकेट")
        WItem.AEROPLANE -> Pair("aeroplane", "हवाई जहाज़")
    }

    fun name(i: WItem): String = when (i) {
        WItem.GRENADE -> "grenade / ग्रेनेड"
        WItem.KNIFE -> "knife / चाकू"
        WItem.MEDKIT -> "medkit / मेडकिट"
        WItem.MAGAZINE -> "magazine packet / मैगज़ीन पैकेट"
        WItem.GRANITE -> "granite bomb of 38 packets / ग्रेनाइट बम, 38 पैकेट"
        WItem.AEROPLANE -> "aeroplane / हवाई जहाज़"
    }
}
