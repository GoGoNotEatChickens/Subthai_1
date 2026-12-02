package com.example.jpthsub

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** ซับไตเติลลอยทับหน้าจอ (แตะทะลุได้) เรียกจากเธรดไหนก็ได้ */
class SubtitleOverlay(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var jpView: TextView? = null
    private var thView: TextView? = null

    fun show() = main.post {
        if (root != null) return@post
        val d = ctx.resources.displayMetrics.density
        val pad = (10 * d).toInt()

        jpView = TextView(ctx).apply {
            setTextColor(Color.parseColor("#BBBBBB"))
            textSize = 13f
            gravity = Gravity.CENTER
        }
        thView = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
        }
        root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#B3000000"))
                cornerRadius = 12 * d
            }
            addView(jpView, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(thView, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM
            y = (72 * d).toInt()
            horizontalMargin = 0.04f
        }
        wm.addView(root, lp)
    }

    fun setJapanese(text: String) = main.post { jpView?.text = text }

    fun setThai(text: String) = main.post { thView?.text = text }

    fun hide() = main.post {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        jpView = null
        thView = null
    }
}
