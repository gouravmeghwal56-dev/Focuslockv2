package com.focuslock.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject

/**
 * User ki apni audio files (sound tile me). Sirf link (URI) save hota hai, file copy nahi hoti.
 * Alag prefs "mysounds" me hai, isliye Backup/Restore me nahi aata (restore ke baad link waise bhi dead ho jata).
 */
object MySounds {
    const val MAX = 5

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
