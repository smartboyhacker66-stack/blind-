package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/** पुराने खाते (सिर्फ़ यूज़रनेम वाले) में ईमेल जोड़ने की स्क्रीन. */
class LinkEmailActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Net.init(this)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(48, 48, 48, 48)

        val title = TextView(this)
        title.text = L.tr("पुराने खाते में ईमेल जोड़ें", "Connect email to old account")
        title.textSize = 20f
        title.isFocusable = true
        root.addView(title)

        val info = TextView(this)
        info.text = L.tr(
            "अपना यूज़रनेम और ईमेल डालें. ईमेल पर 6 अंकों का कोड आएगा.",
            "Enter your username and email. A 6-digit code will be sent to your email."
        )
        info.textSize = 16f
        info.isFocusable = true
        root.addView(info)

        val name = edit(L.tr("यूज़रनेम", "Username"), InputType.TYPE_CLASS_TEXT, 16)
        root.addView(name)
        val email = edit(L.tr("ईमेल", "Email"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 120)
        root.addView(email)
        val sendBtn = button(L.tr("कोड भेजें", "Send code"))
        root.addView(sendBtn)

        val code = edit(L.tr("ईमेल का 6 अंकों का कोड", "6-digit email code"), InputType.TYPE_CLASS_NUMBER, 6)
        root.addView(code)
        val verifyBtn = button(L.tr("कोड जाँचें", "Verify code"))
        root.addView(verifyBtn)

        val pw = edit(L.tr("पासवर्ड", "Password"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 64)
        root.addView(pw)
        val pwBtn = button(L.tr("पासवर्ड से ईमेल जोड़ें", "Connect with password"))
        root.addView(pwBtn)

        val forgotBtn = button(L.tr("पासवर्ड भूल गए? Telegram कोड माँगें", "Forgot password? Ask for a Telegram code"))
        root.addView(forgotBtn)
        val tgCode = edit(L.tr("Telegram से मिला कोड", "Code from Telegram"), InputType.TYPE_CLASS_NUMBER, 6)
        root.addView(tgCode)
        val tgBtn = button(L.tr("Telegram कोड से ईमेल जोड़ें", "Connect with Telegram code"))
        root.addView(tgBtn)
        val adminBtn = button(L.tr("एडमिन मंज़ूरी के बाद ईमेल जोड़ें", "Connect after admin approval"))
        root.addView(adminBtn)

        sendBtn.setOnClickListener {
            val u = name.text.toString().trim()
            val e = email.text.toString().trim()
            if (u.isEmpty() || e.isEmpty()) { toast(L.tr("यूज़रनेम और ईमेल दोनों डालें.", "Enter username and email.")); return@setOnClickListener }
            sendBtn.isEnabled = false
            call("/api/link/start", JSONObject().put("username", u).put("email", e)) { ok, code2, err ->
                sendBtn.isEnabled = true
                if (ok) toast(L.tr("अगर खाता सही है तो कोड ईमेल पर भेज दिया गया है.", "If the details are right, the code has been emailed."))
                else toast(msg(code2, err))
            }
        }

        verifyBtn.setOnClickListener {
            val u = name.text.toString().trim()
            val c = code.text.toString().trim()
            if (u.isEmpty() || c.isEmpty()) { toast(L.tr("यूज़रनेम और कोड डालें.", "Enter username and code.")); return@setOnClickListener }
            call("/api/link/verify", JSONObject().put("username", u).put("code", c)) { ok, code2, err ->
                if (ok) toast(L.tr("ईमेल सत्यापित हो गया. अब खाता जोड़ें.", "Email verified. Now connect the account."))
                else toast(msg(code2, err))
            }
        }

        pwBtn.setOnClickListener {
            connect(name, JSONObject().put("password", pw.text.toString()))
        }

        forgotBtn.setOnClickListener {
            val u = name.text.toString().trim()
            if (u.isEmpty()) { toast(L.tr("पहले यूज़रनेम डालें.", "Enter your username first.")); return@setOnClickListener }
            call("/api/password/forgot", JSONObject().put("username", u)) { _, _, _ ->
                toast(L.tr("अगर Telegram जुड़ा है तो कोड भेजा गया है. नहीं तो एडमिन को सूचना गई है.", "If Telegram is linked, a code was sent. Otherwise the admin was notified."))
            }
        }

        tgBtn.setOnClickListener {
            connect(name, JSONObject().put("code", tgCode.text.toString().trim()))
        }

        adminBtn.setOnClickListener {
            connect(name, JSONObject())
        }

        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
    }

    private fun connect(name: EditText, extra: JSONObject) {
        val u = name.text.toString().trim()
        if (u.isEmpty()) { toast(L.tr("पहले यूज़रनेम डालें.", "Enter your username first.")); return }
        val body = JSONObject(extra.toString()).put("username", u)
        call("/api/link/connect", body) { ok, code, err ->
            if (ok) {
                toast(L.tr("खाता सक्रिय हो गया.", "Account activated successfully."))
                finish()
            } else {
                toast(msg(code, err))
            }
        }
    }

    private fun call(path: String, body: JSONObject, onDone: (Boolean, Int, String) -> Unit) {
        Net.bg({ Net.call("POST", path, body) }, { r -> onDone(r.ok, r.code, r.error) })
    }

    private fun msg(code: Int, err: String): String = when (err) {
        "bad_code" -> L.tr("कोड गलत है या उसकी समय सीमा खत्म हो गई है.", "Wrong or expired code.")
        "not_verified" -> L.tr("पहले ईमेल कोड जाँचें.", "Verify the email code first.")
        "mail_failed" -> L.tr("ईमेल भेजा नहीं जा सका. थोड़ी देर बाद कोशिश करें.", "The email could not be sent. Please try again later.")
        "already_linked" -> L.tr("इस खाते में ईमेल पहले से जुड़ा है.", "This account already has an email.")
        "not_authorized" -> L.tr("पासवर्ड, Telegram कोड या एडमिन मंज़ूरी में से कुछ चाहिए.", "A password, Telegram code or admin approval is needed.")
        "bad_login" -> L.tr("पासवर्ड गलत है.", "Wrong password.")
        "email_storage_not_configured" -> L.tr("सर्वर पर ईमेल स्टोरेज सेट नहीं है. बाद में कोशिश करें.", "Email storage is not set up on the server. Try later.")
        else -> if (code == 429) L.tr("बहुत बार कोशिश हो गई. थोड़ी देर बाद करें.", "Too many tries. Please wait.")
            else L.tr("कुछ गड़बड़ हुई. दोबारा कोशिश करें.", "Something went wrong. Try again.")
    }

    private fun edit(hint: String, type: Int, max: Int): EditText {
        val e = EditText(this)
        e.hint = hint
        e.inputType = type
        e.filters = arrayOf(android.text.InputFilter.LengthFilter(max))
        return e
    }

    private fun button(s: String): Button {
        val b = Button(this)
        b.text = s
        return b
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}