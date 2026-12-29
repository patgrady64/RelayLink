package com.pgdevhouse.callerlens.messaging

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import com.pgdevhouse.callerlens.hasPermission
import kotlinx.coroutines.CancellationException

/** Local Android contacts only. Call on a worker thread, never from composition. */
internal fun messageContactName(context: Context, address: String): String? {
    val number = smsDestination(address) ?: return null
    if (!hasPermission(context, Manifest.permission.READ_CONTACTS)) return null
    return try {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val names = mutableListOf<String?>()
            while (cursor.moveToNext()) names.add(cursor.getString(0))
            uniqueMessageContactName(names)
        }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { null } // Denied/revoked permission or unavailable provider: use the number.
}
