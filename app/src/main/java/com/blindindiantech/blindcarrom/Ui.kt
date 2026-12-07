package com.blindindiantech.blindcarrom

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** सभी नई स्क्रीनों के लिए साझा, स्क्रीन-रीडर-अनुकूल बटन, टेक्स्ट और घोषणाएँ. */
object Ui {
    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun text(c: Context, parent: LinearLayout, s: String, size: Float = 18f, bold: Boolean = false): TextView {
        val tv = TextView(c)
        tv.text = s
        tv.textSize = size
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD)
        tv.isFocusable = true
        tv.setPadding(0, 8, 0, 8)
        parent.addView(tv)
        return tv
    }

    fun button(c: Context, parent: LinearLayout, s: String, desc: String? = null, onClick: () -> Unit): Button {
        val b = Button(c)
        b.text = s
        b.contentDescription = desc ?: s
        b.minimumHeight = dp(c, 64)
        b.setOnClickListener { onClick() }
        parent.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(c, 8) })
        return b
    }

    fun touchExploration(c: Context): Boolean = try {
        (c.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled
    } catch (e: Exception) { false }

    /** TalkBack चालू हो तो उसी से बोलवाता है, वरना ऐप की अपनी आवाज़ से (दोहरी आवाज़ नहीं). */
    fun say(a: Activity, view: View?, s: String, flush: Boolean = true) {
        if (touchExploration(a) && view != null) view.announceForAccessibility(s)
        else TtsRouter.speak("game", s, flush)
    }
}
