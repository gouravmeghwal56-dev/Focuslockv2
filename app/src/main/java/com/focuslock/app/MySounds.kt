package com.focuslock.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.text.TextPaint
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** Session ke dauran file picker ko thodi der (2 min) ke liye khulne dene ka pass. Sirf file-picker apps. */
object SoundPass {
    @Volatile
    var until = 0L

    fun allows(pkg: String): Boolean =
        System.currentTimeMillis() < until &&
            (pkg.contains("documentsui") || pkg == "com.sec.android.app.myfiles" || pkg == "com.google.android.apps.nbu.files")
}

/**
 * User ki apni audio files (sound tile me). Sirf link (URI) save hota hai, file copy nahi hoti.
 * Alag prefs "mysounds" me hai, isliye Backup/Restore me nahi aata (restore ke baad link waise bhi dead ho jata).
 */
object MySounds {
    const val MAX = 5
    const val REQ = 43

    /** add / remove par badhta hai, sound tile isse dekhkar apni list dobara banata hai */
    @Volatile
    var version = 0

    class Item(val uri: String, val name: String)

    private fun p(c: Context) = c.getSharedPreferences("mysounds", Context.MODE_PRIVATE)

    fun list(c: Context): List<Item> {
        val out = ArrayList<Item>()
        try {
            val a = JSONArray(p(c).getString("items", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Item(o.getString("u"), o.getString("n")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun save(c: Context, l: List<Item>) {
        val a = JSONArray()
        for (s in l) a.put(JSONObject().put("u", s.uri).put("n", s.name))
        p(c).edit().putString("items", a.toString()).apply()
        version++
    }

    private fun displayName(c: Context, uri: Uri): String {
        var n = ""
        try {
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) n = it.getString(0) ?: ""
            }
        } catch (e: Exception) {
        }
        if (n.isBlank()) n = uri.lastPathSegment ?: "Sound"
        return n.substringBeforeLast('.').take(24)
    }

    /** 0 = added, 1 = list full, 2 = already added */
    fun add(c: Context, uri: Uri): Int {
        val l = list(c).toMutableList()
        if (l.size >= MAX) return 1
        if (l.any { it.uri == uri.toString() }) return 2
        l.add(Item(uri.toString(), displayName(c, uri)))
        save(c, l)
        return 0
    }

    fun remove(c: Context, index: Int) {
        val l = list(c).toMutableList()
        if (index !in l.indices) return
        val gone = l.removeAt(index)
        save(c, l)
        try {
            c.contentResolver.releasePersistableUriPermission(Uri.parse(gone.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
        }
    }

    /** File picker kholo (main screen aur session dono se). Session me 2 min ka pass milta hai. */
    fun pick(act: Activity) {
        if (list(act).size >= MAX) {
            Toast.makeText(act, "Max $MAX sounds. Remove one first", Toast.LENGTH_LONG).show()
            return
        }
        SoundPass.until = System.currentTimeMillis() + 120_000L
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "audio/*"
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            act.startActivityForResult(i, REQ)
        } catch (e: Exception) {
            SoundPass.until = 0L
            Toast.makeText(act, "No file picker found", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- loop / play once (apni files ke liye) ----------
    fun loop(c: Context): Boolean = p(c).getBoolean("loop", true)

    fun toggleLoop(c: Context) {
        val v = !loop(c)
        p(c).edit().putBoolean("loop", v).apply()
        Ambient.setLooping(v)
    }

    private val rp = Path()
    private val rr = RectF()
    private val rt = TextPaint(Paint.ANTI_ALIAS_FLAG)

    /** Sound tile ke top-right me loop / once icon. touch me tap karne ka area bhar deta hai. */
    fun drawRepeat(canvas: Canvas, paint: Paint, w: Float, dens: Float, on: Boolean, touch: RectF) {
        val s = dens * 10f
        val cx = w - dens * 30f
        val cy = dens * 38f
        touch.set(cx - dens * 24f, cy - dens * 24f, cx + dens * 24f, cy + dens * 24f)
        val col = if (on) Color.WHITE else Color.parseColor("#7A7A7A")
        paint.color = col
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dens * 1.8f
        rr.set(cx - s, cy - s * 0.6f, cx + s, cy + s * 0.6f)
        canvas.drawRoundRect(rr, s * 0.5f, s * 0.5f, paint)
        paint.style = Paint.Style.FILL
        val a = s * 0.38f
        rp.reset()
        rp.moveTo(cx + s * 0.15f, cy - s * 0.6f - a)
        rp.lineTo(cx + s * 0.15f + a * 1.2f, cy - s * 0.6f)
        rp.lineTo(cx + s * 0.15f, cy - s * 0.6f + a)
        rp.close()
        canvas.drawPath(rp, paint)
        rp.reset()
        rp.moveTo(cx - s * 0.15f, cy + s * 0.6f - a)
        rp.lineTo(cx - s * 0.15f - a * 1.2f, cy + s * 0.6f)
        rp.lineTo(cx - s * 0.15f, cy + s * 0.6f + a)
        rp.close()
        canvas.drawPath(rp, paint)
        if (!on) {
            rt.color = col
            rt.textAlign = Paint.Align.CENTER
            rt.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            rt.textSize = dens * 9f
            canvas.drawText("1", cx, cy + dens * 3.2f, rt)
        }
    }

    // ---- Focus.kt ke code (MySounds.play / playing / fadeOut / MODE_BASE) ke liye patla wrapper ----
    // Asli player Ambient.kt mein hai, ye bas uske upar hai.
    const val MODE_BASE = Ambient.CUSTOM

    /** Abhi chal rahi apni file ka number (0 se shuru), warna -1 */
    val playing: Int
        get() = if (Ambient.mode >= Ambient.CUSTOM) Ambient.mode - Ambient.CUSTOM else -1

    fun play(c: Context, index: Int) {
        Ambient.bind(c)
        Ambient.set(Ambient.CUSTOM + index)
    }

    fun fadeOut() {
        if (Ambient.mode >= Ambient.CUSTOM) Ambient.fadeOut()
    }
}
