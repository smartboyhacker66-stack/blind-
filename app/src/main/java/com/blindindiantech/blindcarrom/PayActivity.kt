package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/** BITS पेमेंट: 8 अंकों का निजी PIN, 4 अंकों की पेमेंट आईडी, और दोस्त को गेम रुपये भेजना. */
class PayActivity : AppCompatActivity() {
    private var destroyed = false
    private lateinit var root: LinearLayout
    private var paymentId = ""
    private var hasPin = false
    private var gems = 0
    private var busy = false
    private var loaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this)
        Net.init(this)
        TtsRouter.init(this)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = (20 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)
        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
        render()
        refresh()
    }

    private fun speak(text: String) = TtsRouter.speak("announce", text, true)
    private fun receipt(text: String) { speak(text); Ui.receipt(this, text) }

    private fun text(s: String, size: Float = 17f, bold: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = s
        tv.textSize = size
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD)
        tv.isFocusable = true
        tv.setPadding(0, 8, 0, 8)
        root.addView(tv)
        return tv
    }

    /** डायलॉग के अंदर इस्तेमाल होने वाला EditText. इसे root में नहीं जोड़ा जाता. */
    private fun dialogEdit(hint: String, type: Int, max: Int): EditText {
        val e = EditText(this)
        e.hint = hint
        e.inputType = type
        e.filters = arrayOf(android.text.InputFilter.LengthFilter(max))
        return e
    }

    private fun edit(hint: String, type: Int, max: Int): EditText {
        val e = EditText(this)
        e.hint = hint
        e.inputType = type
        e.filters = arrayOf(android.text.InputFilter.LengthFilter(max))
        root.addView(e)
        return e
    }

    private fun btn(s: String, key: String = "start", click: () -> Unit) {
        val b = Button(this)
        b.text = s
        b.minimumHeight = (60 * resources.displayMetrics.density).toInt()
        b.setOnClickListener { Fx.press(this, key); click() }
        root.addView(b)
    }

    private fun refresh() {
        if (Net.token == null) { loaded = true; render(); return }
        Net.bg({ Net.call("GET", "/api/me") }, { r ->
            if (!destroyed) {
                if (r.ok && r.json != null) {
                    paymentId = r.json.optString("paymentId")
                    hasPin = r.json.optBoolean("hasPin")
                    gems = r.json.optInt("gems")
                }
                loaded = true
                Wallet.pull(this) { if (!destroyed) render() }
            }
        })
    }

    private fun render() {
        root.removeAllViews()
        val head = text(L.tr("BITS पेमेंट", "BITS Payment"), 24f, true)
        head.postDelayed({ head.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, 250)
        text(L.tr("आपके पास ${Wallet.local(this)} गेम रुपये और $gems Gems हैं.", "You have ${Wallet.local(this)} game rupees and $gems Gems."))
        if (Net.token == null) { text(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); btn(L.tr("वापस", "Back"), "back") { finish() }; return }
        if (!loaded) { text(L.tr("जानकारी आ रही है...", "Loading...")); btn(L.tr("वापस", "Back"), "back") { finish() }; return }
        text(L.tr("नियम: 100 गेम रुपये से ऊपर के हर लेन-देन पर 50 Gems कर लगता है. Gems कम हों तो लेन-देन रद्द हो जाता है. अपना PIN किसी को न बताइए.", "Rule: every transfer above 100 game rupees costs a 50 Gems tax. If you do not have enough Gems the transfer is cancelled. Never share your PIN."))
        val pinType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        if (!hasPin) {
            text(L.tr("पहले अपना निजी 8 अंकों का PIN बनाइए. इससे आपको 4 अंकों की पेमेंट आईडी मिलेगी.", "First create a private 8 digit PIN. You will get a 4 digit Payment ID."))
            val pin = edit(L.tr("8 अंकों का नया PIN", "New 8 digit PIN"), pinType, 8)
            btn(L.tr("PIN बनाएँ", "Create PIN")) { setPin(pin.text.toString(), "") }
        } else {
            text(L.tr("आपकी पेमेंट आईडी: ${paymentId.toCharArray().joinToString(" ")}. यह दोस्तों को बताइए ताकि वे आपको भेज सकें.", "Your Payment ID: ${paymentId.toCharArray().joinToString(" ")}. Share it so friends can send you game rupees."), 19f, true)
            text(L.tr("पैसे भेजें", "Send game rupees"), 20f, true)
            val to = edit(L.tr("पाने वाले की 4 अंकों की पेमेंट आईडी", "Recipient 4 digit Payment ID"), InputType.TYPE_CLASS_NUMBER, 4)
            val amt = edit(L.tr("गेम रुपये की रकम", "Game rupee amount"), InputType.TYPE_CLASS_NUMBER, 7)
            val pin = edit(L.tr("आपका 8 अंकों का PIN", "Your 8 digit PIN"), pinType, 8)
            btn(L.tr("भेजें", "Send")) { send(to.text.toString(), amt.text.toString().toIntOrNull() ?: 0, pin.text.toString()) }
            text(L.tr("PIN बदलें", "Change PIN"), 20f, true)
            val old = edit(L.tr("पुराना PIN", "Old PIN"), pinType, 8)
            val nw = edit(L.tr("नया 8 अंकों का PIN", "New 8 digit PIN"), pinType, 8)
            btn(L.tr("PIN भूल गए? Telegram से रीसेट करें", "Forgot PIN? Reset via Telegram")) { resetPinStart() }
        btn(L.tr("PIN बदलें", "Change PIN")) { setPin(nw.text.toString(), old.text.toString()) }
        }
        btn(L.tr("वापस", "Back"), "back") { finish() }
    }

    private fun resetPinStart() {
        if (busy) return
        busy = true
        Net.bg({ Net.call("POST", "/api/pay/reset-start", JSONObject()) }, { r ->
            busy = false
            if (!destroyed) {
                if (r.ok) {
                    speak(L.tr("कोड आपके Telegram पर भेज दिया गया है.", "The code has been sent to your Telegram."))
                    showResetEntry()
                } else {
                    speak(when (r.error) {
                        "no_telegram" -> L.tr("पहले अपना Telegram लिंक कीजिए.", "Please link your Telegram first.")
                        "use_setpin" -> L.tr("पहले PIN बनाइए.", "Please create a PIN first.")
                        else -> L.tr("कोड नहीं भेजा जा सका.", "Could not send the code.")
                    })
                }
            }
        })
    }

    private fun showResetEntry() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = android.widget.LinearLayout(this)
        box.orientation = android.widget.LinearLayout.VERTICAL
        box.setPadding(pad, pad, pad, pad)
        val code = dialogEdit(L.tr("Telegram पर आया 6 अंकों का कोड", "6-digit code from Telegram"), android.text.InputType.TYPE_CLASS_NUMBER, 6)
        val pin = dialogEdit(L.tr("नया 8 अंकों का PIN", "New 8-digit PIN"), android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD, 8)
        box.addView(code)
        box.addView(pin)
        android.app.AlertDialog.Builder(this)
            .setTitle(L.tr("PIN रीसेट", "Reset PIN"))
            .setView(box)
            .setPositiveButton(L.tr("रीसेट करें", "Reset")) { _, _ -> confirmReset(code.text.toString().trim(), pin.text.toString()) }
            .setNegativeButton(L.tr("रद्द करें", "Cancel"), null)
            .show()
    }

    private fun confirmReset(code: String, pin: String) {
        if (busy) return
        if (pin.length != 8) { speak(L.tr("PIN ठीक आठ अंकों का होना चाहिए.", "The PIN must be exactly eight digits.")); return }
        busy = true
        Net.bg({ Net.call("POST", "/api/pay/reset-confirm", JSONObject().put("code", code).put("pin", pin)) }, { r ->
            busy = false
            if (!destroyed) {
                if (r.ok) { receipt(L.tr("नया PIN सेट हो गया. PIN किसी को न बताइए.", "New PIN saved. Never share your PIN.")); refresh() }
                else speak(when (r.error) {
                    "bad_code" -> L.tr("कोड गलत है.", "The code is wrong.")
                    "code_expired" -> L.tr("कोड की अवधि ख़त्म हो गई. फिर से कोड मँगाइए.", "The code has expired. Ask for a new one.")
                    "too_many" -> L.tr("बहुत बार गलत कोड. नया कोड मँगाइए.", "Too many wrong tries. Ask for a new code.")
                    else -> L.tr("PIN रीसेट नहीं हो पाया.", "Could not reset the PIN.")
                })
            }
        })
    }
    private fun requestPinReset() {
        Net.bg({ Net.call("POST", "/api/pay/forgot", JSONObject()) }, { r ->
            if (!destroyed && r.ok && r.json != null && r.json.optBoolean("requested", false)) speak(L.tr("PIN याद नहीं? Admin को रिक्वेस्ट भेज दी गई है. मंज़ूरी के बाद नया PIN बनाएँ.", "Forgot PIN? A request was sent to the admin. After approval, create a new PIN."))
        })
    }
    private fun setPin(pin: String, old: String) {
        if (busy) return
        if (pin.length != 8) { speak(L.tr("PIN ठीक आठ अंकों का होना चाहिए.", "The PIN must be exactly eight digits.")); return }
        busy = true
        Net.bg({ val me = Net.call("GET", "/api/me"); val has = me.ok && me.json != null && me.json.optBoolean("hasPin"); Net.call("POST", "/api/pay/setpin", JSONObject().put("pin", pin).put("oldPin", if (has) old else "")) }, { r ->
            busy = false
            if (!r.ok && r.error == "bad_pin") { hasPin = true; render() }
            if (!destroyed) {
                if (r.ok) { receipt(L.tr("PIN सेट हो गया. आपकी पेमेंट आईडी ${r.json?.optString("paymentId") ?: ""}. PIN किसी को न बताइए.", "PIN saved. Your Payment ID is ${r.json?.optString("paymentId") ?: ""}. Never share your PIN.")); refresh() }
                else speak(if (r.error == "bad_pin") L.tr("पुराना PIN सही नहीं है.", "The old PIN is not correct.") else L.tr("PIN सेट नहीं हो पाया.", "The PIN could not be saved."))
            }
        })
    }

    private var bioPassed = false
    private fun askBio(to: String, amount: Int, pin: String) {
        val bm = androidx.biometric.BiometricManager.from(this)
        if (bm.canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG) != androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS) {
            speak(L.tr("इस फ़ोन पर fingerprint सेट नहीं है. Settings में fingerprint जोड़िए.", "No fingerprint set on this phone. Add one in phone settings.")); return
        }
        val prompt = androidx.biometric.BiometricPrompt(this, androidx.core.content.ContextCompat.getMainExecutor(this), object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) { bioPassed = true; send(to, amount, pin) }
            override fun onAuthenticationError(code: Int, msg: CharSequence) { speak(L.tr("Fingerprint रद्द हुआ. पैसा नहीं गया.", "Fingerprint cancelled. No money was sent.")) }
        })
        prompt.authenticate(androidx.biometric.BiometricPrompt.PromptInfo.Builder()
            .setTitle(L.tr("भुगतान की पुष्टि करें", "Confirm payment"))
            .setSubtitle("$amount")
            .setAllowedAuthenticators(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText(L.tr("रद्द करें", "Cancel"))
            .build())
    }
    private fun send(to: String, amount: Int, pin: String) {
        if (busy) return
        if (!bioPassed) { askBio(to, amount, pin); return }
        bioPassed = false
        if (to.length != 4 || amount < 1) { speak(L.tr("चार अंकों की आईडी, रकम और आठ अंकों का PIN भरिए.", "Fill in the four digit ID, the amount and the eight digit PIN.")); return }
        busy = true
        Sfx.play("coin_toss", 0.8f)
        Net.bg({ Net.call("POST", "/api/pay/send", JSONObject().put("toId", to).put("amount", amount).put("bio", true)) }, { r ->
            busy = false
            if (!destroyed) {
                if (r.ok) {
                    Sfx.play("cash_register", 0.9f)
                    val tax = r.json?.optInt("taxGems") ?: 0
                    receipt(L.tr("$amount गेम रुपये भेज दिए." + (if (tax > 0) " कर के $tax Gems कटे." else ""), "Sent $amount game rupees." + (if (tax > 0) " A tax of $tax Gems was charged." else "")))
                    refresh()
                } else {
                    Sfx.play("train_penalty", 0.8f)
                    speak(when {
                        r.error == "need_gems" -> L.tr("लेन-देन रद्द. कर के लिए ${r.json?.optInt("needGems") ?: 50} Gems चाहिए.", "Transfer cancelled. You need ${r.json?.optInt("needGems") ?: 50} Gems for the tax.")
                        r.error == "bad_pin" -> L.tr("PIN सही नहीं है.", "The PIN is not correct.")
                        r.error == "locked" -> L.tr("ग़लत PIN बहुत बार डाला. कुछ देर बाद कोशिश कीजिए.", "Too many wrong PINs. Try again later.")
                        r.error == "no_recipient" -> L.tr("इस आईडी वाला कोई खाता नहीं मिला.", "No account has this ID.")
                        r.error == "self" -> L.tr("अपने ही खाते में नहीं भेज सकते.", "You cannot send to yourself.")
                        r.code == 402 -> L.tr("गेम रुपये कम हैं.", "Not enough game rupees.")
                        r.error == "minor_blocked" || r.error == "recipient_blocked" -> L.tr("13 से कम उम्र के खातों से लेन-देन नहीं होता.", "Accounts under 13 cannot send or receive.")
                        else -> L.tr("कुछ गड़बड़ हुई.", "Something went wrong.")
                    })
                }
            }
        })
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }
}
