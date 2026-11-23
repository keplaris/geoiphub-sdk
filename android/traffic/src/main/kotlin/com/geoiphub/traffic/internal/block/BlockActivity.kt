package com.geoiphub.traffic.internal.block

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference

internal class BlockActivity : Activity() {

    private var backCallback: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: DEFAULT_TITLE
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: DEFAULT_MESSAGE
        val ref = intent.getStringExtra(EXTRA_REF)
        val pad = dp(24)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.WHITE)
            isClickable = true
        }
        root.addView(text(title, 20f, Color.rgb(0x1c, 0x1e, 0x21), bold = true))
        root.addView(text(message, 14f, Color.rgb(0x46, 0x4a, 0x50), bold = false).also { space(it, dp(8)) })
        if (!ref.isNullOrEmpty()) {
            root.addView(text("Reference: " + ref.take(8), 12f, Color.rgb(0x6b, 0x70, 0x76), bold = false).also { space(it, dp(16)) })
        }
        setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (Build.VERSION.SDK_INT >= 33) backCallback = Back33.register(this)
    }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        gravity = Gravity.CENTER
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun space(v: TextView, top: Int) {
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) backCallback?.let { Back33.unregister(this, it) }
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    companion object {
        const val DEFAULT_TITLE = "Access blocked"
        const val DEFAULT_MESSAGE = "Access to this app has been restricted."
        private const val EXTRA_TITLE = "gh_title"
        private const val EXTRA_MESSAGE = "gh_message"
        private const val EXTRA_REF = "gh_ref"

        @Volatile
        private var current: WeakReference<BlockActivity>? = null

        @Volatile
        var showing = false
            private set

        fun show(from: Context, title: String?, message: String?, ref: String?) {
            showing = true
            val i = Intent(from, BlockActivity::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_MESSAGE, message)
                .putExtra(EXTRA_REF, ref)
            if (from !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            from.startActivity(i)
        }

        fun hide() {
            showing = false
            current?.get()?.finish()
            current = null
        }
    }
}

@android.annotation.TargetApi(33)
internal object Back33 {
    fun register(a: Activity): Any {
        val cb = android.window.OnBackInvokedCallback { }
        a.onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb)
        return cb
    }

    fun unregister(a: Activity, cb: Any) {
        a.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb as android.window.OnBackInvokedCallback)
    }
}
