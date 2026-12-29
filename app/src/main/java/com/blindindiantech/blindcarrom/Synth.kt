package com.blindindiantech.blindcarrom

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** बिना किसी फ़ाइल के कोड से बनाई गई स्टीरियो आवाज़ें (गोली, चाकू, धमाका, कराह, टाइपिंग, पेट्रोल आदि). */
object Synth {
    const val RATE = 22050
    private val cache = HashMap<String, FloatArray>()
    private val rnd = Random(7)

    private fun n(sec: Double) = (RATE * sec).toInt()
    private fun noise() = rnd.nextFloat() * 2f - 1f

    fun sound(name: String): FloatArray = cache.getOrPut(name) { build2(name) ?: build(name) }

    private fun build(name: String): FloatArray = when (name) {
        "gun" -> { val a = FloatArray(n(0.35)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.6f
                a[i] = (lp * exp(-t * 22) * 1.0 + sin(2 * PI * 90 * t) * exp(-t * 30) * 0.8).toFloat() }; a }
        "reload" -> { val a = FloatArray(n(0.7))
            for (k in listOf(0.0, 0.25, 0.5)) { val s = n(k); for (i in 0 until n(0.06)) if (s + i < a.size) a[s + i] += (noise() * exp(-i / 180.0) * 0.9 + sin(2 * PI * 1800 * i / RATE) * exp(-i / 120.0) * 0.4).toFloat() }; a }
        "empty" -> FloatArray(n(0.08)) { i -> (sin(2 * PI * 1200 * i / RATE) * exp(-i / 200.0) * 0.7).toFloat() }
        "swish" -> { val a = FloatArray(n(0.25)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * (0.15f + 0.5f * (i.toFloat() / a.size))
                a[i] = (lp * sin(PI * i / a.size) * 0.9).toFloat() }; a }
        "slice" -> { val a = FloatArray(n(0.5)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE
                lp += (noise() - lp) * 0.25f
                val swish = lp * (if (t < 0.18) sin(PI * t / 0.18) else 0.0) * 0.8
                val wet = if (t > 0.12) noise() * exp(-(t - 0.12) * 14) * 0.45 * (0.5 + 0.5 * sin(2 * PI * 38 * t)) else 0.0
                a[i] = (swish + wet).toFloat() }; a }
        "splash" -> { val a = FloatArray(n(0.45)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.35f
                a[i] = (lp * exp(-t * 9) * (0.6 + 0.4 * sin(2 * PI * 55 * t)) * 0.9).toFloat() }; a }
        "tick" -> FloatArray(n(0.06)) { i -> (sin(2 * PI * 2400 * i / RATE) * exp(-i / 140.0) * 0.8 + noise() * exp(-i / 60.0) * 0.2).toFloat() }
        "boom" -> { val a = FloatArray(n(1.3)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.12f
                a[i] = (sin(2 * PI * (55 - 25 * t) * t) * exp(-t * 3.2) * 1.0 + lp * exp(-t * 5) * 0.9).toFloat().coerceIn(-1f, 1f) }; a }
        "groan" -> { val a = FloatArray(n(0.7)); var ph = 0.0
            for (i in a.indices) { val t = i.toDouble() / RATE; val f = 130 - 40 * t; ph += 2 * PI * f / RATE
                val env = sin(PI * t / 0.7).coerceAtLeast(0.0)
                val v = (sin(ph) + 0.6 * sin(2 * ph) + 0.5 * sin(3 * ph + 1) + 0.3 * sin(5 * ph)) * 0.3 + noise() * 0.04
                a[i] = (v * env).toFloat() }; a }
        "step" -> { val a = FloatArray(n(0.12)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.2f; a[i] = (lp * exp(-t * 38) * 1.2 + sin(2 * PI * 70 * t) * exp(-t * 40) * 0.5).toFloat() }; a }
        "spinner" -> { val a = FloatArray(n(3.0)); var t = 0.0; var next = 0.0; var gap = 0.05
            val clicks = ArrayList<Int>(); while (t < 2.9) { clicks.add(n(t)); gap *= 1.09; t += gap }
            for (s in clicks) for (i in 0 until n(0.03)) if (s + i < a.size) a[s + i] += (sin(2 * PI * 1500 * i / RATE) * exp(-i / 90.0) * 0.8 + noise() * exp(-i / 50.0) * 0.3).toFloat()
            a }
        "gem" -> { val a = FloatArray(n(0.5))
            for (k in 0..2) { val s = n(0.08 * k); for (i in 0 until n(0.3)) if (s + i < a.size) a[s + i] += (sin(2 * PI * (1400 + 500 * k) * i / RATE) * exp(-i / 2500.0) * 0.5).toFloat() }; a }
        "soul" -> FloatArray(n(0.9)) { i -> val t = i.toDouble() / RATE; (sin(2 * PI * (330 + 40 * sin(2 * PI * 5 * t)) * t) * sin(PI * t / 0.9) * 0.5 + sin(2 * PI * 495 * t) * sin(PI * t / 0.9) * 0.25).toFloat() }
        "ping" -> FloatArray(n(0.1)) { i -> (sin(2 * PI * 1000 * i / RATE) * exp(-i / 700.0) * 0.8).toFloat() }
        "wrench" -> { val a = FloatArray(n(0.5))
            for (k in 0..3) { val s = n(0.12 * k); for (i in 0 until n(0.05)) if (s + i < a.size) a[s + i] += (sin(2 * PI * (2200 + 300 * k) * i / RATE) * exp(-i / 160.0) * 0.6 + noise() * exp(-i / 80.0) * 0.3).toFloat() }; a }
        "hammer" -> FloatArray(n(0.3)) { i -> val t = i.toDouble() / RATE; (sin(2 * PI * 600 * t) * exp(-t * 28) * 0.7 + sin(2 * PI * 1900 * t) * exp(-t * 40) * 0.4 + noise() * exp(-t * 90) * 0.5).toFloat() }
        "drill" -> { val a = FloatArray(n(0.8)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.5f
                a[i] = (lp * (0.5 + 0.5 * sin(2 * PI * 45 * t)) * sin(PI * t / 0.8) * 0.8 + sin(2 * PI * 420 * t) * 0.15 * sin(PI * t / 0.8)).toFloat() }; a }
        "khatpat" -> { val a = FloatArray(n(0.9))
            var t = 0.0; while (t < 0.85) { val s = n(t); val f = if (rnd.nextBoolean()) 3000.0 else 2400.0
                for (i in 0 until n(0.02)) if (s + i < a.size) a[s + i] += (sin(2 * PI * f * i / RATE) * exp(-i / 60.0) * 0.7 + noise() * exp(-i / 30.0) * 0.4).toFloat()
                t += 0.045 + rnd.nextDouble() * 0.04 }
            a }
        "ding" -> FloatArray(n(0.6)) { i -> (sin(2 * PI * 1568 * i / RATE) * exp(-i / 3500.0) * 0.7).toFloat() }
        "fuel" -> { val a = FloatArray(n(1.0)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.07f
                a[i] = (lp * 2.2f * (0.8f + 0.2f * sin(2 * PI * 11 * t).toFloat()) * 0.7f + sin(2 * PI * (350 + 150 * sin(2 * PI * 3 * t)) * t).toFloat() * 0.05f).coerceIn(-1f, 1f) }; a }
        "crash" -> { val a = FloatArray(n(0.8)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.4f
                a[i] = (lp * exp(-t * 6) + sin(2 * PI * 80 * t) * exp(-t * 10) * 0.8 + (if (t > 0.15 && t < 0.2) sin(2 * PI * 2600 * t) * 0.3 else 0.0)).toFloat().coerceIn(-1f, 1f) }; a }
        "horn" -> FloatArray(n(0.5)) { i -> val t = i.toDouble() / RATE; ((sin(2 * PI * 420 * t) + sin(2 * PI * 530 * t)) * 0.3 * sin(PI * t / 0.5)).toFloat() }
        else -> FloatArray(n(0.05))
    }


    // ---------- बेहतर, ज़्यादा असली आवाज़ें ----------
    private fun reson(src: FloatArray, f: Double, bw: Double): FloatArray {
        val r = exp(-PI * bw / RATE); val c = 2 * r * kotlin.math.cos(2 * PI * f / RATE)
        val out = FloatArray(src.size); var y1 = 0.0; var y2 = 0.0
        for (i in src.indices) { val y = src[i] + c * y1 - r * r * y2; out[i] = y.toFloat(); y2 = y1; y1 = y }
        val mx = out.maxOf { abs(it) }.coerceAtLeast(1e-6f)
        for (i in out.indices) out[i] /= mx
        return out
    }
    private fun lowp(src: FloatArray, a: Float): FloatArray { val o = FloatArray(src.size); var y = 0f; for (i in src.indices) { y += (src[i] - y) * a; o[i] = y }; return o }
    private fun echo(src: FloatArray, taps: List<Pair<Double, Float>>): FloatArray {
        val extra = n(taps.maxOf { it.first } + 0.3)
        val o = FloatArray(src.size + extra)
        for (i in src.indices) o[i] += src[i]
        for ((d, g) in taps) { val off = n(d); var lp = 0f; for (i in src.indices) { lp += (src[i] - lp) * 0.3f; o[i + off] += lp * g } }
        return o
    }
    private fun norm(a: FloatArray, peak: Float = 0.9f): FloatArray { val mx = a.maxOf { abs(it) }.coerceAtLeast(1e-6f); for (i in a.indices) a[i] = a[i] / mx * peak; return a }

    private fun build2(name: String): FloatArray? = when (name) {
        "gun" -> {
            val a = FloatArray(n(0.5)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.7f
                val crack = noise() * exp(-t * 90) * 1.0
                val body = lp * exp(-t * 22) * 0.9
                val thump = sin(2 * PI * (110 - 60 * t.coerceAtMost(0.2)) * t) * exp(-t * 18) * 0.9
                a[i] = (crack + body + thump).toFloat() }
            norm(echo(a, listOf(Pair(0.09, 0.35f), Pair(0.21, 0.18f), Pair(0.37, 0.08f))))
        }
        "reload" -> {
            val a = FloatArray(n(1.0))
            fun hit(at: Double, f: Double, len: Double, g: Float) { val s = n(at); for (i in 0 until n(len)) if (s + i < a.size) { val t = i.toDouble() / RATE
                a[s + i] += ((sin(2 * PI * f * t) * 0.6 + noise() * 0.5) * exp(-t / (len / 5)) * g).toFloat() } }
            hit(0.0, 700.0, 0.07, 0.8f); hit(0.12, 300.0, 0.05, 0.6f)   // मैगज़ीन निकली
            hit(0.45, 400.0, 0.08, 0.9f); hit(0.5, 1500.0, 0.03, 0.5f)  // मैगज़ीन लगी
            hit(0.72, 1200.0, 0.06, 0.9f); hit(0.82, 900.0, 0.08, 1.0f) // स्लाइड खींचकर छोड़ी
            norm(a)
        }
        "slice" -> {
            val a = FloatArray(n(0.6)); var hp = 0f; var lpn = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE
                val nz = noise(); hp = nz - lpn; lpn += (nz - lpn) * 0.4f
                val shing = if (t < 0.22) (hp * 0.6 + sin(2 * PI * (2500 + 6000 * t) * t) * 0.35) * sin(PI * t / 0.22) else 0.0
                val wet = if (t > 0.1) noise() * exp(-(t - 0.1) * 9) * 0.5 * (0.5 + 0.5 * sin(2 * PI * 32 * t)) else 0.0
                a[i] = (shing + wet).toFloat() }
            norm(lowp(a, 0.85f).let { l -> FloatArray(a.size) { k -> a[k] * 0.7f + l[k] * 0.3f } })
        }
        "splash" -> {
            val a = FloatArray(n(0.6)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.25f; a[i] = (lp * exp(-t * 7) * 0.8).toFloat() }
            for (k in 0..6) { val s = n(0.04 + k * 0.05 + rnd.nextDouble() * 0.03); for (i in 0 until n(0.05)) if (s + i < a.size) a[s + i] += (sin(2 * PI * (300 + 700 * i.toDouble() / n(0.05)) * i / RATE) * exp(-i / 300.0) * 0.4).toFloat() }
            norm(a)
        }
        "boom" -> {
            val a = FloatArray(n(2.0)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; val cut = (0.35 * exp(-t * 3.0) + 0.02).toFloat(); lp += (noise() - lp) * cut
                val sub = sin(2 * PI * (62 - 28 * t.coerceAtMost(1.0)) * t) * exp(-t * 2.4)
                val deb = if (t > 0.25 && rnd.nextInt(900) == 0) noise() * 0.8 else 0.0
                a[i] = (sub * 1.0 + lp * exp(-t * 3.5) * 1.6 + deb * exp(-t * 2)).toFloat() }
            norm(echo(a, listOf(Pair(0.18, 0.4f), Pair(0.4, 0.22f))), 0.95f)
        }
        "groan" -> {
            val len = n(0.9); val src = FloatArray(len); var ph = 0.0
            for (i in 0 until len) { val t = i.toDouble() / RATE
                val f0 = (125 - 35 * t) * (1 + 0.025 * sin(2 * PI * 5.5 * t)); ph += f0 / RATE; val saw = 2 * (ph - kotlin.math.floor(ph + 0.5))
                src[i] = (saw * 0.9 + noise() * 0.12).toFloat() }
            val f1 = reson(src, 620.0, 90.0); val f2 = reson(src, 1150.0, 130.0); val f3 = reson(src, 2500.0, 200.0)
            val o = FloatArray(len)
            for (i in 0 until len) { val t = i.toDouble() / RATE; val env = (sin(PI * t / 0.9).coerceAtLeast(0.0) * (0.4 + 0.6 * exp(-t * 1.5))).toFloat()
                o[i] = (f1[i] * 0.6f + f2[i] * 0.35f + f3[i] * 0.1f) * env }
            norm(o, 0.8f)
        }
        "step" -> {
            val a = FloatArray(n(0.16)); var lp = 0f
            for (i in a.indices) { val t = i.toDouble() / RATE; lp += (noise() - lp) * 0.18f
                a[i] = (lp * exp(-t * 34) * 1.3 + sin(2 * PI * 85 * t) * exp(-t * 45) * 0.6 + (if (t in 0.07..0.12) noise() * 0.25 * exp(-(t - 0.07) * 60) else 0.0)).toFloat() }
            norm(a, 0.8f)
        }
        "pin" -> FloatArray(n(0.35)) { i -> val t = i.toDouble() / RATE; (sin(2 * PI * 3600 * t) * exp(-t * 28) * 0.7 + sin(2 * PI * 5200 * t) * exp(-t * 45) * 0.4 + (if (t > 0.12 && t < 0.15) noise() * 0.5 else 0.0)).toFloat() }
        "mine" -> FloatArray(n(0.3)) { i -> val t = i.toDouble() / RATE; (sin(2 * PI * 700 * t) * exp(-t * 40) * 0.8 + (if (t > 0.12) sin(2 * PI * 950 * t) * exp(-(t - 0.12) * 40) * 0.8 else 0.0)).toFloat() }
        "pickup" -> FloatArray(n(0.45)) { i -> val t = i.toDouble() / RATE; val f = if (t < 0.12) 660.0 else if (t < 0.24) 880.0 else 1320.0; (sin(2 * PI * f * t) * exp(-(t % 0.12) * 14) * 0.6).toFloat() }
        "heal" -> FloatArray(n(0.7)) { i -> val t = i.toDouble() / RATE; ((sin(2 * PI * 523 * t) + sin(2 * PI * 659 * t) * 0.8 + sin(2 * PI * 784 * t) * 0.6) * exp(-t * 4) * 0.25).toFloat() }
        "beep" -> FloatArray(n(0.14)) { i -> val t = i.toDouble() / RATE; (sin(2 * PI * 880 * t) * sin(PI * t / 0.14) * 0.7).toFloat() }
        "thud" -> FloatArray(n(0.2)) { i -> val t = i.toDouble() / RATE; (sin(2 * PI * 60 * t) * exp(-t * 22) * 0.9 + noise() * exp(-t * 60) * 0.3).toFloat() }
        else -> null
    }

    /** pan -1 बायाँ, +1 दायाँ. vol 0..1. rate: ऊँचाई बदलने के लिए (1 = सामान्य, <1 धीमा/मोटा). */
    fun play(name: String, pan: Float = 0f, vol: Float = 1f, rate: Float = 1f) {
        if (!Fx.soundOn || vol <= 0.01f) return
        // अगर इस नाम की असली फ़ाइल (res/raw) लोड है तो वही बजाओ, वरना नीचे की बनी हुई आवाज़
        if (Sfx.has(name)) {
            val l = vol * (if (pan > 0) 1f - pan * 0.9f else 1f)
            val r = vol * (if (pan < 0) 1f + pan * 0.9f else 1f)
            Sfx.playLR(name, l, r, rate)
            return
        }
        Thread {
            try {
                val src = sound(name)
                val len = (src.size / rate).toInt().coerceAtLeast(1)
                val l = vol * (if (pan > 0) 1f - pan * 0.9f else 1f)
                val r = vol * (if (pan < 0) 1f + pan * 0.9f else 1f)
                val buf = ShortArray(len * 2)
                for (i in 0 until len) {
                    val v = src[(i * rate).toInt().coerceAtMost(src.size - 1)]
                    buf[2 * i] = (v * l * 30000f).coerceIn(-32000f, 32000f).toInt().toShort()
                    buf[2 * i + 1] = (v * r * 30000f).coerceIn(-32000f, 32000f).toInt().toShort()
                }
                val tr = try { AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setBufferSizeInBytes(buf.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                tr.write(buf, 0, buf.size)
                tr.play()
                Thread.sleep(len * 1000L / RATE + 80)
                tr.release()
            } catch (e: Exception) { android.util.Log.e("Synth", "play failed", e) }
        }.start()
    }

    fun lengthMs(name: String): Long = sound(name).size * 1000L / RATE
}

/** लगातार चलने वाली गाड़ी की आवाज़: इंजन की गड़गड़ाहट + बाएँ/दाएँ पहियों की सतह की आवाज़ (स्टीरियो). */
class DriveAudio {
    @Volatile var rpm = 0f            // 0..1
    @Volatile var load = 0f           // 0..1 (गैस)
    @Volatile var speed = 0f          // 0..1
    @Volatile var surfL = 0           // 0 सड़क, 1 कंकड़/किनारा, 2 घास/कच्चा, 3 रंबल पट्टी
    @Volatile var surfR = 0
    @Volatile var on = false
    private var thread: Thread? = null
    private var track: AudioTrack? = null

    fun start() {
        if (on) return
        on = true
        thread = Thread {
            val chunk = 1024
            val minBuf = AudioTrack.getMinBufferSize(Synth.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val tr = try { AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Synth.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(maxOf(minBuf, chunk * 8)).setTransferMode(AudioTrack.MODE_STREAM).build().also { it.play() }
            } catch (e: Exception) { android.util.Log.e("DriveAudio", "AudioTrack failed", e); on = false; return@Thread }
            track = tr
            var ph1 = 0.0; var ph2 = 0.0; var lpL = 0f; var lpR = 0f; var rumble = 0.0
            val r = Random(3)
            val buf = ShortArray(chunk * 2)
            while (on) {
                val rp = rpm; val ld = load; val sp = speed
                val f = 38.0 + 140.0 * rp
                val ev = if (Fx.soundOn) 1f else 0f
                for (i in 0 until chunk) {
                    ph1 += 2 * PI * f / Synth.RATE; ph2 += 2 * PI * f * 2.02 / Synth.RATE
                    val pulse = 0.55 + 0.45 * sin(ph1 * 0.5)               // फट-फट जैसी धड़कन
                    val eng = (sin(ph1) + 0.55 * sin(ph1 * 2) + 0.35 * sin(ph2) + 0.2 * sin(ph1 * 3)) * pulse * (0.18 + 0.22 * ld) * (0.5 + 0.5 * rp)
                    val nl = r.nextFloat() * 2 - 1; val nr = r.nextFloat() * 2 - 1
                    val aL = when (surfL) { 1 -> 0.55f; 2 -> 0.3f; 3 -> 0.7f; else -> 0.12f }
                    val aR = when (surfR) { 1 -> 0.55f; 2 -> 0.3f; 3 -> 0.7f; else -> 0.12f }
                    lpL += (nl - lpL) * aL; lpR += (nr - lpR) * aR
                    rumble += 2 * PI * (if (sp > 0.02f) (14.0 + 60.0 * sp) else 0.0) / Synth.RATE
                    val rb = if (surfL == 3 || surfR == 3) sin(rumble) * 0.25 else 0.0
                    val tl = lpL * sp * (if (surfL == 0) 0.35f else 0.8f) + (if (surfL == 3) rb.toFloat() * sp else 0f)
                    val tr2 = lpR * sp * (if (surfR == 0) 0.35f else 0.8f) + (if (surfR == 3) rb.toFloat() * sp else 0f)
                    buf[2 * i] = ((eng * 0.8 + tl * 0.45) * 24000 * ev).toInt().coerceIn(-32000, 32000).toShort()
                    buf[2 * i + 1] = ((eng * 0.8 + tr2 * 0.45) * 24000 * ev).toInt().coerceIn(-32000, 32000).toShort()
                }
                try { tr.write(buf, 0, buf.size) } catch (e: Exception) { android.util.Log.e("DriveAudio", "write failed", e); break }
            }
            try { tr.stop(); tr.release() } catch (e: Exception) { android.util.Log.e("Synth", "play failed", e) }
        }.also { it.start() }
    }

    fun stop() { on = false }
}
