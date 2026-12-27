package com.focuslock.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Roz ek baar apne aap backup: Download/FocusLock/ folder mein. App delete karne par bhi file bachti hai. */
object AutoBackup {
    // Alag naam ki prefs: isme sirf is phone ki file ka pata aur tareekh rehti hai
    private fun p(c: Context) = c.getSharedPreferences("autobackup", Context.MODE_PRIVATE)

    private fun today() = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    /** Settings mein dikhane ke liye. */
    fun last(c: Context): String {
        val day = p(c).getString("latest_day", "") ?: ""
        if (day.isEmpty()) return "Never"
        if (day == today()) return "Today"
        val d = SimpleDateFormat("yyyyMMdd", Locale.US).parse(day) ?: return "Never"
        return SimpleDateFormat("d MMM", Locale.US).format(d)
    }

    fun maybe(a: MainActivity) {
        if (Build.VERSION.SDK_INT < 29 || p(a).getString("latest_day", "") == today()) return
        // naye / khaali install par file mat banao, warna "latest" khaali ho jayegi
        if (Store.selected(a).isEmpty() && Limits.allPkgs(a).isEmpty()) return
        try {
            val bytes = a.backupJson().toByteArray(Charsets.UTF_8)
            val old = p(a).getString("latest_uri", null)
            if (old != null && write(a, Uri.parse(old), bytes)) {
                p(a).edit().putString("latest_day", today()).apply()
                return
            }
            // pehli baar, ya purani file hata di gayi
            val v = ContentValues()
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, "focuslock-latest.json")
            v.put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/FocusLock")
            val uri = a.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return
            if (write(a, uri, bytes)) p(a).edit().putString("latest_uri", uri.toString()).putString("latest_day", today()).apply()
        } catch (e: Exception) {
        }
    }

    private fun write(c: Context, uri: Uri, bytes: ByteArray): Boolean =
        try {
            val out = c.contentResolver.openOutputStream(uri, "wt")
            out?.use { it.write(bytes) }
            out != null
        } catch (e: Exception) {
            false
        }
}
