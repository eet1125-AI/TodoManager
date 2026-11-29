package com.eric.todo.alarm

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The alarm drawn straight on top of the screen (needs "Display over other apps").
 * Works while you're using any app, without waiting for Android to open a page.
 * Done and Stop need a 1.2-second hold; Back is ignored.
 */
class AlarmOverlay(private val context: Context) {

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var root: View? = null
    private var pulse: ValueAnimator? = null
    private var clockTick: Runnable? = null

    val isShowing get() = root != null

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    private fun rounded(color: Int, radiusDp: Int, strokeColor: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(3), strokeColor)
    }

    private fun label(text: String, sp: Float, color: Int = Color.WHITE, bold: Boolean = true) = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
    }

    fun show(text: String, listLine: String?, onAction: (String, Int) -> Unit) {
        hide()
        val frame = object : FrameLayout(context) {
            // Back and volume keys don't dismiss the alarm.
            override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                if (event.keyCode == KeyEvent.KEYCODE_BACK) true else super.dispatchKeyEvent(event)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(36), dp(20), dp(28))
        }
        frame.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        column.addView(label("⏰  TASK ALARM", 26f))
        val clock = label("", 60f)
        column.addView(clock)
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        clockTick = object : Runnable {
            override fun run() { clock.text = fmt.format(Date()); main.postDelayed(this, 1000) }
        }.also { it.run() }
        if (listLine != null) {
            column.addView(label(listLine, 18f).apply {
                background = rounded(0x59000000, 50)
                setPadding(dp(14), dp(4), dp(14), dp(4))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        // The task, big, on a white card.
        val card = ScrollView(context).apply {
            background = rounded(Color.WHITE, 24)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            isFillViewport = true
        }
        card.addView(label(text, if (text.length > 80) 28f else 38f, Color.BLACK).apply {
            setLineSpacing(0f, 1.1f)
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        column.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(14); bottomMargin = dp(14)
        })

        column.addView(holdButton("HOLD  ·  DONE ✓", 0xFF1B8A4B.toInt(), 84, 22f) { onAction(AlarmService.ACTION_DONE, 0) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84)))

        column.addView(label("Snooze", 18f).apply { setPadding(0, dp(12), 0, dp(6)) })
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(5 to "5 min", 10 to "10 min", 30 to "30 min", 60 to "1 hour").forEachIndexed { i, (m, t) ->
            row.addView(label(t, 18f).apply {
                background = rounded(0x59000000, 16, Color.WHITE)
                isClickable = true
                setOnClickListener { onAction(AlarmService.ACTION_SNOOZE, m) }
            }, LinearLayout.LayoutParams(0, dp(64), 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))

        column.addView(holdButton("HOLD  ·  STOP ALARM (keep task)", 0x73000000, 60, 17f) { onAction(AlarmService.ACTION_STOP, 0) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)).apply { topMargin = dp(12) })

        // Pulsing red ↔ orange background.
        pulse = ValueAnimator.ofObject(ArgbEvaluator(), 0xFFB3261E.toInt(), 0xFFE8833A.toInt()).apply {
            duration = 900
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { frame.setBackgroundColor(it.animatedValue as Int) }
            start()
        }

        @Suppress("DEPRECATION")
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            screenOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        runCatching { wm.addView(frame, params); root = frame }
    }

    fun hide() {
        pulse?.cancel(); pulse = null
        clockTick?.let { main.removeCallbacks(it) }; clockTick = null
        root?.let { v -> runCatching { wm.removeView(v) } }
        root = null
    }

    /** A button that fills up while held and fires only after 1.2 seconds. */
    @SuppressLint("ClickableViewAccessibility")
    private fun holdButton(text: String, color: Int, heightDp: Int, sp: Float, onHeld: () -> Unit): View {
        val box = FrameLayout(context).apply { background = rounded(color, 20, Color.WHITE); clipToOutline = true }
        val fill = View(context).apply { setBackgroundColor(0x59FFFFFF) }
        box.addView(fill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        box.addView(label(text, sp), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)))
        var anim: ValueAnimator? = null
        box.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    anim?.cancel()
                    var cancelled = false
                    anim = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 1200
                        addUpdateListener {
                            fill.layoutParams = fill.layoutParams.apply { width = (box.width * (it.animatedValue as Float)).toInt() }
                        }
                        addListener(object : AnimatorListenerAdapter() {
                            override fun onAnimationCancel(animation: Animator) { cancelled = true }
                            override fun onAnimationEnd(animation: Animator) { if (!cancelled) onHeld() }
                        })
                        start()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    anim?.cancel()
                    fill.layoutParams = fill.layoutParams.apply { width = 0 }
                }
            }
            true
        }
        return box
    }
}
