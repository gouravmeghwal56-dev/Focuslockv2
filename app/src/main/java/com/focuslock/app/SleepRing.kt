package com.focuslock.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * 24 ghante ki ring: upar 12 AM, right mein 6 AM, neeche 12 PM, left mein 6 PM.
 * Moon / sun handle ghumao, ya orange hissa pakad ke dono ko saath khiskao.
 */
class SleepRingView(
    ctx: Context,
    start: Int,
    end: Int,
    private val onChange: (Int, Int) -> Unit
) : View(ctx) {
    private var s = start
    private var e = end
    private var drag = NONE
    private var grabAt = 0
    private var grabS = 0
    private var grabE = 0
    private val born = SystemClock.uptimeMillis()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var cx = 0f
    private var cy = 0f
    private var r = 0f
    private var band = 0f

    fun set(start: Int, end: Int) {
        s = start
        e = end
        invalidate()
    }

    private fun angle(min: Int) = min / 1440f * 360f - 90f
    private fun px(min: Int, rad: Float) = cx + rad * Math.cos(Math.toRadians(angle(min).toDouble())).toFloat()
    private fun py(min: Int, rad: Float) = cy + rad * Math.sin(Math.toRadians(angle(min).toDouble())).toFloat()
    private fun span(a: Int, b: Int) = (b - a + 1440) % 1440

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        cx = width / 2f
        cy = height / 2f
        band = size * 0.12f
        r = size / 2f - band * 0.72f

        // khulte waqt arc ghoom kar banta hai
        val t = ((SystemClock.uptimeMillis() - born) / 600f).coerceIn(0f, 1f)
        val grow = 1f - (1f - t) * (1f - t)

        rect.set(cx - r, cy - r, cx + r, cy + r)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = band
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = C_TILE
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = C_ORANGE
        val total = span(s, e)
        canvas.drawArc(rect, angle(s), total / 4f * grow, false, paint)

        // ghante ke nishaan
        paint.style = Paint.Style.FILL
        paint.color = C_LINE
        for (h in 0 until 24) canvas.drawCircle(px(h * 60, r - band), py(h * 60, r - band), size * 0.005f, paint)

        val grey = Color.rgb(169, 162, 160)
        paint.textAlign = Paint.Align.CENTER
        // ghumate waqt beech mein wahi time bada dikhao, ghante ke naam chhupa do
        if (drag != NONE) {
            if (drag == BOTH) {
                word(canvas, clock12(s), -0.035f, 0.075f, C_TXT, true)
                word(canvas, "to", 0.025f, 0.042f, grey, false)
                word(canvas, clock12(e), 0.11f, 0.075f, C_TXT, true)
            } else {
                word(canvas, clock12(if (drag == START) s else e), 0.02f, 0.085f, C_TXT, true)
                word(canvas, if (drag == START) "Sleep" else "Wake up", 0.095f, 0.048f, C_ORANGE, true)
            }
        } else {
            paint.typeface = Typeface.DEFAULT
            paint.textSize = size * 0.042f
            paint.color = Color.rgb(169, 162, 160)
            val labels = listOf("12 AM", "6 AM", "12 PM", "6 PM")
            for (i in 0 until 4) {
                val m = i * 360
                val y = py(m, r - band * 1.45f) - (paint.ascent() + paint.descent()) / 2f
                canvas.drawText(labels[i], px(m, r - band * 1.45f), y, paint)
            }

            word(canvas, Limits.fmtMin(total), 0f, 0.11f, C_TXT, true)
            word(canvas, "sleep", 0.065f, 0.042f, grey, false)
            val status = if (Schedule.inWindow(s, e)) {
                "Locks now"
            } else {
                "Starts in " + Limits.fmtMin((s - Schedule.nowMin() + 1440) % 1440)
            }
            word(canvas, status, 0.14f, 0.04f, C_ORANGE, false)
        }

        handle(canvas, s, true, drag == START)
        handle(canvas, (s + (total * grow).toInt()) % 1440, false, drag == END)

        if (t < 1f) postInvalidateOnAnimation()
    }

    /** Beech ka text: dy aur size ring ke size ke hisaab se. */
    private fun word(c: Canvas, text: String, dy: Float, sz: Float, color: Int, bold: Boolean) {
        val size = minOf(width, height).toFloat()
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else Typeface.DEFAULT
        paint.textSize = size * sz
        paint.color = color
        c.drawText(text, cx, cy + size * dy, paint)
    }

    private fun handle(c: Canvas, min: Int, moon: Boolean, held: Boolean) {
        val x = px(min, r)
        val y = py(min, r)
        val rad = band * if (held) 0.72f else 0.58f
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        c.drawCircle(x, y, rad, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = rad * 0.14f
        paint.color = C_DARK
        c.drawCircle(x, y, rad, paint)

        paint.style = Paint.Style.FILL
        paint.color = C_ORANGE
        if (moon) {
            val full = Path()
            full.addCircle(x - rad * 0.04f, y + rad * 0.02f, rad * 0.55f, Path.Direction.CW)
            val cut = Path()
            cut.addCircle(x + rad * 0.3f, y - rad * 0.22f, rad * 0.46f, Path.Direction.CW)
            full.op(cut, Path.Op.DIFFERENCE)
            c.drawPath(full, paint)
        } else {
            c.drawCircle(x, y, rad * 0.26f, paint)
            paint.strokeWidth = rad * 0.11f
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                val cs = Math.cos(a).toFloat()
                val sn = Math.sin(a).toFloat()
                c.drawLine(x + cs * rad * 0.42f, y + sn * rad * 0.42f, x + cs * rad * 0.64f, y + sn * rad * 0.64f, paint)
            }
        }
    }

    /** Ungli kis time (minute) par hai. */
    private fun minuteAt(x: Float, y: Float): Int {
        var deg = Math.toDegrees(Math.atan2((y - cy).toDouble(), (x - cx).toDouble())) + 90.0
        if (deg < 0) deg += 360.0
        return (deg * 4.0).toInt() % 1440
    }

    private fun snap(m: Int) = ((m + 2) / 5 * 5) % 1440

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val x = ev.x
        val y = ev.y
        when (ev.action) {
            MotionEvent.ACTION_DOWN -> {
                val toS = Math.hypot((x - px(s, r)).toDouble(), (y - py(s, r)).toDouble())
                val toE = Math.hypot((x - px(e, r)).toDouble(), (y - py(e, r)).toDouble())
                val fromMid = Math.hypot((x - cx).toDouble(), (y - cy).toDouble())
                val at = minuteAt(x, y)
                drag = when {
                    toS <= band && toS <= toE -> START
                    toE <= band -> END
                    Math.abs(fromMid - r) <= band && span(s, at) <= span(s, e) -> BOTH
                    else -> NONE
                }
                if (drag == NONE) return false
                grabAt = at
                grabS = s
                grabE = e
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (drag == NONE) return true
                val at = minuteAt(x, y)
                var ns = s
                var ne = e
                when (drag) {
                    START -> ns = snap(at)
                    END -> ne = snap(at)
                    else -> {
                        val moved = snap(span(grabAt, at))
                        ns = (grabS + moved) % 1440
                        ne = (grabE + moved) % 1440
                    }
                }
                if (ns == ne || (ns == s && ne == e)) return true
                val tick = ns / 15 != s / 15 || ne / 15 != e / 15
                s = ns
                e = ne
                if (tick) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onChange(s, e)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> drag = NONE
        }
        invalidate()
        return true
    }

    companion object {
        private const val NONE = 0
        private const val START = 1
        private const val END = 2
        private const val BOTH = 3
    }
}

/** Sleep Lock shuru hone se 15 min pehle ek notification (din mein ek hi baar). */
object SleepSoon {
    fun check(c: Context) {
        if (!Schedule.sleepOn(c) || Schedule.sleepingNow(c)) return
        val start = Schedule.sleepStart(c)
        val left = (start - Schedule.nowMin() + 1440) % 1440
        if (left < 1 || left > 15) return
        // raat 12 baje ke aas-paas bhi sahi rahe, isliye din lock shuru hone wale time se lo
        val day = (System.currentTimeMillis() + left * 60_000L + java.util.TimeZone.getDefault().rawOffset) / 86_400_000L
        val key = "$day-$start"
        val p = c.getSharedPreferences("focus", Context.MODE_PRIVATE)
        if (p.getString("sleep_warned", "") == key) return
        p.edit().putString("sleep_warned", key).apply()
        try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val b = if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel("sleep_soon", "Sleep Lock reminder", NotificationManager.IMPORTANCE_HIGH)
                )
                Notification.Builder(c, "sleep_soon")
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(c)
            }
            val open = PendingIntent.getActivity(
                c, 41, Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Sleep Lock starts in $left min")
                .setContentText("Locks at " + clock12(start))
                .setContentIntent(open)
                .setAutoCancel(true)
            nm.notify(41, b.build())
        } catch (e: Exception) {
        }
    }
}
