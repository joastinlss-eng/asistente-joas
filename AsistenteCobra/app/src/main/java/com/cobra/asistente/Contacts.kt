package com.cobra.asistente

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract

data class Hit(val name: String, val number: String)

object Contacts {
    fun digits(s: String) = s.filter { it.isDigit() }

    fun find(ctx: Context, query: String): List<Hit> {
        if (!ctx.has(Manifest.permission.READ_CONTACTS)) return emptyList()
        val q = norm(query)
        val all = mutableListOf<Hit>()
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                all += Hit(n, c.getString(1) ?: "")
            }
        }
        val exact = all.filter { norm(it.name) == q }
        val chosen = if (exact.isNotEmpty()) exact else all.filter { norm(it.name).contains(q) }
        return chosen.distinctBy { digits(it.number) }
    }

    fun nameFor(ctx: Context, number: String): String? {
        if (!ctx.has(Manifest.permission.READ_CONTACTS)) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: Exception) { null }
    }

    /** Número en formato internacional sin '+', para enlaces de WhatsApp. */
    fun intl(ctx: Context, number: String): String {
        val d = digits(number)
        if (number.trim().startsWith("+")) return d
        val cc = Prefs.get(ctx, "country_code")
        return if (d.length <= 9) cc + d.trimStart('0') else d
    }
}
