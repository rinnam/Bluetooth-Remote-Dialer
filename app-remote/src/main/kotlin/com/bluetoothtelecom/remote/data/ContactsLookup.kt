package com.bluetoothtelecom.remote.data

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import com.bluetoothtelecom.remote.telecom.RemotePermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class ContactsLookup(private val context: Context) {

    private val cache = ConcurrentHashMap<String, String>()

    fun clearCache() {
        cache.clear()
    }

    suspend fun resolveDisplayNames(phoneNumbers: List<String>): Map<String, String> {
        if (!RemotePermissionHelper.hasReadContacts(context)) return emptyMap()
        return withContext(Dispatchers.IO) {
            val result = mutableMapOf<String, String>()
            for (number in phoneNumbers.distinct()) {
                if (number.isBlank()) continue
                val cached = cache[number]
                if (cached != null) {
                    if (cached.isNotEmpty()) {
                        result[number] = cached
                    }
                    continue
                }
                val found = queryDisplayName(number)
                cache[number] = found.orEmpty()
                if (!found.isNullOrBlank()) {
                    result[number] = found
                }
            }
            result
        }
    }

    private fun queryDisplayName(phoneNumber: String): String? {
        return runCatching {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}
