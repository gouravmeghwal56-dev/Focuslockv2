package com.focuslock.app

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Right side ke pages ka swipe:
 * upar/neeche = agla/pichhla page, left/right = Schedule/Limits (sirf Limits tab par).
 * Ruler aur Slide to Start apna touch khud rakhte hain, unpar page nahi badalta.
 */
class SwipeHost(ctx: Context) : FrameLayout(ctx) {
    private val dens = ctx.resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var axis = 0        // 0 = tay nahi, 1 = upar/neeche, 2 = left/right
    private var blocked = false // list scroll ho rahi hai, is touch par swipe nahi

    /** Side rail host ke theek baad wala view hai. */
    private fun rail(): ViewGroup? {
        val p = parent as? ViewGroup ?: return null
        return p.getChildAt(p.indexOfChild(this) + 1) as? ViewGroup
    }

    /** Jis rail button ke peeche dark gola hai, wahi current tab. */
    private fun curTab(): Int {
        val r = rail() ?: return -1
        for (i in 0 until r.childCount) if (r.getChildAt(i).background != null) return i
        return -1
    }

    private fun page(): View? = if (childCount > 0) getChildAt(childCount - 1) else null

    /** Ungli ke neeche koi list hai jo is taraf aur scroll ho sakti hai? */
    private fun canScroll(v: View, x: Float, y: Float, dir: Int): Boolean {
        if (v !== this && v.canScrollVertically(dir)) return true
        if (v !is ViewGroup) return false
        for (i in v.childCount - 1 downTo 0) {
            val c = v.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            val cx = x + v.scrollX - c.left - c.translationX
            val cy = y + v.scrollY - c.top - c.translationY
            if (cx >= 0 && cy >= 0 && cx < c.width && cy < c.height && canScroll(c, cx, cy, dir)) return true
        }
        return false
    }

    private fun start(e: MotionEvent) {
        downX = e.x
        downY = e.y
        downAt = SystemClock.uptimeMillis()
        axis = 0
        blocked = false
    }

    private fun decide(e: MotionEvent): Boolean {
        if (axis != 0) return true
        if (blocked) return false
        val dx = e.x - downX
        val dy = e.y - downY
        val slop = dens * 20f
        if (abs(dy) > slop && abs(dy) > abs(dx) * 1.3f) {
            if (canScroll(this, downX, downY, if (dy < 0) 1 else -1)) blocked = true
            else axis = 1
        } else if (abs(dx) > slop && abs(dx) > abs(dy) * 1.3f && curTab() == 2) {
            axis = 2
        }
        return axis != 0
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) start(e)
        if (e.actionMasked == MotionEvent.ACTION_MOVE) return decide(e)
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> start(e)
            MotionEvent.ACTION_MOVE -> if (decide(e)) follow(e)
            MotionEvent.ACTION_UP -> finish(e)
            MotionEvent.ACTION_CANCEL -> back()
        }
        return true
    }

    /** Page ungli ke saath thoda khiskta hai. */
    private fun follow(e: MotionEvent) {
        val v = page() ?: return
        if (axis == 1) {
            val dy = e.y - downY
            val t = curTab()
            val last = (rail()?.childCount ?: 1) - 1
            val end = (dy > 0 && t == 0) || (dy < 0 && t == last)
            v.translationY = dy * (if (end) 0.12f else 0.4f)
        } else {
            val dx = e.x - downX
            val sub = LimitsUi.subTab
            val end = (dx > 0 && sub == 0) || (dx < 0 && sub == 1)
            v.translationX = dx * (if (end) 0.12f else 0.4f)
        }
    }

    private fun back() {
        page()?.animate()?.translationX(0f)?.translationY(0f)?.setDuration(200L)?.start()
        axis = 0
    }

    private fun finish(e: MotionEvent) {
        if (axis == 0) return
        val d = if (axis == 1) e.y - downY else e.x - downX
        val quick = SystemClock.uptimeMillis() - downAt < 250L
        if (abs(d) < dens * (if (quick) 36f else 80f)) {
            back()
            return
        }
        val step = if (d < 0) 1 else -1
        if (axis == 1) {
            val r = rail()
            val next = curTab() + step
            if (r != null && next >= 0 && next < r.childCount) {
                axis = 0
                r.getChildAt(next).performClick()
            } else {
                back()
            }
        } else {
            val next = LimitsUi.subTab + step
            val act = context as? MainActivity
            if (act != null && next in 0..1) {
                axis = 0
                LimitsUi.subTab = next
                act.onLimitsTabChanged()
                val v = page() ?: return
                v.translationX = step * width.toFloat()
                v.animate().translationX(0f).setDuration(300L)
                    .setInterpolator(DecelerateInterpolator(1.6f)).start()
            } else {
                back()
            }
        }
    }
}
