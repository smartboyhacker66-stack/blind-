package com.blindindiantech.blindcarrom

import kotlin.random.Random

/**
 * "The World of Glory" का खेल-तर्क. इसमें Android का कोई इस्तेमाल नहीं, इसलिए यह अकेले भी जाँचा जा सकता है.
 * हर कार्रवाई (आगे, फ़ायर, लूट...) और हर tick घटनाओं की सूची लौटाता है. UI उन्हें बोलती है और आवाज़ बजाती है.
 * दोनों भाषाएँ (en, hi) घटना में पहले से हैं.
 */
class WEvent(val en: String, val hi: String, val sound: String? = null, val pan: Float = 0f)

enum class WItem { GRENADE, KNIFE, MEDKIT, MAGAZINE }

/** घर: side -1 = बाएँ, +1 = दाएँ. सोया डाकू हो सकता है, बाइक या लूट हो सकती है. */
class WHouse(val at: Int, val side: Int) {
    var daku = false
    var dakuAwake = false
    var followLeft = 0
    var deadlineMs = 0L
    var looted = false
    var bike = false
    var announced = false
    var farAnnounced = false
    val loot = ArrayList<Pair<WItem, Int>>()
}

class WEnemy(val at: Int, val lane: Int) {
    var hp = 2
    var cooldown = 0
    var warned = false
}

class WMonster(var at: Int, var lane: Int, var hp: Int, val dmg: Int) {
    var cooldown = 0
    var moveTick = 0
}

class WorldGame(val hard: Boolean, seed: Long = System.nanoTime()) {
    companion object {
        const val GOAL = 3000          // मीटर: यहाँ तक पहुँचना
        const val SAFE = 1000          // Kings of Mumbai: शुरू के इतने मीटर बिना दुश्मन के
        const val HARD_GOAL = 8000     // Kings of Mumbai: 8 km तक
        const val HARD_WAVE_STEP = 15  // Kings of Mumbai: हर 20 मीटर पर दुश्मन
        const val REST_EVERY = 1000    // हर इतने मीटर पर रेस्ट रूम
        const val REST_LEN = 500       // रेस्ट रूम की लंबाई
        const val MAG = 8              // एक मैगज़ीन में गोलियाँ
        const val STEP = 5             // पैदल एक क़दम (मीटर)
        const val BIKE_STEP = 15       // बाइक पर एक दबाव
        const val FIRE_RANGE = 40      // गोली कितनी दूर तक
        const val HOUSE_RANGE = 25     // डाकू वाले घर के कितना पास होने पर गोली असर करे
        const val LOOT_RANGE = 15      // घर से कितनी दूर से लूट सकते हैं
        const val GAP_MS = 1500L       // डाकू के बाद वाली गोलियों के बीच अधिकतम समय
        const val MAX_HP = 100
        const val CRASH_CHANCE = 0.03  // बाइक चलाते समय हर क़दम पर दुर्घटना का मौक़ा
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
    val houses = ArrayList<WHouse>()
    val enemies = ArrayList<WEnemy>()
    var monster: WMonster? = null

    private val goal = if (hard) HARD_GOAL else GOAL
    private var nextHouse = if (hard) 5 else 90
    private var nextWave = if (hard) SAFE + 60 else 400
    private var waveNo = 0
    private var ticks = 0

    init {
        bag[WItem.MAGAZINE] = 4        // खाली बैग मिलता है, पर चार मैगज़ीन पैकेट ज़रूर; गन पहले से हाथ में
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

        // सोए डाकू की समय-सीमा: बीच में रुके तो डाकू मार देता है
        for (h in houses) {
            if (h.daku && h.dakuAwake && timeMs > h.deadlineMs) {
                hp = 0
                out.add(ev("The daku attacked you. You paused too long.", "डाकू ने हमला कर दिया. आप देर तक रुके रहे.", "groan"))
                return finish(out)
            }
        }

        // रेस्ट रूम: 1 km के बाद हर जगह, 500 मीटर का क्षेत्र
        val nowRest = pos >= REST_EVERY && (pos % REST_EVERY) < REST_LEN
        if (nowRest && !inRest) out.add(ev("Rest room. Calm music. You can heal here.", "रेस्ट रूम. शांत धुन बज रही है. यहाँ आप आराम से ठीक हो सकते हैं.", "heal"))
        if (!nowRest && inRest) out.add(ev("You left the rest room. Danger zone again.", "आप रेस्ट रूम से बाहर आ गए. अब ख़तरे का इलाक़ा है."))
        inRest = nowRest
        if (inRest && hp < MAX_HP && ticks % 3 == 0) hp = minOf(MAX_HP, hp + 1)

        // दुश्मन: आगे की चेतावनी और हमला
        for (e in enemies) {
            if (e.hp <= 0) continue
            val d = e.at - pos
            if (!e.warned && d in 1..120) {
                e.warned = true
                val (sEn, sHi) = side(e.lane)
                out.add(ev("Enemy ahead, $sEn lane.", "आगे दुश्मन है, $sHi लेन में.", "ping", panOf(e.lane)))
            }
            if (e.cooldown > 0) e.cooldown--
            if (e.lane == lane && d in 0..8 && e.cooldown == 0) {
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
            if (m.lane == lane && dist in 0..10 && m.cooldown == 0) {
                hp -= m.dmg
                m.cooldown = 12
                out.add(ev("Monster attacked! Health $hp.", "दानव ने हमला किया! सेहत $hp.", "groan"))
            }
        }

        // हार्ड नक़्शा: लहरों में दुश्मन. आसान नक़्शे में कम और धीरे.
        if (pos < goal && pos >= nextWave) {
            enemies.add(WEnemy(pos + 60 + rnd.nextInt(150), rnd.nextInt(-1, 2)))
            if (hard) enemies.add(WEnemy(pos + 60 + rnd.nextInt(150), rnd.nextInt(-1, 2)))
            waveNo++
            if (hard && waveNo % 10 == 1) out.add(ev("Enemies are coming, keep moving!", "दुश्मन आ रहे हैं, चलते रहिए!", "horn"))
            nextWave = pos + if (hard) HARD_WAVE_STEP else 500
        }

        return finish(out)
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

    fun forward(): List<WEvent> {
        val out = ArrayList<WEvent>()
        if (over) return out
        if (riding && rnd.nextDouble() < CRASH_CHANCE) {
            hp -= 20
            riding = false
            out.add(ev("Bike crashed! Glass shattered. Health $hp.", "बाइक गिर गई! शीशा टूटा. सेहत $hp.", "crash"))
            return finish(out)
        }
        pos = minOf(goal, pos + if (riding) BIKE_STEP else STEP)
        out.add(if (riding) ev("Bike moving", "बाइक चल रही है", "fuel") else ev("Step", "क़दम", "step"))
        // आगे के घर तय करना (नए घर हमेशा आगे पैदा होते हैं)
        while (nextHouse < pos + 600) {
            spawnHouse(nextHouse)
            nextHouse += if (hard) 25 + rnd.nextInt(40) else 150 + rnd.nextInt(120)
        }
        for (h in houses) {
            val d = h.at - pos
            if (!h.farAnnounced && d in 41..120) {
                h.farAnnounced = true
                val m = d / 10 * 10
                val (en, hi) = if (h.side < 0) Pair("House on your left, about $m meters ahead", "बाएँ में घर है, लगभग $m मीटर आगे") else Pair("House on your right, about $m meters ahead", "दाएँ में घर है, लगभग $m मीटर आगे")
                out.add(ev(en, hi, "ping", h.side * 0.9f))
            }
            if (!h.announced && d in 0..40) {
                h.announced = true
                val (en, hi) = if (h.side < 0) Pair("House on your left, close", "बाएँ में घर, बिल्कुल पास") else Pair("House on your right, close", "दाएँ में घर, बिल्कुल पास")
                out.add(ev(en, hi, "ping", h.side * 0.9f))
            }
        }
        return out
    }

    fun backward(): List<WEvent> {
        if (over) return emptyList()
        riding = false
        pos = maxOf(0, pos - STEP)
        return listOf(ev("Backward", "पीछे"))
    }

    fun turnLeft(): List<WEvent> = turn(-1)
    fun turnRight(): List<WEvent> = turn(1)
    private fun turn(d: Int): List<WEvent> {
        if (over) return emptyList()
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
        if (over) return out
        if (mag <= 0) return listOf(ev("Click. No bullets. Load a magazine.", "क्लिक. गोली नहीं है. मैगज़ीन लोड कीजिए.", "empty"))
        mag--
        out.add(ev("Shot fired", "गोली चली", "gun"))

        // 1) सोया डाकू: उसी लेन के घर के पास हो तो पहले उसी पर असर
        for (h in houses) {
            if (!h.daku || h.side != lane || Math.abs(h.at - pos) > HOUSE_RANGE) continue
            if (!h.dakuAwake) {
                h.dakuAwake = true
                h.followLeft = 2
                h.deadlineMs = timeMs + GAP_MS
                out.add(ev("Daku woke up! Fire fast, two more shots!", "डाकू जाग गया! जल्दी-जल्दी दो और गोलियाँ चलाइए!", "groan"))
            } else {
                h.followLeft--
                if (h.followLeft <= 0) {
                    h.daku = false
                    h.dakuAwake = false
                    out.add(ev("Daku down!", "डाकू गिर गया!", "boom"))
                } else {
                    h.deadlineMs = timeMs + GAP_MS
                    out.add(ev("Keep firing!", "और चलाइए!", "gun"))
                }
            }
            return out
        }

        // 2) सबसे पास का दुश्मन इसी लेन में
        val target = enemies.filter { it.hp > 0 && it.lane == lane && (it.at - pos) in 1..FIRE_RANGE }.minByOrNull { it.at - pos }
        if (target != null) {
            target.hp--
            if (target.hp <= 0) out.add(ev("Enemy down", "दुश्मन गिरा", "boom", panOf(lane)))
            else out.add(ev("Enemy hit", "दुश्मन को लगी", "groan", panOf(lane)))
            return out
        }

        // 3) मॉन्स्टर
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
        if (over) return emptyList()
        if (count(WItem.GRENADE) <= 0) return listOf(ev("No grenade.", "कोई ग्रेनेड नहीं है.", "empty"))
        addBag(WItem.GRENADE, -1)
        var killed = 0
        for (e in enemies) if (e.hp > 0 && (e.at - pos) in 0..30) { e.hp = 0; killed++ }
        val m = monster
        if (m != null && (m.at - pos) in 0..30) {
            m.hp -= 3
            if (m.hp <= 0) monster = null
        }
        for (h in houses) if (h.daku && (h.at - pos) in 0..30) { h.daku = false; h.dakuAwake = false }
        return listOf(ev("Grenade exploded. $killed enemies down.", "ग्रेनेड फटा. $killed दुश्मन गिरे.", "boom"))
    }

    fun knife(): List<WEvent> {
        if (over) return emptyList()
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
        return listOf(ev("Bag zipped and locked.", "बैग की चेन बंद और लॉक.", "click"))
    }

    /** घर के पास लूट: डाकू जीवित हो तो नहीं, वरना सामान बैग में. */
    fun loot(): List<WEvent> {
        if (over) return emptyList()
        val h = houses.firstOrNull { Math.abs(it.at - pos) <= LOOT_RANGE && !it.looted } ?: return listOf(ev("No house here.", "यहाँ कोई घर नहीं है."))
        if (h.daku) return listOf(ev("A daku is sleeping here. Wake and clear him first.", "यहाँ एक डाकू सो रहा है. पहले उसे हटाइए.", "groan"))
        h.looted = true
        zipped = false
        val names = ArrayList<String>()
        for ((item, n) in h.loot) {
            addBag(item, n)
            names.add("$n ${name(item)}")
        }
        if (h.bike) { bikeOwned = true; names.add("bike / बाइक") }
        val out = ArrayList<WEvent>()
        if (names.isEmpty()) out.add(ev("House is empty.", "घर ख़ाली है.", "click"))
        else out.add(ev("Found: ${names.joinToString(", ")}", "मिला: ${names.joinToString(", ")}", "pickup"))
        return out
    }

    fun ride(): List<WEvent> {
        if (over) return emptyList()
        if (!bikeOwned) return listOf(ev("No bike yet.", "अभी बाइक नहीं है."))
        riding = !riding
        return if (riding) listOf(ev("Bike started", "बाइक स्टार्ट", "fuel")) else listOf(ev("Bike stopped", "बाइक रुकी"))
    }

    fun name(i: WItem): String = when (i) {
        WItem.GRENADE -> "grenade / ग्रेनेड"
        WItem.KNIFE -> "knife / चाकू"
        WItem.MEDKIT -> "medkit / मेडकिट"
        WItem.MAGAZINE -> "magazine packet / मैगज़ीन पैकेट"
    }

    private fun spawnHouse(at: Int) {
        if (at >= goal - 100) return
        if (at % REST_EVERY < REST_LEN && at >= REST_EVERY) return
        val h = WHouse(at, if (rnd.nextBoolean()) -1 else 1)
        val r = rnd.nextInt(100)
        // कुंबई नक़्शा (हार्ड): ज़्यादा सामान, कम ख़ाली घर. आसान नक़्शा पुराने जैसा.
        val emptyBelow = if (hard) 10 else 25
        val daku = if (hard) 40 else 55
        if (r < emptyBelow) { /* ख़ाली */ }
        else if (r < daku) h.daku = true
        else {
            val g = if (hard) 70 else 40; val k = if (hard) 50 else 30
            val m = if (hard) 60 else 40; val mg = if (hard) 80 else 50
            if (rnd.nextInt(100) < g) h.loot.add(WItem.GRENADE to rnd.nextInt(1, 3))
            if (rnd.nextInt(100) < k) h.loot.add(WItem.KNIFE to 1)
            if (rnd.nextInt(100) < m) h.loot.add(WItem.MEDKIT to rnd.nextInt(1, 3))
            if (rnd.nextInt(100) < mg) h.loot.add(WItem.MAGAZINE to rnd.nextInt(1, 3))
        }
        h.bike = rnd.nextInt(100) < 12
        if (hard && at < SAFE) h.daku = false
        houses.add(h)
    }
}
