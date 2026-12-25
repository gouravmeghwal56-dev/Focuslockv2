package com.focuslock.app

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Right side ke pages ka swipe:
 * upar/neeche = agla/pichhla page, left/right = Schedule/Limits (sirf Limits tab par).
 * Ruler aur Slide to Start apna touch khud rakhte hain, unpar page nahi badalta.
 */
class SwipeHost(ctx: Context) : FrameLayout(ctx) {
    private val dens = ctx.resources.displayMetrics.density
    private val ease = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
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

    /** Purana animation beech mein ho to use turant khatam karo. */
    private fun settle() {
        while (childCount > 1) {
            getChildAt(0).animate().cancel()
            removeViewAt(0)
        }
        val v = page() ?: return
        v.animate().cancel()
        v.translationX = 0f
        v.translationY = 0f
        v.alpha = 1f
    }

    private fun start(e: MotionEvent) {
        settle()
        downX = e.x
        downY = e.y
        axis = 0
        blocked = false
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        t.clear()
        t.addMovement(e)
    }

    private fun decide(e: MotionEvent): Boolean {
        if (axis != 0) return true
        if (blocked) return false
        val dx = e.x - downX
        val dy = e.y - downY
        val slop = dens * 14f
        if (abs(dy) > slop && abs(dy) > abs(dx) * 1.3f) {
            if (canScroll(this, downX, downY, if (dy < 0) 1 else -1)) blocked = true
            else axis = 1
        } else if (abs(dx) > slop && abs(dx) > abs(dy) * 1.3f && curTab() == 2) {
            axis = 2
        }
        if (axis != 0) {
            // yahin se ginti shuru, taaki page achanak na uchhle
            downX = e.x
            downY = e.y
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return axis != 0
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) start(e)
        if (e.actionMasked == MotionEvent.ACTION_MOVE) {
            tracker?.addMovement(e)
            return decide(e)
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> start(e)
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(e)
                if (decide(e)) follow(e)
            }
            MotionEvent.ACTION_UP -> {
                tracker?.addMovement(e)
                finish(e)
            }
            MotionEvent.ACTION_CANCEL -> back()
        }
        return true
    }

    /** Page ungli ke saath khiskta hai; aakhri page par rubber jaisa rukta hai. */
    private fun follow(e: MotionEvent) {
        val v = page() ?: return
        if (axis == 1) {
            val dy = e.y - downY
            val t = curTab()
            val last = (rail()?.childCount ?: 1) - 1
            val end = (dy > 0 && t == 0) || (dy < 0 && t == last)
            v.translationY = dy * (if (end) 0.15f else 0.6f)
        } else {
            val dx = e.x - downX
            val sub = LimitsUi.subTab
            val end = (dx > 0 && sub == 0) || (dx < 0 && sub == 1)
            v.translationX = dx * (if (end) 0.15f else 0.5f)
            v.alpha = if (end) 1f else (1f - abs(dx) / width.coerceAtLeast(1)).coerceIn(0.4f, 1f)
        }
    }

    private fun slide(v: View, x: Float, y: Float, a: Float, dur: Long, end: () -> Unit = {}) {
        v.animate().translationX(x).translationY(y).alpha(a)
            .setStartDelay(0L).setDuration(dur).setInterpolator(ease)
            .withLayer().withEndAction { end() }.start()
    }

    private fun drop(v: View) {
        if (v.parent === this) removeView(v)
    }

    private fun back() {
        axis = 0
        val v = page() ?: return
        slide(v, 0f, 0f, 1f, 260L)
    }

    private fun finish(e: MotionEvent) {
        if (axis == 0) return
        val t = tracker ?: return
        t.computeCurrentVelocity(1000)
        val d = if (axis == 1) e.y - downY else e.x - downX
        val vel = if (axis == 1) t.yVelocity else t.xVelocity
        val fast = abs(vel) > dens * 500f
        val far = abs(d) > (if (axis == 1) height else width) * 0.22f
        val flick = fast && vel * d > 0 && abs(d) > dens * 10f
        val reversed = fast && vel * d < 0
        if (reversed || !(far || flick)) {
            back()
            return
        }
        val step = if (d < 0) 1 else -1
        if (axis == 1) turnPage(step, abs(vel)) else turnSub(step)
    }

    /** Upar/neeche: purana aur naya page jude hue chalte hain, tez flick = tez page. */
    private fun turnPage(step: Int, speed: Float) {
        val r = rail()
        val next = curTab() + step
        val old = page()
        if (r == null || old == null || next < 0 || next >= r.childCount) {
            back()
            return
        }
        val from = old.translationY
        axis = 0
        r.getChildAt(next).performClick()
        val new = page() ?: return
        if (new === old) {
            back()
            return
        }
        old.animate().cancel()
        new.animate().cancel()
        if (old.parent == null) {
            addView(old, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        val h = height.toFloat()
        showNow(new)
        old.translationX = 0f
        new.translationX = 0f
        old.translationY = from
        new.translationY = from + step * h
        val left = h - abs(from)
        val dur = (left * 3500f / speed.coerceAtLeast(1f)).toLong().coerceIn(240L, 420L)
        slide(new, 0f, 0f, 1f, dur)
        slide(old, 0f, -step * h, 1f, dur) { drop(old) }
    }

    /** Left/right: purana jaldi fade hota hai, naya halke slide ke saath aata hai. */
    private fun turnSub(step: Int) {
        val next = LimitsUi.subTab + step
        val act = context as? MainActivity
        val old = page()
        if (act == null || old == null || next !in 0..1) {
            back()
            return
        }
        val from = old.translationX
        val fade = old.alpha
        axis = 0
        LimitsUi.subTab = next
        act.onLimitsTabChanged()
        val new = page() ?: return
        if (new === old) {
            back()
            return
        }
        if (old.parent == null) {
            addView(old, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        val shift = width * 0.3f
        showNow(new)
        old.translationX = from
        old.alpha = fade
        new.translationX = step * shift
        new.alpha = 0f
        slide(old, -step * shift, 0f, 0f, 160L) { drop(old) }
        slide(new, 0f, 0f, 1f, 340L)
    }

    /** Swipe ke waqt cards ka ek-ek karke aana band, warna do animation takrate hain. */
    private fun showNow(v: View) {
        if (v.alpha == 0f) {
            v.animate().cancel()
            v.alpha = 1f
            v.translationY = 0f
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) showNow(v.getChildAt(i))
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        tracker?.recycle()
        tracker = null
    }
}
