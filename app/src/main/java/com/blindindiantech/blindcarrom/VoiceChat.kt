package com.blindindiantech.blindcarrom

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription

/**
 * वॉइस चैट (WebRTC). सिर्फ़ Golden Pass वाले खिलाड़ी.
 * सिग्नलिंग सर्वर से (api/voice routes), आवाज़ सीधे दोनों फ़ोनों के बीच.
 */
class VoiceChat(private val act: Activity, private val onStatus: (String) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var lastSeq = 0L
    var golden = false
        private set
    private var callId: String? = null
    private var isCaller = false
    private var peer: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localTrack: AudioTrack? = null
    private var remoteReady = false
    private val pendingCandidates = ArrayList<IceCandidate>()
    private var dialog: AlertDialog? = null
    private var inviteId: String? = null

    companion object {
        private var factory: PeerConnectionFactory? = null
        private fun factoryFor(ctx: android.content.Context): PeerConnectionFactory {
            factory?.let { return it }
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(ctx.applicationContext).createInitializationOptions())
            val f = PeerConnectionFactory.builder().createPeerConnectionFactory()
            factory = f
            return f
        }
    }

    private fun say(msg: String) { onStatus(msg) }

    fun start() {
        if (running) return
        running = true
        poll()
    }

    fun stop() {
        running = false
        hangUp(notify = true)
        dialog?.dismiss()
        dialog = null
    }

    private fun poll() {
        if (!running) return
        Net.bg({ Net.call("GET", "/api/voice/state?since=$lastSeq", null, 8000) }, { r ->
            if (running && r.ok && r.json != null) handleState(r.json!!)
            if (running) main.postDelayed({ poll() }, 1500L)
        })
    }

    private fun handleState(j: JSONObject) {
        golden = j.optBoolean("golden", false)
        val msgs = j.optJSONArray("msgs") ?: return
        for (i in 0 until msgs.length()) {
            val m = msgs.getJSONObject(i)
            lastSeq = maxOf(lastSeq, m.optLong("seq", 0L))
            val id = m.optString("id")
            val type = m.optString("type")
            val data = m.optJSONObject("data")
            when (type) {
                "invite" -> showInvite(id, m.optString("peer"))
                "accepted" -> if (id == callId && isCaller) startAsCaller()
                "declined" -> if (id == callId) { say(L.tr("दूसरे खिलाड़ी ने वॉइस चैट मना कर दी.", "The other player declined the voice chat.")); hangUp(false) }
                "ended" -> if (id == callId) { say(L.tr("वॉइस चैट बंद हो गई.", "Voice chat has ended.")); hangUp(false) }
                "offer" -> if (id == callId && !isCaller) handleOffer(data)
                "answer" -> if (id == callId && isCaller) handleAnswer(data)
                "candidate" -> if (id == callId) handleCandidate(data)
            }
        }
    }

    // ---------- निमंत्रण ----------
    fun invite() {
        if (!golden) { say(L.tr("वॉइस चैट सिर्फ़ Golden Pass वालों के लिए है.", "Voice chat is only for Golden Pass players.")); return }
        if (callId != null) { say(L.tr("वॉइस चैट पहले से चल रही है.", "Voice chat is already on.")); return }
        if (!hasMic()) { askMic(); return }
        Net.bg({ Net.call("POST", "/api/voice/invite", JSONObject()) }, { r ->
            if (r.ok && r.json != null) {
                callId = r.json!!.optString("id")
                isCaller = true
                say(L.tr("वॉइस चैट का निमंत्रण भेजा गया. सामने वाले के जवाब का इंतज़ार है.", "Voice chat invitation sent. Waiting for the other player."))
            } else {
                say(voiceError(r.error))
            }
        })
    }

    private fun showInvite(id: String, from: String) {
        if (callId != null || inviteId != null) return
        inviteId = id
        say(L.tr("$from वॉइस चैट करना चाहते हैं.", "$from wants to start a voice chat."))
        dialog = AlertDialog.Builder(act)
            .setTitle(L.tr("वॉइस चैट का निमंत्रण", "Voice chat invitation"))
            .setMessage(L.tr("$from वॉइस चैट करना चाहते हैं. स्वीकार करें?", "$from wants to voice chat. Accept?"))
            .setPositiveButton(L.tr("स्वीकार करें", "Accept")) { _, _ -> acceptInvite(id) }
            .setNegativeButton(L.tr("मना करें", "Decline")) { _, _ -> declineInvite(id) }
            .setOnDismissListener { inviteId = null }
            .show()
    }

    private fun acceptInvite(id: String) {
        if (!hasMic()) { askMic(); declineInvite(id); return }
        Net.bg({ Net.call("POST", "/api/voice/accept", JSONObject().put("id", id)) }, { r ->
            if (r.ok) {
                callId = id
                isCaller = false
                say(L.tr("वॉइस चैट शुरू हो रही है.", "Voice chat is starting."))
                prepareAudio()
            } else say(voiceError(r.error))
        })
    }

    private fun declineInvite(id: String) {
        Net.bg({ Net.call("POST", "/api/voice/decline", JSONObject().put("id", id)) }, { })
    }

    // ---------- WebRTC ----------
    private fun prepareAudio() {
        val f = factoryFor(act)
        val cfg = PeerConnection.RTCConfiguration(listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()))
        val pc = f.createPeerConnection(cfg, object : PeerConnection.Observer {
            override fun onIceCandidate(c: IceCandidate?) {
                val id = callId ?: return
                if (c == null) return
                val body = JSONObject().put("id", id).put("kind", "candidate")
                    .put("data", JSONObject().put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex).put("candidate", c.sdp))
                Net.bg({ Net.call("POST", "/api/voice/signal", body) }, { })
            }
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {
                if (p0 == PeerConnection.IceConnectionState.CONNECTED) main.post { say(L.tr("वॉइस चैट जुड़ गई.", "Voice chat is connected.")) }
                if (p0 == PeerConnection.IceConnectionState.FAILED) main.post { say(L.tr("वॉइस चैट नहीं जुड़ पाई.", "Voice chat could not connect.")); hangUp(true) }
            }
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
        })
        peer = pc
        val src = f.createAudioSource(MediaConstraints())
        audioSource = src
        val track = f.createAudioTrack("voice0", src)
        localTrack = track
        pc?.addTrack(track, listOf("voice_stream"))
    }

    private fun startAsCaller() {
        prepareAudio()
        val pc = peer ?: return
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) return
                pc.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() { sendSignal("offer", JSONObject().put("type", "offer").put("sdp", desc.description)) }
                    override fun onSetFailure(p0: String?) {}
                    override fun onCreateSuccess(p0: SessionDescription?) {}
                    override fun onCreateFailure(p0: String?) {}
                }, desc)
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String?) { main.post { say(L.tr("वॉइस चैट शुरू नहीं हो पाई.", "Voice chat could not start.")) } }
            override fun onSetFailure(p0: String?) {}
        }, MediaConstraints())
    }

    private fun handleOffer(data: JSONObject?) {
        val pc = peer ?: return
        if (data == null) return
        val offer = SessionDescription(SessionDescription.Type.OFFER, data.optString("sdp"))
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                remoteReady = true
                flushCandidates()
                pc.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(desc: SessionDescription?) {
                        if (desc == null) return
                        pc.setLocalDescription(object : SdpObserver {
                            override fun onSetSuccess() { sendSignal("answer", JSONObject().put("type", "answer").put("sdp", desc.description)) }
                            override fun onSetFailure(p0: String?) {}
                            override fun onCreateSuccess(p0: SessionDescription?) {}
                            override fun onCreateFailure(p0: String?) {}
                        }, desc)
                    }
                    override fun onSetSuccess() {}
                    override fun onCreateFailure(p0: String?) {}
                    override fun onSetFailure(p0: String?) {}
                }, MediaConstraints())
            }
            override fun onSetFailure(p0: String?) {}
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
        }, offer)
    }

    private fun handleAnswer(data: JSONObject?) {
        val pc = peer ?: return
        if (data == null) return
        val answer = SessionDescription(SessionDescription.Type.ANSWER, data.optString("sdp"))
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() { remoteReady = true; flushCandidates() }
            override fun onSetFailure(p0: String?) {}
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
        }, answer)
    }

    private fun handleCandidate(data: JSONObject?) {
        if (data == null) return
        val c = IceCandidate(data.optString("sdpMid"), data.optInt("sdpMLineIndex"), data.optString("candidate"))
        if (remoteReady) peer?.addIceCandidate(c) else pendingCandidates.add(c)
    }

    private fun flushCandidates() {
        for (c in pendingCandidates) peer?.addIceCandidate(c)
        pendingCandidates.clear()
    }

    private fun sendSignal(kind: String, data: JSONObject) {
        val id = callId ?: return
        Net.bg({ Net.call("POST", "/api/voice/signal", JSONObject().put("id", id).put("kind", kind).put("data", data)) }, { })
    }

    // ---------- बंद करना ----------
    fun hangUp(notify: Boolean) {
        val id = callId
        callId = null
        isCaller = false
        remoteReady = false
        pendingCandidates.clear()
        peer?.close(); peer = null
        localTrack?.dispose(); localTrack = null
        audioSource?.dispose(); audioSource = null
        if (notify && id != null) Net.bg({ Net.call("POST", "/api/voice/end", JSONObject().put("id", id)) }, { })
    }

    // ---------- माइक की अनुमति ----------
    fun hasMic(): Boolean = ContextCompat.checkSelfPermission(act, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun askMic() {
        ActivityCompat.requestPermissions(act, arrayOf(android.Manifest.permission.RECORD_AUDIO), 4711)
        Toast.makeText(act, L.tr("माइक की अनुमति दीजिए, फिर दोबारा दबाइए.", "Please allow the microphone, then press again."), Toast.LENGTH_LONG).show()
    }

    private fun voiceError(e: String?): String = when (e) {
        "needs_golden" -> L.tr("वॉइस चैट के लिए आपका Golden Pass चाहिए.", "You need a Golden Pass for voice chat.")
        "other_needs_golden" -> L.tr("सामने वाले खिलाड़ी के पास Golden Pass नहीं है.", "The other player does not have a Golden Pass.")
        "no_other_player" -> L.tr("कमरे में कोई दूसरा खिलाड़ी नहीं है.", "No other player in the room.")
        "already_in_call" -> L.tr("कोई एक खिलाड़ी पहले से वॉइस चैट में है.", "One of the players is already in a voice chat.")
        "busy_server" -> L.tr("अभी बहुत सारी वॉइस चैट चल रही हैं. थोड़ी देर बाद कोशिश कीजिए.", "Too many voice chats right now. Try again later.")
        "not_in_room" -> L.tr("पहले कमरे में जाइए.", "Join a room first.")
        else -> L.tr("वॉइस चैट नहीं हो पाई.", "Voice chat failed.")
    }
}
