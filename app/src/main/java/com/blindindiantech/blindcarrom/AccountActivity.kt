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

/** खाता मिटाना: पासवर्ड की पुष्टि के बाद सर्वर से खाता और सारा डेटा हट जाता है. */
class AccountActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Net.init(this)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = (20 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)

        val title = TextView(this)
        title.text = L.tr("खाता मिटाएँ", "Delete account")
        title.textSize = 24f
        title.isFocusable = true
        root.addView(title)

        val info = TextView(this)
        info.text = L.tr(
            "खाता मिटाने पर आपका यूज़रनेम, पासवर्ड, Telegram जुड़ाव और खेल के आँकड़े हमेशा के लिए मिट जाएँगे. यह वापस नहीं आ सकता. आगे बढ़ने के लिए अपना पासवर्ड डालिए.",
            "Deleting your account permanently removes your username, password, Telegram link and game records. This cannot be undone. Enter your password to continue."
        )
        info.textSize = 17f
        info.isFocusable = true
        root.addView(info)

        val nameTitle = TextView(this)
        nameTitle.text = L.tr("यूज़रनेम बदलें", "Change username")
        nameTitle.textSize = 20f
        nameTitle.isFocusable = true
        root.addView(nameTitle)
        val nameInfo = TextView(this)
        nameInfo.text = L.tr("यूज़रनेम 10 दिन में सिर्फ़ एक बार बदल सकते हैं.", "You can change your username only once every 10 days.")
        nameInfo.textSize = 16f
        nameInfo.isFocusable = true
        root.addView(nameInfo)
        val newName = EditText(this)
        newName.hint = L.tr("नया यूज़रनेम, 3 से 16 अक्षर", "New username, 3 to 16 characters")
        newName.filters = arrayOf(android.text.InputFilter.LengthFilter(16))
        root.addView(newName)
        val nameBtn = Button(this)
        nameBtn.text = L.tr("यूज़रनेम बदलें", "Change username")
        root.addView(nameBtn)
        nameBtn.setOnClickListener {
            if (Net.token == null) { toast(L.tr("पहले लॉगिन कीजिए.", "Please sign in first.")); return@setOnClickListener }
            val n = newName.text.toString().trim()
            if (n.length < 3) { toast(L.tr("नाम कम से कम 3 अक्षर का हो.", "The name must be at least 3 characters.")); return@setOnClickListener }
            nameBtn.isEnabled = false
            Net.bg({ Net.call("POST", "/api/username/change", JSONObject().put("name", n)) }, { r ->
                nameBtn.isEnabled = true
                if (r.ok) toast(L.tr("यूज़रनेम बदल गया. मुख्य मेनू पर लौटने पर नया नाम दिखेगा.", "Username changed. The new name shows when you return to the main menu."))
                else if (r.error == "too_soon") toast(L.tr("अभी नहीं बदल सकते. ${r.json?.optInt("days") ?: 10} दिन बाद कोशिश कीजिए.", "You cannot change it yet. Try again in ${r.json?.optInt("days") ?: 10} days."))
                else if (r.error == "name_taken") toast(L.tr("यह नाम पहले से लिया हुआ है.", "That name is already taken."))
                else if (r.error == "reserved_name") toast(L.tr("यह नाम आरक्षित है, दूसरा चुनिए.", "That name is reserved, choose another."))
                else toast(L.tr("नाम सही नहीं है या कुछ गड़बड़ हुई.", "The name is not valid or something went wrong."))
            })
        }

        val pw = EditText(this)
        pw.hint = L.tr("अपना पासवर्ड", "Your password")
        pw.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        root.addView(pw)

        val del = Button(this)
        del.text = L.tr("खाता हमेशा के लिए मिटाएँ", "Delete my account permanently")
        root.addView(del)

        val back = Button(this)
        back.text = L.tr("वापस", "Back")
        back.setOnClickListener { finish() }
        root.addView(back)

        del.setOnClickListener {
            if (Net.token == null) {
                toast(L.tr("पहले लॉगिन कीजिए.", "Please sign in first."))
                return@setOnClickListener
            }
            val p = pw.text.toString()
            if (p.length != 8) {
                toast(L.tr("पासवर्ड ठीक 8 अक्षर या अंकों का होना चाहिए.", "The password must be exactly 8 letters or numbers."))
                return@setOnClickListener
            }
            del.isEnabled = false
            Net.bg({ Net.call("POST", "/api/account/delete", JSONObject().put("password", p), 30000) }, { r ->
                del.isEnabled = true
                if (r.ok) {
                    Net.clearSession(this)
                    toast(L.tr("खाता मिट गया.", "Your account has been deleted."))
                    finish()
                } else if (r.code == 401) {
                    toast(L.tr("पासवर्ड ग़लत है.", "Wrong password."))
                } else {
                    toast(L.tr("खाता नहीं मिटा. दोबारा कोशिश कीजिए, या bits.headquarter505@gmail.com पर ईमेल कीजिए.", "Could not delete. Try again, or email bits.headquarter505@gmail.com."))
                }
            })
        }

        val linkBtn = Button(this)
        linkBtn.text = L.tr("पुराना खाता: ईमेल जोड़ें", "Old account: connect email")
        linkBtn.setOnClickListener { startActivity(android.content.Intent(this, LinkEmailActivity::class.java)) }
        root.addView(linkBtn)

        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
