package com.focuslock.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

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
        } else if (abs(dx) > slop && abs(dx) > abs(dy) * 1.3f && page() is LimitsPager) {
            axis = 2
            (page() as LimitsPager).beginDrag()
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
            (v as? LimitsPager)?.drag(e.x - downX)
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
        val sideways = axis == 2
        axis = 0
        val v = page() ?: return
        if (sideways) {
            (v as? LimitsPager)?.release(0f)
            return
        }
        slide(v, 0f, 0f, 1f, 260L)
    }

    private fun finish(e: MotionEvent) {
        if (axis == 0) return
        val t = tracker ?: return
        t.computeCurrentVelocity(1000)
        if (axis == 2) {
            axis = 0
            (page() as? LimitsPager)?.release(t.xVelocity)
            return
        }
        val d = e.y - downY
        val vel = t.yVelocity
        val fast = abs(vel) > dens * 500f
        val far = abs(d) > height * 0.22f
        val flick = fast && vel * d > 0 && abs(d) > dens * 10f
        val reversed = fast && vel * d < 0
        if (reversed || !(far || flick)) {
            back()
            return
        }
        val step = if (d < 0) 1 else -1
        turnPage(step, abs(vel))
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

/**
 * Schedule | Limits: tabs apni jagah rehte hain, orange pill slide karti hai,
 * aur neeche dono pages saath-saath chalte hain (swipe par kuch dobara nahi banta).
 */
class LimitsPager(private val a: MainActivity, private val make: (Int) -> View) : FrameLayout(a) {
    private val dens = a.resources.displayMetrics.density
    private val ease = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var pos = LimitsUi.subTab.toFloat()   // 0 = Schedule, 1 = Limits, beech mein = slide
    private var startPos = 0f
    private var anim: ValueAnimator? = null
    private var leftContent: View? = null

    private val body = FrameLayout(a)
    private val panes = arrayOfNulls<View>(2)
    private val pill = View(a)
    private val whites = arrayOfNulls<View>(2)
    private val prebuild = Runnable { ensure(1 - LimitsUi.subTab) }

    init {
        val bar = FrameLayout(a)
        bar.background = a.rounded(C_CARD, 28)
        bar.setPadding(a.dp(5), a.dp(5), a.dp(5), a.dp(5))

        val track = LinearLayout(a)
        pill.background = a.rounded(C_ORANGE, 24)
        track.addView(pill, LinearLayout.LayoutParams(0, a.MATCH, 1f))
        track.addView(View(a), LinearLayout.LayoutParams(0, a.MATCH, 1f))
        bar.addView(track, FrameLayout.LayoutParams(a.MATCH, a.MATCH))

        val row = LinearLayout(a)
        for (i in 0..1) {
            val cell = FrameLayout(a)
            cell.addView(label(i, C_TXT), FrameLayout.LayoutParams(a.MATCH, a.MATCH))
            val white = label(i, Color.WHITE)
            whites[i] = white
            cell.addView(white, FrameLayout.LayoutParams(a.MATCH, a.MATCH))
            cell.setOnClickListener { animateTo(i) }
            row.addView(cell, LinearLayout.LayoutParams(0, a.MATCH, 1f))
        }
        bar.addView(row, FrameLayout.LayoutParams(a.MATCH, a.MATCH))
        addView(bar, FrameLayout.LayoutParams(a.MATCH, a.dp(56)))

        val lp = FrameLayout.LayoutParams(a.MATCH, a.MATCH)
        lp.topMargin = a.dp(64)
        addView(body, lp)

        val first = make(LimitsUi.subTab)
        panes[LimitsUi.subTab] = first
        body.addView(first, FrameLayout.LayoutParams(a.MATCH, a.MATCH))
    }

    private fun label(i: Int, color: Int): View {
        val box = LinearLayout(a)
        box.gravity = Gravity.CENTER
        val icon: View = if (i == 0) {
            ScheduleIconView(a, ScheduleIconView.CALENDAR, color)
        } else {
            LineIconView(a, LineIconView.LAYERS).also { it.tint = color }
        }
        val ilp = LinearLayout.LayoutParams(a.dp(22), a.dp(22))
        ilp.rightMargin = a.dp(10)
        box.addView(icon, ilp)
        val tv = TextView(a)
        tv.text = if (i == 0) "Schedule" else "Limits"
        tv.textSize = 16f
        tv.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        tv.setTextColor(color)
        box.addView(tv)
        return box
    }

    /** Doosra page pehle se taiyaar, taaki swipe shuru hote hi atke nahi. */
    private fun ensure(i: Int) {
        if (panes[i] != null) return
        val v = make(i)
        finishStagger(v)
        panes[i] = v
        body.addView(v, FrameLayout.LayoutParams(a.MATCH, a.MATCH))
        apply(pos)
    }

    private fun finishStagger(v: View) {
        if (v.alpha == 0f) {
            v.animate().cancel()
            v.alpha = 1f
            v.translationY = 0f
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) finishStagger(v.getChildAt(i))
    }

    private fun apply(p: Float) {
        pos = p
        val w = width.toFloat()
        for (i in 0..1) {
            val v = panes[i] ?: continue
            v.translationX = (i - p) * w
            v.visibility = if (abs(i - p) < 1f) View.VISIBLE else View.INVISIBLE
        }
        val c = p.coerceIn(0f, 1f)
        pill.translationX = p * pill.width
        whites[0]?.alpha = 1f - c
        whites[1]?.alpha = c

        // left wali tasveer: beech mein halki, wahin par badal jati hai
        leftContent?.alpha = 1f - 0.8f * (1f - abs(2f * c - 1f))
        val now = c.roundToInt()
        if (now != LimitsUi.subTab) {
            LimitsUi.subTab = now
            a.updateLeft()
        }
    }

    private fun findLeft() {
        if (leftContent != null) return
        val host = parent as? View ?: return
        val box = host.parent as? ViewGroup ?: return
        val left = box.getChildAt(box.indexOfChild(host) - 1) as? ViewGroup ?: return
        leftContent = left.getChildAt(0)
    }

    fun beginDrag() {
        anim?.cancel()
        findLeft()
        ensure(0)
        ensure(1)
        startPos = pos
    }

    fun drag(dx: Float) {
        var p = startPos - dx / width.coerceAtLeast(1)
        if (p < 0f) p *= 0.15f
        if (p > 1f) p = 1f + (p - 1f) * 0.15f
        apply(p)
    }

    fun release(vel: Float) {
        val from = startPos.roundToInt()
        val target = when {
            vel < -dens * 500f -> 1
            vel > dens * 500f -> 0
            abs(pos - from) > 0.25f -> 1 - from
            else -> from
        }
        animateTo(target)
    }

    private fun animateTo(target: Int) {
        anim?.cancel()
        findLeft()
        ensure(target)
        val an = ValueAnimator.ofFloat(pos, target.toFloat())
        an.duration = (180f + 180f * abs(target - pos).coerceAtMost(1f)).toLong()
        an.interpolator = ease
        an.addUpdateListener { apply(it.animatedValue as Float) }
        an.start()
        anim = an
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        apply(pos)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postDelayed(prebuild, 450L)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(prebuild)
        anim?.cancel()
        leftContent?.alpha = 1f
        super.onDetachedFromWindow()
    }
}
