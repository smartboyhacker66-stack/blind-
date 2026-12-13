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

    /** एक टैप पर एक बार; दबाए रखने पर हर [every] मिलीसेकंड में दोहराता है (चलने के लिए). */
    fun holdButton(c: Context, parent: LinearLayout, s: String, desc: String? = null, every: Long = 350L, onTick: () -> Unit): Button {
        val b = button(c, parent, s, desc) { onTick() }
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val repeater = object : Runnable {
            override fun run() {
                if (!b.isEnabled) return
                onTick()
                h.postDelayed(this, every)
            }
        }
        b.setOnLongClickListener { h.removeCallbacks(repeater); h.post(repeater); true }
        b.setOnTouchListener { _, e ->
            val a = e.actionMasked
            if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) h.removeCallbacks(repeater)
            false
        }
        return b
    }

    /** हर ख़रीद या लेन-देन की पुष्टि स्क्रीन पर रसीद की तरह दिखती है (आवाज़ के साथ), ताकि बाद में भी पढ़ी जा सके. */
    fun receipt(a: Activity, msg: String) {
        if (a.isFinishing || a.isDestroyed) return
        try {
            val tv = TextView(a); tv.text = msg; tv.textSize = 18f; tv.setPadding(dp(a, 20), dp(a, 12), dp(a, 20), dp(a, 4)); tv.isFocusable = true
            tv.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            android.app.AlertDialog.Builder(a).setTitle(L.tr("रसीद", "Receipt")).setView(tv).setPositiveButton(L.tr("ठीक है", "OK"), null).show()
        } catch (e: Exception) { }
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
