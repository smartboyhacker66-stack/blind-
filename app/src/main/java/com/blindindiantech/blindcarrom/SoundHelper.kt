package com.blindindiantech.blindcarrom

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import kotlin.math.PI
import kotlin.math.sin

data class Tone(val freq: Double, val ms: Int, val vol: Float = 1f)

object SoundHelper {
    private const val RATE = 22050

    fun play(vararg tones: Tone) {
        if (!Fx.soundOn) return
        Thread {
            for (t in tones) playOne(t)
        }.start()
    }

    private fun playOne(t: Tone) {
        try {
            val n = RATE * t.ms / 1000
            val buf = ShortArray(n)
            val fade = RATE / 200
            for (i in 0 until n) {
                var env = 1.0
                if (i < fade) env = i.toDouble() / fade
                if (i > n - fade) env = (n - i).toDouble() / fade
                val v = sin(2 * PI * t.freq * i / RATE) * env * t.vol * 0.8
                buf[i] = (v * Short.MAX_VALUE).toInt().toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(n * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(buf, 0, n)
            track.play()
            Thread.sleep(t.ms.toLong() + 40)
            track.release()
        } catch (e: Exception) {
        }
    }
}


/** res/raw की आवाज़ें चलाने के लिए. */
object Sfx {
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()

    private val names = listOf(
        "bike_idle", "bike_rev", "bike_sprint", "bike_brake", "bike_horn", "bike_crash", "bike_boost", "bike_puncture", "bike_blast", "bike_finish",
        "ambulance_siren_wail", "ambulance_siren_yelp", "ambulance_horn", "ambulance_dispatch_radio", "ambulance_knock_door", "ambulance_gate_open", "ambulance_brake", "ambulance_drive_away",
        "ambulance_call_ring", "ambulance_footsteps", "ambulance_door_open", "ambulance_door_close", "ambulance_stretcher_wheels", "ambulance_stretcher_load", "coin_hit", "striker_hit", "wall_hit", "pocket", "queen_pocket", "queen_cover",
        "bus_engine_start", "bus_engine_loop", "bus_brake", "bus_door_open", "bus_door_close", "bus_horn", "bus_pothole", "bus_breaker", "bus_cow", "bus_police_whistle", "bus_complaint", "bus_coin", "bus_packet_tear", "bus_box_drop", "bus_paper_tear",
        "traffic_car_approach", "traffic_car_pass", "traffic_horn_short", "traffic_horn_double", "traffic_indicator", "traffic_signal_beep",
        "turn_warning_tone", "accident_crash", "speed_breaker_bump", "bus_brake_signal", "bus_passenger_complaint", "bus_stop_chime",
        "win", "coin_return", "turn_change", "startup",
        "ui_ai", "ui_local", "ui_support", "ui_rules", "ui_back", "ui_start",
        "ui_striker_left", "ui_striker_right", "ui_aim_left", "ui_aim_right",
        "ui_power_up", "ui_power_down", "ui_info", "ui_shoot", "ui_score", "ui_exit",
        "ui_straight", "ui_center", "ui_fine", "ui_next_coin", "ui_skip", "ui_fx", "ui_settings",
        "ui_coach", "ui_hint", "ui_apply", "ui_tutorial", "ui_demo",
        "net_wait", "net_connected",
        "train_motor", "train_hum", "train_cruise", "train_cruise_hi", "train_accel", "train_decel",
        "train_brake_loop", "train_brake_clunk", "train_brake_hiss", "train_start",
        "train_jerk1", "train_jerk2", "train_jerk3", "train_jerk4", "train_jerk5",
        "train_horn", "train_whistle", "train_bell", "train_door_open", "train_door_close",
        "train_approach", "train_arrive", "train_penalty", "train_phone", "train_pass",
        "train_pa", "train_signal_green", "train_signal_red", "train_points", "train_rush", "train_crowd",
        "train_engine_on", "train_engine_off", "train_fan_on", "train_fan_off", "train_ac_on", "train_ac_off",
        "road_bridge_creak", "road_bridge_break", "app_open_door", "coin_toss", "cash_register", "fuel_pump", "loud_engine_blast", "slap_sound", "engine_sputter", "heavy_bike_crash", "brass_bell", "wrench_turning", "hammer_strike", "pneumatic_drill", "engine_rev_success", "wood_place", "stone_mine", "tyre_squeal", "wall_tak", "veh_vip_super_bike",
        "veh_bike_sprint", "veh_bike_cruiser", "veh_bike_nimble", "veh_car_sedan", "veh_car_sport", "veh_car_heavy",
        "eng_fast_on", "eng_fast_off", "eng_fast_loop", "eng_heavy_on", "eng_heavy_off", "eng_heavy_loop",
        "eng_super_on", "eng_super_off", "eng_super_loop",
        "ding", "empty", "gem", "horn", "spinner", "step", "swish", "thud",
        "gun", "reload", "slice", "splash", "boom", "groan", "pickup", "beep", "soul",
        "granite_blast",
        "crash", "drill", "fuel", "hammer", "heal",
        "khatpat", "mine", "pin", "ping", "route_central_ghatkopar_en", "route_central_ghatkopar_hi",
        "route_harbour_goregaon_en", "route_harbour_goregaon_hi", "route_harbour_panvel_en", "route_harbour_panvel_hi", "route_rajdhani_en", "route_rajdhani_hi",
        "route_transharbour_panvel_en", "route_transharbour_panvel_hi", "route_transharbour_vashi_en", "route_transharbour_vashi_hi", "tick", "wrench",
                "air_brake", "air_wind_loop", "auto_horn", "beacon_loop", "blade_loop", "blade_scrape", "brake", "bump", "bush_rustle", "cable_snap", "car_crush", "car_pass", "chai_pour", "chain_rattle_loop", "chopper_loop", "cliff_fall", "cliff_wind_loop", "coins", "cow_moo", "crane_motor", "crowd_cheer", "crowd_loop", "door_close", "door_open", "engine_loop", "engine_rev", "engine_start", "engine_stop", "game_over", "gear_shift", "heart_monitor", "hook_clank", "horn_reply", "hydraulic", "jeep_hum_loop", "jet_idle_loop", "kids_chatter_loop", "kids_cheer", "kids_noise", "lane_change", "metal_creak", "meter_ding", "mud_loop", "night_crickets_loop", "nitro", "overload_beep", "pedestrian_shout", "police_radio", "police_siren", "radar_beep", "radio_click", "ramp_hit", "ramp_thud", "river_loop", "rock_hit", "rumble_strip", "salt_spread", "school_bell", "searchlight", "siren_loop", "skid", "slosh_loop", "snow_thud", "sonar_ping", "steer", "street_loop", "tilt_alarm_loop", "truck_horn", "turn_chime", "tyre_screech", "tyre_thud", "valve_hiss", "warning_beep", "water_splash", "wheel_spin", "winch", "winch_loop", "zone_chime",
                "taxi_crash", "taxi_engine_idle", "taxi_fuel_alert", "taxi_horn", "taxi_indicator", "taxi_meter_tick", "taxi_pit_fill", "taxi_rain", "taxi_rev", "taxi_ride_chime", "taxi_screech", "taxi_siren", "taxi_speedbump",
        "bus_board_ding", "bus_passenger_talk", "bus_rain", "eng_car_heavy", "eng_car_petrol", "eng_car_sedan", "eng_car_sport", "eng_vip_super_bike",
    )

    fun init(context: Context) {
        if (pool != null) return
        val app = context.applicationContext
        val p = SoundPool.Builder()
            .setMaxStreams(10)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        p.setOnLoadCompleteListener { _, sample, status -> if (status == 0) onSampleLoaded(sample) }
        for (n in names) {
            val res = app.resources.getIdentifier(n, "raw", app.packageName)
            if (res != 0) ids[n] = p.load(app, res, 1)
        }
        pool = p
    }

    private class PendingLoop(val token: Int, val sample: Int, val left: Float, val right: Float, val rate: Float)
    private val loadedSamples = HashSet<Int>()
    private val pendingLoops = ArrayList<PendingLoop>()
    private val tokenToStream = HashMap<Int, Int>()
    private var nextToken = -1

    private fun onSampleLoaded(sample: Int) {
        loadedSamples.add(sample)
        val it = pendingLoops.iterator()
        while (it.hasNext()) {
            val p = it.next()
            if (p.sample == sample) {
                it.remove()
                tokenToStream[p.token] = try { pool?.play(p.sample, p.left, p.right, 1, -1, p.rate) ?: 0 } catch (e: Exception) { 0 }
            }
        }
    }

    /** Loop start. If the sample is still loading, it starts on load and a negative token is returned. */
    private fun startLoop(sample: Int, left: Float, right: Float, rate: Float): Int {
        if (loadedSamples.contains(sample)) {
            return try { pool?.play(sample, left, right, 1, -1, rate) ?: 0 } catch (e: Exception) { 0 }
        }
        val token = nextToken--
        pendingLoops.add(PendingLoop(token, sample, left, right, rate))
        return token
    }

    private fun resolve(id: Int): Int = if (id >= 0) id else (tokenToStream[id] ?: 0)

    private fun cancelPending(id: Int) {
        if (id >= 0) return
        pendingLoops.removeAll { it.token == id }
        tokenToStream.remove(id)
    }
    fun play(name: String, volume: Float = 1f) = playPan(name, volume, volume)

    /** क्या इस नाम की फ़ाइल लोड हो चुकी है (तब Synth की जगह यही बजेगी). */
    fun has(name: String): Boolean = ids.containsKey(name)

    /** लगातार दोहराई जाने वाली आवाज़. लौटाया गया मान stop() में देना है. */
    fun playLoop(name: String, volume: Float = 0.6f): Int {
        if (!Fx.soundOn) return 0
        val id = ids[name] ?: return 0
        return startLoop(id, volume, volume, 1f)
    }

    /** चाल के हिसाब से ऊँचाई बदलकर एक बार चलाना. */
    fun playRate(name: String, volume: Float, rate: Float) {
        if (!Fx.soundOn) return
        val id = ids[name] ?: return
        try { pool?.play(id, volume, volume, 1, 0, rate.coerceIn(0.5f, 2f)) } catch (e: Exception) { }
    }

    fun playLoopRate(name: String, volume: Float, rate: Float): Int {
        if (!Fx.soundOn) return 0
        val id = ids[name] ?: return 0
        return startLoop(id, volume, volume, rate.coerceIn(0.5f, 2f))
    }

    fun playLR(name: String, left: Float, right: Float, rate: Float): Int {
        if (!Fx.soundOn) return 0
        val id = ids[name] ?: return 0
        return try { pool?.play(id, left, right, 1, 0, rate.coerceIn(0.5f, 2f)) ?: 0 } catch (e: Exception) { 0 }
    }

    fun tuneLR(token: Int, left: Float, right: Float, rate: Float) {
        val streamId = resolve(token)
        if (streamId == 0) return
        try {
            pool?.setVolume(streamId, left, right)
            pool?.setRate(streamId, rate.coerceIn(0.5f, 2f))
        } catch (e: Exception) { }
    }

    fun tune(token: Int, volume: Float, rate: Float) {
        val streamId = resolve(token)
        if (streamId == 0) return
        try {
            pool?.setVolume(streamId, volume, volume)
            pool?.setRate(streamId, rate.coerceIn(0.5f, 2f))
        } catch (e: Exception) { }
    }

    fun stop(token: Int) {
        val streamId = resolve(token)
        cancelPending(token)
        if (streamId != 0) try { pool?.stop(streamId) } catch (e: Exception) { }
    }

    /** बाएँ और दाएँ कान की आवाज़ अलग-अलग रखने के लिए. */
    fun playPan(name: String, left: Float, right: Float) {
        if (!Fx.soundOn) return
        val id = ids[name] ?: return
        try {
            pool?.play(id, left, right, 1, 0, 1f)
        } catch (e: Exception) {
        }
    }
}
