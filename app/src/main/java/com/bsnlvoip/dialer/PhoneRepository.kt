package com.bsnlvoip.dialer

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

data class ContactItem(
    val name: String,
    val number: String
)

data class RecentCallItem(
    val name: String,
    val number: String,
    val type: Int,
    val dateMillis: Long,
    val durationSec: Long
)

object PhoneRepository {

    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasCallLogPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    fun loadContacts(context: Context): List<ContactItem> {
        if (!hasContactsPermission(context)) return emptyList()
        val result = mutableListOf<ContactItem>()
        val seen = HashSet<String>()

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (num.isNotEmpty()) {
                        val key = "${name.lowercase()}|${num.replace(Regex("[^0-9+]"), "")}"
                        if (seen.add(key)) {
                            result.add(ContactItem(name.ifEmpty { num }, num))
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun loadRecentCalls(context: Context, limit: Int = 100): List<RecentCallItem> {
        if (!hasCallLogPermission(context)) return emptyList()
        val result = mutableListOf<RecentCallItem>()

        val projection = arrayOf(
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                var count = 0
                while (cursor.moveToNext() && count < limit) {
                    val cachedName = cursor.getString(nameIdx)?.trim().orEmpty()
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    val type = cursor.getInt(typeIdx)
                    val date = cursor.getLong(dateIdx)
                    val duration = cursor.getLong(durIdx)
                    if (number.isNotEmpty()) {
                        result.add(
                            RecentCallItem(
                                name = cachedName.ifEmpty { number },
                                number = number,
                                type = type,
                                dateMillis = date,
                                durationSec = duration
                            )
                        )
                        count++
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun lookupContactName(context: Context, number: String): String? {
        if (!hasContactsPermission(context) || number.isBlank()) return null
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        try {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    return cursor.getString(0)
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    fun logCallToPhoneHistory(
        context: Context,
        number: String,
        outgoing: Boolean,
        durationSec: Long
    ) {
        val hasWrite = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasWrite) return

        try {
            val callType = when {
                outgoing -> CallLog.Calls.OUTGOING_TYPE
                durationSec > 0 -> CallLog.Calls.INCOMING_TYPE
                else -> CallLog.Calls.MISSED_TYPE
            }
            val values = ContentValues().apply {
                put(CallLog.Calls.NUMBER, number)
                put(CallLog.Calls.DATE, System.currentTimeMillis())
                put(CallLog.Calls.DURATION, durationSec)
                put(CallLog.Calls.TYPE, callType)
                put(CallLog.Calls.NEW, 1)
            }
            context.contentResolver.insert(CallLog.Calls.CONTENT_URI, values)
        } catch (_: Exception) {
            // Some Android OEMs restrict WRITE_CALL_LOG to the default system dialer
        }
    }
}
