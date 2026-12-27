package it.antonio.cruscotto

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone

/**
 * A slot can hold an app package, a contact ("contact:<lookupKey>/<id>")
 * or a name still to be found in the address book ("find:<name>").
 */
data class Person(val id: Long, val lookupKey: String, val name: String, val number: String?) {
    val firstName: String get() = name.trim().split(" ").firstOrNull() ?: name
    fun slotValue() = "contact:$lookupKey/$id"
}

object Contacts {

    val FAMILY = listOf("Rosalia", "Mattia", "Jacopo", "Papuzzo", "Anna Laura")

    /** Family colours chosen by Antonio: they stay fixed whatever the cover. Pair = tile background, avatar/text. */
    fun fixedColors(name: String): Pair<Int, Int>? {
        val n = name.lowercase()
        return when {
            "rosalia" in n -> 0xFFFF6A9E.toInt() to Lav.INK      // rosa (Lavagna)
            "mattia" in n -> 0xFFB6F03C.toInt() to Lav.INK       // verde lime
            "jacop" in n -> 0xFF2FC0F7.toInt() to Lav.INK       // azzurro
            "papuzzo" in n -> 0xFF2A55C9.toInt() to Lav.CREAM    // blu
            "anna laura" in n || "annalaura" in n || "annalonza" in n || "laura" in n -> 0xFFF97A26.toInt() to Lav.INK // arancio
            else -> null
        }
    }

    fun canRead(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    fun canCall(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** Best match for a name: full name first, then the first word only. */
    fun find(ctx: Context, name: String, exclude: Set<Long> = emptySet()): Person? {
        if (!canRead(ctx)) return null
        return search(ctx, name, exclude) ?: name.split(" ").firstOrNull()?.let { if (it != name) search(ctx, it, exclude) else null }
    }

    fun idOf(slot: String): Long? = if (slot.startsWith("contact:")) slot.substringAfterLast("/").toLongOrNull() else null

    /** First contact matching the name that is not already on the dashboard. */
    private fun search(ctx: Context, q: String, exclude: Set<Long>): Person? {
        val uri = Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(q))
        val cols = arrayOf(Phone.CONTACT_ID, Phone.LOOKUP_KEY, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.IS_SUPER_PRIMARY)
        return try {
            ctx.contentResolver.query(uri, cols, null, null, "${Phone.IS_SUPER_PRIMARY} DESC")?.use { c ->
                var found: Person? = null
                while (found == null && c.moveToNext()) {
                    if (c.getLong(0) !in exclude) found = Person(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: q, c.getString(3))
                }
                found
            }
        } catch (e: Exception) { null }
    }

    /** Loads a contact saved in a slot; the lookup key survives edits and syncs of the address book. */
    fun load(ctx: Context, slot: String): Person? {
        if (!canRead(ctx) || !slot.startsWith("contact:")) return null
        val body = slot.removePrefix("contact:")
        val key = body.substringBeforeLast("/")
        val id = body.substringAfterLast("/").toLongOrNull() ?: 0L
        return try {
            val lookup = ContactsContract.Contacts.getLookupUri(id, key)
            val contactUri = ContactsContract.Contacts.lookupContact(ctx.contentResolver, lookup) ?: return null
            ctx.contentResolver.query(contactUri, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use { c ->
                if (!c.moveToFirst()) return null
                val cid = c.getLong(0)
                Person(cid, c.getString(1) ?: key, c.getString(2) ?: "", number(ctx, cid))
            }
        } catch (e: Exception) { null }
    }

    private fun number(ctx: Context, contactId: Long): String? = try {
        ctx.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.NUMBER, Phone.IS_SUPER_PRIMARY, Phone.TYPE),
            "${Phone.CONTACT_ID} = ?", arrayOf(contactId.toString()), null
        )?.use { c ->
            var best: String? = null; var score = -1
            while (c.moveToNext()) {
                val s = (if (c.getInt(1) != 0) 10 else 0) + (if (c.getInt(2) == Phone.TYPE_MOBILE) 5 else 0)
                if (s > score) { score = s; best = c.getString(0) }
            }
            best
        }
    } catch (e: Exception) { null }

    /** Result of the system contact picker (ACTION_PICK on Contacts). */
    fun fromPick(ctx: Context, data: Intent?): Person? {
        val uri = data?.data ?: return null
        return try {
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use { c ->
                if (!c.moveToFirst()) return null
                val id = c.getLong(0)
                Person(id, c.getString(1) ?: "", c.getString(2) ?: "", if (canRead(ctx)) number(ctx, id) else null)
            }
        } catch (e: Exception) { null }
    }

    fun pickIntent() = Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI)

    /** Round tile picture: the contact's photo, or their initial on a theme colour. */
    fun avatar(ctx: Context, p: Person?, fallbackName: String, color: Int, ink: Int, px: Int): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var photo: Bitmap? = null
        if (p != null) {
            try {
                val uri = android.content.ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, p.id)
                ContactsContract.Contacts.openContactPhotoInputStream(ctx.contentResolver, uri, true)?.use { photo = BitmapFactory.decodeStream(it) }
            } catch (e: Exception) { }
        }
        val ph = photo
        if (ph != null) {
            val sh = BitmapShader(ph, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val k = px.toFloat() / minOf(ph.width, ph.height)
            val m = Matrix(); m.setScale(k, k); m.postTranslate((px - ph.width * k) / 2, (px - ph.height * k) / 2)
            sh.setLocalMatrix(m)
            paint.shader = sh
            c.drawCircle(px / 2f, px / 2f, px / 2f, paint)
        } else {
            paint.color = ink
            c.drawCircle(px / 2f, px / 2f, px / 2f, paint)
            paint.color = color
            c.drawCircle(px / 2f, px / 2f, px / 2f - px * 0.05f, paint)
            paint.color = ink
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = Lav.hand(ctx)
            paint.textSize = px * 0.46f
            val letter = (p?.name ?: fallbackName).trim().take(1).uppercase()
            c.drawText(letter, px / 2f, px / 2f - (paint.descent() + paint.ascent()) / 2, paint)
        }
        return out
    }

    fun callIntent(ctx: Context, number: String): Intent =
        Intent(if (canCall(ctx)) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))

    fun smsIntent(number: String): Intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)))

}
